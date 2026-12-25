package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Morale shocks for regiments, with dispatch and execution kept apart.
 *
 * <ul>
 *   <li>{@link #submit} may be called from any thread. It validates the shock and hands one
 *       {@link #process} call to the owner thread through the dispatcher: run inline when the
 *       caller already owns the state, queued otherwise. It never calls itself.</li>
 *   <li>{@link #process} runs only on the owner thread. It admits the shock to the regiment's
 *       ledger (deduplication and damping), scales it by Resolve and a standard, and writes the
 *       result through the {@link Environment} once.</li>
 * </ul>
 *
 * <p>No Minecraft types: the battle manager supplies an {@link Environment} bound to a level.</p>
 */
public final class MoraleShockService {
    /** What the owner-thread step needs from the world. Called only on the owner thread. */
    public interface Environment {
        long now();
        double resolve(UUID groupId);
        boolean standardPresent(UUID groupId);
        /** Apply a (negative) morale change to every member of the regiment. */
        void applyMorale(UUID groupId, double delta);
    }

    private static final double STANDARD_ABSORPTION = 0.80D;

    /** Hands work to the owner thread: inline if already there, queued otherwise, exactly once. */
    @FunctionalInterface
    public interface Dispatch {
        void dispatch(Runnable work);
    }

    private final Dispatch dispatch;
    /** Owner thread only. */
    private final Map<UUID, MoraleMath.ShockLedger> ledgers = new HashMap<>();
    private final Map<UUID, Long> lastShock = new java.util.concurrent.ConcurrentHashMap<>();

    public MoraleShockService(Dispatch dispatch) {
        this.dispatch = dispatch;
    }

    /**
     * Dispatch one shock. Safe from any thread; executes exactly once (now, or at the next drain).
     *
     * @param key dedupe key; the same key inside the ledger window is applied once. Null never dedupes.
     * @param rawShock positive morale points before Resolve
     */
    public void submit(Environment environment, UUID groupId, String key, double rawShock) {
        if (environment == null || groupId == null || !(rawShock > 0.0D) || !Double.isFinite(rawShock)) return;
        dispatch.dispatch(() -> process(environment, groupId, key, rawShock));
    }

    /**
     * Execute one shock. Owner thread only; never dispatches.
     * @return the morale change written (<= 0), or 0 when deduplicated
     */
    public double process(Environment environment, UUID groupId, String key, double rawShock) {
        long now = environment.now();
        double effective = ledgers.computeIfAbsent(groupId, id -> new MoraleMath.ShockLedger())
                .admit(key, rawShock, now);
        if (effective <= 0.0D) return 0.0D;
        lastShock.put(groupId, now);
        double delta = MoraleMath.resolvedShock(effective, environment.resolve(groupId));
        if (environment.standardPresent(groupId)) delta *= STANDARD_ABSORPTION;
        environment.applyMorale(groupId, delta);
        return delta;
    }

    /** Game time of the last applied shock, or a very old time. Any thread. */
    public long lastShockTick(UUID groupId) {
        Long tick = groupId == null ? null : lastShock.get(groupId);
        return tick == null ? Long.MIN_VALUE / 4 : tick;
    }

    /** Owner thread only. */
    public void forget(UUID groupId) {
        ledgers.remove(groupId);
        lastShock.remove(groupId);
    }

    /** Owner thread only. */
    public void retain(java.util.Set<UUID> live) {
        ledgers.keySet().retainAll(live);
        lastShock.keySet().retainAll(live);
    }

    public void clear() {
        ledgers.clear();
        lastShock.clear();
    }
}
