package ee.lastpagans.recruitsrtscamera.regiment;

import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;

import java.util.EnumMap;
import java.util.Map;

/**
 * Deliberate drill under an assigned officer, and officer expertise growth.
 *
 * <p>Training is stored on individual soldiers and is gained only during an explicit,
 * owner-started drill session at an authorized location (DrillService). There is no passive
 * training. An officer determines both how fast a soldier improves and the proficiency ceiling
 * they can develop. A weaker officer never erases skill learned under a better one:
 * {@link #train} never lowers a value. Rates are per minute of valid drill; callers accrue
 * minutes in batches (never per tick).</p>
 *
 * <p>Calibration (provisional): an ordinary officer (20 expertise) brings a fully relevant
 * capability from 0 to half of its ceiling (7.2 of 14.4) in about 91 minutes of valid drill,
 * see {@link #minutesToHalfCeiling}.</p>
 */
public final class TrainingMath {
    public static final double ORDINARY_EXPERTISE = 20.0D;
    public static final double MAX_EXPERTISE = 100.0D;
    public static final double BASE_RATE_PER_MINUTE = 0.25D;

    private TrainingMath() { }

    /** The soldier's actual service role, from equipment and mount (not a class label). */
    public enum Role { FOOT, MOUNTED, MISSILE }

    public static MilitaryDomain domainFor(Role role) {
        return switch (role) {
            case FOOT -> MilitaryDomain.FOOT;
            case MOUNTED -> MilitaryDomain.MOUNTED;
            case MISSILE -> MilitaryDomain.MISSILE;
        };
    }

    /** How relevant a capability is to drill in a given role (0..1). */
    public static double relevance(Role role, Capability capability) {
        return switch (role) {
            case FOOT -> switch (capability) {
                case MELEE_SKILL, MELEE_DEFENCE, DISCIPLINE, ENDURANCE -> 1.0D;
                case RESOLVE -> 0.8D;
                case CHARGE_BONUS -> 0.4D;
                default -> 0.0D;
            };
            case MOUNTED -> switch (capability) {
                case CHARGE_BONUS -> 1.0D;
                case DISCIPLINE -> 0.9D;
                case MELEE_SKILL -> 0.8D;
                case RESOLVE -> 0.7D;
                case ENDURANCE -> 0.6D;
                case MELEE_DEFENCE -> 0.5D;
                case MISSILE_SKILL -> 0.2D;
                default -> 0.0D;
            };
            case MISSILE -> switch (capability) {
                case MISSILE_SKILL -> 1.0D;
                case DISCIPLINE -> 0.8D;
                case RESOLVE -> 0.6D;
                case ENDURANCE -> 0.5D;
                case MELEE_DEFENCE -> 0.3D;
                case MELEE_SKILL -> 0.2D;
                default -> 0.0D;
            };
        };
    }

    /** Officer expertise, each domain 0..100. Missing domains read as ordinary. */
    public record Expertise(Map<MilitaryDomain, Double> values) {
        public Expertise {
            EnumMap<MilitaryDomain, Double> copy = new EnumMap<>(MilitaryDomain.class);
            for (MilitaryDomain domain : MilitaryDomain.values()) {
                Double v = values == null ? null : values.get(domain);
                copy.put(domain, v == null || !Double.isFinite(v) ? ORDINARY_EXPERTISE
                        : Math.max(0.0D, Math.min(MAX_EXPERTISE, v)));
            }
            values = java.util.Collections.unmodifiableMap(copy);
        }

        public static Expertise ordinary() { return new Expertise(Map.of()); }

        public double get(MilitaryDomain domain) { return values.get(domain); }

        public Expertise with(MilitaryDomain domain, double value) {
            EnumMap<MilitaryDomain, Double> copy = new EnumMap<>(values);
            copy.put(domain, value);
            return new Expertise(copy);
        }
    }

    /** Highest proficiency this officer can develop in this capability for this role. */
    public static double ceiling(Expertise officer, Role role, Capability capability) {
        double relevance = relevance(role, capability);
        if (relevance <= 0.0D || officer == null) return 0.0D;
        double domain = officer.get(domainFor(role)) / MAX_EXPERTISE;
        double leadership = officer.get(MilitaryDomain.LEADERSHIP) / MAX_EXPERTISE;
        return CapabilityMath.MAX_TRAINING * relevance
                * CapabilityMath.clamp01(0.15D + 0.75D * domain + 0.10D * leadership);
    }

