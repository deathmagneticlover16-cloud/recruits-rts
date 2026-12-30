package ee.lastpagans.recruitsrtscamera.config;

import net.minecraftforge.common.ForgeConfigSpec;

import java.util.List;

/** Server-side policy and hardening settings for RTS Camera. */
public final class RTSServerConfig {
    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    public static final ForgeConfigSpec.BooleanValue COMMUNICATION_ENABLED;
    public static final ForgeConfigSpec.DoubleValue COMMUNICATION_MIN_SECONDS;
    public static final ForgeConfigSpec.DoubleValue COMMUNICATION_BLOCKS_PER_SECOND;
    public static final ForgeConfigSpec.DoubleValue COMMUNICATION_MAX_SECONDS;
    public static final ForgeConfigSpec.DoubleValue REACTION_SCALE;
    public static final ForgeConfigSpec.BooleanValue OFFICER_WITHDRAWAL_ENABLED;
    public static final ForgeConfigSpec.DoubleValue OFFICER_WITHDRAWAL_MORALE_BAND;
    public static final ForgeConfigSpec.IntValue OFFICER_WITHDRAWAL_CONFIRM_SECONDS;
    public static final ForgeConfigSpec.DoubleValue OFFICER_WITHDRAWAL_MIN_LOSS_FRACTION;
    public static final ForgeConfigSpec.DoubleValue SPEAR_HEDGE_MAJORITY;
    public static final ForgeConfigSpec.BooleanValue DISCIPLINE_IRREGULARITY;
    public static final ForgeConfigSpec.BooleanValue WHITELIST_MODE;
    public static final ForgeConfigSpec.ConfigValue<List<? extends String>> WHITELIST;
    public static final ForgeConfigSpec.BooleanValue OPS_BYPASS_WHITELIST;
    public static final ForgeConfigSpec.IntValue MAX_ORDERS_PER_SECOND;
    public static final ForgeConfigSpec.IntValue MAX_CUSTOM_ORDERS_PER_SECOND;
    public static final ForgeConfigSpec.IntValue MAX_CUSTOM_STROKE_POINTS;
    public static final ForgeConfigSpec.IntValue MAX_ROUTE_WAYPOINTS;
    public static final ForgeConfigSpec.IntValue MAX_GROUPS_PER_ORDER;
    public static final ForgeConfigSpec.IntValue MAX_RECRUITS_PER_ORDER;
    public static final ForgeConfigSpec.BooleanValue DRILL_ENABLED;
    public static final ForgeConfigSpec.DoubleValue TRAINING_RATE_SCALE;
    public static final ForgeConfigSpec.DoubleValue DRILL_HUNGER_PER_MINUTE;
    public static final ForgeConfigSpec.DoubleValue DRILL_EXHAUSTION_PER_MINUTE;
    public static final ForgeConfigSpec.DoubleValue DRILL_MAX_EXHAUSTION;
    public static final ForgeConfigSpec.DoubleValue DRILL_OFFICER_EXPERTISE_SHARE;
    public static final ForgeConfigSpec.DoubleValue COMMAND_RANGE;
    public static final ForgeConfigSpec.DoubleValue COMMAND_CONTRIBUTION_SCALE;
    public static final ForgeConfigSpec.DoubleValue FIELD_RECOVERY_DELAY_SECONDS;
    public static final ForgeConfigSpec.DoubleValue FIELD_RECOVERY_CEILING;
    public static final ForgeConfigSpec.DoubleValue FIELD_RECOVERY_RATE;
    public static final ForgeConfigSpec.DoubleValue REST_RECOVERY_CEILING;
    public static final ForgeConfigSpec.DoubleValue REST_RECOVERY_RATE;
    public static final ForgeConfigSpec.DoubleValue BATTLE_END_SAFE_SECONDS;
    public static final ForgeConfigSpec.DoubleValue PRESSURE_SCALE;
    public static final ForgeConfigSpec.DoubleValue CASUALTY_SHOCK_SCALE;
    public static final ForgeConfigSpec.DoubleValue RALLY_SAFE_SECONDS;
    public static final ForgeConfigSpec.DoubleValue THREAT_RADIUS;
    public static final ForgeConfigSpec.DoubleValue OFFICER_EXPERTISE_RATE_SCALE;
    public static final ForgeConfigSpec.BooleanValue AUTO_ASSIGN_OFFICERS;
    public static final ForgeConfigSpec.DoubleValue FOOT_CHARGE_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue FOOT_CHARGE_SHOCK;
    public static final ForgeConfigSpec.DoubleValue ROUT_CONTAGION_SCALE;
    public static final ForgeConfigSpec.IntValue INSPECTION_MINIMUM_FOOD;
    public static final ForgeConfigSpec.BooleanValue NATIVE_FORMATION_RUNTIME;
    public static final ForgeConfigSpec.BooleanValue RUNTIME_BRAIN;
    public static final ForgeConfigSpec.BooleanValue GOAL_SUPPRESSION;
    public static final ForgeConfigSpec.BooleanValue AI_SCHEDULER;
    public static final ForgeConfigSpec.BooleanValue LOCAL_STEERING;
    public static final ForgeConfigSpec.BooleanValue TACTICAL_NAVIGATION;
    public static final ForgeConfigSpec.BooleanValue PROJECTILE_AWARENESS;
    public static final ForgeConfigSpec.IntValue FORMATION_PATHS_PER_TICK;
    public static final ForgeConfigSpec.IntValue AGENT_PATHS_PER_TICK;
    public static final ForgeConfigSpec.BooleanValue CAVALRY_STUCK_RECOVERY;
    public static final ForgeConfigSpec.IntValue CAVALRY_STUCK_RECOVERY_DELAY_SECONDS;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_STUCK_RECOVERY_MIN_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_STUCK_RECOVERY_MAX_DISTANCE;
    public static final ForgeConfigSpec.BooleanValue FORMATION_ORDER_WATCHDOG;
    public static final ForgeConfigSpec.IntValue FORMATION_STALL_RECOVERY_TICKS;
    public static final ForgeConfigSpec.DoubleValue FORMATION_STALL_NUDGE_STEP;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_FORMATION_SPEED;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_HASTY_SPEED;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_COMBAT_SPEED_MULTIPLIER;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_CHARGE_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_CHARGE_RUNUP;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_FULL_CHARGE_SPEED;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_MELEE_SHOCK;
    public static final ForgeConfigSpec.DoubleValue CAVALRY_RANGED_SHOCK;
    public static final ForgeConfigSpec SERVER;
    public static final ForgeConfigSpec.DoubleValue ARROW_LIGHT_ARMOR_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue JAVELIN_LIGHT_ARMOR_DAMAGE;
    public static final ForgeConfigSpec.BooleanValue ENCUMBRANCE_ENABLED;
    public static final ForgeConfigSpec.DoubleValue ENCUMBRANCE_FOOT_CAPACITY;
    public static final ForgeConfigSpec.DoubleValue ENCUMBRANCE_RANGED_CAPACITY;
    public static final ForgeConfigSpec.DoubleValue ENCUMBRANCE_MOUNTED_BONUS;
    public static final ForgeConfigSpec.DoubleValue ENCUMBRANCE_MAX_SPEED_PENALTY;
    public static final ForgeConfigSpec.DoubleValue ENCUMBRANCE_FATIGUE_SCALE;

