package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * Resolution of one charge contact. Applied exactly once per contact by the charge owner; the
 * ordinary weapon hit and armour still resolve through normal combat.
 */
public final class ChargeImpact {
    private ChargeImpact() { }

    /** @param momentum session momentum spent on this impact (0..1)
     *  @param approach this soldier's measured approach quality (0..1)
     *  @param chargeBonus effective Charge Bonus capability (0..100)
     *  @param cohesion attacking regiment cohesion (0..1)
     *  @param exhaustion attacker exhaustion (0..100) */
    public record Attack(double momentum, double approach, double chargeBonus, double cohesion,
                         double exhaustion, boolean mounted) { }

    /** @param brace defender readiness to receive a charge (0..1), see {@link #brace}
     *  @param cohesion defending regiment cohesion (0..1)
     *  @param flankOrRear contact struck the defender's side or back */
    public record Defence(double brace, double cohesion, boolean flankOrRear) { }

    /** @param bonusDamage additional damage added to the ordinary hit (bounded)
     *  @param shock grouped morale shock in morale points, before the victim's Resolve
     *  @param attackerMomentumLoss fraction of remaining session momentum lost at this contact
     *  @param attackerCohesionLoss cohesion lost by the attackers (failed charges)
     *  @param attackerExhaustion exhaustion added to the striking soldier */
    public record Result(double bonusDamage, double shock, double attackerMomentumLoss,
                         double attackerCohesionLoss, double attackerExhaustion) { }

    /**
     * Charge power. Exhaustion is counted exactly once: through the condition term already in
     * the attacker's Charge Bonus. (The former extra (1 - 0.5 exhaustion) factor double-counted
     * fatigue and was removed; {@code Attack.exhaustion} is kept only for the attacker's own
     * post-impact exhaustion cost.)
     */
    public static double power(Attack a) {
        return CapabilityMath.clamp01(a.momentum()) * CapabilityMath.clamp01(a.approach())
                * (0.5D + CapabilityMath.clamp01(a.chargeBonus() / 100.0D))
                * (0.6D + 0.4D * CapabilityMath.clamp01(a.cohesion()))
                * (a.mounted() ? 1.0D : 0.55D);
    }

    public static double resistance(Defence d) {
        return resistance(d, 0.0D);
    }

    /** @param support spear support of a frontal, braced defender (0 elsewhere) */
    public static double resistance(Defence d, double support) {
        double scale = d.flankOrRear() ? 1.0D : supportResistance(support);
        return scale * CapabilityMath.clamp01(d.brace()) * (0.4D + 0.6D * CapabilityMath.clamp01(d.cohesion()))
                * (d.flankOrRear() ? 0.25D : 1.0D);
    }

    /**
     * @param impactScale configured flat impact for this carrier (mounted or foot)
     * @param weaponDamage the striking weapon's own damage
     */
    public static Result resolve(Attack a, Defence d, double impactScale, double weaponDamage) {
        return resolve(a, d, 0.0D, impactScale, weaponDamage);
    }

    public static Result resolve(Attack a, Defence d, double support, double impactScale, double weaponDamage) {
        double power = power(a);
        double resistance = resistance(d, support);
        double net = Math.max(0.0D, power - 0.8D * resistance);
        double weapon = Math.max(0.0D, CapabilityMath.finite(weaponDamage));
        double bonus = Math.min(Math.max(1.0D, weapon) * 1.5D + Math.max(0.0D, impactScale),
                net * (Math.max(0.0D, impactScale) + 0.5D * weapon));
        double disorder = 1.4D - 0.6D * CapabilityMath.clamp01(d.cohesion());
        double shock = 12.0D * net * (d.flankOrRear() ? 1.8D : 1.0D) * disorder;
        double failure = Math.max(0.0D, resistance - power);
        return new Result(bonus, shock,
                CapabilityMath.clamp01(0.35D + resistance),
                0.25D * failure,
                4.0D + 8.0D * failure);
    }

    /**
     * Defender bracing from real circumstances: standing still, facing the attacker, carrying a
     * polearm or shield, and holding formation. No formation name grants it.
     *
     * @param stationary 1 when not moving, falling to 0 at ordinary walking pace
     * @param facing dot product of the defender's facing with the direction to the attacker
     * @param braceEquipment 1 for polearm or shield, 0 otherwise
     */
    /**
     * Mutual support of a spear-armed front: a braced man flanked and backed by braced spears
     * (rear-rank points reaching past him) resists more. Support never creates a brace that is
     * not there, never applies to flank or rear contact, and saturates below immunity.
     *
     * @param brace the man's own brace from {@link #brace}
     * @param support 0..1 share of the supporting spears a full hedge would give him
     */
    public static double supportedBrace(double brace, double support) {
        double b = CapabilityMath.clamp01(brace);
        if (b <= 0.0D) return 0.0D;
        return CapabilityMath.clamp01(b + (1.0D - b) * 0.55D * CapabilityMath.clamp01(support)) ;
    }

    /** Extra resistance from supporting spears (multiplier on resistance, at most 1.35). */
    public static double supportResistance(double support) {
        return 1.0D + 0.35D * CapabilityMath.clamp01(support);
    }

    public static double brace(double stationary, double facing, double braceEquipment, double cohesion) {
        double facingTerm = CapabilityMath.clamp01((CapabilityMath.finite(facing) - 0.3D) / 0.6D);
        return CapabilityMath.clamp01(stationary) * facingTerm
                * (0.35D + 0.65D * CapabilityMath.clamp01(braceEquipment))
                * CapabilityMath.clamp01(cohesion);
    }
}