    /** Proficiency gained per minute at zero current proficiency. */
    public static double ratePerMinute(Expertise officer, Role role, Capability capability, double rateScale) {
        if (officer == null) return 0.0D;
        double domain = officer.get(domainFor(role)) / MAX_EXPERTISE;
        return BASE_RATE_PER_MINUTE * Math.max(0.0D, rateScale) * relevance(role, capability)
                * (0.30D + 0.70D * domain);
    }

    /**
     * Advance one proficiency value. Asymptotic toward the officer's ceiling; never decreases
     * and never pushes a value already above the ceiling higher.
     */
    public static double train(double current, double ceiling, double ratePerMinute, double minutes) {
        double value = Double.isFinite(current) ? Math.max(0.0D, Math.min(CapabilityMath.MAX_TRAINING, current)) : 0.0D;
        if (!(minutes > 0.0D) || !(ratePerMinute > 0.0D) || !(ceiling > 0.0D) || value >= ceiling) return value;
        double step = Math.min(minutes, 60.0D); // a batch longer than an hour is clamped, never compounded
        double remaining = ceiling - value;
        double gained = remaining * (1.0D - Math.exp(-ratePerMinute * step / ceiling));
        return Math.min(ceiling, value + gained);
    }

    /**
     * Officer expertise gained from one batch of credible service commanding {@code soldiers}
     * soldiers of this domain. Bounded per batch, needs at least a handful of men, diminishing.
     */
    public static double serviceGain(double current, int soldiers, double domainShare, double minutes) {
        if (soldiers < 4 || !(minutes > 0.0D) || !(domainShare > 0.0D)) return 0.0D;
        double scale = Math.min(1.0D, soldiers / 12.0D) * CapabilityMath.clamp01(domainShare);
        double headroom = Math.max(0.0D, 1.0D - current / MAX_EXPERTISE);
        return Math.min(0.5D, 0.012D * Math.min(minutes, 60.0D) * scale * headroom);
    }

    /** Minutes of valid drill to reach half of the ceiling from zero (closed form of {@link #train}). */
    public static double minutesToHalfCeiling(Expertise officer, Role role, Capability capability, double rateScale) {
        double ceiling = ceiling(officer, role, capability);
        double rate = ratePerMinute(officer, role, capability, rateScale);
        if (!(ceiling > 0.0D) || !(rate > 0.0D)) return Double.POSITIVE_INFINITY;
        return ceiling * Math.log(2.0D) / rate;
    }

    /**
     * Officer expertise from one credible battle, granted once per encounter to a surviving,
     * assigned officer. Scaled by the share of genuine participants in the domain's role, needs
     * real fighting (at least six distinct participants), diminishing with expertise.
     */
    public static double battleService(double current, int participants, double domainShare) {
        if (participants < 6 || !(domainShare > 0.0D)) return 0.0D;
        double headroom = Math.max(0.0D, 1.0D - current / MAX_EXPERTISE);
        return 1.5D * Math.min(1.0D, participants / 24.0D) * CapabilityMath.clamp01(domainShare) * headroom;
    }

    /** One-off battle participation award, granted at most once per combat session. */
    public static double battleAward(double current, int engagedSoldiers, boolean officerSurvived) {
        if (!officerSurvived || engagedSoldiers < 6) return 0.0D;
        double headroom = Math.max(0.0D, 1.0D - current / MAX_EXPERTISE);
        return 1.5D * Math.min(1.0D, engagedSoldiers / 24.0D) * headroom;
    }

    /**
     * One-time conversion of legacy Recruit XP levels into training. Earlier builds derived
     * displayed skill straight from XP level; this keeps a bounded part of that as earned
     * proficiency, then the receipt prevents any repeated conversion.
     */
    public static double[] legacyTraining(int xpLevel, boolean ranged) {
        double level = Math.max(0, Math.min(40, xpLevel));
        double[] training = new double[Capability.TRAINABLE.length];
        for (int i = 0; i < Capability.TRAINABLE.length; i++) {
            training[i] = switch (Capability.TRAINABLE[i]) {
                case MELEE_SKILL -> Math.min(20.0D, level * 2.0D);
                case MELEE_DEFENCE -> Math.min(15.0D, level * 1.5D);
                case MISSILE_SKILL -> ranged ? Math.min(20.0D, level * 2.0D) : 0.0D;
                case DISCIPLINE -> Math.min(10.0D, level * 1.0D);
                default -> 0.0D;
            };
        }
        return training;
    }
}