    static {
        BUILDER.push("permissions");
        WHITELIST_MODE = BUILDER
                .comment("When true, only players listed in whitelist may open or use Recruits: RTS Camera.")
                .define("whitelistMode", false);
        WHITELIST = BUILDER
                .comment(
                        "Players allowed to use RTS Camera while whitelistMode=true.",
                        "Entries may be UUIDs or current player names. UUIDs are recommended for permanent server lists."
                )
                .defineList("whitelist", List.of(), value -> value instanceof String && !((String) value).isBlank());
        OPS_BYPASS_WHITELIST = BUILDER
                .comment("Allow permission-level 2+ operators even when they are not in the whitelist.")
                .define("opsBypassWhitelist", true);
        BUILDER.pop();

        BUILDER.push("networkSafety");
        MAX_ORDERS_PER_SECOND = BUILDER
                .comment("Maximum ordinary RTS command packets accepted from one player per second.")
                .defineInRange("maxOrdersPerSecond", 24, 4, 100);
        MAX_CUSTOM_ORDERS_PER_SECOND = BUILDER
                .comment("Maximum freehand/custom formation packets accepted from one player per second.")
                .defineInRange("maxCustomOrdersPerSecond", 4, 1, 20);
        MAX_CUSTOM_STROKE_POINTS = BUILDER
                .comment("Hard server-side cap on points in one custom formation stroke.")
                .defineInRange("maxCustomStrokePoints", 160, 16, 512);
        MAX_ROUTE_WAYPOINTS = BUILDER
                .comment("Maximum waypoints accepted in one committed multi-stage route.")
                .defineInRange("maxRouteWaypoints", 16, 2, 32);
        MAX_GROUPS_PER_ORDER = BUILDER
                .comment("Maximum selected Recruits groups resolved by one RTS order. Large private-server battles need more than the old hardcoded 16.")
                .defineInRange("maxGroupsPerOrder", 128, 16, 256);
        MAX_RECRUITS_PER_ORDER = BUILDER
                .comment("Maximum loaded owned recruits resolved by one RTS order. If reached, the order is rejected rather than silently truncating the army.")
                .defineInRange("maxRecruitsPerOrder", 8192, 512, 16384);
        BUILDER.pop();


        // 0.25.0: the former [formationDoctrine] section was removed. Named formations no
        // longer grant flat bonuses; Forge drops the stale key from existing files on load and
        // keeps every other administrator value.
        BUILDER.push("regiments");
        // 0.27.0: passive "trainingEnabled"/"trainingRateScale" were removed. Soldiers train
        // only in an explicit drill session; the new keys cannot be re-enabled by an old file.
        DRILL_ENABLED = BUILDER.comment("Allow drill sessions. Ordinary drill and rest are started only by the training provider (Settlements); without it, no ordinary training exists. Nothing trains passively.")
                .define("drillEnabled", true);
        TRAINING_RATE_SCALE = BUILDER.comment("Provisional multiplier on drill training speed. 1.0 = an ordinary officer brings fresh men about halfway to their fully relevant ceiling in roughly 90 minutes of valid drill.")
                .defineInRange("drillTrainingRateScale", 1.0D, 0.0D, 10.0D);
        DRILL_HUNGER_PER_MINUTE = BUILDER.comment("Native Recruit hunger spent per participant per minute of valid drill. The native eating goal then consumes real carried food; that is the single food cost.")
                .defineInRange("drillHungerPerMinute", 1.5D, 0.0D, 20.0D);
        DRILL_EXHAUSTION_PER_MINUTE = BUILDER.comment("Exhaustion added per participant per minute of active drill (before Endurance).")
                .defineInRange("drillExhaustionPerMinute", 9.0D, 0.0D, 60.0D);
        DRILL_MAX_EXHAUSTION = BUILDER.comment("Drill pauses (no accrual) while average exhaustion is above this; men rest and resume.")
                .defineInRange("drillMaxExhaustion", 70.0D, 20.0D, 95.0D);
        DRILL_OFFICER_EXPERTISE_SHARE = BUILDER.comment("Fraction of the former passive officer service rate earned while leading a valid drill. Drill builds officer mastery much more slowly than troop basics.")
                .defineInRange("drillOfficerExpertiseShare", 0.35D, 0.0D, 2.0D);
        OFFICER_EXPERTISE_RATE_SCALE = BUILDER.comment("Provisional multiplier on how fast officers gain personal expertise from valid drill and genuine battle command.")
                .defineInRange("officerExpertiseRateScale", 1.0D, 0.0D, 10.0D);
        COMMAND_RANGE = BUILDER.comment("Blocks within which a living, eligible assigned officer contributes his temporary command bonus to his own regiment's soldiers.")
                .defineInRange("commandRange", 32.0D, 4.0D, 96.0D);
        COMMAND_CONTRIBUTION_SCALE = BUILDER.comment("Provisional multiplier on the officer's temporary command contribution to capabilities. 0 disables it.")
                .defineInRange("commandContributionScale", 1.0D, 0.0D, 2.0D);
        AUTO_ASSIGN_OFFICERS = BUILDER.comment("When a regiment has no officer, assign a Commander Recruit already serving in it (owned by the same player, not training another regiment).")
                .define("autoAssignOfficers", true);
        FOOT_CHARGE_DAMAGE = BUILDER.comment("Provisional flat impact scale for a full-momentum infantry charge contact, before armour. Mounted charges use cavalry.maxChargeBonusDamage.")
                .defineInRange("footChargeImpactDamage", 4.0D, 0.0D, 30.0D);
        FOOT_CHARGE_SHOCK = BUILDER.comment("Provisional grouped morale shock from a full-momentum infantry charge into an unbraced, ordered line (before Resolve).")
                .defineInRange("footChargeMoraleShock", 8.0D, 0.0D, 60.0D);
        ROUT_CONTAGION_SCALE = BUILDER.comment("Multiplier on the morale shock nearby friendly or allied regiments feel when a regiment breaks. Local only (32 blocks); 0 disables.")
                .defineInRange("routContagionScale", 1.0D, 0.0D, 3.0D);
        INSPECTION_MINIMUM_FOOD = BUILDER.comment("Display only: carried food items below which the individual inspection overlay marks a recruit's food supply red. Changes no food capacity, consumption or encumbrance.")
                .defineInRange("inspectionMinimumFood", 8, 1, 64);
        BUILDER.pop();

        BUILDER.push("morale");
        FIELD_RECOVERY_DELAY_SECONDS = BUILDER.comment("Seconds of continuous verified safety (no threat, contact, damage or pursuit) before idle survivors begin to recover confidence in the field.")
                .defineInRange("fieldRecoveryDelaySeconds", 60.0D, 10.0D, 1800.0D);
        FIELD_RECOVERY_CEILING = BUILDER.comment("Field recovery never raises morale above this. Soldiers already above it are not lowered.")
                .defineInRange("fieldRecoveryCeiling", 62.0D, 0.0D, 100.0D);
        FIELD_RECOVERY_RATE = BUILDER.comment("Field recovery in morale points per second once eligible.")
                .defineInRange("fieldRecoveryPerSecond", 0.15D, 0.0D, 1.0D);
        REST_RECOVERY_CEILING = BUILDER.comment("Morale a deliberate rest session at an authorized camp or settlement can restore.")
                .defineInRange("restRecoveryCeiling", 90.0D, 0.0D, 100.0D);
        REST_RECOVERY_RATE = BUILDER.comment("Rest recovery in morale points per second while a valid rest session is active and safe.")
                .defineInRange("restRecoveryPerSecond", 0.5D, 0.0D, 2.0D);
        BATTLE_END_SAFE_SECONDS = BUILDER.comment("Seconds of continuous verified safety after which a regiment's battle record (committed strength, losses) closes. Lulls shorter than this do not reset a battle.")
                .defineInRange("battleEndSafeSeconds", 120.0D, 20.0D, 1800.0D);
        PRESSURE_SCALE = BUILDER.comment("Multiplier on contextual battlefield pressure (odds, exposed flanks, isolation, disorder, exhaustion, fire). 0 disables pressure.")
                .defineInRange("pressureScale", 1.0D, 0.0D, 3.0D);
        CASUALTY_SHOCK_SCALE = BUILDER.comment("Multiplier on the casualty curve F(p) = 100p + 160p^2 and its rapid-loss premium.")
                .defineInRange("casualtyShockScale", 1.0D, 0.0D, 3.0D);
        RALLY_SAFE_SECONDS = BUILDER.comment("Continuous seconds a routed or withdrawing body must be safe (no threat near survivors or the rally point, no damage, no pursuit) before it may rally.")
                .defineInRange("rallySafeSeconds", 8.0D, 2.0D, 60.0D);
        THREAT_RADIUS = BUILDER.comment("Blocks around a regiment in which a hostile, able combatant counts as a threat for safety, recovery and drill checks.")
                .defineInRange("threatRadius", 24.0D, 8.0D, 64.0D);
        BUILDER.pop();

        BUILDER.push("tacticalRuntime");
        NATIVE_FORMATION_RUNTIME = BUILDER
                .comment("Use the built-in slot, route, and formation movement controller.")
                .define("nativeFormationRuntime", true);
        RUNTIME_BRAIN = BUILDER
                .comment("Maintain transient orthogonal recruit runtime state and dirty flags.")
                .define("runtimeBrain", true);
        GOAL_SUPPRESSION = BUILDER
                .comment("Gate native utility movement goals while the RTS formation runtime owns movement.")
                .define("goalSuppression", true);
        AI_SCHEDULER = BUILDER
                .comment("Budget formation and individual recovery route calculations across server ticks.")
                .define("aiScheduler", true);
        LOCAL_STEERING = BUILDER
                .comment("Use damped slot steering and spatial-grid friendly separation before requesting recovery paths.")
                .define("localSteering", true);
        TACTICAL_NAVIGATION = BUILDER
                .comment("Use collision-shape-aware tactical routes with stair, ladder, and hole handling.")
                .define("tacticalNavigation", true);
        PROJECTILE_AWARENESS = BUILDER
                .comment("Wake a formation and raise available shields when hostile projectiles enter its corridor or hit a member.")
                .define("projectileAwareness", true);
        FORMATION_PATHS_PER_TICK = BUILDER
                .comment("Minimum new shared formation routes calculated per server tick; scales up automatically with the backlog under the 8 ms tick budget.")
                .defineInRange("formationPathsPerTick", 6, 1, 64);
        AGENT_PATHS_PER_TICK = BUILDER
                .comment("Minimum local recruit recovery routes calculated per server tick; scales up automatically with the backlog under the 8 ms tick budget.")
                .defineInRange("agentPathsPerTick", 24, 1, 256);
        BUILDER.pop();

        BUILDER.push("formationRecovery");
        CAVALRY_STUCK_RECOVERY = BUILDER
                .comment(
                        "Allow mounted recruits that fail to converge on a formation slot for a long time to request a fresh tactical route.",
                        "Recovery never teleports the mount and must still find a collision-safe path."
                )
                .define("cavalryStuckRecovery", true);
        CAVALRY_STUCK_RECOVERY_DELAY_SECONDS = BUILDER
                .comment("Seconds a cavalry unit may fail to make meaningful progress toward its current formation slot before recovery is considered.")
                .defineInRange("cavalryStuckRecoveryDelaySeconds", 12, 4, 60);
        CAVALRY_STUCK_RECOVERY_MIN_DISTANCE = BUILDER
                .comment("Minimum slot error in blocks before stuck recovery is relevant.")
                .defineInRange("cavalryStuckRecoveryMinDistance", 3.0D, 1.5D, 8.0D);
        CAVALRY_STUCK_RECOVERY_MAX_DISTANCE = BUILDER
                .comment("Legacy compatibility value retained for existing server configs. Tactical recovery never snaps or teleports cavalry.")
                .defineInRange("cavalryStuckRecoveryMaxDistance", 12.0D, 4.0D, 24.0D);
        FORMATION_ORDER_WATCHDOG = BUILDER
                .comment("Keep an explicit RTS move/reform authoritative while the formation runtime is stalled by combat or cohesion, and repair long stalls conservatively.")
                .define("formationOrderWatchdog", true);
        FORMATION_STALL_RECOVERY_TICKS = BUILDER
                .comment("Ticks without meaningful formation-centre progress before the RTS watchdog begins a conservative centre nudge.")
                .defineInRange("formationStallRecoveryTicks", 20, 8, 100);
        FORMATION_STALL_NUDGE_STEP = BUILDER
                .comment("Maximum extra blocks/tick used only while a commanded formation is genuinely stalled. This is not applied during ordinary progress.")
                .defineInRange("formationStallNudgeStep", 0.08D, 0.02D, 0.18D);
        BUILDER.pop();

        BUILDER.push("cavalry");
        CAVALRY_FORMATION_SPEED = BUILDER.comment("Mounted formation travel target in blocks/tick. Foot formations use about 0.2. Terrain, cohesion and mount armor can reduce actual pace.")
                .defineInRange("formationSpeed", 0.50D, 0.25D, 1.0D);
        CAVALRY_HASTY_SPEED = BUILDER.comment("Mounted Hasty Move target in blocks/tick. 0.72 is 14.4 blocks/second before terrain and armor penalties.")
                .defineInRange("hastySpeed", 0.72D, 0.30D, 1.2D);
        CAVALRY_COMBAT_SPEED_MULTIPLIER = BUILDER.comment("Temporary mounted-only movement multiplier during native combat/follow movement. Runtime is capped at 1.25 and removes it when the recruit dismounts.")
                .defineInRange("combatSpeedMultiplier", 1.25D, 1.0D, 1.25D);
        CAVALRY_CHARGE_DAMAGE = BUILDER.comment("Maximum extra damage on a full-speed, full-run-up cavalry impact, before normal armor and damage mitigation. Later contacts spend momentum. Zero disables impact damage.")
                .defineInRange("maxChargeBonusDamage", 48.0D, 0.0D, 120.0D);
        CAVALRY_CHARGE_RUNUP = BUILDER.comment("Uninterrupted advance distance required for full charge momentum.")
                .defineInRange("fullChargeRunupBlocks", 22.0D, 8.0D, 60.0D);
        CAVALRY_FULL_CHARGE_SPEED = BUILDER.comment("Measured horizontal blocks/tick required for full charge damage. Teleports, falls and sharp turns do not build momentum.")
                .defineInRange("fullChargeSpeed", 0.72D, 0.40D, 1.2D);
        CAVALRY_MELEE_SHOCK = BUILDER.comment("Maximum immediate group morale loss from a cavalry impact against foot melee. Shock from one charge is aggregated over a short contact episode per defending regiment, scaled by the attacking frontage that really struck.")
                .defineInRange("meleeChargeMoraleShock", 14.0D, 0.0D, 100.0D);
        CAVALRY_RANGED_SHOCK = BUILDER.comment("Maximum cavalry charge morale shock against dismounted ranged troops.")
                .defineInRange("rangedChargeMoraleShock", 30.0D, 0.0D, 100.0D);
        // 0.27.0: meleeMoralePressurePerSecond / rangedMoralePressurePerSecond were removed.
        // Cavalry threat is part of the unified contextual pressure sampler.
        BUILDER.pop();

        BUILDER.push("projectiles");
        ARROW_LIGHT_ARMOR_DAMAGE = BUILDER.comment("Recruit arrows vs unarmored recruits; scales down to 1x at 20 armor. Vanilla mitigation follows. 1 disables the bonus.")
                .defineInRange("arrowLightArmorDamageMultiplier", 2.0D, 1.0D, 5.0D);
        JAVELIN_LIGHT_ARMOR_DAMAGE = BUILDER.comment("Commander thrown weapons vs unarmored recruits, fading to 1x at 20 armor.")
                .defineInRange("javelinLightArmorDamageMultiplier", 1.6D, 1.0D, 5.0D);
        BUILDER.pop();

        BUILDER.push("encumbrance");
        ENCUMBRANCE_ENABLED = BUILDER.comment("Apply full-inventory weight to recruit speed and fatigue.")
                .define("enabled", true);
        ENCUMBRANCE_FOOT_CAPACITY = BUILDER.comment("Base carrying capacity for ordinary recruits.")
                .defineInRange("footCapacity", 36.0D, 10.0D, 100.0D);
        ENCUMBRANCE_RANGED_CAPACITY = BUILDER.comment("Lower base capacity for bowmen, crossbowmen and nomads, encouraging light secondary weapons.")
                .defineInRange("rangedCapacity", 30.0D, 10.0D, 100.0D);
        ENCUMBRANCE_MOUNTED_BONUS = BUILDER.comment("Capacity added while a recruit rides a living mount.")
                .defineInRange("mountedCapacityBonus", 14.0D, 0.0D, 100.0D);
        ENCUMBRANCE_MAX_SPEED_PENALTY = BUILDER.comment("Maximum movement-speed reduction from inventory weight.")
                .defineInRange("maximumSpeedPenalty", 0.48D, 0.0D, 0.80D);
        ENCUMBRANCE_FATIGUE_SCALE = BUILDER.comment("Additional fatigue gain per point of load ratio above the comfortable threshold.")
                .defineInRange("fatigueScale", 1.35D, 0.0D, 4.0D);
        BUILDER.pop();
        BUILDER.push("communication");
        COMMUNICATION_ENABLED = BUILDER
                .comment("Battlefield orders and officer reports take time to travel between the commander's body and the regiment.",
                        "false restores immediate execution.")
                .define("enabled", true);
        COMMUNICATION_MIN_SECONDS = BUILDER.comment("Minimum transmission time of any order or report.")
                .defineInRange("minTransmissionSeconds", 0.4D, 0.0D, 3.0D);
        COMMUNICATION_BLOCKS_PER_SECOND = BUILDER.comment("Distance a message covers per second (from the commander's physical body, never the camera).")
                .defineInRange("blocksPerSecond", 24.0D, 5.0D, 200.0D);
        COMMUNICATION_MAX_SECONDS = BUILDER.comment("Upper bound of one transmission inside the legitimate command range.")
                .defineInRange("maxTransmissionSeconds", 11.0D, 1.0D, 30.0D);
        REACTION_SCALE = BUILDER.comment("Scale of the regiment's reaction time after it received an order (Discipline and officer presence set the base).")
                .defineInRange("reactionScale", 1.0D, 0.0D, 3.0D);
        BUILDER.pop();

        BUILDER.push("officerWithdrawal");
        OFFICER_WITHDRAWAL_ENABLED = BUILDER
                .comment("An assigned, present officer may order one withdrawal per battle in a genuinely desperate, sustained crisis.")
                .define("enabled", true);
        OFFICER_WITHDRAWAL_MORALE_BAND = BUILDER.comment("Morale band above the rout line in which the decision can be considered.")
                .defineInRange("moraleBandAboveRout", 12.0D, 2.0D, 15.0D);
        OFFICER_WITHDRAWAL_CONFIRM_SECONDS = BUILDER.comment("Continuous seconds every condition must hold before the officer withdraws.")
                .defineInRange("confirmSeconds", 8, 4, 30);
        OFFICER_WITHDRAWAL_MIN_LOSS_FRACTION = BUILDER.comment("Verified battle losses (fraction of committed strength) required as evidence of severe danger.")
                .defineInRange("minLossFraction", 0.20D, 0.05D, 0.80D);
        BUILDER.pop();

        BUILDER.push("specializedFormations");
        SPEAR_HEDGE_MAJORITY = BUILDER.comment("Share of a regiment's combat infantry that must carry a spear or pike for Spear Hedge.")
                .defineInRange("spearHedgeMajority", 0.70D, 0.50D, 1.00D);
        DISCIPLINE_IRREGULARITY = BUILDER.comment("Low-Discipline regiments stand in visibly irregular ranks (stable per soldier).")
                .define("disciplineIrregularity", true);
        BUILDER.pop();

        SERVER = BUILDER.build();
    }

    private RTSServerConfig() {
    }
}
