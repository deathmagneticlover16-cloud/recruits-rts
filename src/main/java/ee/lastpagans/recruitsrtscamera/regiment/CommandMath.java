package ee.lastpagans.recruitsrtscamera.regiment;

import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;

import java.util.EnumMap;
import java.util.Map;

/**
 * The temporary command contribution of a present, eligible assigned officer. It is a separate
 * term of the one capability pipeline ({@link CapabilityMath#evaluate}), never stored as the
 * soldier's training, and never applies to Protection, Mobility or Endurance.
 *
 * <p>Expertise is normalised above ordinary: {@code E = clamp((expertise - 20) / 80, 0, 1)}, so an
 * ordinary officer (20) adds nothing exceptional. Each domain applies only to soldiers actually
 * in its role:</p>
 * <ul>
 *   <li>Mounted: Charge Bonus (+20 E) and Discipline (+12 E) for genuinely mounted soldiers;
 *       Charge Bonus only when they carry a charge weapon or no ranged weapon.</li>
 *   <li>Foot: Melee Skill (+12 E), Melee Defence (+12 E), Discipline (+12 E) for dismounted
 *       melee soldiers.</li>
 *   <li>Missile: Missile Skill (+18 E) and Discipline (+12 E) for soldiers using a ranged weapon.</li>
 *   <li>Leadership: Resolve (+15 E) and Discipline (+10 E) for everyone.</li>
 * </ul>
 * Discipline takes the strongest applicable term, never a sum. All values are provisional.
 */
public final class CommandMath {
    /** Default command range in blocks (server config commandRange). */
    public static final double DEFAULT_RANGE = 32.0D;
    public static final double CHARGE_MOUNTED = 20.0D;
    public static final double MELEE_FOOT = 12.0D;
    public static final double DEFENCE_FOOT = 12.0D;
    public static final double MISSILE = 18.0D;
    public static final double SPECIALIST_DISCIPLINE = 12.0D;
    public static final double LEADERSHIP_RESOLVE = 15.0D;
    public static final double LEADERSHIP_DISCIPLINE = 10.0D;

    private CommandMath() { }

    /** What the soldier is actually doing, from mount and equipment. */
    public record Role(boolean mounted, boolean rangedWeapon, boolean chargeWeapon) { }

    public static double normalised(double expertise) {
        double v = Double.isFinite(expertise) ? expertise : TrainingMath.ORDINARY_EXPERTISE;
        return CapabilityMath.clamp01((v - TrainingMath.ORDINARY_EXPERTISE) / (TrainingMath.MAX_EXPERTISE - TrainingMath.ORDINARY_EXPERTISE));
    }

    /** Command contribution per capability (absent capabilities contribute 0). */
    public static Map<Capability, Double> contribution(TrainingMath.Expertise officer, Role role, double scale) {
        EnumMap<Capability, Double> out = new EnumMap<>(Capability.class);
        if (officer == null || role == null || !(scale > 0.0D) || !Double.isFinite(scale)) return out;
        double s = Math.min(2.0D, scale);
        double discipline = 0.0D;
        if (role.mounted()) {
            double e = normalised(officer.get(MilitaryDomain.MOUNTED));
            if (role.chargeWeapon() || !role.rangedWeapon()) out.put(Capability.CHARGE_BONUS, CHARGE_MOUNTED * e * s);
            if (!role.rangedWeapon()) discipline = Math.max(discipline, SPECIALIST_DISCIPLINE * e);
        }
        if (role.rangedWeapon()) {
            double e = normalised(officer.get(MilitaryDomain.MISSILE));
            out.put(Capability.MISSILE_SKILL, MISSILE * e * s);
            discipline = Math.max(discipline, SPECIALIST_DISCIPLINE * e);
        }
        if (!role.mounted() && !role.rangedWeapon()) {
            double e = normalised(officer.get(MilitaryDomain.FOOT));
            out.put(Capability.MELEE_SKILL, MELEE_FOOT * e * s);
            out.put(Capability.MELEE_DEFENCE, DEFENCE_FOOT * e * s);
            discipline = Math.max(discipline, SPECIALIST_DISCIPLINE * e);
        }
        double leadership = normalised(officer.get(MilitaryDomain.LEADERSHIP));
        out.put(Capability.RESOLVE, LEADERSHIP_RESOLVE * leadership * s);
        discipline = Math.max(discipline, LEADERSHIP_DISCIPLINE * leadership);
        out.put(Capability.DISCIPLINE, discipline * s);
        out.values().removeIf(v -> !(v > 1.0E-9D));
        return out;
    }
}
