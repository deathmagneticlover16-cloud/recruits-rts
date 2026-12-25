package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.Locale;

/**
 * The nine displayed soldier capabilities. This is the only capability vocabulary in RTS: weapon
 * damage, reach and cadence stay real item properties, and morale, cohesion, exhaustion and
 * ammunition are live battlefield conditions reported separately.
 *
 * <p>Scale: ordinary skills are rated 0-100. Mobility is 100 for an unencumbered, rested
 * Recruit on foot and may exceed 100 when mounted (capped at {@link #maximum()}).</p>
 *
 * <p>No Minecraft imports: shared by the server pipeline, the network decoder and tests.</p>
 */
public enum Capability {
    MELEE_SKILL("melee_skill", "Melee Skill", true, 100.0D,
            "Ability to land effective melee attacks with the weapon actually carried. Changes the chance a swing connects, never the weapon's own damage."),
    MELEE_DEFENCE("melee_defence", "Melee Defence", true, 100.0D,
            "Ability to avoid or parry incoming melee attacks. Active skill only: armour is counted in Protection."),
    PROTECTION("protection", "Protection", false, 100.0D,
            "Real protection supplied by worn armour, armour toughness and a carried shield. Armour mitigation itself is applied once, by the game's normal armour rules."),
    CHARGE_BONUS("charge_bonus", "Charge Bonus", true, 100.0D,
            "Potential contribution to a coordinated charge's impact and morale shock. Actual impact still depends on measured momentum, formation, exhaustion and the defender."),
    MISSILE_SKILL("missile_skill", "Missile Skill", true, 100.0D,
            "Ability to use ranged weapons. Narrows shot dispersion; it never creates ammunition or speeds up reloading."),
    DISCIPLINE("discipline", "Discipline", true, 100.0D,
            "Ability to keep formation and restore cohesion after disruption. Not courage: a disciplined unit can still lose confidence."),
    RESOLVE("resolve", "Resolve", true, 100.0D,
            "Resistance to psychological shocks such as losses, charges and nearby routs. Distinct from current morale."),
    ENDURANCE("endurance", "Endurance", true, 100.0D,
            "Resistance to physical exhaustion and speed of recovery. Distinct from current exhaustion and from carried weight."),
    MOBILITY("mobility", "Mobility", false, 200.0D,
            "Effective movement capability from the real movement rules: base or mount speed, encumbrance and exhaustion. 100 = rested, unencumbered infantry. Derived, never trained, never an extra speed multiplier.");

    private final String id;
    private final String displayName;
    private final boolean trainable;
    private final double maximum;
    private final String description;

    Capability(String id, String displayName, boolean trainable, double maximum, String description) {
        this.id = id;
        this.displayName = displayName;
        this.trainable = trainable;
        this.maximum = maximum;
        this.description = description;
    }

    public String id() { return id; }
    public String uiId() { return "stat." + id; }
    public String displayName() { return displayName; }
    public boolean trainable() { return trainable; }
    public double maximum() { return maximum; }
    public String description() { return description; }

    public double clamp(double value) {
        return Double.isFinite(value) ? Math.max(0.0D, Math.min(maximum, value)) : 0.0D;
    }

    public static Capability fromId(String id) {
        if (id == null) return null;
        String key = id.toLowerCase(Locale.ROOT);
        for (Capability capability : values()) if (capability.id.equals(key)) return capability;
        return null;
    }

    /** Trainable capabilities in a stable order, used for persistence and packets. */
    public static final Capability[] TRAINABLE = {
            MELEE_SKILL, MELEE_DEFENCE, CHARGE_BONUS, MISSILE_SKILL, DISCIPLINE, RESOLVE, ENDURANCE
    };
}
