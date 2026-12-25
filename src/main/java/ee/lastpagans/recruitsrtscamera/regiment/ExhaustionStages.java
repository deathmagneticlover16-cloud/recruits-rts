package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * The mechanical exhaustion stages (0-100 scale). Movement slowdown, the regiment "Exhausted"
 * reason and the individual inspection colours all read these, so there is one copy.
 */
public final class ExhaustionStages {
    public static final double WINDED = 32.0D;
    public static final double TIRED = 58.0D;
    public static final double EXHAUSTED = 82.0D;

    private ExhaustionStages() { }

    /** 0 fresh, 1 winded, 2 tired, 3 exhausted. */
    public static int stage(double exhaustion) {
        if (exhaustion >= EXHAUSTED) return 3;
        if (exhaustion >= TIRED) return 2;
        if (exhaustion >= WINDED) return 1;
        return 0;
    }

    public static String name(int stage) {
        return switch (stage) {
            case 1 -> "Winded";
            case 2 -> "Tired";
            case 3 -> "Exhausted";
            default -> "Fresh";
        };
    }
}
