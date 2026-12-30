package ee.lastpagans.recruitsrtscamera.battle;

import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;

import java.util.EnumMap;
import java.util.Map;

/**
 * The one server-generated regiment snapshot, shared by the Commander UI and read-only
 * consumers. Three kinds of information are kept apart:
 *
 * <ul>
 *   <li>battlefield conditions: morale, cohesion, exhaustion, ammunition;</li>
 *   <li>capabilities: the nine ratings with their averaged contributions;</li>
 *   <li>logistics: encumbrance and food.</li>
 * </ul>
 *
 * <p>routedThisBattle is the battle-session latch (stays true until that combat session
 * expires), separate from the live moraleState.</p>
 *
 * @param ammunitionPerShooter average rounds per soldier with a ranged weapon, or -1 when the
 *                             regiment has no ranged weapons
 * @param missileShare fraction of members with a usable ranged weapon (0..1)
 * @param encumbrance pooled encumbrance state that drives movement for this regiment
 * @param reasons bitmask of {@link #REASON_WAVERING} and friends, for actionable UI feedback
 * @param modifiers active modifier sources with their server-calculated effects, in display
 *                  order (empty when none applies; never holds an inactive source)
 */
public record GroupBattleSnapshot(
        int currentCount,
        int combatBaseline,
        boolean routedThisBattle,
        float morale,
        int moraleState,
        float cohesion,
        float exhaustion,
        float ammunitionPerShooter,
        float missileShare,
        Map<Capability, CapabilityValue> capabilities,
        float carriedWeight,
        float carryCapacity,
        float pooledLoadRatio,
        Encumbrance encumbrance,
        float foodPerMan,
        float experience,
        int order,
        int chargePhase,
        int reasons,
        java.util.List<ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier> modifiers,
        OfficerView officer,
        /** Server-decided specialized formation bits ({@code SpecializedFormationRules}). */
        int formationEligibility
) {
    /** Snapshot without specialized formation eligibility (rout snapshots, tests). */
    public GroupBattleSnapshot(
            int currentCount,
            int combatBaseline,
            boolean routedThisBattle,
            float morale,
            int moraleState,
            float cohesion,
            float exhaustion,
            float ammunitionPerShooter,
            float missileShare,
            Map<Capability, CapabilityValue> capabilities,
            float carriedWeight,
            float carryCapacity,
            float pooledLoadRatio,
            Encumbrance encumbrance,
            float foodPerMan,
            float experience,
            int order,
            int chargePhase,
            int reasons,
            java.util.List<ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier> modifiers,
            OfficerView officer
    ) {
        this(currentCount, combatBaseline, routedThisBattle, morale, moraleState, cohesion, exhaustion, ammunitionPerShooter, missileShare, capabilities, carriedWeight, carryCapacity, pooledLoadRatio, encumbrance, foodPerMan, experience, order, chargePhase, reasons, modifiers, officer, 0);
    }

    public static final int REASON_WAVERING = 1;
    public static final int REASON_DISORGANIZED = 1 << 1;
    public static final int REASON_EXHAUSTED = 1 << 2;
    public static final int REASON_CHARGING = 1 << 3;
    public static final int REASON_WITHDRAWING = 1 << 4;
    public static final int REASON_RALLYING = 1 << 5;
    public static final int REASON_ROUTED = 1 << 6;
    public static final int REASON_OUT_OF_AMMUNITION = 1 << 7;
    public static final int REASON_SHOCKED = 1 << 8;
    public static final int REASON_FRAGMENTED = 1 << 9;
    public static final int REASON_CHARGE_FAILED = 1 << 10;
    public static final int REASON_OUTNUMBERED = 1 << 11;
    public static final int REASON_FLANKED = 1 << 12;
    public static final int REASON_UNDER_FIRE = 1 << 13;
    public static final int REASON_ISOLATED = 1 << 14;

    public GroupBattleSnapshot {
        EnumMap<Capability, CapabilityValue> copy = new EnumMap<>(Capability.class);
        for (Capability capability : Capability.values()) {
            CapabilityValue v = capabilities == null ? null : capabilities.get(capability);
            copy.put(capability, v == null ? CapabilityValue.unavailable(capability) : v);
        }
        capabilities = java.util.Collections.unmodifiableMap(copy);
        carriedWeight = Math.max(0.0F, carriedWeight);
        carryCapacity = Math.max(0.0F, carryCapacity);
        foodPerMan = Math.max(0.0F, foodPerMan);
        experience = Float.isFinite(experience) && experience >= 0.0F ? Math.min(100.0F, experience) : -1.0F;
        cohesion = Math.max(0.0F, Math.min(1.0F, cohesion));
        encumbrance = encumbrance == null ? Encumbrance.LIGHT : encumbrance;
        java.util.List<ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier> shown = new java.util.ArrayList<>();
        if (modifiers != null) {
            for (ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier m : modifiers) {
                if (m != null && m.active() && shown.size() < ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierCatalog.MAX_ACTIVE) shown.add(m);
            }
        }
        modifiers = java.util.List.copyOf(shown);
    }

    /** Assigned officer as the owner may see it. Dynasty fields come only from a verified provider. */
    /**
     * The verified assigned officer, owner-only. {@code name} is the last verified display name
     * (null if it has never been sampled); {@code loaded} is false while the officer's entity is
     * not loaded. Expertise, training status and origin are no longer part of the inspector
     * snapshot.
     */
    public record OfficerView(java.util.UUID officerId, String name, boolean loaded) {
    }
}
