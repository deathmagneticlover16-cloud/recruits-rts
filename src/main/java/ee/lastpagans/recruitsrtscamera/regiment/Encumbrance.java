package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Encumbrance states shown instead of raw load. The thresholds are the same breakpoints at
 * which the single encumbrance owner ({@code TroopStatService}) changes movement and
 * exhaustion, so the label always corresponds to a real effect.
 */
public enum Encumbrance {
    LIGHT("Light", 0.0D, "No movement penalty; ordinary exhaustion."),
    MODERATE("Moderate", 0.65D, "Up to 8% slower; exhaustion builds faster."),
    HEAVY("Heavy", 1.0D, "8-28% slower; exhaustion builds much faster and recovers slowly."),
    OVERBURDENED("Overburdened", 1.5D, "28-48% slower; severe exhaustion gain and slow recovery.");

    private final String label;
    private final double from;
    private final String effect;

    Encumbrance(String label, double from, String effect) {
        this.label = label;
        this.from = from;
        this.effect = effect;
    }

    public String label() { return label; }
    public double from() { return from; }
    public String effect() { return effect; }

    public static Encumbrance of(double loadRatio) {
        double r = Double.isFinite(loadRatio) ? loadRatio : 0.0D;
        if (r > OVERBURDENED.from) return OVERBURDENED;
        if (r > HEAVY.from) return HEAVY;
        if (r > MODERATE.from) return MODERATE;
        return LIGHT;
    }

    /** Movement slowdown fraction for a load ratio (the only encumbrance speed formula). */
    public static double movementPenalty(double ratio) {
        if (!(ratio > 0.65D)) return 0.0D;
        if (ratio <= 1.0D) return (ratio - 0.65D) / 0.35D * 0.08D;
        if (ratio <= 1.5D) return 0.08D + (ratio - 1.0D) / 0.5D * 0.20D;
        return Math.min(0.48D, 0.28D + (ratio - 1.5D) * 0.20D);
    }

    public static Encumbrance fromWire(int ordinal) {
        Encumbrance[] values = values();
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : LIGHT;
    }
}
