package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Display-only diagnostic policy for individual regiment inspection.
 *
 * <p>Every classifier reads values that the authoritative systems already computed (load
 * sampler, training store, capability pipeline, exhaustion owner, native morale, cohesion
 * sampler) and maps them to a small status. Nothing here feeds back into gameplay: these bands
 * change no skill growth, morale, combat, movement or AI decision.</p>
 *
 * <p>The server classifies; the client only maps a {@link Status} to a colour.</p>
 */
public final class InspectionPolicy {
    private InspectionPolicy() { }

    /** The inspectable rows. Wire values are the ordinals: append only. */
    public enum Field {
        FOOD("stat.food_supply"),
        EXPERIENCE("stat.experience"),
        ENCUMBRANCE("stat.encumbrance"),
        AMMUNITION("cond.ammunition"),
        EXHAUSTION("cond.exhaustion"),
        MORALE("cond.morale"),
        PROTECTION("stat.protection"),
        COHESION("cond.cohesion"),
        OFFICER("hover.officer");

        private final String uiId;

        Field(String uiId) { this.uiId = uiId; }

        /** The semantic Commander UI element id of the row that activates this mode. */
        public String uiId() { return uiId; }

        /** Officer mode is resolved from the owner-only group report; no per-member request. */
        public boolean needsMemberSnapshot() { return this != OFFICER; }

        public static Field fromUiId(String id) {
            if (id == null) return null;
            for (Field field : values()) if (field.uiId.equals(id)) return field;
            return null;
        }

        public static Field fromWire(int ordinal) {
            Field[] values = values();
            return ordinal < 0 || ordinal >= values.length ? null : values[ordinal];
        }
    }

    /** Diagnostic status. NONE = not applicable (no outline); UNAVAILABLE = no valid sample. */
    public enum Status {
        NONE, UNAVAILABLE, GOOD, WARNING, CRITICAL, OFFICER;

        public static Status fromWire(int ordinal) {
            Status[] values = values();
            return ordinal < 0 || ordinal >= values.length ? UNAVAILABLE : values[ordinal];
        }
    }

    // Short reason flags carried with an entry (bit set). Append only.
    public static final int FLAG_FOOD_BURDEN = 1;
    public static final int FLAG_FOOD_SHORT = 1 << 1;
    public static final int FLAG_ENCUMBRANCE_DISABLED = 1 << 2;
    public static final int FLAG_OVER_CAPACITY = 1 << 3;
    public static final int FLAG_LOADED = 1 << 4;
    public static final int FLAG_ROUTING = 1 << 5;
    public static final int FLAG_ISOLATED = 1 << 6;
    public static final int FLAG_NO_SLOT = 1 << 7;
    public static final int FLAG_OUT_OF_POSITION = 1 << 8;
    public static final int FLAG_WAVERING = 1 << 9;
    public static final int FLAG_MOUNTED = 1 << 10;

    public record Result(Status status, float value, int flags) {
        public static Result none() { return new Result(Status.NONE, Float.NaN, 0); }
        public static Result unavailable() { return new Result(Status.UNAVAILABLE, Float.NaN, 0); }
    }

    // --- provisional display constants (documented in docs/REGIMENT_INSPECTION.md) ---------

    /** Default minimum useful carried food items (server config regiments.inspectionMinimumFood). */
    public static final int DEFAULT_MINIMUM_FOOD = 8;
    /** Food is a "material" burden when removing it would lower the movement penalty this much. */
    public static final double MATERIAL_FOOD_PENALTY = 0.02D;
    /** The panel's existing low-ammunition line: fewer than this many rounds is "low". */
    public static final int LOW_AMMUNITION = 8;
    public static final double EXPERIENCE_DEVELOPING = 15.0D;
    public static final double EXPERIENCE_EXPERIENCED = 50.0D;
    public static final double PROTECTION_MODERATE = 20.0D;
    public static final double PROTECTION_HIGH = 50.0D;

    // --- classifiers ------------------------------------------------------------------------

