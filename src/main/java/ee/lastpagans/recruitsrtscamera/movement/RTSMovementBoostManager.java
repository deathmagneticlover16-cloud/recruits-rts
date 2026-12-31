package ee.lastpagans.recruitsrtscamera.movement;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.HorsemanEntity;
import com.talhanation.recruits.entities.NomadEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.formation.FormationRuntime;
import ee.lastpagans.recruitsrtscamera.compat.SmallShipsCompat;
import ee.lastpagans.recruitsrtscamera.formation.FormationService;
import ee.lastpagans.recruitsrtscamera.formation.NativeFormationController;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * RTS movement pacing.
 *
 * The native formation runtime advances its shared route anchor at a base pace of 0.2
 * blocks/tick while members use ordinary movement controls. This class adjusts the anchor,
 * navigation speed, and temporary movement attributes for cavalry, Hasty Move, and Slow March.
 *
 * No permanent entity attributes are changed. Hasty movement remains formation-
 * preserving and keeps deterministic +/-6% individual pace variation through navigation
 * and movement attributes. It never teleports or adds raw entity movement.
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RTSMovementBoostManager {
    private static final double REGULAR_INFANTRY_NAV_SPEED = 1.17D;
    private static final double REGULAR_CAVALRY_NAV_SPEED = 1.50D;
    private static final double REGULAR_CAVALRY_MOUNT_MULTIPLIER = 0.25D;
    /** Vanilla player's measured sprint ground speed (5.612 blocks/second). */
    private static final double PLAYER_SPRINT_BLOCKS_PER_TICK = 0.2806D;
    private static final double HASTY_CAVALRY_NAV_SPEED = 1.62D;
    private static final double HASTY_CAVALRY_MOUNT_MULTIPLIER = 0.25D;
    private static final double MAX_CAVALRY_MOUNT_ATTRIBUTE_BONUS = 0.25D;
    private static final double RUN_SPEED_SCALE = 0.85D;

    private static final double HASTY_VARIATION = 0.06D;
    private static final double SLOW_MARCH_FACTOR = 0.55D;
    private static final double SLOW_MARCH_INFANTRY_NAV_SPEED = 1.02D;
    private static final double SLOW_MARCH_CAVALRY_NAV_SPEED = 0.68D;
    private static final double SLOW_MARCH_ATTRIBUTE_MULTIPLIER = -0.22D;
    private static final double CAVALRY_GROUP_RATIO = 0.70D;
    private static final int MAX_FORMATION_TICKS = 20 * 55;
    private static final int MAX_HASTY_TICKS = 20 * 50;
    private static final int MAX_SLOW_MARCH_TICKS = 20 * 70;
    private static final int MAX_ROTATION_TICKS = 20 * 20;
    private static final double ARRIVAL_DISTANCE_SQ = 1.25D * 1.25D;
    private static final UUID ARMOR_WEIGHT_MODIFIER_ID = UUID.fromString("8d6f7c24-4fe2-4dc7-a36e-79dd83f5fb31");
    private static final int FORCED_ORDER_MAX_TICKS = 20 * 70;
    private static final int FORCED_ORDER_REPAIR_COOLDOWN = 60;
    private static final double FORCED_ORDER_ARRIVAL_DISTANCE = 0.45D;
    private static final double GROUP_ACCELERATION_PER_TICK = 0.015D;

    private static final Map<UUID, BoostState> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<UUID, GroupBoostState> ACTIVE_GROUPS = new ConcurrentHashMap<>();
    private static final Map<UUID, RotationState> ACTIVE_ROTATIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, ForcedOrderState> ACTIVE_ORDERS = new ConcurrentHashMap<>();

    private RTSMovementBoostManager() {
    }

    /** Track mounted members and, when appropriate, the native formation runtime group centre. */
    public static int registerFormationMove(ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (recruits == null) {
            return 0;
        }
        clearRotationState(groupId, recruits);
        int cavalry = 0;
        int alive = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) {
                continue;
            }
            alive++;
            if (isCavalry(recruit)) {
                cavalry++;
                replaceState(recruit, groupId, Mode.FORMATION_CAVALRY, MAX_FORMATION_TICKS, 1.0D);
            } else {
                // Track ordinary infantry so order lifetime, external speed modifiers,
                // and recovery bookkeeping use the same formation movement window.
                replaceState(recruit, groupId, Mode.FORMATION_INFANTRY, MAX_FORMATION_TICKS, 1.0D);
            }
        }
        if (groupId != null && alive > 0) {
            registerGroup(
                    groupId,
                    cavalry / (double) alive >= CAVALRY_GROUP_RATIO
                            ? GroupMode.FORMATION_CAVALRY
                            : GroupMode.FORMATION_INFANTRY,
                    MAX_FORMATION_TICKS,
                    recruits
            );
        }
        registerForcedOrder(sender, groupId, recruits);
        return cavalry;
    }

    /** Backward-compatible helper for callers that do not have a player/group id. */
    public static int registerFormationMove(UUID groupId, List<AbstractRecruitEntity> recruits) {
        return registerFormationMove(null, groupId, recruits);
    }

    public static int registerFormationMove(List<AbstractRecruitEntity> recruits) {
        return registerFormationMove(null, null, recruits);
    }

    /**
     * Slow March is an explicit orderly movement pace. Unlike Formation Doctrine's passive
     * modifiers, this is an order-level pace: both the shared route anchor and normal member
     * movement controls advance more slowly.
     */
    public static void registerSlowMove(ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (recruits == null || recruits.isEmpty()) {
            return;
        }
        clearRotationState(groupId, recruits);
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) {
                continue;
            }
            replaceState(recruit, groupId, Mode.SLOW_MARCH, MAX_SLOW_MARCH_TICKS, 1.0D);
        }
        if (groupId != null) {
            registerGroup(groupId, GroupMode.SLOW_MARCH, MAX_SLOW_MARCH_TICKS, recruits);
        }
        registerForcedOrder(sender, groupId, recruits);
    }

    /**
     * Rotation/reorientation remains authoritative until the runtime reports the reassigned
     * slots settled; ordinary movement controls perform the wheel without position rewinds.
     */
    public static void registerRotationMove(ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (recruits == null || recruits.isEmpty()) {
            return;
        }
        if (groupId != null) {
            // A pivot should be orderly even for cavalry; do not let the normal cavalry centre
            // accelerator fight the rotation pacing pass.
            ACTIVE_GROUPS.remove(groupId);
        }
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) {
                continue;
            }
            UUID id = recruit.getUUID();
            BoostState oldBoost = ACTIVE.remove(id);
            if (oldBoost != null) {
                cleanup(oldBoost);
            }
            ACTIVE_ROTATIONS.put(id, new RotationState(recruit, groupId, MAX_ROTATION_TICKS));
        }
        registerForcedOrder(sender, groupId, recruits);
    }

    /**
     * Hasty movement keeps every recruit assigned to its formation slot while allowing
     * a slightly quicker formation centre and small stable per-recruit pace differences.
     */
    public static int registerHastyMove(ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (recruits == null) {
            return 0;
        }
        clearRotationState(groupId, recruits);
        int cavalry = 0;
        int alive = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) {
                continue;
            }
            alive++;
            boolean mounted = isCavalry(recruit);
            if (mounted) {
                cavalry++;
            }
            replaceState(
                    recruit,
                    groupId,
                    mounted ? Mode.HASTY_CAVALRY : Mode.HASTY_INFANTRY,
                    MAX_HASTY_TICKS,
                    hastyRunnerFactor(recruit.getUUID())
            );
        }
        if (groupId != null && alive > 0) {
            boolean cavalryGroup = cavalry / (double) alive >= CAVALRY_GROUP_RATIO;
            registerGroup(
                    groupId,
                    cavalryGroup ? GroupMode.HASTY_CAVALRY : GroupMode.HASTY_INFANTRY,
                    MAX_HASTY_TICKS,
                    recruits
            );
        }
        registerForcedOrder(sender, groupId, recruits);
        return cavalry;
    }

    public static int registerHastyMove(UUID groupId, List<AbstractRecruitEntity> recruits) {
        return registerHastyMove(null, groupId, recruits);
    }

    public static int registerHastyMove(List<AbstractRecruitEntity> recruits) {
        return registerHastyMove(null, null, recruits);
    }

    private static void clearRotationState(UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (recruits == null) {
            return;
        }
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit != null) {
                ACTIVE_ROTATIONS.remove(recruit.getUUID());
            }
        }
    }

    private static void registerGroup(UUID groupId, GroupMode mode, int ticks, List<AbstractRecruitEntity> recruits) {
        Vec3 center = FormationRuntime.formationCenter(groupId);
        if (center != null) {
            GroupBoostState previous = ACTIVE_GROUPS.get(groupId);
            GroupBoostState replacement = new GroupBoostState(
                    mode, ticks, center, averageArmorWeightScale(recruits));
            if (previous != null) {
                // Pace changes are changes to the same moving body, not new movement
                // orders. Carry its current anchor speed through Walk <-> Run so the
                // entire slot stencil cannot jump forward in one server tick.
                replacement.currentStep = previous.currentStep;
                replacement.movingTicks = previous.movingTicks;
            }
            ACTIVE_GROUPS.put(groupId, replacement);
        }
    }

    /**
     * Explicit RTS movement temporarily outranks ordinary combat acquisition.  This state is
     * intentionally short lived and is cleared by HALT/ATTACK; the recruit's underlying
     * Neutral/Aggressive stance is never changed.
     */
    private static void registerForcedOrder(ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits) {
        if (sender == null || groupId == null || recruits == null || recruits.isEmpty()) {
            return;
        }
        Vec3 center = FormationRuntime.formationCenter(groupId);
        if (center == null) {
            center = averageControlledPosition(recruits);
        }
        Vec3 destination = FormationRuntime.formationDestination(groupId);
        if (destination == null) {
            destination = averageCommandDestination(recruits);
        }
        if (center == null || destination == null) {
            return;
        }
        ACTIVE_ORDERS.put(groupId, new ForcedOrderState(
                sender, groupId, List.copyOf(recruits), destination, center, FORCED_ORDER_MAX_TICKS
        ));
    }

    /** Stop forced movement/recovery state when a group is halted or explicitly sent to attack. */
    public static void cancelForcedOrders(Collection<UUID> groupIds) {
        if (groupIds == null) {
            return;
        }
        for (UUID groupId : groupIds) {
            if (groupId != null) {
                ACTIVE_ORDERS.remove(groupId);
                ACTIVE_GROUPS.remove(groupId);
                for (Map.Entry<UUID, BoostState> entry : List.copyOf(ACTIVE.entrySet())) {
                    if (groupId.equals(entry.getValue().groupId)) stop(entry.getKey(), entry.getValue());
                }
                ACTIVE_ROTATIONS.entrySet().removeIf(entry -> groupId.equals(entry.getValue().groupId));
            }
        }
    }

    private static void replaceState(
            AbstractRecruitEntity recruit,
            UUID groupId,
            Mode mode,
            int ticks,
            double runnerFactor
    ) {
        UUID id = recruit.getUUID();
        BoostState old = ACTIVE.remove(id);
        if (old != null) {
            cleanup(old);
        }
        ACTIVE.put(id, new BoostState(recruit, groupId, mode, ticks, runnerFactor, modifierIdFor(id)));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }

        applyRotationDamping();

        if (!ACTIVE.isEmpty()) {
            for (Map.Entry<UUID, BoostState> entry : List.copyOf(ACTIVE.entrySet())) {
                BoostState state = entry.getValue();
                AbstractRecruitEntity recruit = state.recruit;
                if (recruit == null || !recruit.isAlive() || recruit.isRemoved() || --state.remainingTicks <= 0) {
                    stop(entry.getKey(), state);
                    continue;
                }

                if (!isStillMoving(recruit)) {
                    stop(entry.getKey(), state);
                    continue;
                }

                double navigationSpeed;
                double mountAttributeAmount = 0.0D;
                double selfAttributeAmount = 0.0D;
                switch (state.mode) {
                    case FORMATION_INFANTRY -> navigationSpeed = REGULAR_INFANTRY_NAV_SPEED;
                    case FORMATION_CAVALRY -> {
                        navigationSpeed = REGULAR_CAVALRY_NAV_SPEED;
                        mountAttributeAmount = REGULAR_CAVALRY_MOUNT_MULTIPLIER;
                    }
                    case HASTY_INFANTRY -> {
                        // Match an unencumbered vanilla player's sprint baseline. Armor
                        // Weight, RTS inventory encumbrance and fatigue remain independent
                        // MULTIPLY_TOTAL modifiers and therefore reduce this naturally.
                        navigationSpeed = 1.0D;
                        selfAttributeAmount = playerSprintModifier(recruit);
                    }
                    case HASTY_CAVALRY -> {
                        navigationSpeed = HASTY_CAVALRY_NAV_SPEED * RUN_SPEED_SCALE * state.runnerFactor;
                        mountAttributeAmount = (1.0D + HASTY_CAVALRY_MOUNT_MULTIPLIER
                                + (state.runnerFactor - 1.0D)) * RUN_SPEED_SCALE - 1.0D;
                    }
                    case SLOW_MARCH -> {
                        if (isCavalry(recruit)) {
                            navigationSpeed = SLOW_MARCH_CAVALRY_NAV_SPEED;
                            mountAttributeAmount = SLOW_MARCH_ATTRIBUTE_MULTIPLIER;
                        } else {
                            navigationSpeed = SLOW_MARCH_INFANTRY_NAV_SPEED;
                            selfAttributeAmount = SLOW_MARCH_ATTRIBUTE_MULTIPLIER;
                        }
                    }
                    default -> navigationSpeed = 1.0D;
                }
                if (isCavalry(recruit)) {
                    double chargeAcceleration = ee.lastpagans.recruitsrtscamera.battle.ChargeManager.speedFactor(recruit);
                    navigationSpeed *= chargeAcceleration;
                    mountAttributeAmount = Math.min(MAX_CAVALRY_MOUNT_ATTRIBUTE_BONUS,
                            (1.0D + mountAttributeAmount) * chargeAcceleration - 1.0D);
                }
                applySpeed(state, navigationSpeed, selfAttributeAmount, mountAttributeAmount);
                if (state.mode == Mode.FORMATION_CAVALRY || state.mode == Mode.HASTY_CAVALRY
                        || (state.mode == Mode.SLOW_MARCH && isCavalry(recruit))) {
                    maybeRecoverStuckCavalry(state);
                }
            }
        }

        processForcedOrders();

        // Pace is consumed by NativeFormationController before it calculates moving slots.
        // Keep only lifecycle bookkeeping here; post-tick centre rewrites caused the whole
        // formation to chase one point and snap back on the next tick.
        if (!ACTIVE_GROUPS.isEmpty()) {
            for (Map.Entry<UUID, GroupBoostState> entry : List.copyOf(ACTIVE_GROUPS.entrySet())) {
                UUID groupId = entry.getKey();
                GroupBoostState state = entry.getValue();
                if (--state.remainingTicks <= 0) {
                    ACTIVE_GROUPS.remove(groupId, state);
                    continue;
                }
                Vec3 current = FormationRuntime.formationCenter(groupId);
                if (current == null) {
                    ACTIVE_GROUPS.remove(groupId, state);
                    continue;
                }
                if ((state.mode == GroupMode.FORMATION_CAVALRY || state.mode == GroupMode.HASTY_CAVALRY)
                        && horizontalDistance(current, state.lastCenter) > 0.035D
                        && "CAVALRY_WEDGE".equals(FormationRuntime.currentShape(groupId))) {
                    state.movingTicks = Math.min(20 * 20, state.movingTicks + 1);
                } else {
                    state.movingTicks = Math.max(0, state.movingTicks - 2);
                }
                state.lastCenter = current;
            }
        }
    }

    private static void applyRotationDamping() {
        if (ACTIVE_ROTATIONS.isEmpty()) {
            return;
        }

        for (Map.Entry<UUID, RotationState> entry : List.copyOf(ACTIVE_ROTATIONS.entrySet())) {
            RotationState state = entry.getValue();
            AbstractRecruitEntity recruit = state.recruit;
            if (recruit == null || !recruit.isAlive() || recruit.isRemoved() || --state.remainingTicks <= 0) {
                ACTIVE_ROTATIONS.remove(entry.getKey(), state);
                continue;
            }

            boolean locked = FormationRuntime.isFormationMemberLocked(state.groupId, recruit.getUUID());
            if (locked || !isStillMoving(recruit)) {
                state.stationaryTicks++;
            } else {
                state.stationaryTicks = 0;
            }

            // Keep the rotation state alive until native formation runtime has actually settled.
            // Locked final placement is deliberately left exact and is never rewound.
            if (state.stationaryTicks >= 8 && !isStillMoving(recruit)) {
                ACTIVE_ROTATIONS.remove(entry.getKey(), state);
            }
        }

    }

    private static Entity controlledEntity(AbstractRecruitEntity recruit) {
        return recruit != null && recruit.getVehicle() != null ? recruit.getVehicle() : recruit;
    }

    private static boolean isStillMoving(AbstractRecruitEntity recruit) {
        Vec3 hold = recruit.getHoldPos();
        if (recruit.getShouldHoldPos() && hold != null) {
            EntityPosition position = controlledPosition(recruit);
            double dx = position.x - hold.x;
            double dz = position.z - hold.z;
            return dx * dx + dz * dz > ARRIVAL_DISTANCE_SQ || !position.navigationDone;
        }
        if (recruit.getShouldMovePos() && recruit.getMovePos() != null && !recruit.reachedMovePos) {
            return true;
        }
        return !recruit.getNavigation().isDone();
    }

    private static EntityPosition controlledPosition(AbstractRecruitEntity recruit) {
        if (recruit.getVehicle() instanceof Mob mob) {
            return new EntityPosition(mob.getX(), mob.getZ(), mob.getNavigation().isDone());
        }
        return new EntityPosition(recruit.getX(), recruit.getZ(), recruit.getNavigation().isDone());
    }

    private static void maybeRecoverStuckCavalry(BoostState state) {
        if (!RTSServerConfig.CAVALRY_STUCK_RECOVERY.get()) {
            resetRecovery(state);
            return;
        }
        AbstractRecruitEntity recruit = state.recruit;
        Vec3 slot = recruit.getShouldHoldPos() ? recruit.getHoldPos() : null;
        if (slot == null || !recruit.holdFormation || recruit.getTarget() != null) {
            resetRecovery(state);
            return;
        }

        Entity controlled = recruit.getVehicle() != null ? recruit.getVehicle() : recruit;
        if (controlled == null || controlled.isRemoved() || !(recruit.level() instanceof ServerLevel level)) {
            resetRecovery(state);
            return;
        }

        // A moving slot means the formation itself is still travelling. Recovery is only
        // for the final convergence phase, not a shortcut that lets cavalry warp along a march.
        if (state.lastRecoverySlot == null || horizontalDistance(slot, state.lastRecoverySlot) > 0.005D) {
            state.lastRecoverySlot = slot;
            state.lastSlotDistance = horizontalDistance(controlled.position(), slot);
            state.slotStallTicks = 0;
            return;
        }

        double distance = horizontalDistance(controlled.position(), slot);
        double minimumDistance = RTSServerConfig.CAVALRY_STUCK_RECOVERY_MIN_DISTANCE.get();
        if (distance < minimumDistance) {
            resetRecovery(state);
            state.lastRecoverySlot = slot;
            return;
        }

        if (Double.isFinite(state.lastSlotDistance) && state.lastSlotDistance - distance > 0.01D) {
            state.slotStallTicks = Math.max(0, state.slotStallTicks - 3);
        } else {
            state.slotStallTicks++;
        }
        state.lastSlotDistance = distance;
        state.lastRecoverySlot = slot;

        int delayTicks = RTSServerConfig.CAVALRY_STUCK_RECOVERY_DELAY_SECONDS.get() * 20;
        if (state.slotStallTicks < delayTicks) {
            return;
        }
        // Recovery only requests a fresh collision-aware route. Stopping navigation here
        // created a visible full-stop animation before the formation controller could
        // hand the mount its replacement tangent.
        NativeFormationController.requestRecovery(state.groupId, recruit.getUUID());
        resetRecovery(state);
        RecruitsRTSCameraMod.LOGGER.debug(
                "Requested a fresh tactical route for stuck cavalry recruit {} (group {}).",
                recruit.getUUID(),
                state.groupId
        );
    }

    private static void processForcedOrders() {
        if (ACTIVE_ORDERS.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, ForcedOrderState> entry : List.copyOf(ACTIVE_ORDERS.entrySet())) {
            UUID groupId = entry.getKey();
            ForcedOrderState state = entry.getValue();
            ServerPlayer sender = state.sender;
            if (!RTSServerConfig.FORMATION_ORDER_WATCHDOG.get()
                    || sender == null || sender.isRemoved() || sender.getServer() == null
                    || --state.remainingTicks <= 0) {
                ACTIVE_ORDERS.remove(groupId, state);
                continue;
            }

            List<AbstractRecruitEntity> alive = state.recruits.stream()
                    .filter(r -> r != null && r.isAlive() && !r.isRemoved())
                    .toList();
            if (alive.isEmpty()) {
                ACTIVE_ORDERS.remove(groupId, state);
                continue;
            }

            // Recruits in Aggressive/Neutral mode may reacquire an enemy immediately after
            // the initial command clears targets. During a deliberate RTS manoeuvre the
            // movement order wins; the underlying aggression state itself is untouched.
            for (AbstractRecruitEntity recruit : alive) {
                TacticalCombatManager.clearAutomaticTarget(recruit);
                if (recruit.getTarget() != null) {
                    recruit.setTarget(null);
                }
            }

            Vec3 current = FormationRuntime.formationCenter(groupId);
            Vec3 destination = FormationRuntime.formationDestination(groupId);
            if (destination != null) {
                state.destination = destination;
            }
            if (current == null || state.destination == null) {
                // Custom/native fallback movement has no native formation runtime centre to repair.
                // Target suppression still protects the explicit move until normal movement ends.
                boolean anyMoving = alive.stream().anyMatch(RTSMovementBoostManager::isStillMoving);
                if (!anyMoving) {
                    ACTIVE_ORDERS.remove(groupId, state);
                }
                continue;
            }

            double remaining = horizontalDistance(current, state.destination);
            if (remaining <= FORCED_ORDER_ARRIVAL_DISTANCE) {
                boolean anyMoving = alive.stream().anyMatch(RTSMovementBoostManager::isStillMoving);
                if (!anyMoving && ++state.settledTicks >= 8) {
                    ACTIVE_ORDERS.remove(groupId, state);
                } else if (anyMoving) {
                    state.settledTicks = 0;
                }
                state.lastCenter = current;
                continue;
            }
            state.settledTicks = 0;

            double moved = horizontalDistance(current, state.lastCenter);
            if (moved > 0.008D) {
                state.stallTicks = 0;
            } else {
                state.stallTicks++;
            }
            state.lastCenter = current;
            if (state.repairCooldown > 0) {
                state.repairCooldown--;
            }

            int threshold = RTSServerConfig.FORMATION_STALL_RECOVERY_TICKS.get();
            if (state.stallTicks >= threshold) {
                double nudge = RTSServerConfig.FORMATION_STALL_NUDGE_STEP.get() * averageArmorWeightScale(alive);
                Vec3 advanced = FormationRuntime.advanceFormationCenter(groupId, nudge);
                if (advanced != null) {
                    state.lastCenter = advanced;
                }
            }

            int controlled = FormationRuntime.formationMemberCount(groupId);
            boolean missingMembers = controlled >= 0 && controlled < alive.size();
            boolean longStall = state.stallTicks >= threshold * 3;
            if ((missingMembers || longStall) && state.repairCooldown <= 0) {
                // Rebuild from the persisted RTS formation memory. This repairs runtime states that
                // dropped members or got wedged during a dense cavalry/melee collision.
                if (FormationService.movePreserved(sender, groupId, alive, state.destination)) {
                    state.repairCooldown = FORCED_ORDER_REPAIR_COOLDOWN;
                    state.stallTicks = 0;
                    Vec3 repaired = FormationRuntime.formationCenter(groupId);
                    if (repaired != null) {
                        state.lastCenter = repaired;
                    }
                    RecruitsRTSCameraMod.LOGGER.debug(
                            "Repaired stalled RTS formation {} (expected {}, runtime controlled {}, laggards {}).",
                            groupId, alive.size(), controlled, FormationRuntime.formationLaggards(groupId)
                    );
                }
            }
        }
    }

    private static double averageArmorWeightScale(List<AbstractRecruitEntity> recruits) {
        if (recruits == null || recruits.isEmpty()) {
            return 1.0D;
        }
        double total = 0.0D;
        int count = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive()) {
                continue;
            }
            Entity controlled = controlledEntity(recruit);
            if (controlled != null) {
                double inventoryScale = controlled instanceof LivingEntity carrier
                        ? TroopStatService.encumbranceSpeedScale(carrier) : 1.0D;
                total += armorWeightScale(recruit, controlled) * inventoryScale;
                count++;
            }
        }
        return count <= 0 ? 1.0D : total / count;
    }

    private static double armorWeightScale(AbstractRecruitEntity recruit, Entity controlled) {
        LivingEntity living = recruit;
        AttributeInstance movement = living.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null) {
            return 1.0D;
        }
        AttributeModifier modifier = movement.getModifier(ARMOR_WEIGHT_MODIFIER_ID);
        if (modifier == null) {
            return 1.0D;
        }
        // Armor Weight v1.1 uses MULTIPLY_TOTAL with a negative value. Keep this generic
        // enough that a compatible datapack using the same modifier UUID still behaves.
        if (modifier.getOperation() == AttributeModifier.Operation.MULTIPLY_TOTAL) {
            double penalty = Math.max(0.0D, -modifier.getAmount());
            if (controlled != recruit) penalty /= 1.75D;
            return Math.max(0.01D, Math.min(1.0D, 1.0D - penalty));
        }
        return 1.0D;
    }

    private static double playerSprintModifier(AbstractRecruitEntity recruit) {
        AttributeInstance movement = recruit.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null || movement.getBaseValue() <= 1.0E-6D) return 0.0D;
        // Mob MoveControl consumes MOVEMENT_SPEED as blocks/tick, unlike Player's input
        // pipeline. Target the measured player sprint displacement, then let all weight
        // and fatigue MULTIPLY_TOTAL modifiers compose afterward.
        return Math.max(-0.90D, Math.min(3.0D,
                PLAYER_SPRINT_BLOCKS_PER_TICK / movement.getBaseValue() - 1.0D));
    }


    private static Vec3 averageControlledPosition(List<AbstractRecruitEntity> recruits) {
        if (recruits == null || recruits.isEmpty()) {
            return null;
        }
        double x = 0.0D, y = 0.0D, z = 0.0D;
        int count = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive() || recruit.isRemoved()) continue;
            Entity controlled = controlledEntity(recruit);
            if (controlled == null || controlled.isRemoved()) continue;
            Vec3 pos = controlled.position();
            x += pos.x; y += pos.y; z += pos.z; count++;
        }
        return count <= 0 ? null : new Vec3(x / count, y / count, z / count);
    }

    private static Vec3 averageCommandDestination(List<AbstractRecruitEntity> recruits) {
        if (recruits == null || recruits.isEmpty()) {
            return null;
        }
        double x = 0.0D, y = 0.0D, z = 0.0D;
        int count = 0;
        for (AbstractRecruitEntity recruit : recruits) {
            if (recruit == null || !recruit.isAlive() || recruit.isRemoved()) continue;
            Vec3 target = null;
            if (recruit.getShouldHoldPos() && recruit.getHoldPos() != null) {
                target = recruit.getHoldPos();
            } else if (recruit.getShouldMovePos() && recruit.getMovePos() != null) {
                BlockPos pos = recruit.getMovePos();
                target = Vec3.atBottomCenterOf(pos);
            }
            if (target == null) continue;
            x += target.x; y += target.y; z += target.z; count++;
        }
        return count <= 0 ? null : new Vec3(x / count, y / count, z / count);
    }

    private static void resetRecovery(BoostState state) {
        state.slotStallTicks = 0;
        state.lastSlotDistance = Double.NaN;
        state.lastRecoverySlot = null;
    }

    private static void applySpeed(BoostState state, double speed, double selfAttributeAmount, double mountAttributeAmount) {
        AbstractRecruitEntity recruit = state.recruit;
        recruit.moveSpeed = (float) speed;
        recruit.getNavigation().setSpeedModifier(speed);
        applyAttributeModifier(recruit, state.modifierId, selfAttributeAmount);

        LivingEntity currentVehicle = recruit.getVehicle() instanceof LivingEntity living
                && living.getFirstPassenger() == recruit ? living : null;
        if (state.boostedVehicle != null && state.boostedVehicle != currentVehicle) {
            removeMountModifier(state.boostedVehicle, state.modifierId);
            state.boostedVehicle = null;
        }

        if (currentVehicle instanceof Mob mob) {
            mob.getNavigation().setSpeedModifier(speed);
        }
        if (currentVehicle != null && Math.abs(mountAttributeAmount) > 1.0E-6D) {
            applyAttributeModifier(currentVehicle, state.modifierId, mountAttributeAmount);
            state.boostedVehicle = currentVehicle;
        }

    }

    private static void stop(UUID id, BoostState state) {
        if (!ACTIVE.remove(id, state)) {
            return;
        }
        cleanup(state);
    }

    private static void cleanup(BoostState state) {
        AbstractRecruitEntity recruit = state.recruit;
        if (recruit != null && !recruit.isRemoved()) {
            recruit.moveSpeed = 1.0F;
            recruit.getNavigation().setSpeedModifier(1.0D);
            removeAttributeModifier(recruit, state.modifierId);
            if (recruit.getVehicle() instanceof Mob vehicle) {
                vehicle.getNavigation().setSpeedModifier(1.0D);
            }
        }
        if (state.boostedVehicle != null) {
            removeMountModifier(state.boostedVehicle, state.modifierId);
            state.boostedVehicle = null;
        }
    }

    private static void applyAttributeModifier(LivingEntity entity, UUID modifierId, double amount) {
        if (entity == null || entity.isRemoved()) {
            return;
        }
        AttributeInstance movement = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement == null) {
            return;
        }
        AttributeModifier existing = movement.getModifier(modifierId);
        if (existing != null) {
            movement.removeModifier(modifierId);
        }
        if (Math.abs(amount) > 1.0E-5D) {
            movement.addTransientModifier(new AttributeModifier(
                    modifierId,
                    "Recruits RTS Camera temporary pace",
                    amount,
                    AttributeModifier.Operation.MULTIPLY_TOTAL
            ));
        }
    }

    private static void removeAttributeModifier(LivingEntity entity, UUID modifierId) {
        if (entity == null || entity.isRemoved()) {
            return;
        }
        AttributeInstance movement = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        if (movement != null && movement.getModifier(modifierId) != null) {
            movement.removeModifier(modifierId);
        }
    }

    private static void removeMountModifier(LivingEntity vehicle, UUID modifierId) {
        removeAttributeModifier(vehicle, modifierId);
    }

    private static double hastyRunnerFactor(UUID id) {
        long mixed = id.getMostSignificantBits() ^ Long.rotateLeft(id.getLeastSignificantBits(), 23);
        mixed ^= (mixed >>> 33);
        mixed *= 0xff51afd7ed558ccdl;
        mixed ^= (mixed >>> 33);
        int bucket = (int) Math.floorMod(mixed, 1001L);
        double unit = bucket / 1000.0D;
        return 1.0D + (unit * 2.0D - 1.0D) * HASTY_VARIATION;
    }

    private static UUID modifierIdFor(UUID recruitId) {
        return UUID.nameUUIDFromBytes(
                ("recruits_rts_camera:cavalry:" + recruitId).getBytes(StandardCharsets.UTF_8)
        );
    }

    public static boolean isHastyActive(UUID groupId) {
        if (groupId == null) return false;
        GroupBoostState state = ACTIVE_GROUPS.get(groupId);
        return state != null && (state.mode == GroupMode.HASTY_INFANTRY || state.mode == GroupMode.HASTY_CAVALRY);
    }

    /** Restore the default walk state after an order has settled at its destination. */
    public static void completeMovement(UUID groupId) {
        if (groupId == null || !ACTIVE_GROUPS.containsKey(groupId)) return;
        ACTIVE_GROUPS.remove(groupId);
        ACTIVE_ORDERS.remove(groupId);
        for (Map.Entry<UUID, BoostState> entry : List.copyOf(ACTIVE.entrySet())) {
            if (groupId.equals(entry.getValue().groupId)) stop(entry.getKey(), entry.getValue());
        }
    }

    /** Stable per-tick anchor step, read before the formation calculates member slots. */
    public static double formationCenterStep(UUID groupId, double baseStep) {
        GroupBoostState state = groupId == null ? null : ACTIVE_GROUPS.get(groupId);
        if (state == null) return baseStep;
        double step = switch (state.mode) {
            case FORMATION_INFANTRY -> baseStep;
            case FORMATION_CAVALRY -> RTSServerConfig.CAVALRY_FORMATION_SPEED.get();
            case HASTY_INFANTRY -> PLAYER_SPRINT_BLOCKS_PER_TICK;
            case HASTY_CAVALRY -> RTSServerConfig.CAVALRY_HASTY_SPEED.get() * RUN_SPEED_SCALE;
            case SLOW_MARCH -> baseStep * SLOW_MARCH_FACTOR;
        };
        boolean cavalryWedge = (state.mode == GroupMode.FORMATION_CAVALRY || state.mode == GroupMode.HASTY_CAVALRY)
                && "CAVALRY_WEDGE".equals(FormationRuntime.currentShape(groupId));
        double wedgeAcceleration = cavalryWedge
                ? 1.0D + 0.25D * Math.min(1.0D, state.movingTicks / (20.0D * 12.0D))
                : 1.0D;
        double targetStep = Math.max(0.035D, step * state.externalSpeedScale * wedgeAcceleration
                * formationPaceFactor(groupId));
        if (!Double.isFinite(state.currentStep)) state.currentStep = targetStep;
        else {
            double difference = targetStep - state.currentStep;
            state.currentStep += Math.max(-GROUP_ACCELERATION_PER_TICK,
                    Math.min(GROUP_ACCELERATION_PER_TICK, difference));
        }
        return state.currentStep;
    }

    /** The authoritative formation pace factor (Spear Hedge 0.75x); see SpecializedFormationRules.paceFactor. */
    public static double formationPaceFactor(UUID groupId) {
        double hedgePace;
        try {
            hedgePace = RTSServerConfig.SPEAR_HEDGE_PACE.get();
        } catch (IllegalStateException notLoaded) {
            hedgePace = 0.75D;
        }
        return ee.lastpagans.recruitsrtscamera.formation.SpecializedFormationRules.paceFactor(
                FormationRuntime.currentShape(groupId), hedgePace);
    }

    public static boolean isSlowMarchActive(UUID groupId) {
        if (groupId == null) return false;
        GroupBoostState state = ACTIVE_GROUPS.get(groupId);
        return state != null && state.mode == GroupMode.SLOW_MARCH;
    }

    public static boolean isCavalry(AbstractRecruitEntity recruit) {
        return recruit instanceof HorsemanEntity
                || recruit instanceof NomadEntity
                || (recruit.getVehicle() != null && !SmallShipsCompat.isShipRecruit(recruit));
    }

    private static double horizontalDistance(Vec3 a, Vec3 b) {
        if (a == null || b == null) {
            return 0.0D;
        }
        return Math.hypot(a.x - b.x, a.z - b.z);
    }

    private enum Mode {
        FORMATION_INFANTRY,
        FORMATION_CAVALRY,
        HASTY_INFANTRY,
        HASTY_CAVALRY,
        SLOW_MARCH
    }

    private enum GroupMode {
        FORMATION_INFANTRY,
        FORMATION_CAVALRY,
        HASTY_INFANTRY,
        HASTY_CAVALRY,
        SLOW_MARCH
    }

    private static final class BoostState {
        private final AbstractRecruitEntity recruit;
        private final UUID groupId;
        private final Mode mode;
        private final double runnerFactor;
        private final UUID modifierId;
        private int remainingTicks;
        private LivingEntity boostedVehicle;
        private Vec3 lastRecoverySlot;
        private double lastSlotDistance = Double.NaN;
        private int slotStallTicks;

        private BoostState(
                AbstractRecruitEntity recruit,
                UUID groupId,
                Mode mode,
                int remainingTicks,
                double runnerFactor,
                UUID modifierId
        ) {
            this.recruit = recruit;
            this.groupId = groupId;
            this.mode = mode;
            this.remainingTicks = remainingTicks;
            this.runnerFactor = runnerFactor;
            this.modifierId = modifierId;
        }
    }

    private static final class GroupBoostState {
        private final GroupMode mode;
        private int remainingTicks;
        private Vec3 lastCenter;
        private int movingTicks;
        private final double externalSpeedScale;
        private double currentStep = Double.NaN;

        private GroupBoostState(GroupMode mode, int remainingTicks, Vec3 lastCenter, double externalSpeedScale) {
            this.mode = mode;
            this.remainingTicks = remainingTicks;
            this.lastCenter = lastCenter;
            this.externalSpeedScale = Math.max(0.01D, Math.min(1.0D, externalSpeedScale));
        }
    }

    private static final class ForcedOrderState {
        private final ServerPlayer sender;
        private final UUID groupId;
        private final List<AbstractRecruitEntity> recruits;
        private Vec3 destination;
        private Vec3 lastCenter;
        private int remainingTicks;
        private int stallTicks;
        private int settledTicks;
        private int repairCooldown;

        private ForcedOrderState(
                ServerPlayer sender, UUID groupId, List<AbstractRecruitEntity> recruits,
                Vec3 destination, Vec3 lastCenter, int remainingTicks
        ) {
            this.sender = sender;
            this.groupId = groupId;
            this.recruits = recruits;
            this.destination = destination;
            this.lastCenter = lastCenter;
            this.remainingTicks = remainingTicks;
        }
    }

    private static final class RotationState {
        private final AbstractRecruitEntity recruit;
        private final UUID groupId;
        private int remainingTicks;
        private int stationaryTicks;

        private RotationState(AbstractRecruitEntity recruit, UUID groupId, int remainingTicks) {
            this.recruit = recruit;
            this.groupId = groupId;
            this.remainingTicks = remainingTicks;
        }
    }

    private record EntityPosition(double x, double z, boolean navigationDone) {
    }
}
