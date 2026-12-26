package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Shared drill/rest status vocabulary (server and client). The activity says what the regiment
 * is doing; a reason explains a pause or why training is not possible. Pure data.
 */
public final class DrillStatus {
    public static final int NONE = 0;
    public static final int NO_OFFICER = 1;
    public static final int OFFICER_AWAY = 2;
    public static final int NO_GROUND = 3;
    public static final int GROUND_FULL = 4;
    public static final int THREAT = 5;
    public static final int ORDER_ISSUED = 6;
    public static final int ROUTED = 7;
    public static final int LEFT_GROUND = 8;
    public static final int EXHAUSTED = 9;
    public static final int HUNGRY = 10;
    public static final int DISABLED = 11;
    public static final int REFUSED = 12;
    public static final int AT_CEILING = 13;
    public static final int TOO_FEW = 14;
    public static final int STOPPED = 15;
    public static final int OFFICER_LOST = 16;
    public static final int NOT_LOADED = 17;

    private DrillStatus() { }

    public static String text(int reason) {
        return switch (reason) {
            case NO_OFFICER -> "no assigned officer";
            case OFFICER_AWAY -> "officer not with the regiment";
            case NO_GROUND -> "no authorized training ground here";
            case GROUND_FULL -> "training ground is full";
            case THREAT -> "enemies nearby";
            case ORDER_ISSUED -> "a battle order was given";
            case ROUTED -> "the regiment broke";
            case LEFT_GROUND -> "left the training ground";
            case EXHAUSTED -> "men are exhausted";
            case HUNGRY -> "men are hungry and have no food";
            case DISABLED -> "drilling is disabled on this server";
            case REFUSED -> "the training ground refused";
            case AT_CEILING -> "trained as far as this officer can teach";
            case TOO_FEW -> "too few men present";
            case STOPPED -> "stopped";
            case OFFICER_LOST -> "the officer was lost";
            case NOT_LOADED -> "regiment not loaded";
            default -> "";
        };
    }

    /** True for reasons that pause a session (it resumes by itself when the cause passes). */
    public static boolean pauses(int reason) {
        return reason == EXHAUSTED || reason == HUNGRY || reason == AT_CEILING || reason == OFFICER_AWAY;
    }
}