    /**
     * Food per man. Red when the recruit carries fewer than {@code minimumFood} food items (shortage
     * outranks every burden). Yellow when the supply is adequate but the food itself is a real
     * burden. The minimum ration is necessary, so only food carried beyond it can be blamed: if
     * removing that surplus (its share of the food weight the load sampler measured with the same
     * stack-weight rule) would drop the encumbrance category, or lower the movement penalty by at
     * least {@link #MATERIAL_FOOD_PENALTY}, the food is a burden. A man with just an adequate ration
     * who is overloaded by his kit is therefore never blamed on food. Food is never blamed when
     * encumbrance is disabled.
     *
     * @param maxPenalty the server's configured cap on the encumbrance movement penalty
     */
    public static Result food(int foodItems, double foodWeight, double carriedWeight, double capacity,
                              int minimumFood, boolean encumbranceEnabled, double maxPenalty) {
        int count = Math.max(0, foodItems);
        if (count < Math.max(1, minimumFood)) return new Result(Status.CRITICAL, count, FLAG_FOOD_SHORT);
        if (!encumbranceEnabled) return new Result(Status.GOOD, count, FLAG_ENCUMBRANCE_DISABLED);
        if (!(capacity > 0.0D) || !Double.isFinite(carriedWeight)) return new Result(Status.GOOD, count, 0);
        double food = Math.max(0.0D, Math.min(finite(foodWeight), finite(carriedWeight)));
        double surplus = food * (count - Math.max(1, minimumFood)) / (double) count;
        double with = finite(carriedWeight) / capacity;
        double without = (finite(carriedWeight) - surplus) / capacity;
        double cap = Math.max(0.0D, finite(maxPenalty));
        double penaltyWith = Math.min(cap, Encumbrance.movementPenalty(with));
        double penaltyWithout = Math.min(cap, Encumbrance.movementPenalty(without));
        boolean crossesCategory = Encumbrance.of(with).ordinal() > Encumbrance.of(without).ordinal();
        boolean material = penaltyWith - penaltyWithout >= MATERIAL_FOOD_PENALTY - 1.0E-9D;
        if (crossesCategory || material) return new Result(Status.WARNING, count, FLAG_FOOD_BURDEN);
        return new Result(Status.GOOD, count, 0);
    }

    /**
     * Acquired, role-relevant proficiency as a 0-100 index: sum over trainable capabilities that
     * the recruit can actually use of min(training, 45·relevance), divided by the sum of
     * 45·relevance. Irrelevant or unavailable capabilities are omitted, never counted as zero.
     *
     * @param available availability per {@link Capability#TRAINABLE} entry, or null for "all"
     * @return NaN when the training sample is missing or nothing is relevant
     */
    public static double experienceIndex(double[] training, TrainingMath.Role role, boolean[] available) {
        if (training == null || role == null) return Double.NaN;
        double earned = 0.0D, maximum = 0.0D;
        for (int i = 0; i < Capability.TRAINABLE.length && i < training.length; i++) {
            if (available != null && (i >= available.length || !available[i])) continue;
            double relevance = TrainingMath.relevance(role, Capability.TRAINABLE[i]);
            if (relevance <= 0.0D) continue;
            double roleMaximum = CapabilityMath.MAX_TRAINING * relevance;
            double value = Double.isFinite(training[i]) ? training[i] : 0.0D;
            earned += Math.max(0.0D, Math.min(roleMaximum, value));
            maximum += roleMaximum;
        }
        return maximum <= 0.0D ? Double.NaN : 100.0D * earned / maximum;
    }

    public static Result experience(double index) {
        if (!Double.isFinite(index)) return Result.unavailable();
        float shown = (float) Math.max(0.0D, Math.min(100.0D, index));
        Status status = index < EXPERIENCE_DEVELOPING ? Status.CRITICAL
                : index < EXPERIENCE_EXPERIENCED ? Status.WARNING : Status.GOOD;
        return new Result(status, shown, 0);
    }

    /**
     * Individual burden in percent of carrying capacity (not clamped at 100). Colours follow the
     * real {@link Encumbrance} categories; anything over capacity is at least yellow.
     */
    public static Result encumbrance(double carriedWeight, double capacity, boolean encumbranceEnabled) {
        if (!(capacity > 0.0D) || !Double.isFinite(carriedWeight)) return Result.unavailable();
        double ratio = Math.max(0.0D, carriedWeight) / capacity;
        float percent = (float) Math.min(9999.0D, ratio * 100.0D);
        int flags = ratio > 1.0D ? FLAG_OVER_CAPACITY : 0;
        if (!encumbranceEnabled) return new Result(Status.GOOD, percent, flags | FLAG_ENCUMBRANCE_DISABLED);
        Status status = switch (Encumbrance.of(ratio)) {
            case LIGHT -> ratio > 1.0D ? Status.WARNING : Status.GOOD;
            case MODERATE, HEAVY -> Status.WARNING;
            case OVERBURDENED -> Status.CRITICAL;
        };
        return new Result(status, percent, flags);
    }

