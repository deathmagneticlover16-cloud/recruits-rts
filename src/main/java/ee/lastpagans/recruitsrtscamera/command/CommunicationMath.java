package ee.lastpagans.recruitsrtscamera.command;

/**
 * Dependency-free timing of simulated battlefield messages, in server ticks.
 *
 * <p>Two delays: transmission (distance between the commander's body and the regiment, the
 * same for orders going out and reports coming back) and reaction (the regiment understanding
 * and relaying an order it has received). Reaction is a short bounded function of Discipline
 * and officer presence; it never includes the physical movement that follows.</p>
 */
public final class CommunicationMath {
    public static final int TICKS_PER_SECOND = 20;
    public static final double MIN_REACTION_SECONDS = 0.25D;
    public static final double MAX_REACTION_SECONDS = 3.0D;

    private CommunicationMath() { }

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

    /**
     * @param discipline effective Discipline capability (0..100)
     * @param officerPresent an eligible assigned officer is serving with the regiment
     * @param disorganized the regiment's cohesion is genuinely broken (it must first sort itself out)
     */
    public static double reactionSeconds(double discipline, boolean officerPresent, boolean disorganized, Timing timing) {
        double d = Double.isFinite(discipline) ? Math.max(0.0D, Math.min(100.0D, discipline)) : 0.0D;
        double seconds = 2.4D - 1.9D * d / 100.0D;
        if (officerPresent) seconds *= 0.70D;
        if (disorganized) seconds += 0.5D;
        seconds = Math.max(MIN_REACTION_SECONDS, Math.min(MAX_REACTION_SECONDS, seconds));
        return seconds * Math.max(0.0D, timing.reactionScale());
    }

    public static int reactionTicks(double discipline, boolean officerPresent, boolean disorganized, Timing timing) {
        return (int) Math.round(reactionSeconds(discipline, officerPresent, disorganized, timing) * TICKS_PER_SECOND);
    }
}
