package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Dependency-free decision of an assigned officer to withdraw his regiment on his own
 * initiative. Every condition must hold at once, continuously, for the confirmation window;
 * any improvement resets the clock. Deterministic (no randomness) and at most once per battle.
 */
public final class OfficerWithdrawalRules {
    private OfficerWithdrawalRules() { }

    /** First failing condition, in evaluation order; {@link #READY} when all hold. */
    public enum Check {
        DISABLED("disabled by server config"),
        NO_BATTLE("no active battle record"),
        ALREADY_USED("already withdrew once this battle"),
        NO_OFFICER("no assigned officer present"),
        ESCAPING("already routing, withdrawing or rallying"),
        NOT_WAVERING("not wavering"),
        MORALE_OUTSIDE_BAND("morale not within the band above the rout line"),
        NO_PRESSURE("no sustained enemy pressure"),
        NO_LOSSES("battle losses below threshold"),
        NO_RECENT_LOSSES("no recent losses"),
        NO_DISADVANTAGE("no disorganization, flanking or local disadvantage"),
        NO_ESCAPE("no plausible escape (encircled)"),
        READY("all conditions hold");

        public final String description;

        Check(String description) { this.description = description; }
    }

    public record Settings(boolean enabled, double moraleBand, int confirmSeconds, double minLossFraction) {
        public static final Settings DEFAULT = new Settings(true, 12.0D, 8, 0.20D);
    }

    /**
     * One sampled view of the regiment.
     *
     * @param recentLossSeconds seconds since the last verified loss (large when none)
     * @param outnumbered local enemy pressure exceeds friendly support
     * @param flanked threatened on a flank or the rear
     * @param encircled threatened on the flank and the rear at once (no plausible way out)
     */
    public record Inputs(boolean battleActive, boolean usedThisBattle, boolean officerPresent, boolean escaping,
                         boolean wavering, double morale, double routLine, double pressureRate,
                         double lossFraction, double recentLossSeconds, double cohesion,
                         boolean outnumbered, boolean flanked, boolean encircled) { }

    public static final double RECENT_LOSS_SECONDS = 20.0D;
    public static final double DISORGANIZED_COHESION = 0.5D;

    public static Check evaluate(Inputs in, Settings settings) {
        if (!settings.enabled()) return Check.DISABLED;
        if (!in.battleActive()) return Check.NO_BATTLE;
        if (in.usedThisBattle()) return Check.ALREADY_USED;
        if (!in.officerPresent()) return Check.NO_OFFICER;
        if (in.escaping()) return Check.ESCAPING;
        if (!in.wavering()) return Check.NOT_WAVERING;
        double band = Math.max(2.0D, Math.min(15.0D, settings.moraleBand()));
        if (!(in.morale() >= in.routLine()) || in.morale() > in.routLine() + band) return Check.MORALE_OUTSIDE_BAND;
        if (!(in.pressureRate() > 0.01D)) return Check.NO_PRESSURE;
        if (!(in.lossFraction() >= settings.minLossFraction())) return Check.NO_LOSSES;
        if (!(in.recentLossSeconds() <= RECENT_LOSS_SECONDS)) return Check.NO_RECENT_LOSSES;
        if (!(in.cohesion() < DISORGANIZED_COHESION || in.outnumbered() || in.flanked())) return Check.NO_DISADVANTAGE;
        if (in.encircled()) return Check.NO_ESCAPE;
        return Check.READY;
    }

    /** Continuous-confirmation tracker. Events are returned once per crisis episode. */
    public static final class Tracker {
        public enum Event { NONE, WARN, WITHDRAW }

        private double heldSeconds;
        private boolean warned;
        private Check last = Check.NO_BATTLE;

        public Event sample(Check check, double seconds, Settings settings) {
            last = check;
            if (check != Check.READY) {
                heldSeconds = 0.0D;
                warned = false;
                return Event.NONE;
            }
            heldSeconds += Math.max(0.0D, seconds);
            if (heldSeconds >= Math.max(4, settings.confirmSeconds())) {
                heldSeconds = 0.0D;
                warned = false;
                return Event.WITHDRAW;
            }
            if (!warned) {
                warned = true;
                return Event.WARN;
            }
            return Event.NONE;
        }

        public double heldSeconds() { return heldSeconds; }
        public Check last() { return last; }
    }
}
