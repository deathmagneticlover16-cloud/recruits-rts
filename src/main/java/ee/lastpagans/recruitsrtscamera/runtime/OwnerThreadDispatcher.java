package ee.lastpagans.recruitsrtscamera.runtime;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * Hands work to the thread that owns some shared state. Pure Java, so it can be tested without
 * a Minecraft server; {@link ServerThreadGate} is the server-thread instance.
 *
 * <p>Contract, which is what makes every submission run exactly once:</p>
 * <ul>
 *   <li>{@link #dispatch} either runs the work inline (caller is the owner) or queues it
 *       (caller is not). Never both, and it returns nothing, so a caller cannot "also" run the
 *       work after dispatching it.</li>
 *   <li>The work must be the execution body, never a call back into the method that
 *       dispatched it. A dispatching method and its executing method are separate methods.</li>
 *   <li>As a safety net, inline execution nested deeper than {@link #MAX_INLINE_DEPTH} on one
 *       thread is queued instead and reported once, so an accidental self-dispatch degrades to a
 *       logged bug instead of a StackOverflowError that kills the server.</li>
 * </ul>
 */
public final class OwnerThreadDispatcher {
    public static final int MAX_INLINE_DEPTH = 32;

    private final ConcurrentLinkedQueue<Runnable> pending = new ConcurrentLinkedQueue<>();
    private final ThreadLocal<int[]> depth = ThreadLocal.withInitial(() -> new int[1]);
    private final Consumer<String> recursionReporter;
    private volatile boolean recursionReported;

    public OwnerThreadDispatcher(Consumer<String> recursionReporter) {
        this.recursionReporter = recursionReporter == null ? message -> { } : recursionReporter;
    }

    /**
     * Run {@code work} now if {@code onOwnerThread}, otherwise queue it for the next
     * {@link #drain}. Exactly one execution per call.
     */
    public void dispatch(boolean onOwnerThread, Runnable work) {
        if (work == null) return;
        if (!onOwnerThread) {
            pending.add(work);
            return;
        }
        int[] level = depth.get();
        if (level[0] >= MAX_INLINE_DEPTH) {
            if (!recursionReported) {
                recursionReported = true;
                recursionReporter.accept("Owner-thread dispatch nested " + level[0]
                        + " levels deep; queuing instead. A dispatched task is probably re-dispatching itself.");
            }
            pending.add(work);
            return;
        }
        level[0]++;
        try {
            work.run();
        } finally {
            level[0]--;
        }
    }

    /** Always queue, even on the owner thread (for work that must not re-enter the current stack). */
    public void later(Runnable work) {
        if (work != null) pending.add(work);
    }

    /**
     * Run up to {@code max} queued tasks, in submission order, on the calling (owner) thread.
     * Work queued while draining waits for the next drain once the budget is spent.
     * @return the number of tasks run
     */
    public int drain(int max, Consumer<RuntimeException> onError) {
        int ran = 0;
        Runnable work;
        while (ran < max && (work = pending.poll()) != null) {
            ran++;
            int[] level = depth.get();
            level[0]++;
            try {
                work.run();
            } catch (RuntimeException exception) {
                if (onError != null) onError.accept(exception);
            } finally {
                level[0]--;
            }
        }
        return ran;
    }

    public int pending() { return pending.size(); }

    public boolean recursionReported() { return recursionReported; }

    public void clear() {
        pending.clear();
        recursionReported = false;
    }
}
