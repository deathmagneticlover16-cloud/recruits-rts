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
 *       ledger (deduplication, nuisance damping, finite bound) and hands the admitted raw shock
 *       to the {@link Environment} once. The environment applies Resolve per affected soldier
 *       (exactly one attenuation each) and the single bounded standard resistance.</li>
 * </ul>
 *
 * <p>No Minecraft types: the battle manager supplies an {@link Environment} bound to a level.</p>
 */
public final class MoraleShockService {
    /** What the owner-thread step needs from the world. Called only on the owner thread. */
    public interface Environment {
        long now();
        /**
         * Apply one admitted raw shock (positive points, before Resolve) to every affected member
         * of the regiment, attenuating it once per soldier by that soldier's own Resolve.
         * @return the average morale change written (<= 0)
         */
        double applyShock(UUID groupId, double rawShock);
    }

    /** Last admitted shocks per regiment, for the calibration diagnostics command. */
    public record ShockRecord(String key, double raw, double admitted, double averageDelta, long tick) { }
    private static final int HISTORY = 8;
    private final Map<UUID, java.util.ArrayDeque<ShockRecord>> history = new java.util.concurrent.ConcurrentHashMap<>();

    /** Hands work to the owner thread: inline if already there, queued otherwise, exactly once. */
    @FunctionalInterface
    public interface Dispatch {
        void dispatch(Runnable work);
    }

    private final Dispatch dispatch;
    /** Owner thread only. */
    private final Map<UUID, MoraleMath.ShockLedger> ledgers = new HashMap<>();
    private final Map<UUID, Long> lastShock = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<UUID, Long> crushing = new java.util.concurrent.ConcurrentHashMap<>();

    public MoraleShockService(Dispatch dispatch) {
        this.dispatch = dispatch;
    }

    /**
     * Dispatch one shock. Safe from any thread; executes exactly once (now, or at the next drain).
     *
     * @param key dedupe key; the same key inside the dedupe window is applied once. Null never dedupes.
     *            Its prefix ("casualties:", "charge:", "pressure:"...) selects the ledger category.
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
        if (effective >= MoraleMath.CRUSHING_SHOCK) crushing.put(groupId, now);
        double delta = environment.applyShock(groupId, effective);
        java.util.ArrayDeque<ShockRecord> list = history.computeIfAbsent(groupId, id -> new java.util.ArrayDeque<>());
        synchronized (list) {
            list.addLast(new ShockRecord(key == null ? "-" : key, rawShock, effective, delta, now));
            while (list.size() > HISTORY) list.removeFirst();
        }
        return delta;
    }

    /** Game time of the last single crushing shock, or a very old time. Any thread. */
    public long lastCrushingTick(UUID groupId) {
        Long tick = groupId == null ? null : crushing.get(groupId);
        return tick == null ? Long.MIN_VALUE / 4 : tick;
    }

    /** Recent admitted shocks, oldest first. Any thread. */
    public java.util.List<ShockRecord> history(UUID groupId) {
        java.util.ArrayDeque<ShockRecord> list = groupId == null ? null : history.get(groupId);
        if (list == null) return java.util.List.of();
        synchronized (list) { return java.util.List.copyOf(list); }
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
        crushing.remove(groupId);
        history.remove(groupId);
    }

    /** Owner thread only. */
    public void retain(java.util.Set<UUID> live) {
        ledgers.keySet().retainAll(live);
        lastShock.keySet().retainAll(live);
        crushing.keySet().retainAll(live);
        history.keySet().retainAll(live);
    }

    public void clear() {
        ledgers.clear();
        lastShock.clear();
        crushing.clear();
        history.clear();
    }
}
