package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.EnumMap;
import java.util.Map;

/**
 * The single capability calculation pipeline. Each contribution is applied once, at one layer:
 *
 * <ul>
 *   <li><b>base</b> - what an ordinary, untrained Recruit of that carrier type brings;</li>
 *   <li><b>training</b> - acquired proficiency stored on the individual soldier;</li>
 *   <li><b>equipment</b> - real carried equipment or mount (only where it changes that skill);</li>
 *   <li><b>command</b> - temporary contribution of a present, eligible assigned officer
 *       ({@link CommandMath}); never stored as training, never Protection/Mobility/Endurance;</li>
 *   <li><b>condition</b> - current exhaustion (the only condition applied to capabilities).</li>
 * </ul>
 *
 * The sum is clamped once ({@link #SKILL_CEILING} for skills).
 * Morale and cohesion are deliberately not capability modifiers: morale is consumed by the
 * routing model and cohesion by charge readiness/bracing and formation recovery.
 *
 * <p>All constants are provisional balance values, documented in docs/REGIMENT_SYSTEM.md.</p>
 */
public final class CapabilityMath {
    public static final double MAX_TRAINING = 45.0D;
    /** No skill is ever perfect. */
    public static final double SKILL_CEILING = 95.0D;

    private CapabilityMath() { }

    /** Per-soldier inputs, gathered on the server from the real entity. */
    public record SoldierInputs(
            boolean mounted,
            boolean rangedWeapon,
            boolean heavyRangedWeapon,
            double armorPoints,
            double armorToughness,
            boolean shield,
            boolean chargeWeapon,
            double exhaustion,
            double[] training,
            double carrierBaseSpeed,
            double encumbranceSpeedLoss,
            double exhaustionSpeedLoss,
            double footReferenceSpeed
    ) {
        public double trained(Capability capability) {
            for (int i = 0; i < Capability.TRAINABLE.length; i++) {
                if (Capability.TRAINABLE[i] == capability) {
                    return training == null || i >= training.length || !Double.isFinite(training[i]) ? 0.0D
                            : Math.max(0.0D, Math.min(MAX_TRAINING, training[i]));
                }
            }
            return 0.0D;
        }
    }

    public static Map<Capability, CapabilityValue> evaluate(SoldierInputs in) {
        return evaluate(in, Map.of());
    }

    /**
     * @param command the present officer's temporary contribution ({@link CommandMath#contribution});
     *                entries for Protection, Mobility and Endurance are ignored
     */
    public static Map<Capability, CapabilityValue> evaluate(SoldierInputs in, Map<Capability, Double> command) {
        Map<Capability, Double> cmd = command == null ? Map.of() : command;
        EnumMap<Capability, CapabilityValue> out = new EnumMap<>(Capability.class);
        double fatigue = clamp01(in.exhaustion() / 100.0D);
        out.put(Capability.MELEE_SKILL, skill(Capability.MELEE_SKILL, 35.0D,
                in.trained(Capability.MELEE_SKILL), 0.0D, term(cmd, Capability.MELEE_SKILL), -15.0D * fatigue));
        out.put(Capability.MELEE_DEFENCE, skill(Capability.MELEE_DEFENCE, 30.0D,
                in.trained(Capability.MELEE_DEFENCE), 0.0D, term(cmd, Capability.MELEE_DEFENCE), -12.0D * fatigue));
        out.put(Capability.PROTECTION, protection(in.armorPoints(), in.armorToughness(), in.shield()));
        out.put(Capability.CHARGE_BONUS, skill(Capability.CHARGE_BONUS, in.mounted() ? 45.0D : 20.0D,
                in.trained(Capability.CHARGE_BONUS), in.chargeWeapon() ? 8.0D : 0.0D,
                term(cmd, Capability.CHARGE_BONUS), -20.0D * fatigue));
        out.put(Capability.MISSILE_SKILL, in.rangedWeapon()
                ? skill(Capability.MISSILE_SKILL, 30.0D, in.trained(Capability.MISSILE_SKILL),
                in.heavyRangedWeapon() ? 8.0D : 0.0D, term(cmd, Capability.MISSILE_SKILL), -12.0D * fatigue)
                : CapabilityValue.unavailable(Capability.MISSILE_SKILL));
        out.put(Capability.DISCIPLINE, skill(Capability.DISCIPLINE, 30.0D,
                in.trained(Capability.DISCIPLINE), 0.0D, term(cmd, Capability.DISCIPLINE), 0.0D));
        out.put(Capability.RESOLVE, skill(Capability.RESOLVE, 35.0D,
                in.trained(Capability.RESOLVE), 0.0D, term(cmd, Capability.RESOLVE), 0.0D));
        // Endurance: never a command term (conditioning is earned in drill, stored as training).
        out.put(Capability.ENDURANCE, skill(Capability.ENDURANCE, 35.0D,
                in.trained(Capability.ENDURANCE), 0.0D, 0.0D, 0.0D));
        out.put(Capability.MOBILITY, mobility(in.carrierBaseSpeed(), in.encumbranceSpeedLoss(),
                in.exhaustionSpeedLoss(), in.footReferenceSpeed()));
        return out;
    }

