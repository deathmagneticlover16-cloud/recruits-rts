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
        int order,
        int chargePhase,
        int reasons,
        OfficerView officer
) {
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
        cohesion = Math.max(0.0F, Math.min(1.0F, cohesion));
        encumbrance = encumbrance == null ? Encumbrance.LIGHT : encumbrance;
    }

    /** Assigned officer as the owner may see it. Dynasty fields come only from a verified provider. */
    public record OfficerView(String name, float foot, float mounted, float missile, float leadership,
                              int trainingStatus, String dynastyName) {
        public static final int TRAINING_ACTIVE = 0;
        public static final int TRAINING_NOT_LOADED = 1;
        public static final int TRAINING_IN_COMBAT = 2;
        public static final int TRAINING_ROUTING = 3;
        public static final int TRAINING_EXHAUSTED = 4;
        public static final int TRAINING_DISABLED = 5;
        public static final int TRAINING_AT_CEILING = 6;

        public static String describe(int status) {
            return switch (status) {
                case TRAINING_ACTIVE -> "Training";
                case TRAINING_NOT_LOADED -> "Officer not nearby: no training";
                case TRAINING_IN_COMBAT -> "In combat: no training";
                case TRAINING_ROUTING -> "Routing: no training";
                case TRAINING_EXHAUSTED -> "Too exhausted to drill";
                case TRAINING_DISABLED -> "Training disabled on this server";
                case TRAINING_AT_CEILING -> "At this officer's ceiling";
                default -> "Unknown";
            };
        }
    }
}