    /**
     * Compatible reserve ammunition. Soldiers who cannot shoot are not applicable (no outline),
     * never red. A loaded weapon with zero reserve still shows "0" and carries {@link #FLAG_LOADED}.
     */
    public static Result ammunition(boolean canShoot, int compatibleRounds, boolean loaded) {
        if (!canShoot) return Result.none();
        int rounds = Math.max(0, compatibleRounds);
        int flags = loaded ? FLAG_LOADED : 0;
        Status status = rounds == 0 ? Status.CRITICAL : rounds < LOW_AMMUNITION ? Status.WARNING : Status.GOOD;
        return new Result(status, rounds, flags);
    }

    /** Fresh green, winded or tired yellow, exhausted red: the mechanical stages. */
    public static Result exhaustion(double exhaustion, boolean mounted) {
        if (!Double.isFinite(exhaustion)) return Result.unavailable();
        double value = Math.max(0.0D, Math.min(100.0D, exhaustion));
        int stage = ExhaustionStages.stage(value);
        Status status = stage == 0 ? Status.GOOD : stage == 3 ? Status.CRITICAL : Status.WARNING;
        return new Result(status, (float) value, mounted ? FLAG_MOUNTED : 0);
    }

    /**
     * Individual native morale. An authoritative routing state always wins over a stale good
     * number. Otherwise the morale owner's own thresholds are used: below the rout line red,
     * below the wavering line yellow.
     */
    public static Result morale(double morale, boolean routing) {
        if (routing) return new Result(Status.CRITICAL, finiteOrNaN(morale), FLAG_ROUTING);
        if (!Double.isFinite(morale)) return Result.unavailable();
        float value = (float) Math.max(0.0D, Math.min(100.0D, morale));
        if (value < MoraleMath.ROUT) return new Result(Status.CRITICAL, value, 0);
        if (value < MoraleMath.WAVER_ENTER) return new Result(Status.WARNING, value, FLAG_WAVERING);
        return new Result(Status.GOOD, value, 0);
    }

    /** Equipment-derived Protection. Bands describe protection level, not whether it is "right". */
    public static Result protection(double protection) {
        if (!Double.isFinite(protection)) return Result.unavailable();
        float value = (float) Math.max(0.0D, protection);
        Status status = value < PROTECTION_MODERATE ? Status.CRITICAL
                : value < PROTECTION_HIGH ? Status.WARNING : Status.GOOD;
        return new Result(status, value, 0);
    }

    /**
     * Individual contribution to regiment cohesion, from the same geometry the cohesion sampler
     * measured. With a slot: green within the activity tolerance, yellow beyond it, red at the
     * point where the sampler counts the man as fully out of position (3× tolerance) or when he
     * has no comrade nearby. Without slots there is no individual deviation; only isolation is
     * reported, and the value is NaN (shown as a word, never a made-up percentage).
     *
     * @param deviation distance from the intended slot in blocks, or NaN when not slot-controlled
     */
    public static Result cohesion(double deviation, double tolerance, boolean isolated, boolean sampled) {
        if (!sampled) return Result.unavailable();
        boolean slot = Double.isFinite(deviation) && tolerance > 0.0D;
        int flags = (isolated ? FLAG_ISOLATED : 0) | (slot ? 0 : FLAG_NO_SLOT);
        float value = slot ? (float) Math.max(0.0D, deviation) : Float.NaN;
        if (isolated) return new Result(Status.CRITICAL, value, flags);
        if (!slot) return new Result(Status.GOOD, value, flags);
        if (deviation > 3.0D * tolerance) return new Result(Status.CRITICAL, value, flags | FLAG_OUT_OF_POSITION);
        if (deviation > tolerance) return new Result(Status.WARNING, value, flags | FLAG_OUT_OF_POSITION);
        return new Result(Status.GOOD, value, flags);
    }

    private static double finite(double value) { return Double.isFinite(value) ? value : 0.0D; }

    private static float finiteOrNaN(double value) {
        return Double.isFinite(value) ? (float) Math.max(0.0D, Math.min(100.0D, value)) : Float.NaN;
    }
}
