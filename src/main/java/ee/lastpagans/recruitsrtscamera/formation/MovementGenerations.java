package ee.lastpagans.recruitsrtscamera.formation;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One monotonically increasing movement generation per regiment. Every accepted movement
 * replacement (a delivered move, frontage, drag, route step, halt, formation change, release)
 * advances it; every deferred piece of movement work (bounded route searches, per-soldier
 * path jobs, route-step callbacks) captures the generation it was started for and must find it
 * still current before it may write a route or take control. A newer order therefore always
 * wins, a stale job can never regain control, and a refused order (which never advances the
 * generation) leaves the current movement untouched. Dependency-free and unit-tested.
 */
public final class MovementGenerations {
    private static final Map<UUID, Long> CURRENT = new ConcurrentHashMap<>();

    private MovementGenerations() { }

    /** Advance on an accepted replacement; returns the new generation. */
    public static long advance(UUID groupId) {
        if (groupId == null) return 0L;
        return CURRENT.merge(groupId, 1L, Long::sum);
    }

    public static long current(UUID groupId) {
        return groupId == null ? 0L : CURRENT.getOrDefault(groupId, 0L);
    }

    public static boolean isCurrent(UUID groupId, long generation) {
        return groupId != null && current(groupId) == generation;
    }

    /** Forget a disbanded regiment (its generation restarting at zero is harmless: no jobs survive it). */
    public static void forget(UUID groupId) {
        if (groupId != null) CURRENT.remove(groupId);
    }

    public static void clear() {
        CURRENT.clear();
    }
}