    private static double term(Map<Capability, Double> command, Capability capability) {
        Double v = command.get(capability);
        return v == null || !Double.isFinite(v) ? 0.0D : Math.max(0.0D, Math.min(30.0D, v));
    }

    private static CapabilityValue skill(Capability capability, double base, double training,
                                         double equipment, double command, double condition) {
        CapabilityValue raw = CapabilityValue.of(capability, base, training, equipment, command, condition);
        double capped = Math.min(SKILL_CEILING, raw.value());
        return new CapabilityValue(capability, true, raw.base(), raw.training(), raw.equipment(),
                raw.command(), raw.condition(), capped);
    }

    /** Equipment-derived description of real protection (not an extra damage reduction). */
    public static CapabilityValue protection(double armorPoints, double toughness, boolean shield) {
        double armor = Math.max(0.0D, Math.min(30.0D, finite(armorPoints))) * 2.2D;
        double tough = Math.max(0.0D, Math.min(20.0D, finite(toughness))) * 1.5D;
        return CapabilityValue.of(Capability.PROTECTION, 0.0D, 0.0D,
                Math.min(100.0D, armor + tough + (shield ? 15.0D : 0.0D)), 0.0D);
    }

    /**
     * Mobility is a read-out of the real movement attribute chain. Every input is a speed already
     * applied to the entity by its single owner (base/mount, encumbrance, exhaustion).
     */
    public static CapabilityValue mobility(double carrierBaseSpeed, double encumbranceLoss,
                                           double exhaustionLoss, double footReference) {
        double reference = footReference > 1.0E-6D ? footReference : 0.3D;
        return CapabilityValue.of(Capability.MOBILITY,
                100.0D * finite(carrierBaseSpeed) / reference, 0.0D,
                -100.0D * Math.max(0.0D, finite(encumbranceLoss)) / reference,
                -100.0D * Math.max(0.0D, finite(exhaustionLoss)) / reference);
    }

    // --- consumers: every gameplay use of a capability goes through one bounded function ---

    /** Chance that a melee swing connects. Equal skill 0.82; bounded to roughly 0.66-0.97. */
    public static double meleeHitChance(double attackerSkill, double defenderDefence) {
        double edge = (finite(attackerSkill) - finite(defenderDefence)) / 55.0D;
        return Math.max(0.40D, Math.min(0.97D, 0.82D + 0.16D * Math.tanh(edge)));
    }

    /** Defence used for non-Recruit defenders (players, mobs) that have no RTS rating. */
    public static final double UNRATED_DEFENCE = 30.0D;

    /**
     * Angular dispersion (radians, one standard deviation) added to a fired projectile. Skill
     * narrows spread with diminishing returns but never removes it.
     */
    public static double missileDispersion(double missileSkill) {
        double s = clamp01(finite(missileSkill) / 100.0D);
        return 0.004D + 0.045D * (1.0D - s) * (1.0D - s);
    }

    /** Multiplier on incoming morale shocks: 0 Resolve 1.6x, 50 ~1.1x, 95 ~0.65x. */
    public static double moraleShockFactor(double resolve) {
        return Math.max(0.6D, Math.min(1.6D, 1.6D - clamp01(finite(resolve) / 100.0D)));
    }

    /** Exhaustion gain multiplier from Endurance (35 = ordinary ~1.0). */
    public static double exhaustionGainFactor(double endurance) {
        return Math.max(0.55D, Math.min(1.35D, 1.35D - clamp01(finite(endurance) / 100.0D)));
    }

    /** Exhaustion recovery multiplier from Endurance (35 = ordinary ~1.0). */
    public static double exhaustionRecoveryFactor(double endurance) {
        return Math.max(0.75D, Math.min(1.6D, 0.75D + clamp01(finite(endurance) / 100.0D) * 0.75D));
    }

    /** Fraction of a disruption absorbed by Discipline (0..0.55). */
    public static double disruptionResistance(double discipline) {
        return 0.55D * clamp01(finite(discipline) / 100.0D);
    }

    /** Cohesion recovered per second when circumstances allow it. */
    public static double cohesionRecoveryPerSecond(double discipline) {
        return 0.015D + 0.075D * clamp01(finite(discipline) / 100.0D);
    }

    static double clamp01(double v) { return Math.max(0.0D, Math.min(1.0D, v)); }
    static double finite(double v) { return Double.isFinite(v) ? v : 0.0D; }
}
