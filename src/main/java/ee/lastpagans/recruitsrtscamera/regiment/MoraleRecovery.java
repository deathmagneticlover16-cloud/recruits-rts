package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * The one positive morale policy. There is no passive officer, player, standard, proximity,
 * kill or victory regeneration: morale rises only here, and only when the regiment is verified
 * safe for a sustained window.
 *
 * <ul>
 *   <li>Field recovery: after {@code fieldDelaySeconds} of continuous verified safety, idle
 *       survivors recover at {@code fieldRate} points/second up to {@code fieldCeiling}. A soldier
 *       already above the ceiling is never lowered.</li>
 *   <li>Rest: a deliberate rest session at an authorized camp or settlement recovers faster,
 *       to {@code restCeiling}. Standing still elsewhere never restores full confidence.</li>
 *   <li>Any threat, contact, damage, pursuit or escape resets the safe window to zero.</li>
 * </ul>
 *
 * Callers integrate elapsed server simulation time; offline time, unloaded time and logouts
 * contribute nothing because nothing is integrated while the regiment is not sampled.
 */
public final class MoraleRecovery {
    public record Settings(double fieldDelaySeconds, double fieldCeiling, double fieldRate,
                           double restCeiling, double restRate) {
        public static final Settings DEFAULT = new Settings(60.0D, 62.0D, 0.15D, 90.0D, 0.50D);

        public Settings {
            fieldDelaySeconds = bound(fieldDelaySeconds, 10.0D, 1800.0D, 60.0D);
            fieldCeiling = bound(fieldCeiling, 0.0D, 100.0D, 62.0D);
            fieldRate = bound(fieldRate, 0.0D, 1.0D, 0.15D);
            restCeiling = bound(restCeiling, fieldCeiling, 100.0D, Math.max(fieldCeiling, 90.0D));
            restRate = bound(restRate, 0.0D, 2.0D, 0.50D);
        }
    }

    /** Safe-window tracker for one regiment (owner thread). */
    public static final class SafeWindow {
        private double safeSeconds;

        public double advance(boolean safe, double seconds) {
            if (!safe || !(seconds > 0.0D) || !Double.isFinite(seconds)) safeSeconds = 0.0D;
            else safeSeconds = Math.min(86_400.0D, safeSeconds + Math.min(seconds, 5.0D));
            return safeSeconds;
        }

        public double seconds() { return safeSeconds; }
        public void reset() { safeSeconds = 0.0D; }
    }

    private MoraleRecovery() { }

    /**
     * Positive change for one soldier for {@code seconds} of elapsed safe time (0 when not yet
     * eligible). Never negative.
     */
    public static double recovery(double morale, double safeSeconds, boolean resting, double seconds, Settings s) {
        Settings settings = s == null ? Settings.DEFAULT : s;
        if (!(seconds > 0.0D) || !Double.isFinite(morale)) return 0.0D;
        double step = Math.min(seconds, 5.0D);
        if (resting) {
            if (morale >= settings.restCeiling()) return 0.0D;
            return Math.min(settings.restCeiling() - morale, settings.restRate() * step);
        }
        if (safeSeconds < settings.fieldDelaySeconds() || morale >= settings.fieldCeiling()) return 0.0D;
        return Math.min(settings.fieldCeiling() - morale, settings.fieldRate() * step);
    }

    private static double bound(double v, double lo, double hi, double fallback) {
        return Double.isFinite(v) ? Math.max(lo, Math.min(hi, v)) : fallback;
    }
}
