package ee.lastpagans.recruitsrtscamera.runtime;

import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Single ownership point for shared RTS battle state.
 *
 * <p>Performance mods may tick entities, run goals or fire living/death/leave events on worker
 * threads. Every RTS manager that keeps a cross-entity map (routing, morale, runtime registry,
 * formation runtime) is owned by the server thread. Off-thread callers must hand their mutation
 * to {@link #defer(Level, Runnable)}; it is drained at the start and end of every server tick,
 * strictly on the server thread, in submission order.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class ServerThreadGate {
    private static final ConcurrentLinkedQueue<Runnable> PENDING = new ConcurrentLinkedQueue<>();
    /** Hard cap per drain so a pathological producer can never stall a tick indefinitely. */
    private static final int MAX_PER_DRAIN = 65_536;

    private ServerThreadGate() { }

    /** True when the caller may touch server-owned RTS state directly. */
    public static boolean onServerThread(Level level) {
        MinecraftServer server = level == null ? null : level.getServer();
        if (server == null) server = ServerLifecycleHooks.getCurrentServer();
        return server == null || server.isSameThread();
    }

    public static boolean onServerThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null || server.isSameThread();
    }

    /**
     * Runs {@code work} now when already on the server thread; otherwise queues it for the next
     * drain. Returns true when the work was deferred, so a caller can return early.
     */
    public static boolean defer(Level level, Runnable work) {
        if (work == null) return false;
        if (onServerThread(level)) {
            work.run();
            return false;
        }
        PENDING.add(work);
        return true;
    }

    /** Unconditionally queue (used for work that must not re-enter the current call stack). */
    public static void later(Runnable work) {
        if (work != null) PENDING.add(work);
    }

    public static int pending() {
        return PENDING.size();
    }

    private static void drain() {
        int budget = MAX_PER_DRAIN;
        Runnable work;
        while (budget-- > 0 && (work = PENDING.poll()) != null) {
            try {
                work.run();
            } catch (RuntimeException exception) {
                RecruitsRTSCameraMod.LOGGER.error("Deferred RTS server-thread task failed", exception);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerTickStart(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.START) drain();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerTickEnd(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) drain();
    }

    /** Drained before each level's own END bookkeeping so routing sees a consistent roster. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLevelTickEnd(TickEvent.LevelTickEvent event) {
        if (event.phase == TickEvent.Phase.END && !event.level.isClientSide) drain();
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        PENDING.clear();
    }
}
