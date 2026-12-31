package ee.lastpagans.recruitsrtscamera.command;

/**
 * Dependency-free timing of simulated battlefield messages, in server ticks.
 *
 * <p><b>Orders</b> (Update 4): one cohesive model. The time until a regiment begins to carry out
 * an order is {@code distance + coordination}, capped. Coordination is the internal relay of the
 * order through the receiving formation: it grows with the regiment's authoritative strength
 * (piecewise-linear configurable anchors, continuous, no step at the onset), is moderated by an
 * eligible officer, slightly by Discipline, by the order's complexity and by real disorder.
 * Distance adds nothing inside the local radius around the commander's physical body, then a
 * bounded amount. A 25-man company reacts in about 0.2 s; a 500-man regiment without an officer
 * in about 8 s. Each regiment is timed independently.</p>
 *
 * <p><b>Reports</b> (officer reports, critical alerts) keep the Update 3 distance timing
 * ({@link Timing}); a report is one officer speaking, not a regiment being coordinated.</p>
 */
public final class CommunicationMath {
    public static final int TICKS_PER_SECOND = 20;

    private CommunicationMath() { }

    /** Report timing: minimum + distance / speed, capped. */
    public record Timing(double minSeconds, double blocksPerSecond, double maxSeconds, double reactionScale) {
        public static final Timing DEFAULT = new Timing(0.4D, 24.0D, 11.0D, 1.0D);
    }

    public static int transmissionTicks(double distance, Timing timing) {
        double d = Double.isFinite(distance) ? Math.max(0.0D, distance) : 0.0D;
        double speed = Math.max(1.0D, timing.blocksPerSecond());
        double seconds = Math.min(Math.max(timing.minSeconds(), timing.maxSeconds()),
                Math.max(0.0D, timing.minSeconds()) + d / speed);
        return (int) Math.round(seconds * TICKS_PER_SECOND);
    }

    /** How hard an order is to pass through a formation. */
    public enum Complexity { SIMPLE, NORMAL, COMPLEX }

    /** Piecewise-linear curve over regiment strength; extrapolated with the last slope. */
    public record Curve(int[] men, double[] seconds) {
        public Curve {
            if (men == null || seconds == null || men.length != seconds.length || men.length == 0) {
                men = new int[]{1};
                seconds = new double[]{0.2D};
            }
        }

        public double at(int strength) {
            int n = Math.max(0, strength);
            if (n <= men[0]) return Math.max(0.0D, seconds[0]);
            for (int i = 1; i < men.length; i++) {
                if (n <= men[i]) {
                    double t = (n - men[i - 1]) / (double) Math.max(1, men[i] - men[i - 1]);
                    return Math.max(0.0D, seconds[i - 1] + (seconds[i] - seconds[i - 1]) * t);
                }
            }
            if (men.length < 2) return Math.max(0.0D, seconds[men.length - 1]);
            int last = men.length - 1;
            double slope = (seconds[last] - seconds[last - 1]) / Math.max(1, men[last] - men[last - 1]);
            return Math.max(0.0D, seconds[last] + Math.max(0.0D, slope) * (n - men[last]));
        }

        /**
         * Parse "men=seconds" anchors; invalid entries are skipped, anchors sorted, duplicate men
         * keep the first, and seconds are made non-decreasing so the curve stays monotonic.
         */
        public static Curve parse(java.util.List<? extends String> anchors, Curve fallback) {
            java.util.TreeMap<Integer, Double> map = new java.util.TreeMap<>();
            if (anchors != null) {
                for (String anchor : anchors) {
                    if (anchor == null) continue;
                    String[] parts = anchor.split("=");
                    if (parts.length != 2) continue;
                    try {
                        int m = Integer.parseInt(parts[0].trim());
                        double sec = Double.parseDouble(parts[1].trim());
                        if (m >= 0 && Double.isFinite(sec) && sec >= 0.0D) map.putIfAbsent(m, Math.min(120.0D, sec));
                    } catch (NumberFormatException ignored) {
                        // skipped
                    }
                }
            }
            if (map.isEmpty()) return fallback;
            int[] men = new int[map.size()];
            double[] seconds = new double[map.size()];
            int i = 0;
            double floor = 0.0D;
            for (java.util.Map.Entry<Integer, Double> e : map.entrySet()) {
                men[i] = e.getKey();
                floor = Math.max(floor, e.getValue());
                seconds[i] = floor;
                i++;
            }
            return new Curve(men, seconds);
        }
    }

