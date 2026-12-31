package ee.lastpagans.recruitsrtscamera.runtime;

import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Main-thread budget scheduler with key-based request deduplication. */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RecruitAIScheduler {
    private static final long SERVER_TICK_WORK_BUDGET_NANOS = 8_000_000L;
    private static final long TASK_SLICE_NANOS = 1_500_000L;
    public enum Priority { CRITICAL, HIGH, MEDIUM, LOW }
    public enum WorkType { FORMATION_PATH, AGENT_PATH, PERCEPTION, MAINTENANCE }

    private static final Map<Priority, ArrayDeque<Work>> QUEUES = new EnumMap<>(Priority.class);
    private static final Set<Key> PENDING = new HashSet<>();
    private static final java.util.Map<Key, Work> ACTIVE = new java.util.HashMap<>();

    static {
        for (Priority priority : Priority.values()) QUEUES.put(priority, new ArrayDeque<>());
    }

    private RecruitAIScheduler() {
    }

    public static boolean submit(Priority priority, WorkType type, Object identity, Runnable task) {
        if (task == null) return false;
        return submitIncremental(priority, type, identity, deadlineNanos -> {
            task.run();
            return true;
        });
    }

    /** Submit resumable main-thread work. Return true only when the job is complete. */
    public static boolean submitIncremental(
            Priority priority,
            WorkType type,
            Object identity,
            IncrementalTask task
    ) {
        if (priority == null || type == null || identity == null || task == null) return false;
        Key key = new Key(type, identity);
        if (!PENDING.add(key)) return false;
        Work work = new Work(key, task);
        ACTIVE.put(key, work);
        QUEUES.get(priority).addLast(work);
        return true;
    }

    /**
     * Retire queued work for this key at once (it will never run another slice), so a newer job
     * for the same identity can be submitted immediately. Used when a movement order replaces
     * the one a route search was started for. O(1); the dead entry is dropped when dequeued.
     */
    public static void supersede(WorkType type, Object identity) {
        if (type == null || identity == null) return;
        Key key = new Key(type, identity);
        Work work = ACTIVE.remove(key);
        if (work != null) work.cancelled = true;
        PENDING.remove(key);
    }

    private static void finished(Work work) {
        if (ACTIVE.get(work.key) == work) {
            ACTIVE.remove(work.key);
            PENDING.remove(work.key);
        }
    }

    public static int queued() {
        return QUEUES.values().stream().mapToInt(ArrayDeque::size).sum();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        long workStarted = System.nanoTime();
        long globalDeadline = workStarted + SERVER_TICK_WORK_BUDGET_NANOS;
        EnumMap<WorkType, Integer> budgets = new EnumMap<>(WorkType.class);
        boolean budgeted = RTSServerConfig.AI_SCHEDULER.get();
        // Count budgets scale with the backlog. A fixed 3 formation routes per tick meant the
        // 40th group of a large army waited seconds for its first route and stood frozen while
        // the rest marched. The wall-clock deadline below remains the real safety limit.
        EnumMap<WorkType, Integer> backlog = backlogByType();
        budgets.put(WorkType.FORMATION_PATH, budgeted ? adaptive(RTSServerConfig.FORMATION_PATHS_PER_TICK.get(),
                backlog.getOrDefault(WorkType.FORMATION_PATH, 0), 6) : Integer.MAX_VALUE);
        budgets.put(WorkType.AGENT_PATH, budgeted ? adaptive(RTSServerConfig.AGENT_PATHS_PER_TICK.get(),
                backlog.getOrDefault(WorkType.AGENT_PATH, 0), 8) : Integer.MAX_VALUE);
        budgets.put(WorkType.PERCEPTION, budgeted ? 32 : Integer.MAX_VALUE);
        budgets.put(WorkType.MAINTENANCE, budgeted ? 32 : Integer.MAX_VALUE);
        int criticalGuard = 256;
        priorityLoop:
        for (Priority priority : Priority.values()) {
            ArrayDeque<Work> queue = QUEUES.get(priority);
            int checked = queue.size();
            while (checked-- > 0 && !queue.isEmpty()) {
                Work work = queue.removeFirst();
                if (work.cancelled) continue;
                int remaining = budgets.getOrDefault(work.key.type, 0);
                if (priority != Priority.CRITICAL && remaining <= 0) {
                    queue.addLast(work);
                    continue;
                }
                if (priority == Priority.CRITICAL && criticalGuard-- <= 0) {
                    queue.addFirst(work);
                    break;
                }
                if (budgeted && System.nanoTime() >= globalDeadline) {
                    queue.addFirst(work);
                    break priorityLoop;
                }
                if (priority != Priority.CRITICAL) budgets.put(work.key.type, remaining - 1);
                try {
                    long now = System.nanoTime();
                    long sliceDeadline = budgeted
                            ? Math.min(globalDeadline, now + TASK_SLICE_NANOS)
                            : now + 20_000_000L;
                    if (work.task.runSlice(sliceDeadline)) {
                        finished(work);
                    } else {
                        queue.addLast(work);
                    }
                } catch (RuntimeException exception) {
                    finished(work);
                    RecruitsRTSCameraMod.LOGGER.error("Scheduled recruit work {} failed", work.key, exception);
                }
            }
        }
        if (QUEUES.values().stream().anyMatch(queue -> !queue.isEmpty())) {
            RecruitRuntimeMetrics.SCHEDULER_OVERRUNS.increment();
        }
    }

    /** Drain the backlog within about {@code ticks} ticks, never below the configured floor. */
    private static int adaptive(int configured, int queued, int ticks) {
        return Math.max(configured, (int) Math.ceil(queued / (double) Math.max(1, ticks)));
    }

    private static EnumMap<WorkType, Integer> backlogByType() {
        EnumMap<WorkType, Integer> counts = new EnumMap<>(WorkType.class);
        for (ArrayDeque<Work> queue : QUEUES.values()) {
            for (Work work : queue) if (!work.cancelled) counts.merge(work.key.type, 1, Integer::sum);
        }
        return counts;
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        QUEUES.values().forEach(ArrayDeque::clear);
        PENDING.clear();
        ACTIVE.clear();
    }

    private record Key(WorkType type, Object identity) {}
    @FunctionalInterface
    public interface IncrementalTask {
        boolean runSlice(long deadlineNanos);
    }

    private static final class Work {
        final Key key;
        final IncrementalTask task;
        boolean cancelled;

        Work(Key key, IncrementalTask task) {
            this.key = key;
            this.task = task;
        }
    }
}
