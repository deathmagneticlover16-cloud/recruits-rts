package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/**
 * Regiment morale pressure. Native Recruit morale (0..100 per soldier) stays the single live
 * value; this class decides how much a battle event should move it.
 *
 * <ul>
 *   <li>Resolve scales every incoming shock ({@link CapabilityMath#moraleShockFactor}).</li>
 *   <li>A {@link ShockLedger} de-duplicates repeated callbacks for the same event and damps the
 *       accumulation of many shocks inside a short window.</li>
 *   <li>States use hysteresis, so a regiment does not flicker between steady and wavering.</li>
 *   <li>Rout contagion is local: distance, pressure and support decide its strength.</li>
 * </ul>
 */
public final class MoraleMath {
    public static final float WAVER_ENTER = 25.0F;
    public static final float WAVER_EXIT = 32.0F;
    public static final float ROUT = 4.0F;
    public static final float ROUT_RANGED_IN_MELEE = 8.0F;
    public static final double CONTAGION_RADIUS = 40.0D;

    private MoraleMath() { }

    public enum State {
        STEADY(0), WAVERING(1), ROUTED(2), RALLYING(3);
        public final int wire;
        State(int wire) { this.wire = wire; }
        public static State fromWire(int wire) {
            for (State state : values()) if (state.wire == wire) return state;
            return STEADY;
        }
    }

    /** Steady/wavering with hysteresis; routing is decided by the caller from the same thresholds. */
    public static State next(State previous, float averageMorale, boolean rangedInMelee) {
        float routAt = rangedInMelee ? ROUT_RANGED_IN_MELEE : ROUT;
        if (averageMorale < routAt) return State.ROUTED;
        if (previous == State.WAVERING) return averageMorale > WAVER_EXIT ? State.STEADY : State.WAVERING;
        return averageMorale < WAVER_ENTER ? State.WAVERING : State.STEADY;
    }

    /** Morale points to apply for a raw shock, after Resolve. Always <= 0 for a positive shock. */
    public static double resolvedShock(double rawShock, double resolve) {
        return -Math.max(0.0D, rawShock) * CapabilityMath.moraleShockFactor(resolve);
    }

    /**
     * Shock to a friendly regiment from an allied regiment that just routed nearby.
     * Distant regiments feel nothing; pressured ones (in contact or disorganised) feel most;
     * supported ones (officer present, good cohesion) feel much less.
     */
    public static double contagion(double distance, boolean pressured, boolean supported, double cohesion) {
        if (!(distance < CONTAGION_RADIUS)) return 0.0D;
        double falloff = 1.0D - Math.max(0.0D, distance) / CONTAGION_RADIUS;
        double base = 9.0D * falloff * falloff;
        if (!pressured) base *= 0.35D;
        if (supported) base *= 0.5D;
        return base * (1.3D - 0.6D * CapabilityMath.clamp01(cohesion));
    }

    /** Casualty shock from losses within one sampling step (proportional to the regiment's own size). */
    public static double casualtyShock(int losses, int baseline) {
        if (losses <= 0) return 0.0D;
        double shock = (double) losses / Math.max(1, baseline) * 28.0D;
        if (losses >= Math.max(4, (int) Math.ceil(baseline * 0.15D))) shock += 2.5D;
        return shock;
    }

    /**
     * Rolling window per regiment. Each event key is applied at most once inside the window, and
     * the effective shock shrinks as total shock in the window grows (soft cap).
     */
    public static final class ShockLedger {
        public static final long WINDOW_TICKS = 200L;
        private static final double SOFT_CAP = 30.0D;
        private final Deque<long[]> times = new ArrayDeque<>();
        private final Deque<Double> amounts = new ArrayDeque<>();
        private final Deque<String> keys = new ArrayDeque<>();
        private final Set<String> seen = new HashSet<>();
        private double total;

        /** @return effective shock (>= 0) to apply now, 0 if this event key was already applied. */
        public double admit(String eventKey, double rawShock, long now) {
            expire(now);
            if (!(rawShock > 0.0D)) return 0.0D;
            if (eventKey != null && !seen.add(eventKey)) return 0.0D;
            double effective = rawShock / (1.0D + total / SOFT_CAP);
            total += effective;
            times.addLast(new long[]{now});
            amounts.addLast(effective);
            keys.addLast(eventKey == null ? "" : eventKey);
            return effective;
        }

        public double recentTotal(long now) {
            expire(now);
            return total;
        }

        private void expire(long now) {
            while (!times.isEmpty() && now - times.peekFirst()[0] > WINDOW_TICKS) {
                times.removeFirst();
                total = Math.max(0.0D, total - amounts.removeFirst());
                seen.remove(keys.removeFirst());
            }
        }
    }
}