    public record OrderTiming(double localRadius, double blocksPerSecond, double maxDistanceSeconds,
                              Curve coordination, Curve officerCoordination,
                              double simpleFactor, double complexFactor, double maxSeconds) {
        public static final Curve DEFAULT_CURVE = new Curve(new int[]{1, 25, 75, 150, 300, 500},
                new double[]{0.2D, 0.2D, 1.2D, 2.5D, 5.0D, 8.0D});
        public static final Curve DEFAULT_OFFICER_CURVE = new Curve(new int[]{1, 25, 75, 150, 300, 500},
                new double[]{0.2D, 0.2D, 0.8D, 1.5D, 3.0D, 5.0D});
        public static final OrderTiming DEFAULT = new OrderTiming(48.0D, 40.0D, 6.0D,
                DEFAULT_CURVE, DEFAULT_OFFICER_CURVE, 0.6D, 1.15D, 20.0D);
    }

    /** Seconds added by distance from the commander's physical body (0 inside the local radius). */
    public static double distanceSeconds(double distance, OrderTiming timing) {
        double d = Double.isFinite(distance) ? Math.max(0.0D, distance) : 0.0D;
        double beyond = Math.max(0.0D, d - Math.max(0.0D, timing.localRadius()));
        return Math.min(Math.max(0.0D, timing.maxDistanceSeconds()), beyond / Math.max(1.0D, timing.blocksPerSecond()));
    }

    /**
     * Internal coordination seconds for one regiment.
     *
     * @param strength   authoritative primary strength (native roster, loaded or not)
     * @param officer    an eligible assigned officer is present on the field
     * @param discipline effective Discipline (0..100): x1.15 at 0, x1.0 at 50, x0.85 at 100
     */
    public static double coordinationSeconds(int strength, boolean officer, double discipline, boolean disorganized,
                                             Complexity complexity, OrderTiming timing) {
        Curve curve = officer ? timing.officerCoordination() : timing.coordination();
        double floor = curve.at(1);
        double variable = Math.max(0.0D, curve.at(strength) - floor);
        double d = Double.isFinite(discipline) ? Math.max(0.0D, Math.min(100.0D, discipline)) : 50.0D;
        double disciplineFactor = 1.15D - 0.30D * d / 100.0D;
        double complexityFactor = switch (complexity == null ? Complexity.NORMAL : complexity) {
            case SIMPLE -> timing.simpleFactor();
            case NORMAL -> 1.0D;
            case COMPLEX -> timing.complexFactor();
        };
        double disorder = disorganized ? 1.15D : 1.0D;
        return floor + variable * disciplineFactor * complexityFactor * disorder;
    }

    /** Ticks until received (distance) and until execution begins (distance + coordination). */
    public record OrderDelay(int receivedTicks, int dueTicks) { }

    public static OrderDelay orderDelay(double distance, int strength, boolean officer, double discipline,
                                        boolean disorganized, Complexity complexity, OrderTiming timing) {
        double travel = distanceSeconds(distance, timing);
        double total = Math.min(Math.max(0.05D, timing.maxSeconds()),
                travel + coordinationSeconds(strength, officer, discipline, disorganized, complexity, timing));
        int due = Math.max(1, (int) Math.round(total * TICKS_PER_SECOND));
        int received = Math.max(1, Math.min(due, (int) Math.round(travel * TICKS_PER_SECOND)));
        return new OrderDelay(received, due);
    }
}
