package ee.lastpagans.recruitsrtscamera.regiment.modifier;

import ee.lastpagans.recruitsrtscamera.regiment.Capability;

/**
 * What a modifier effect changes: one of the nine capabilities, or a mechanic that is not a
 * capability rating (for example incoming morale shock). Wire order is the declaration order;
 * append new values at the end only.
 */
public enum ModifierStat {
    MELEE_SKILL("Melee Skill"),
    MELEE_DEFENCE("Melee Defence"),
    PROTECTION("Protection"),
    CHARGE_BONUS("Charge Bonus"),
    MISSILE_SKILL("Missile Skill"),
    DISCIPLINE("Discipline"),
    RESOLVE("Resolve"),
    ENDURANCE("Endurance"),
    MOBILITY("Mobility"),
    INCOMING_MORALE_SHOCK("Incoming Morale Shock");

    private final String displayName;

    ModifierStat(String displayName) { this.displayName = displayName; }

    public String displayName() { return displayName; }

    public static ModifierStat of(Capability capability) {
        return capability == null ? null : valueOf(capability.name());
    }

    public static ModifierStat fromWire(int wire) {
        ModifierStat[] values = values();
        return wire >= 0 && wire < values.length ? values[wire] : null;
    }
}
