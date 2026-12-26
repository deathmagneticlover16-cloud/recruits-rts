package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Regiment morale model. Native Recruit morale (0..100 per soldier) stays the single live value;
 * this class decides how far a battle event should move it and which behavioural state follows.
 *
 * <ul>
 *   <li>Thresholds: wavering below {@value #WAVER_ENTER}, leaves wavering only above
 *       {@value #WAVER_EXIT}, routs below {@value #ROUT} ({@value #ROUT_TRAPPED_MISSILE} for a
 *       genuinely trapped, largely missile-armed body in melee). A value exactly on a boundary
 *       is never "below" it.</li>
 *   <li>A sustained crossing of the rout line needs {@link StateMachine#CONFIRM_SAMPLES}
 *       consecutive samples; a single crushing shock that crosses it routs at once.</li>
 *   <li>Casualties use the cumulative curve {@link #casualtyCurve} with only the positive
 *       increment applied, plus a bounded rapid-loss premium ({@link RapidLosses}).</li>
 *   <li>{@link ShockLedger} deduplicates repeated callbacks and damps only repeated
 *       same-category nuisance pulses; independent major events accumulate in full up to a
 *       finite per-window bound.</li>
 *   <li>Rout contagion is local and proportionate ({@link #contagion}).</li>
 * </ul>
 *
 * All constants are provisional playtest targets, documented in docs/REGIMENT_SYSTEM.md.
 */
public final class MoraleMath {
    public static final float WAVER_ENTER = 45.0F;
    public static final float WAVER_EXIT = 55.0F;
    public static final float ROUT = 20.0F;
    public static final float ROUT_TRAPPED_MISSILE = 30.0F;
    /** Rally restores at most this much confidence, once per authorized episode (still wavering). */
    public static final float RALLY_FLOOR = ROUT + 5.0F;
    public static final double CONTAGION_RADIUS = 32.0D;
    /** A single admitted shock at least this large may rout without confirmation. */
    public static final double CRUSHING_SHOCK = 12.0D;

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

    public static float routThreshold(boolean trappedMissile) {
        return trappedMissile ? ROUT_TRAPPED_MISSILE : ROUT;
    }

    /** Pure steady/wavering/routed classification with hysteresis (no confirmation). */
    public static State next(State previous, float morale, boolean trappedMissile) {
        if (morale < routThreshold(trappedMissile)) return State.ROUTED;
        if (previous == State.WAVERING || previous == State.RALLYING) {
            return morale > WAVER_EXIT ? State.STEADY : State.WAVERING;
        }
        return morale < WAVER_ENTER ? State.WAVERING : State.STEADY;
    }

    /**
     * Per-regiment state with hysteresis and confirmation. Feed one sample per battle-sampler
     * step; {@code crushingShock} is true when a single admitted shock of at least
     * {@link #CRUSHING_SHOCK} landed since the previous sample.
     */
    public static final class StateMachine {
        public static final int CONFIRM_SAMPLES = 2;
        private State state = State.STEADY;
        private int belowRout;

        public State state() { return state; }

        public State sample(float morale, boolean trappedMissile, boolean crushingShock) {
            boolean below = morale < routThreshold(trappedMissile);
            belowRout = below ? belowRout + 1 : 0;
            if (below && (crushingShock || belowRout >= CONFIRM_SAMPLES)) {
                state = State.ROUTED;
                return state;
            }
            State previous = state == State.ROUTED ? State.WAVERING : state;
            State next = next(previous, morale, trappedMissile);
            state = next == State.ROUTED ? State.WAVERING : next; // unconfirmed: wavering, not routed
            return state;
        }

        /** Control returned after a rally: still wavering until confidence really recovers. */
        public void rallied() {
            state = State.WAVERING;
            belowRout = 0;
        }

        public void reset() {
            state = State.STEADY;
            belowRout = 0;
        }
    }

    /**
     * Resolve attenuation for one soldier. Applied exactly once per affected soldier per shock;
     * the regiment never averages Resolve first.
     *
     * @return the (negative) morale change for this soldier
     */
    public static double resolvedShock(double rawShock, double resolve) {
        return -Math.max(0.0D, rawShock) * CapabilityMath.moraleShockFactor(resolve);
    }

    // --- casualties ------------------------------------------------------------------------

    /** Cumulative casualty shock F(p) = 100p + 160p^2, p bounded to [0, 1]. */
    public static double casualtyCurve(double fraction) {
        double p = Math.max(0.0D, Math.min(1.0D, Double.isFinite(fraction) ? fraction : 0.0D));
        return 100.0D * p + 160.0D * p * p;
    }

    /**
     * Positive increment of the casualty curve between two loss totals against a committed
     * baseline. Rate independent: applying 10 losses at once or one at a time gives the same sum.
     */
    public static double casualtyIncrement(int lossesBefore, int lossesAfter, int committed) {
        int baseline = Math.max(1, committed);
        double before = casualtyCurve(Math.max(0, lossesBefore) / (double) baseline);
        double after = casualtyCurve(Math.max(0, lossesAfter) / (double) baseline);
        return Math.max(0.0D, after - before);
    }

    /**
     * Rapid-loss premium: losses inside a short window add a bounded extra shock. The premium
     * curve is credited incrementally inside the window, so no death is counted twice and the
     * premium never exceeds {@link #MAX_RAPID_PREMIUM} per window.
     */
    public static final class RapidLosses {
        public static final long WINDOW_TICKS = 160L;
        public static final double MAX_RAPID_PREMIUM = 10.0D;
        private final Deque<Long> times = new ArrayDeque<>();
        private double credited;

        public double record(long now, int committed) {
            expire(now);
            times.addLast(now);
            double fraction = times.size() / (double) Math.max(1, committed);
            // Little premium for one or two deaths; grows with concentrated losses.
            double target = Math.min(MAX_RAPID_PREMIUM, 60.0D * Math.max(0.0D, fraction - 0.04D));
            double increment = Math.max(0.0D, target - credited);
            credited = Math.max(credited, target);
            return increment;
        }

        public int recent(long now) {
            expire(now);
            return times.size();
        }

        private void expire(long now) {
            while (!times.isEmpty() && now - times.peekFirst() > WINDOW_TICKS) times.removeFirst();
            if (times.isEmpty()) credited = 0.0D;
        }
    }

    // --- contagion -------------------------------------------------------------------------

    /**
     * Shock to a friendly regiment from a nearby friendly or allied regiment that just broke.
     *
     * @param distance centre-to-centre distance in blocks
     * @param engaged the observer is itself in hostile contact or under fire
     * @param wavering the observer is already wavering
     * @param cohesion observer cohesion (0..1)
     * @return raw shock before Resolve; 0 beyond {@link #CONTAGION_RADIUS}
     */
    public static double contagion(double distance, boolean engaged, boolean wavering, double cohesion) {
        if (!(distance < CONTAGION_RADIUS) || !Double.isFinite(distance)) return 0.0D;
        double falloff = 1.0D - Math.max(0.0D, distance) / CONTAGION_RADIUS;
        double base = 18.0D * (0.25D + 0.75D * falloff);
        if (!engaged) base *= 0.30D;          // a steady reserve sees it but is not in the fight
        if (wavering) base *= 1.35D;          // an already shaken line breaks more readily
        return base * (1.3D - 0.6D * CapabilityMath.clamp01(cohesion));
    }

    // --- shock ledger ----------------------------------------------------------------------

    /** Categories that are recurring pulses and therefore damped when they repeat. */
    public enum Category {
        CASUALTY(false), CHARGE(false), OFFICER(false), STANDARD(false), GENERAL(false),
        CONTAGION(true), PRESSURE(true), ADMIN(false), OTHER(true);
        public final boolean nuisance;
        Category(boolean nuisance) { this.nuisance = nuisance; }

        public static Category of(String key) {
            if (key == null) return OTHER;
            int colon = key.indexOf(':');
            String head = colon < 0 ? key : key.substring(0, colon);
            return switch (head) {
                case "casualties", "rapid" -> CASUALTY;
                case "charge" -> CHARGE;
                case "officer" -> OFFICER;
                case "standard" -> STANDARD;
                case "general" -> GENERAL;
                case "contagion" -> CONTAGION;
                case "pressure" -> PRESSURE;
                case "admin" -> ADMIN;
                default -> OTHER;
            };
        }
    }

    /**
     * Rolling window per regiment. Each event key is applied at most once within
     * {@link #DEDUPE_TICKS}. Nuisance categories are damped by their own recent total;
     * independent major events are not damped by each other. A finite per-window bound
     * ({@link #WINDOW_BOUND}) keeps the arithmetic sane.
     */
    public static final class ShockLedger {
        public static final long WINDOW_TICKS = 200L;
        public static final long DEDUPE_TICKS = 20L * 120L;
        public static final double NUISANCE_SOFT_CAP = 24.0D;
        public static final double WINDOW_BOUND = 160.0D;
        private static final int MAX_KEYS = 512;
        private final Deque<long[]> times = new ArrayDeque<>();
        private final Deque<Double> amounts = new ArrayDeque<>();
        private final Deque<Category> categories = new ArrayDeque<>();
        private final Map<Category, Double> categoryTotals = new HashMap<>();
        private final Deque<long[]> keyTimes = new ArrayDeque<>();
        private final Deque<String> keyOrder = new ArrayDeque<>();
        private final Set<String> seen = new HashSet<>();
        private double total;
        private double lastAdmitted;

        /** @return effective shock (>= 0) to apply now, 0 if this event key was already applied. */
        public double admit(String eventKey, double rawShock, long now) {
            expire(now);
            lastAdmitted = 0.0D;
            if (!(rawShock > 0.0D) || !Double.isFinite(rawShock)) return 0.0D;
            if (eventKey != null) {
                if (seen.contains(eventKey)) return 0.0D;
                seen.add(eventKey);
                keyOrder.addLast(eventKey);
                keyTimes.addLast(new long[]{now});
                while (keyOrder.size() > MAX_KEYS) { seen.remove(keyOrder.removeFirst()); keyTimes.removeFirst(); }
            }
            Category category = Category.of(eventKey);
            double effective = rawShock;
            if (category.nuisance) {
                double recent = categoryTotals.getOrDefault(category, 0.0D);
                effective = rawShock / (1.0D + recent / NUISANCE_SOFT_CAP);
            }
            effective = Math.min(effective, Math.max(0.0D, WINDOW_BOUND - total));
            if (effective <= 0.0D) return 0.0D;
            total += effective;
            categoryTotals.merge(category, effective, Double::sum);
            times.addLast(new long[]{now});
            amounts.addLast(effective);
            categories.addLast(category);
            lastAdmitted = effective;
            return effective;
        }

        public double recentTotal(long now) {
            expire(now);
            return total;
        }

        public double lastAdmitted() { return lastAdmitted; }

        private void expire(long now) {
            while (!times.isEmpty() && now - times.peekFirst()[0] > WINDOW_TICKS) {
                times.removeFirst();
                double amount = amounts.removeFirst();
                Category category = categories.removeFirst();
                total = Math.max(0.0D, total - amount);
                categoryTotals.computeIfPresent(category, (k, v) -> v - amount <= 1.0E-9D ? null : v - amount);
            }
            while (!keyTimes.isEmpty() && now - keyTimes.peekFirst()[0] > DEDUPE_TICKS) {
                keyTimes.removeFirst();
                seen.remove(keyOrder.removeFirst());
            }
        }
    }
}
