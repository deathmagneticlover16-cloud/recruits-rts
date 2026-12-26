package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Contextual battlefield pressure: one bounded rate (raw morale points per second, before each
 * soldier's Resolve) from real local circumstances. Correlated dangers (outnumbered, isolated,
 * disorganised) describe one bad situation, so they are combined as a noisy-or of bounded
 * danger terms rather than summed as independent full penalties.
 *
 * <p>No contact and no incoming fire means no pressure: there is no universal combat drain,
 * and no floor below which pressure stops. All weights are provisional playtest targets.</p>
 */
public final class PressureMath {
    public static final int REASON_OUTNUMBERED = 1;
    public static final int REASON_FLANK = 2;
    public static final int REASON_REAR = 4;
    public static final int REASON_ISOLATED = 8;
    public static final int REASON_DISORDER = 16;
    public static final int REASON_EXHAUSTED = 32;
    public static final int REASON_UNDER_FIRE = 64;
    public static final int REASON_CAVALRY = 128;

    /** Ceiling of the combined rate (raw points per second). */
    public static final double MAX_RATE = 3.0D;

    private PressureMath() { }

    /**
     * @param contact share of own effective men in hostile melee contact (0..1)
     * @param odds hostile effective fighters influencing the contact / own effective fighters
     * @param flankShare share of hostile contacts on the measured flanks (0..1)
     * @param rearShare share of hostile contacts behind the measured frontage (0..1)
     * @param isolatedShare share of own men cut off from the body (0..1)
     * @param cohesion regiment cohesion (0..1)
     * @param exhaustion average exhaustion (0..100)
     * @param underFire projectile hits received recently, normalised (0..1)
     * @param cavalryShare share of contacting hostiles that are mounted (0..1)
     */
    public record Inputs(double contact, double odds, double flankShare, double rearShare,
                         double isolatedShare, double cohesion, double exhaustion, double underFire,
                         double cavalryShare) { }

    public record Result(double rate, int reasons) {
        public static final Result NONE = new Result(0.0D, 0);
    }

    public static Result evaluate(Inputs in) {
        if (in == null) return Result.NONE;
        double contact = clamp(in.contact());
        double fire = clamp(in.underFire());
        if (contact <= 0.0D && fire <= 0.0D) return Result.NONE;
        int reasons = 0;
        double engagement = Math.max(contact, 0.6D * fire);

        // Each term is a danger probability-like weight in [0, 1].
        double odds = finite(in.odds(), 1.0D);
        double outnumbered = contact > 0.0D ? clamp((odds - 1.15D) / 1.85D) : 0.0D;
        if (outnumbered > 0.15D) reasons |= REASON_OUTNUMBERED;
        double flank = clamp(in.flankShare()) * contact;
        if (flank > 0.1D) reasons |= REASON_FLANK;
        double rear = clamp(in.rearShare()) * contact;
        if (rear > 0.05D) reasons |= REASON_REAR;
        double isolated = clamp(in.isolatedShare()) * engagement;
        if (isolated > 0.1D) reasons |= REASON_ISOLATED;
        double disorder = clamp((0.6D - clamp(in.cohesion())) / 0.6D) * engagement;
        if (disorder > 0.1D) reasons |= REASON_DISORDER;
        double tired = clamp((finite(in.exhaustion(), 0.0D) - ExhaustionStages.TIRED) / (100.0D - ExhaustionStages.TIRED))
                * engagement;
        if (tired > 0.1D) reasons |= REASON_EXHAUSTED;
        double cavalry = clamp(in.cavalryShare()) * contact;
        if (cavalry > 0.1D) reasons |= REASON_CAVALRY;
        if (fire > 0.1D) reasons |= REASON_UNDER_FIRE;

        double safe = (1.0D - 0.75D * outnumbered)
                * (1.0D - 0.55D * flank)
                * (1.0D - 0.95D * rear)
                * (1.0D - 0.50D * isolated)
                * (1.0D - 0.40D * disorder)
                * (1.0D - 0.25D * tired)
                * (1.0D - 0.20D * cavalry)
                * (1.0D - 0.25D * fire);
        double danger = 1.0D - safe;
        // An equal, ordered frontal fight still costs a little confidence, not nothing,
        // but far too little to break a line on its own.
        double rate = MAX_RATE * Math.pow(danger, 1.5D) + 0.03D * contact;
        return new Result(Math.min(MAX_RATE, rate), reasons);
    }

    private static double clamp(double v) { return Double.isFinite(v) ? Math.max(0.0D, Math.min(1.0D, v)) : 0.0D; }
    private static double finite(double v, double fallback) { return Double.isFinite(v) ? v : fallback; }
}
