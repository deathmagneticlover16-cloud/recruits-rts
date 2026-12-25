package ee.lastpagans.recruitsrtscamera.troops;

import java.util.List;
import java.util.UUID;

/**
 * Every attribute modifier UUID RTS applies, and every legacy UUID it once applied. Live
 * modifiers each have exactly one owner; legacy ones are stripped from entities on join so no
 * orphaned buff survives the overhaul.
 */
public final class RTSModifierIds {
    private RTSModifierIds() { }

    /** Owner: TroopStatService. Carried-weight slowdown on the soldier or their mount. */
    public static final UUID ENCUMBRANCE_SPEED = UUID.fromString("a980324a-29ed-43dd-a05c-57afcce94702");
    /** Owner: BattleMechanicsManager. Exhaustion slowdown on the soldier. */
    public static final UUID EXHAUSTION_SPEED = UUID.fromString("fe4207b1-b731-4e95-a9f2-1ebd58d6c201");
    /** Owner: BattlefieldMassManager. Baseline stagger resistance for formation troops. */
    public static final UUID BATTLEFIELD_MASS = UUID.fromString("9a9d2ab0-47ec-4b0c-9ee8-7f3f92471a04");
    /** Owner: ChargeManager. Speed while a foot charge is preparing/accelerating. */
    public static final UUID CHARGE_SPEED = UUID.fromString("e238b2c5-1c46-4aef-83de-e2cf59a920ee");

    /** Removed in 0.25.0: named-formation flat bonuses and the nested fatigue damage penalty. */
    public static final UUID LEGACY_DOCTRINE_SPEED = UUID.fromString("9a9d2ab0-47ec-4b0c-9ee8-7f3f92471a01");
    public static final UUID LEGACY_DOCTRINE_ATTACK = UUID.fromString("9a9d2ab0-47ec-4b0c-9ee8-7f3f92471a02");
    public static final UUID LEGACY_DOCTRINE_KNOCKBACK = UUID.fromString("9a9d2ab0-47ec-4b0c-9ee8-7f3f92471a03");
    public static final UUID LEGACY_FATIGUE_DAMAGE = UUID.fromString("2a6ad751-fbaa-43af-8c4f-a79bea8c20e4");

    public static final List<UUID> LEGACY = List.of(
            LEGACY_DOCTRINE_SPEED, LEGACY_DOCTRINE_ATTACK, LEGACY_DOCTRINE_KNOCKBACK, LEGACY_FATIGUE_DAMAGE);
}
