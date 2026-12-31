package ee.lastpagans.recruitsrtscamera.formation;

import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.animation.CommanderAnimationHints;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.compat.TerrainSurfaceResolver;
import ee.lastpagans.recruitsrtscamera.combat.FrontageCombat;
import ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager;
import ee.lastpagans.recruitsrtscamera.combat.ProjectileAwarenessManager;
import ee.lastpagans.recruitsrtscamera.combat.ShieldTactics;
import ee.lastpagans.recruitsrtscamera.mixin.MobGoalAccess;
import ee.lastpagans.recruitsrtscamera.navigation.TacticalPathfinder;
import ee.lastpagans.recruitsrtscamera.navigation.LocalFormationSteering;
import ee.lastpagans.recruitsrtscamera.navigation.TacticalTerrainRevisions;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import ee.lastpagans.recruitsrtscamera.movement.RTSMountControlRegistry;
import ee.lastpagans.recruitsrtscamera.network.FormationRouteSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.server.MoraleItemRegistry;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitAIScheduler;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeRegistry;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeMetrics;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeBrain;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.EnumSet;

/**
 * Built-in server-authoritative formation runtime.
 *
 * <p>The controller owns slot assignment and execution. A formation follows one shared tactical
 * route on open ground. At ladders, stairs, and narrow passages, the group immediately enters
 * the original distance-spaced single column and follows centered support-shape waypoints.
 * Members recover their geometric slots after the anchor reaches its destination.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class NativeFormationController {
    private static final Map<UUID, State> STATES = new LinkedHashMap<>();
    private static final int MAX_FORMATION_SEARCH = 18_000;
    private static final int MAX_AGENT_SEARCH = 3_500;
    private static final double CENTER_SPEED = 0.21D;
    private static final double SLOT_LOCK_DISTANCE_SQ = 0.30D * 0.30D;
    private static final double FOOT_NAV_SPEED = 1.17D;
    private static final double MOUNTED_NAV_SPEED = 0.72D;
    private static final double MAX_PENDING_ROUTE_CONTINUITY = 6.0D;

    private NativeFormationController() {
    }

    public static boolean execute(ServerPlayer sender, List<AbstractRecruitEntity> source, FormationPlan plan) {
        if (!RTSServerConfig.NATIVE_FORMATION_RUNTIME.get() || !RTSServerConfig.RUNTIME_BRAIN.get()
                || !RTSServerConfig.TACTICAL_NAVIGATION.get()) return false;
        if (sender == null || source == null || source.isEmpty() || plan == null || plan.groupId() == null) return false;
        List<AbstractRecruitEntity> units = source.stream()
                .filter(unit -> unit != null && unit.isAlive() && !unit.isRemoved())
                .sorted(Comparator.comparing(unit -> unit.getUUID().toString()))
                .toList();
        if (units.isEmpty()) return false;

        FormationIntent intent = plan.intent();
        boolean mounted = units.stream().anyMatch(unit -> unit.getVehicle() != null);
        List<FormationSlotMath.Offset> offsets = FormationSlotMath.create(
                intent.kind(), units.size(), intent.spacing(), intent.ranks(), intent.frontageWidth(), mounted
        );
        float heading = Float.isFinite(intent.facingYaw()) ? intent.facingYaw() : sender.getYRot();
        State old = STATES.get(plan.groupId());
        boolean continuing = reusableCenter(old, units);
        Vec3 start = continuing
                ? supportedRouteSeed(sender.serverLevel(), units, old.center)
                : supportedFormationCenter(sender.serverLevel(), units, plan.destination().y);
        List<FormationSlotMath.Point> unitPoints = units.stream()
                .map(unit -> new FormationSlotMath.Point(controlled(unit).getX(), controlled(unit).getZ()))
                .toList();
        // Assign against the live formation, never the distant destination. Destination-
        // based matching could send a horse to the opposite end of the line after a
        // reverse order even though the same nearby physical slot was available.
        List<FormationSlotMath.Point> slotPoints = worldSlotPoints(start, heading, offsets);
        int[] assignment = intent.kind() == FormationKind.SPEAR_HEDGE
                ? polesForward(units, unitPoints, slotPoints, offsets, SpecializedFormations::carriesSpear)
                : intent.kind() == FormationKind.PIKE_BLOCK
                ? polesForward(units, unitPoints, slotPoints, offsets, SpecializedFormations::carriesPike)
                : FormationSlotMath.assign(unitPoints, slotPoints);
        Map<UUID, FormationSlotMath.Offset> assigned = new LinkedHashMap<>();
        for (int i = 0; i < units.size() && i < assignment.length; i++) {
            assigned.put(units.get(i).getUUID(), offsets.get(assignment[i]));
        }

        removeOverlapping(sender.getServer(), plan.groupId(), assigned.keySet());
        if (old != null) releaseMembers(sender.getServer(), old, false);
        State state = new State(plan.groupId(), sender.getUUID(), sender.serverLevel().dimension(), intent.kind(), heading, start,
                plan.destination(), assigned, Map.of(), intent.hold());
        if (continuing) state.cohesionScale = old.cohesionScale;
        state.movementGeneration = MovementGenerations.advance(plan.groupId());
        STATES.put(plan.groupId(), state);
        for (AbstractRecruitEntity unit : units) {
            claim(unit);
            FormationSlotMath.Offset offset = assigned.get(unit.getUUID());
            if (offset != null) RecruitRuntimeRegistry.claimFormation(unit,
                    worldSlot(start, heading, offset), Vec3.ZERO);
        }
        return true;
    }

    /**
     * Spear Hedge / Pike Block: the polearms take the front-most slots, the rest fill behind,
     * each subset matched by the ordinary minimum-distance assignment so nobody crosses the block.
     */
    private static int[] polesForward(List<AbstractRecruitEntity> units, List<FormationSlotMath.Point> unitPoints,
                                      List<FormationSlotMath.Point> slotPoints, List<FormationSlotMath.Offset> offsets,
                                      java.util.function.Predicate<AbstractRecruitEntity> front) {
        int n = Math.min(units.size(), offsets.size());
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        order.sort(Comparator.comparingDouble((Integer i) -> offsets.get(i).back()).thenComparingInt(i -> i));
        List<Integer> spears = new ArrayList<>();
        List<Integer> others = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (front.test(units.get(i))) spears.add(i);
            else others.add(i);
        }
        int[] result = new int[n];
        List<Integer> frontSlots = order.subList(0, spears.size());
        List<Integer> rearSlots = order.subList(spears.size(), n);
        matchSubset(spears, frontSlots, unitPoints, slotPoints, result);
        matchSubset(others, rearSlots, unitPoints, slotPoints, result);
        return result;
    }

    private static void matchSubset(List<Integer> unitIds, List<Integer> slotIds, List<FormationSlotMath.Point> unitPoints,
                                    List<FormationSlotMath.Point> slotPoints, int[] result) {
        if (unitIds.isEmpty()) return;
        List<FormationSlotMath.Point> u = new ArrayList<>(unitIds.size());
        List<FormationSlotMath.Point> s = new ArrayList<>(slotIds.size());
        for (int id : unitIds) u.add(unitPoints.get(id));
        for (int id : slotIds) s.add(slotPoints.get(id));
        int[] local = FormationSlotMath.assign(u, s);
        for (int i = 0; i < unitIds.size() && i < local.length; i++) result[unitIds.get(i)] = slotIds.get(local[i]);
    }

    /** Execute arbitrary absolute slots, including freehand formations, through the same navigator. */
    public static boolean executeSlots(
            ServerPlayer sender,
            UUID groupId,
            List<AbstractRecruitEntity> source,
            Map<UUID, Vec3> absoluteSlots,
            Map<UUID, Float> facings
    ) {
        if (!RTSServerConfig.NATIVE_FORMATION_RUNTIME.get() || !RTSServerConfig.RUNTIME_BRAIN.get()
                || !RTSServerConfig.TACTICAL_NAVIGATION.get()) return false;
        if (sender == null || groupId == null || source == null || source.isEmpty()
                || absoluteSlots == null || absoluteSlots.isEmpty()) return false;
        List<AbstractRecruitEntity> units = source.stream()
                .filter(unit -> unit != null && unit.isAlive() && absoluteSlots.containsKey(unit.getUUID()))
                .sorted(Comparator.comparing(unit -> unit.getUUID().toString()))
                .toList();
        if (units.isEmpty()) return false;
        Vec3 destination = average(absoluteSlots.values());
        State old = STATES.get(groupId);
        boolean continuing = reusableCenter(old, units);
        Vec3 start = continuing
                ? supportedRouteSeed(sender.serverLevel(), units, old.center)
                : supportedFormationCenter(sender.serverLevel(), units, destination.y);
        Map<UUID, FormationSlotMath.Offset> offsets = new LinkedHashMap<>();
        for (AbstractRecruitEntity unit : units) {
            Vec3 slot = absoluteSlots.get(unit.getUUID());
            offsets.put(unit.getUUID(), new FormationSlotMath.Offset(
                    slot.x - destination.x,
                    destination.z - slot.z
            ));
        }
        removeOverlapping(sender.getServer(), groupId, offsets.keySet());
        if (old != null) releaseMembers(sender.getServer(), old, false);
        State state = new State(groupId, sender.getUUID(), sender.serverLevel().dimension(), FormationKind.MARCH, 0.0F, start,
                destination, offsets, facings == null ? Map.of() : facings, true);
        if (continuing) state.cohesionScale = old.cohesionScale;
        state.movementGeneration = MovementGenerations.advance(groupId);
        STATES.put(groupId, state);
        for (AbstractRecruitEntity unit : units) {
            claim(unit);
            FormationSlotMath.Offset offset = offsets.get(unit.getUUID());
            if (offset != null) RecruitRuntimeRegistry.claimFormation(unit,
                    worldSlot(start, 0.0F, offset), Vec3.ZERO);
        }
        return true;
    }

    public static String currentShape(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? null : state.kind.name();
    }

    public static Vec3 center(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? null : state.center;
    }

    public static Vec3 destination(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? null : state.destination;
    }

    public static Float heading(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? null : state.heading;
    }

    /** Face every member without rotating or rebuilding the formation's slot geometry. */
    public static boolean face(UUID groupId, float heading) {
        State state = STATES.get(groupId);
        if (state == null || !Float.isFinite(heading)) return false;
        for (UUID recruitId : state.offsets.keySet()) state.facings.put(recruitId, heading);
        return true;
    }

    public static int memberCount(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? -1 : state.offsets.size();
    }

    public static int laggards(UUID groupId) {
        State state = STATES.get(groupId);
        return state == null ? -1 : state.laggards;
    }

    public static boolean locked(UUID groupId, UUID recruitId) {
        State state = STATES.get(groupId);
        return state != null && state.locked.contains(recruitId);
    }

    public static boolean setCenter(UUID groupId, Vec3 center) {
        State state = STATES.get(groupId);
        if (state == null || center == null) return false;
        state.center = center;
        rememberTrail(state, center);
        return true;
    }

    public static boolean translate(UUID groupId, Vec3 delta) {
        State state = STATES.get(groupId);
        if (state == null || delta == null) return false;
        // A drag is a replacement move order from the formation's live location. Moving
        // the virtual centre itself would make every slot jump, and translating an older
        // destination would make an already-moving formation continue beyond the preview.
        state.destination = state.center.add(delta);
        invalidateRoutes(state);
        return true;
    }

    public static boolean retarget(UUID groupId, Vec3 destination) {
        State state = STATES.get(groupId);
        if (state == null || destination == null) return false;
        state.destination = destination;
        // Replace the route now, but retain the accepted travel tangent while the bounded
        // search runs. Continuing the old route all the way to its former destination made
        // replacement orders feel delayed; clearing it without continuity made every horse
        // visibly stop for one or more ticks.
        invalidateRoutes(state, true);
        return true;
    }

    /** Replace an active route immediately for an explicit attack/charge order. */
    public static boolean retargetImmediately(UUID groupId, Vec3 destination) {
        State state = STATES.get(groupId);
        if (state == null || destination == null) return false;
        state.destination = destination;
        invalidateRoutes(state, true);
        return true;
    }

    public static Vec3 advance(UUID groupId, double step) {
        State state = STATES.get(groupId);
        if (state == null) return null;
        if (!state.route.points().isEmpty()) advanceAlongRoute(state, Math.max(0.0D, step));
        return state.center;
    }

    public static void halt(UUID groupId) {
        State state = STATES.get(groupId);
        if (state == null) return;
        state.destination = state.center;
        invalidateRoutes(state);
    }

    public static void release(ServerPlayer sender, UUID groupId) {
        release(sender == null ? null : sender.getServer(), groupId, true);
    }

    static void release(MinecraftServer server, UUID groupId, boolean stop) {
        State state = STATES.remove(groupId);
        if (state != null) {
            MovementGenerations.advance(groupId);
            releaseMembers(server, state, stop);
        }
    }

    public static void refreshGroundSlots(UUID groupId) {
        // Slots are resolved from current collision shapes every tick; there is no stale
        // heightmap cache to repair.
    }

    public static void requestRecovery(UUID groupId, UUID recruitId) {
        State state = STATES.get(groupId);
        if (state == null || recruitId == null) return;
        Agent agent = state.agents.get(recruitId);
        if (agent != null) {
            agent.clearPath();
            agent.nextPlanAt = 0L;
        }
        state.locked.remove(recruitId);
    }

    public static void preferMoraleBearerSlots(UUID groupId, List<AbstractRecruitEntity> recruits) {
        State state = STATES.get(groupId);
        if (state == null || recruits == null) return;
        List<AbstractRecruitEntity> bearers = recruits.stream().filter(NativeFormationController::carriesMoraleItem).toList();
        if (bearers.isEmpty()) return;
        List<Map.Entry<UUID, FormationSlotMath.Offset>> preferred = state.offsets.entrySet().stream()
                .sorted(Comparator.comparingDouble(entry -> Math.abs(entry.getValue().right()) + entry.getValue().back() * 0.35D))
                .toList();
        for (int i = 0; i < bearers.size() && i < preferred.size(); i++) {
            UUID bearer = bearers.get(i).getUUID();
            UUID occupant = preferred.get(i).getKey();
            if (bearer.equals(occupant)) continue;
            FormationSlotMath.Offset bearerOffset = state.offsets.get(bearer);
            FormationSlotMath.Offset preferredOffset = state.offsets.get(occupant);
            if (bearerOffset != null && preferredOffset != null) {
                state.offsets.put(bearer, preferredOffset);
                state.offsets.put(occupant, bearerOffset);
            }
        }
    }

    public static Vec3 commanderSlot(ServerLevel level, ServerPlayer player, UUID groupId) {
        State state = STATES.get(groupId);
        if (state == null || player == null) return null;
        double rear = state.offsets.values().stream().mapToDouble(FormationSlotMath.Offset::back).max().orElse(0.0D) + 1.6D;
        double yaw = Math.toRadians(state.heading);
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw));
        Vec3 desired = state.center.add(forward.scale(-rear));
        return TerrainSurfaceResolver.resolve(level, player, desired);
    }

    public static void clearCommanderReservation(UUID groupId) {
        // Commander slots are derived from live formation bounds and retain no separate state.
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null || STATES.isEmpty()) return;
        if (!RTSServerConfig.NATIVE_FORMATION_RUNTIME.get() || !RTSServerConfig.RUNTIME_BRAIN.get()
                || !RTSServerConfig.TACTICAL_NAVIGATION.get()) {
            for (State state : List.copyOf(STATES.values())) releaseMembers(event.getServer(), state, false);
            STATES.clear();
            return;
        }
        for (State state : List.copyOf(STATES.values())) {
            try {
                tick(event.getServer(), state);
                state.consecutiveFailures = 0;
            } catch (RuntimeException exception) {
                RecruitsRTSCameraMod.LOGGER.error("Native formation {} update failed", state.groupId, exception);
                if (++state.consecutiveFailures >= 3) {
                    STATES.remove(state.groupId);
                    releaseMembers(event.getServer(), state, false);
                    RecruitsRTSCameraMod.LOGGER.error(
                            "Released formation {} to native Recruits control after repeated failures", state.groupId);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
    }

    @SubscribeEvent
    public static void onRecruitDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof AbstractRecruitEntity recruit) || recruit.level().isClientSide) return;
        ServerThreadGate.defer(recruit.level(), () -> forgetMember(recruit.getUUID()));
    }

    /** Server thread only: STATES and its per-member maps are owned by the formation tick. */
    private static void forgetMember(UUID id) {
        for (State state : STATES.values()) {
            MountControl mountControl = state.mountControls.remove(id);
            if (mountControl != null) mountControl.release();
            FormationSlotMath.Offset vacant = state.offsets.remove(id);
            if (vacant != null) refillVacancy(state, vacant);
            state.facings.remove(id);
            state.agents.remove(id);
            state.locked.remove(id);
            state.order.remove(id);
            state.orderedMemberIds.remove(id);
        }
    }

    private static void tick(MinecraftServer server, State state) {
        List<AbstractRecruitEntity> members = resolveMembers(server, state);
        if (members.isEmpty()) {
            if (++state.emptyTicks > 20 * 300 && STATES.remove(state.groupId, state)) {
                releaseMembers(server, state, false);
            }
            return;
        }
        state.emptyTicks = 0;

        // A normal Recruits move/follow order takes ownership back immediately.  Check
        // before claim() clears the move flag so the formation controller cannot swallow
        // an order issued by another Recruits command path or another compatible mod.
        boolean externalOrder = coherentExternalOrder(members);
        if (externalOrder) {
            if (STATES.remove(state.groupId, state)) releaseMembers(server, state, false);
            return;
        }

        ServerLevel level = (ServerLevel) members.get(0).level();
        Mob representative = controlledMob(members.get(0));
        if (representative == null) return;

        if (!state.route.isValid(level)) {
            RecruitRuntimeMetrics.TERRAIN_INVALIDATIONS.increment();
            // Keep the already accepted tangent available while its replacement is
            // computed. The continuity step below still proves support every tick.
            invalidateRoutes(state, true);
        }

        if (state.route.points().isEmpty() && (horizontalDistanceSq(state.center, state.destination) > 0.16D
                || Math.abs(state.center.y - state.destination.y) > 0.65D)
                && !state.routePending && level.getGameTime() >= state.nextRouteAt) {
            Vec3 requestedDestination = state.destination;
            long routeGeneration = state.routeGeneration;
            long movementGeneration = state.movementGeneration;
            TacticalPathfinder.SearchSession search = TacticalPathfinder.begin(
                    level, representative, state.center, requestedDestination, MAX_FORMATION_SEARCH);
            state.routePending = RecruitAIScheduler.submitIncremental(
                    RecruitAIScheduler.Priority.HIGH,
                    RecruitAIScheduler.WorkType.FORMATION_PATH,
                    state.groupId,
                    deadlineNanos -> {
                        try {
                            if (STATES.get(state.groupId) != state || !representative.isAlive()
                                    || state.routeGeneration != routeGeneration
                                    || !MovementGenerations.isCurrent(state.groupId, movementGeneration)) {
                                state.routePending = false;
                                return true;
                            }
                            if (!search.advance(deadlineNanos)) return false;
                            TacticalPathfinder.Route planned = search.result();
                            if (STATES.get(state.groupId) != state || state.routeGeneration != routeGeneration
                                    || !MovementGenerations.isCurrent(state.groupId, movementGeneration)) {
                                state.routePending = false;
                                return true;
                            }
                            state.route = planned;
                            state.routeGoal = requestedDestination;
                            RecruitRuntimeMetrics.FORMATION_PATHS.increment();
                            if (state.route.points().isEmpty()) RecruitRuntimeMetrics.PATH_FAILURES.increment();
                            if (state.route.constrained()) RecruitRuntimeMetrics.CONSTRAINED_ROUTES.increment();
                            state.routeIndex = routeResumeIndex(state.route.points(), state.center);
                            // Elevation alone is not a reason to rotate a line into a column.
                            // Preserve frontage over ordinary slopes and broad stairs; only a
                            // genuinely narrow route may temporarily use the trail queue.
                            state.dispersed = false;
                            state.pendingRouteContinuity = false;
                            state.pendingRouteDistance = 0.0D;
                            state.trail.clear();
                            rememberTrail(state, state.center);
                            state.nextRouteAt = level.getGameTime() + (state.route.points().isEmpty() ? 20L : 5L);
                            state.routePending = false;
                            return true;
                        } catch (RuntimeException exception) {
                            state.routePending = false;
                            throw exception;
                        }
                    }
            );
        }

        Vec3 effectiveDestination = effectiveDestination(state);
        boolean travelling = horizontalDistanceSq(state.center, effectiveDestination) > 0.16D
                || Math.abs(state.center.y - effectiveDestination.y) > 0.65D;
        if (travelling) {
            // Enter a queue only when the anchor reaches the narrow cell. A ladder later
            // in the route must not rotate a line while it is still crossing a courtyard.
            state.dispersed = state.route.constrained() && constraintImmediatelyAhead(level, representative, state);
        }
        Vec3 previousCenter = state.center;
        // Keep the body coherent without allowing one conscientious objector to freeze it.
        // A growing laggard share elastically slows the anchor; it never stops entirely.
        if (travelling && !state.route.points().isEmpty()) {
            double laggardShare = state.offsets.isEmpty() ? 0.0D
                    : state.laggards / (double) state.offsets.size();
            // The main body keeps marching while stragglers rejoin. The old 20% floor
            // turned a single bad canyon route into a crawl while the isolated soldiers
            // were simultaneously given extreme catch-up speed.
            double cohesionTarget = Math.max(0.68D, 1.0D - laggardShare * 0.55D);
            // Let the formation assemble before its virtual centre outruns the physical
            // mounts. Ease this value so gaining/losing one laggard cannot pulse the pace.
            state.cohesionScale += clamp(cohesionTarget - state.cohesionScale, -0.04D, 0.04D);
            // Pace is applied before slots are calculated. Adjusting the centre after this
            // tick made every member chase a forward point and then snap back together.
            double turnPace = turningPaceScale(state);
            advanceAlongRoute(state, RTSMovementBoostManager.formationCenterStep(state.groupId, CENTER_SPEED)
                    * state.cohesionScale * turnPace);
        } else if (travelling && state.routePending && state.pendingRouteContinuity) {
            // A bounded route job may need several scheduler slices. Turning the shared
            // anchor into Vec3.ZERO during those slices stops every horse on the same
            // frame. Continue along the last accepted tangent only across nearby dry,
            // collision-backed terrain; a wall, hole, water or unsafe drop ends this
            // continuity immediately and waits for the obstacle-aware replacement.
            double step = RTSMovementBoostManager.formationCenterStep(state.groupId, CENTER_SPEED)
                    * state.cohesionScale;
            Vec3 continued = continueWhileRoutePending(level, representative, state, step);
            if (continued != null) {
                state.pendingRouteDistance += Math.sqrt(horizontalDistanceSq(state.center, continued));
                state.center = continued;
                rememberTrail(state, state.center);
            }
        } else if (!travelling) {
            state.dispersed = false;
        }
        state.velocity = state.center.subtract(previousCenter);
        if (state.velocity.x * state.velocity.x + state.velocity.z * state.velocity.z > 1.0E-6D) {
            state.lastTravelVelocity = state.velocity;
        }
        if (travelling) {
            float desiredTravelHeading = movementHeading(state);
            if (Math.abs(angleDifference(state.travelHeading, desiredTravelHeading)) > 0.75F) {
                state.travelHeading = approachHeading(state.travelHeading, desiredTravelHeading, 10.0F);
            }
        }
        updateSlotHeading(state);
        float slotHeading = state.slotHeading;

        int laggards = 0;
        int index = 0;
        for (AbstractRecruitEntity recruit : members) {
            FormationSlotMath.Offset offset = state.offsets.get(recruit.getUUID());
            if (offset == null) continue;
            RecruitRuntimeMetrics.BRAIN_UPDATES.increment();
            float memberHeading = state.facings.getOrDefault(recruit.getUUID(), state.heading);
            claim(recruit);
            // Native sight/retaliation may still assign a target while formation movement
            // goals are suppressed. Without an explicit RTS combat lease that produces a
            // stationary swing from the slot with formation-owned facing. Hold formation
            // discipline until the commander issues an attack order.
            if (travelling) TacticalCombatManager.clearAutomaticTarget(recruit);
            Mob mover = controlledMob(recruit);
            if (mover == null) continue;
            syncMountControl(state, recruit, mover);
            int transitIndex = index++;
            boolean columnTransit = state.dispersed && travelling;
            Vec3 desired = columnTransit
                    ? trailPosition(state, transitIndex)
                    : worldSlot(state.center, slotHeading, irregular(state, recruit.getUUID(), offset));
            // Combat frontage: a dismounted man may fight an enemy inside the leash of his own
            // slot (engaged by order, or a held line defending itself). Beyond the leash he
            // drops the target and returns to his place; the formation keeps owning him.
            boolean frontage = !travelling && mover == recruit && FrontageCombat.active(state.groupId);
            boolean fightingLocally = frontage && FrontageCombat.mayFightLocally(recruit, state.groupId, desired);
            // Ranged men keep their controlled targets: reach is their frontage.
            boolean rangedReach = TacticalCombatManager.ranged(recruit) && TacticalCombatManager.ownsControlledTarget(recruit);
            if (!fightingLocally && !rangedReach && recruit.getTarget() != null
                    && (frontage || !TacticalCombatManager.ownsControlledTarget(recruit))) {
                if (frontage && TacticalCombatManager.ownsTarget(recruit)) {
                    TacticalCombatManager.lock(recruit, state.groupId, null);
                }
                recruit.setTarget(null);
            }
            Agent agent = state.agents.computeIfAbsent(recruit.getUUID(), Agent::new);
            Vec3 grounded = agent.grounded(level, mover, desired);
            if (grounded != null) desired = grounded;
            double slotError = horizontalDistanceSq(mover.position(), desired);
            boolean mountedMember = mover != recruit;
            // Legitimate stairs and ledges spread a formation across several Y levels.
            // Cohesion and catch-up are horizontal responsibilities; terrain traversal
            // handles height independently and must not mark an entire group insubordinate.
            // Continuous catch-up: a soldier 8+ blocks out of slot can actually close the gap.
            // The old 1.05x ceiling could never outrun a 0.68x-paced anchor plus any personal
            // slowdown, so large formations accumulated permanent stragglers.
            double catchUpScale = catchUpScale(Math.sqrt(slotError), mountedMember);
            recruit.setHoldPos(desired);
            RecruitRuntimeRegistry.claimFormation(recruit, desired, state.velocity);
            // A man fighting inside his leash is moved by his native melee goal (bounded local
            // movement); everyone else is driven to his slot.
            boolean arrived = fightingLocally
                    ? horizontalDistanceSq(mover.position(), desired) <= FrontageCombat.LEASH * FrontageCombat.LEASH
                    : drive(level, recruit, mover, desired, agent, columnTransit, state.velocity, catchUpScale);
            CommanderAnimationHints.updateMovement(recruit, travelling || !arrived,
                    RTSMovementBoostManager.isHastyActive(state.groupId));
            // Formation movement owns rotation in exactly one place. Native MoveControl,
            // ownerRot and mount/rider body rotation previously received competing values
            // during the same tick, producing constant alternating yaw. Keep every moving
            // body on the shared route tangent; restore the ordered per-member facing only
            // after both the anchor and this member have settled.
            // Every moving body follows the route tangent. The authored slot stencil stays
            // fixed, so a route bend cannot throw outside members across the formation.
            LivingEntity combatTarget = recruit.getTarget();
            boolean faceNearbyTarget = !travelling && TacticalCombatManager.ownsControlledTarget(recruit)
                    && combatTarget != null && combatTarget.isAlive() && !combatTarget.isRemoved()
                    && recruit.distanceToSqr(combatTarget) <= (TacticalCombatManager.ranged(recruit)
                    ? 48.0D * 48.0D : 4.5D * 4.5D);
            ProjectileAwarenessManager.Threat shieldThreat = !travelling && arrived
                    && ShieldTactics.hasActualShield(recruit)
                    ? ProjectileAwarenessManager.threat(recruit) : null;
            float controlledHeading;
            if (shieldThreat != null && !shieldThreat.overhead()) {
                // Formation movement remains the sole yaw writer. Once the member has settled,
                // turn the whole body (and therefore its raised shield) toward the incoming
                // shot source with a bounded human turn instead of a one-frame snap.
                float shieldHeading = headingTo(mover.position(), shieldThreat.source(), memberHeading);
                controlledHeading = approachHeading(mover.getYRot(), shieldHeading, 12.0F);
            } else if (faceNearbyTarget) {
                // Formation ownership must not leave an engaged recruit staring past an
                // enemy behind him. Keep the slot fixed, but turn the body and weapon into
                // the leased melee target while it is within the immediate engagement area.
                Entity targetBody = combatTarget.getVehicle() == null
                        ? combatTarget : combatTarget.getVehicle();
                controlledHeading = headingTo(mover.position(), targetBody.position(), memberHeading);
            } else if (mover != recruit && (travelling || !arrived)) {
                // The mounted body and rider look exactly where the pair is translating.
                // Facing the anchor while slot recovery added sideways velocity produced
                // the visible fifteen-degree cavalry drift on otherwise straight routes.
                Vec3 motion = mover.getDeltaMovement();
                controlledHeading = motion.x * motion.x + motion.z * motion.z > 1.0E-5D
                        ? (float) Math.toDegrees(Math.atan2(-motion.x, motion.z))
                        : state.travelHeading;
            } else if (!arrived && agent.steeringTarget != null
                    && slotError > (mountedMember ? 0.85D * 0.85D : 1.55D * 1.55D)) {
                // A rejoining soldier faces his own safe route tangent. Locking every
                // laggard to the formation anchor's yaw made them strafe entire bends.
                float personalHeading = headingTo(mover.position(), agent.steeringTarget, mover.getYRot());
                controlledHeading = approachHeading(mover.getYRot(), personalHeading,
                        mountedMember ? 6.0F : 8.0F);
            } else if (travelling) {
                controlledHeading = state.travelHeading;
            } else {
                controlledHeading = arrived
                        ? memberHeading : headingTo(mover.position(), desired, memberHeading);
            }
            applyFormationFacing(recruit, mover, controlledHeading);
            if (arrived) {
                state.locked.add(recruit.getUUID());
                RecruitRuntimeRegistry.brain(recruit).settle(level.getGameTime());
            }
            else {
                state.locked.remove(recruit.getUUID());
                RecruitRuntimeRegistry.brain(recruit).markMoving(level.getGameTime());
                double cohesionDistance = mountedMember ? 1.25D : 1.55D;
                if (slotError > cohesionDistance * cohesionDistance) laggards++;
            }
        }
        state.laggards = laggards;
        if (!travelling) RTSMovementBoostManager.completeMovement(state.groupId);
        syncRoute(server, state, travelling);
    }

    /**
     * Ambient native goals can briefly raise movement flags on one Recruit. Treating that
     * transient bit as a group command let a single rider cancel an otherwise healthy RTS
     * formation. A real command handoff is group-wide, so require a clear majority.
     */
    private static boolean coherentExternalOrder(List<AbstractRecruitEntity> members) {
        if (members == null || members.isEmpty()) return false;
        int signalled = 0;
        for (AbstractRecruitEntity member : members) {
            if (member.getFollowState() != 3 || member.getShouldMovePos() || member.getShouldFollow()) {
                signalled++;
            }
        }
        int required = members.size() == 1 ? 1
                : Math.max(2, (int) Math.ceil(members.size() * 0.60D));
        return signalled >= required;
    }

    private static void syncRoute(MinecraftServer server, State state, boolean travelling) {
        ServerLevel stateLevel = server.getLevel(state.levelKey);
        if (stateLevel == null) return;
        long now = stateLevel.getGameTime();
        if (state.lastRouteSyncAt != Long.MIN_VALUE && !travelling && !state.lastSyncedMoving) return;
        if (state.lastRouteSyncAt != Long.MIN_VALUE
                && travelling == state.lastSyncedMoving && now - state.lastRouteSyncAt < 5L) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(state.ownerId);
        if (owner == null || !owner.level().dimension().equals(state.levelKey)) return;
        List<Vec3> remaining = new ArrayList<>();
        List<Vec3> points = state.route.points();
        for (int i = Math.max(0, state.routeIndex); i < points.size() && remaining.size() < 255; i++) {
            Vec3 point = points.get(i);
            if (horizontalDistanceSq(state.center, point) > 0.20D * 0.20D) remaining.add(point);
        }
        Vec3 routeEnd = effectiveDestination(state);
        // Never draw or advertise an unverified straight tail from a bounded partial
        // route to its raw destination. That looked like a path floating over caves.
        if (travelling && state.route.complete() && (remaining.isEmpty()
                || remaining.get(remaining.size() - 1).distanceToSqr(routeEnd) > 0.25D)) {
            remaining.add(routeEnd);
        }
        // Final end-state slots, so the commander preview shows the formation the group will
        // form at its destination rather than its current (possibly scattered) relative shape.
        // Sent only when the end state changes, plus a slow refresh for late subscribers.
        List<Vec3> finalSlots = null;
        Vec3 slotCenter = effectiveDestination(state);
        if (travelling && (state.lastSlotSyncDestination == null
                || state.lastSlotSyncDestination.distanceToSqr(slotCenter) > 0.04D
                || state.lastSlotSyncHeading != state.heading
                || state.lastSlotSyncCount != state.offsets.size()
                || now - state.lastSlotSyncAt >= 100L)) {
            finalSlots = new ArrayList<>(Math.min(state.offsets.size(), FormationRouteSyncPacket.MAX_SLOTS));
            for (FormationSlotMath.Offset offset : state.offsets.values()) {
                if (finalSlots.size() >= FormationRouteSyncPacket.MAX_SLOTS) break;
                finalSlots.add(worldSlot(slotCenter, state.heading, offset));
            }
            state.lastSlotSyncDestination = slotCenter;
            state.lastSlotSyncHeading = state.heading;
            state.lastSlotSyncCount = state.offsets.size();
            state.lastSlotSyncAt = now;
        }
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> owner),
                new FormationRouteSyncPacket(state.groupId, state.center, state.destination, remaining, travelling,
                        state.heading, finalSlots));
        state.lastRouteSyncAt = now;
        state.lastSyncedMoving = travelling;
    }

    private static float movementHeading(State state) {
        Vec3 direction = Vec3.ZERO;
        if (state.routeIndex < state.route.points().size()) {
            direction = state.route.points().get(state.routeIndex).subtract(state.center);
        }
        if (direction.x * direction.x + direction.z * direction.z < 1.0E-6D) direction = state.velocity;
        if (direction.x * direction.x + direction.z * direction.z < 1.0E-6D) {
            direction = effectiveDestination(state).subtract(state.center);
        }
        if (direction.x * direction.x + direction.z * direction.z < 1.0E-6D) return state.heading;
        return (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }

    /**
     * Real bodies decelerate into a turn instead of translating sideways at full pace.
     * This curve never reaches zero, so replacement orders do not trigger a stop frame.
     */
    private static double turningPaceScale(State state) {
        if (state.route.points().isEmpty() || state.routeIndex >= state.route.points().size()) return 1.0D;
        double error = Math.abs(angleDifference(state.travelHeading, movementHeading(state)));
        double curve = Math.cos(Math.toRadians(Math.min(180.0D, error)) * 0.5D);
        return 0.45D + 0.55D * Math.max(0.0D, curve);
    }

    private static void updateSlotHeading(State state) {
        // The ordered stencil is immutable in transit. Rotating a wide stencil around every
        // route bend moves its outside slots by several blocks and makes units chase a shape
        // that no longer resembles the authored frontage. Bodies still face travel below.
        state.slotHeading = state.heading;
    }

    private static void rebuildTransitOrder(State state) {
        List<Map.Entry<UUID, FormationSlotMath.Offset>> transitOrder = new ArrayList<>(state.offsets.entrySet());
        transitOrder.sort(Comparator
                .comparingDouble((Map.Entry<UUID, FormationSlotMath.Offset> entry) -> entry.getValue().back())
                .thenComparingDouble(entry -> Math.abs(entry.getValue().right()))
                .thenComparing(entry -> entry.getKey().toString()));
        state.order.clear();
        int index = 0;
        for (Map.Entry<UUID, FormationSlotMath.Offset> entry : transitOrder) {
            state.order.put(entry.getKey(), index++);
        }
    }

    private static float approachHeading(float current, float target, float maximumStep) {
        float delta = angleDifference(current, target);
        if (Math.abs(delta) <= maximumStep) return target;
        return current + Math.copySign(maximumStep, delta);
    }

    private static float angleDifference(float current, float target) {
        float delta = (target - current) % 360.0F;
        if (delta > 180.0F) delta -= 360.0F;
        if (delta < -180.0F) delta += 360.0F;
        return delta;
    }

    private static boolean constraintImmediatelyAhead(ServerLevel level, Mob mover, State state) {
        List<Vec3> points = state.route.points();
        if (points.isEmpty()) return false;
        int start = Math.max(0, state.routeIndex - 1);
        int end = Math.min(points.size(), state.routeIndex + 4);
        for (int i = start; i < end; i++) {
            Vec3 point = points.get(i);
            if (horizontalDistanceSq(state.center, point) > 4.0D * 4.0D) continue;
            if (TacticalPathfinder.requiresColumn(level, mover, point)) return true;
        }
        return false;
    }

    static double catchUpScale(double slotDistance, boolean mounted) {
        if (mounted) {
            // Small errors keep the exact formation pace (no drift); a rider well out of
            // place gets a real allowance so he can rejoin instead of trailing forever.
            if (slotDistance <= 1.25D) return 1.0D;
            return 1.0D + 0.22D * Math.min(1.0D, (slotDistance - 1.25D) / 6.0D);
        }
        if (slotDistance <= 1.55D) return 1.0D;
        return 1.0D + 0.25D * Math.min(1.0D, (slotDistance - 1.55D) / 6.5D);
    }

    /**
     * Vacancy refill: the man directly behind in the same file steps into the vacant place, and
     * so on down the file, so the front rank closes up and the gap ends at the rear.
     */
    private static void refillVacancy(State state, FormationSlotMath.Offset vacant) {
        FormationSlotMath.Offset hole = vacant;
        for (int guard = 0; guard < 64; guard++) {
            UUID behind = null;
            FormationSlotMath.Offset behindOffset = null;
            for (Map.Entry<UUID, FormationSlotMath.Offset> entry : state.offsets.entrySet()) {
                FormationSlotMath.Offset o = entry.getValue();
                if (Math.abs(o.right() - hole.right()) > 0.05D || o.back() <= hole.back() + 0.05D) continue;
                if (behindOffset == null || o.back() < behindOffset.back()) { behind = entry.getKey(); behindOffset = o; }
            }
            if (behind == null) return;
            state.offsets.put(behind, hole);
            state.locked.remove(behind);
            hole = behindOffset;
        }
    }

    /** Front-rank members: the front-most man of each file. Empty when no formation exists. */
    /**
     * True for a member standing in the front rank of a Spear Hedge. The front rank is cached
     * per formation state and refreshed at most every 10 ticks, so per-soldier per-tick callers
     * cost a map lookup, never a scan of the formation.
     */
    public static boolean hedgeFrontRank(UUID groupId, UUID recruitId, long gameTime) {
        State state = groupId == null || recruitId == null ? null : STATES.get(groupId);
        if (state == null || state.kind != FormationKind.SPEAR_HEDGE) return false;
        if (state.frontRankCache == null || gameTime - state.frontRankAt >= 10L || gameTime < state.frontRankAt) {
            state.frontRankCache = frontRankOf(state);
            state.frontRankAt = gameTime;
        }
        return state.frontRankCache.contains(recruitId);
    }

    public static Set<UUID> frontRank(UUID groupId) {
        State state = groupId == null ? null : STATES.get(groupId);
        if (state == null) return Set.of();
        return frontRankOf(state);
    }

    private static Set<UUID> frontRankOf(State state) {
        Map<Long, UUID> front = new HashMap<>();
        Map<Long, Double> depth = new HashMap<>();
        for (Map.Entry<UUID, FormationSlotMath.Offset> entry : state.offsets.entrySet()) {
            long file = Math.round(entry.getValue().right() * 10.0D);
            Double best = depth.get(file);
            if (best == null || entry.getValue().back() < best) {
                depth.put(file, entry.getValue().back());
                front.put(file, entry.getKey());
            }
        }
        return new HashSet<>(front.values());
    }

    /** World position of one member's slot, or null. */
    public static Vec3 slotPosition(UUID groupId, UUID recruitId) {
        State state = groupId == null ? null : STATES.get(groupId);
        FormationSlotMath.Offset offset = state == null ? null : state.offsets.get(recruitId);
        return offset == null ? null : worldSlot(state.center, state.slotHeading, irregular(state, recruitId, offset));
    }

    /**
     * Discipline irregularity of the desired position (never of the canonical slot, which
     * rank refill and assignment keep using). Cohesion measures men against these same
     * positions, so a sloppy but steady levy is not reported as disordered.
     */
    private static FormationSlotMath.Offset irregular(State state, UUID recruitId, FormationSlotMath.Offset offset) {
        if (offset == null || !RTSServerConfig.DISCIPLINE_IRREGULARITY.get()) return offset;
        if (state.rankDepth < 0.0D) {
            java.util.Set<Double> backs = new java.util.HashSet<>();
            java.util.Set<Double> rights = new java.util.HashSet<>();
            for (FormationSlotMath.Offset o : state.offsets.values()) {
                backs.add(Math.round(o.back() * 100.0D) / 100.0D);
                rights.add(Math.round(o.right() * 100.0D) / 100.0D);
            }
            state.rankDepth = FormationIrregularity.step(backs, 1.1D);
            state.fileWidth = FormationIrregularity.step(rights, 1.0D);
        }
        if (!state.footprintSampled && !state.resolvedMembers.isEmpty()) {
            // Once per state: the widest body or mount sets the collision footprint.
            double widest = FormationIrregularity.DEFAULT_FOOTPRINT;
            for (AbstractRecruitEntity member : state.resolvedMembers) {
                Entity body = member == null ? null : controlled(member);
                if (body != null) widest = Math.max(widest, body.getBbWidth());
            }
            state.footprint = widest;
            state.footprintSampled = true;
        }
        long now = state.disciplineSampledAt;
        if (state.disciplineTick++ % 40 == 0 || now == 0L) {
            double sampled = ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager.discipline(state.groupId);
            // Gradual correction: a change of Discipline re-dresses the ranks over seconds.
            state.discipline = now == 0L ? sampled : state.discipline + (sampled - state.discipline) * 0.25D;
            state.disciplineSampledAt = 1L;
        }
        return FormationIrregularity.apply(offset, recruitId, state.discipline, state.rankDepth, state.fileWidth,
                state.footprint, RTSServerConfig.FORMATION_CLEARANCE.get());
    }

    private static boolean drive(
            ServerLevel level,
            AbstractRecruitEntity recruit,
            Mob mover,
            Vec3 desired,
            Agent agent,
            boolean dispersed,
            Vec3 slotVelocity,
            double catchUpScale
    ) {
        double horizontal = horizontalDistanceSq(mover.position(), desired);
        double vertical = Math.abs(mover.getY() - desired.y);
        long now = level.getGameTime();
        boolean freshSlotMotion = slotVelocity != null
                && (slotVelocity.x * slotVelocity.x + slotVelocity.z * slotVelocity.z > 1.0E-6D);
        boolean slotMoving = freshSlotMotion;
        if (!slotMoving && horizontal <= SLOT_LOCK_DISTANCE_SQ && vertical <= 0.70D) {
            mover.getNavigation().stop();
            Vec3 velocity = mover.getDeltaMovement();
            mover.setDeltaMovement(0.0D, velocity.y, 0.0D);
            agent.clearPath();
            agent.manualControl = false;
            agent.steeringTarget = desired;
            return true;
        }

        // On stairs/ladders use the shape-aware tactical waypoints exclusively. Local
        // steering is deliberately disabled there because its lateral correction can
        // pull a member toward the outside edge of a stair.
        // Direct spring steering is only for final, local slot adjustment. A real
        // laggard follows a route; it does not slide diagonally toward a moving magnet.
        // A mounted laggard rejoins by riding straight at his moving slot whenever the line
        // is proven clear (up to 14 blocks). Sending him on an A* route to where the slot
        // was made riders overshoot, turn back and chase again: the laggard loop.
        boolean mountedMember = mover != recruit;
        double localRadius = mountedMember ? 14.0D : 2.75D;
        boolean localCandidate = !dispersed && RTSServerConfig.LOCAL_STEERING.get()
                && horizontal <= localRadius * localRadius && vertical <= 1.35D;
        Boolean directSafety = localCandidate ? agent.canSteerDirect(level, mover, desired, now) : Boolean.FALSE;
        boolean fallenBehind = desired.y - mover.getY() > 0.72D;
        boolean direct = Boolean.TRUE.equals(directSafety);
        // A supported one-block rise is ordinary terrain, not evidence that the member
        // fell off the formation. Sending every rider/footman through PathNavigation at
        // the lip caused a controller handoff, bounce, random yaw and abandoned slots.
        // The direct proof already checks support, clearance, fluids and bounded drops.
        boolean ordinarySupportedRise = fallenBehind && direct
                && desired.y - mover.getY() <= 1.25D;
        if (direct && (!fallenBehind || ordinarySupportedRise)
                && !agent.stuck(mover.position(), desired, now)) {
            agent.clearPath();
            agent.beginManual(mover);
            agent.steeringTarget = desired;
            boolean manual = LocalFormationSteering.steer(level, recruit, mover, desired,
                    RecruitRuntimeRegistry.brain(recruit).desiredVelocity(), catchUpScale);
            agent.manualControl = manual;
            if (!manual) {
                agent.directSafe = false;
                agent.directBlockedUntil = now + 12L;
            }
            return false;
        }

        boolean fellOffConstrainedRoute = dispersed && fallenBehind
                && !agent.path.points().isEmpty()
                && agent.pathDeviationSq(mover.position()) > 0.85D * 0.85D;
        if (fellOffConstrainedRoute) {
            // A member knocked off stairs must start a route from its landing point.
            // Continuing toward an upper stale waypoint makes it jump against the side.
            agent.clearPath();
            agent.nextPlanAt = 0L;
        }
        // Moving slots must not invalidate individual paths every few ticks. Replan only
        // after a material route change; the final desired slot is still followed live.
        // A marching slot moves continuously; a mounted route is only replaced once the slot
        // has moved well away from it, otherwise the rider replans before he can follow it.
        double goalTolerance = dispersed ? 1.50D : mountedMember && slotMoving ? 5.0D : 2.50D;
        boolean goalChanged = agent.goal == null || agent.goal.distanceToSqr(desired) > goalTolerance * goalTolerance;
        boolean needsPath = agent.path.points().isEmpty() || agent.index >= agent.path.points().size()
                || goalChanged || !agent.path.isValid(level);
        if (needsPath && directSafety != null && !agent.pathPending && now >= agent.nextPlanAt) {
            // Route every member to its assigned grounded slot. Sending distant members
            // to the formation centre made outer-rank soldiers perpetually qualify as
            // laggards, so half the line collected in a circling central moshpit instead
            // of ever being released to their real slots. TacticalPathfinder applies the
            // same support, fluid and canyon checks to these per-slot routes.
            // Lead a moving slot: route to where it will be when the rider gets there.
            // agent.goal keeps the slot itself, so the lead does not read as a moved goal.
            Vec3 pathGoal = desired;
            double leadTicks = mountedMember && slotMoving ? Math.min(60.0D, Math.sqrt(horizontal) / 0.35D) : 0.0D;
            Vec3 routeTarget = leadTicks > 0.0D
                    ? desired.add(slotVelocity.x * leadTicks, 0.0D, slotVelocity.z * leadTicks) : desired;
            long pathGeneration = agent.pathGeneration;
            RecruitAIScheduler.Priority priority = catchUpScale > 1.0D
                    ? RecruitAIScheduler.Priority.HIGH : RecruitAIScheduler.Priority.MEDIUM;
            TacticalPathfinder.SearchSession search = TacticalPathfinder.begin(
                    level, mover, mover.position(), routeTarget, MAX_AGENT_SEARCH);
            agent.pathPending = RecruitAIScheduler.submitIncremental(
                    priority,
                    RecruitAIScheduler.WorkType.AGENT_PATH,
                    recruit.getUUID(),
                    deadlineNanos -> {
                        try {
                            if (!recruit.isAlive() || recruit.isRemoved() || mover.isRemoved()
                                    || RecruitRuntimeRegistry.brain(recruit).authority()
                                    != RecruitRuntimeBrain.MovementAuthority.RTS_FORMATION
                                    || agent.pathGeneration != pathGeneration || agent.retired) {
                                agent.pathPending = false;
                                return true;
                            }
                            if (!search.advance(deadlineNanos)) return false;
                            TacticalPathfinder.Route planned = search.result();
                            if (agent.pathGeneration != pathGeneration || agent.retired) {
                                agent.pathPending = false;
                                return true;
                            }
                            agent.path = planned;
                            RecruitRuntimeMetrics.AGENT_PATHS.increment();
                            RecruitRuntimeMetrics.RECOVERY_PATHS.increment();
                            if (agent.path.points().isEmpty()) RecruitRuntimeMetrics.PATH_FAILURES.increment();
                            agent.index = routeResumeIndex(agent.path.points(), mover.position());
                            agent.goal = pathGoal;
                            agent.plannedAt = level.getGameTime();
                            agent.resetProgress(mover.position(), pathGoal, level.getGameTime());
                            agent.nextPlanAt = level.getGameTime() + (agent.path.points().isEmpty() ? 20L : 8L);
                            agent.pathPending = false;
                            return true;
                        } catch (RuntimeException exception) {
                            agent.pathPending = false;
                            throw exception;
                        }
                    }
            );
        }

        if (agent.path.points().isEmpty()) {
            if (agent.pathPending) {
                // Do not let vanilla navigation undo the canyon-safe tactical search.
                // Coast on the already accepted tangent while the bounded job finishes;
                // repeated damping here used to stop an entire cavalry line for several
                // ticks before it abruptly resumed.
                agent.beginManual(mover);
                Vec3 motion = mover.getDeltaMovement();
                double horizontalSpeed = Math.sqrt(motion.x * motion.x + motion.z * motion.z);
                if (horizontalSpeed > 0.012D) {
                    double retained = Math.max(0.012D, horizontalSpeed * 0.992D) / horizontalSpeed;
                    mover.setDeltaMovement(motion.x * retained, motion.y, motion.z * retained);
                }
                agent.steeringTarget = desired;
                return false;
            }
            if (mover.isInWater()) {
                if (agent.waterRecoveryTarget == null || now >= agent.nextWaterRecoveryProbe) {
                    agent.waterRecoveryTarget = TacticalPathfinder.nearestShore(
                            level, mover, mover.position(), 10);
                    agent.nextWaterRecoveryProbe = now + 20L;
                }
                Vec3 shore = agent.waterRecoveryTarget;
                if (shore != null) {
                    agent.beginManual(mover);
                    agent.steeringTarget = shore;
                    LocalFormationSteering.steer(level, recruit, mover, shore,
                            RecruitRuntimeRegistry.brain(recruit).desiredVelocity(), catchUpScale);
                    return false;
                }
            }
            // Use Minecraft's navigator only when a completed bounded tactical search
            // found no route. Keep the fallback on the assigned grounded slot so it can
            // never become a permanent centre target.
            agent.manualControl = false;
            agent.steeringTarget = desired;
            mover.getNavigation().moveTo(desired.x, desired.y, desired.z,
                    navigationSpeed(recruit) * catchUpScale);
            return false;
        }

        Vec3 waypoint = desired;
        if (!agent.path.points().isEmpty() && agent.index < agent.path.points().size()) {
            waypoint = agent.path.points().get(agent.index);
            if (horizontalDistanceSq(mover.position(), waypoint) < 0.42D * 0.42D
                    && Math.abs(mover.getY() - waypoint.y) < 0.75D) {
                agent.index++;
                if (agent.index < agent.path.points().size()) waypoint = agent.path.points().get(agent.index);
                else waypoint = desired;
            }
        }

        BlockPos feet = BlockPos.containing(mover.position());
        BlockPos waypointBlock = BlockPos.containing(waypoint);
        boolean climbing = TacticalPathfinder.isClimbable(level, feet)
                || TacticalPathfinder.isClimbable(level, waypointBlock);
        agent.steeringTarget = waypoint;
        agent.beginManual(mover);
        if (mover.isInWater() || TacticalPathfinder.isWaterTarget(level, waypoint)) {
            LocalFormationSteering.steer(level, recruit, mover, waypoint,
                    RecruitRuntimeRegistry.brain(recruit).desiredVelocity(), catchUpScale);
            return false;
        }
        if (climbing && waypoint.y > mover.getY() + 0.15D) {
            double dx = waypoint.x - mover.getX();
            double dz = waypoint.z - mover.getZ();
            Vec3 velocity = mover.getDeltaMovement();
            mover.setDeltaMovement(clamp(dx * 0.16D * catchUpScale, -0.14D, 0.14D),
                    Math.max(0.14D * catchUpScale, velocity.y),
                    clamp(dz * 0.16D * catchUpScale, -0.14D, 0.14D));
        } else {
            Vec3 supportedRise = TacticalPathfinder.supportedRiseAhead(level, mover,
                    waypoint.subtract(mover.position()));
            if (supportedRise != null || (waypoint.y > mover.getY() + 0.45D
                    && horizontalDistanceSq(mover.position(), waypoint) < 2.25D * 2.25D)) {
                mover.getJumpControl().jump();
                if (recruit.getVehicle() == mover && mover.onGround()) {
                    Vec3 motion = mover.getDeltaMovement();
                    Vec3 toward = waypoint.subtract(mover.position()).multiply(1.0D, 0.0D, 1.0D);
                    double speed = Math.max(0.12D, Math.hypot(motion.x, motion.z));
                    if (toward.lengthSqr() > 1.0E-6D) toward = toward.normalize().scale(speed);
                    else toward = new Vec3(motion.x, 0.0D, motion.z);
                    mover.setDeltaMovement(toward.x, Math.max(motion.y, 0.52D), toward.z);
                    mover.hasImpulse = true;
                }
            }
            mover.getMoveControl().setWantedPosition(waypoint.x, waypoint.y, waypoint.z,
                    navigationSpeed(recruit) * catchUpScale);
        }
        return false;
    }

    private static void advanceAlongRoute(State state, double step) {
        if (state.route.points().isEmpty()) return;
        while (step > 1.0E-5D && state.routeIndex < state.route.points().size()) {
            Vec3 target = state.route.points().get(state.routeIndex);
            Vec3 delta = target.subtract(state.center);
            double distance = delta.length();
            if (distance <= step) {
                state.center = target;
                step -= distance;
                state.routeIndex++;
            } else {
                state.center = state.center.add(delta.scale(step / distance));
                step = 0.0D;
            }
            rememberTrail(state, state.center);
        }
        if (state.routeIndex >= state.route.points().size() && state.route.complete()) {
            state.center = effectiveDestination(state);
            rememberTrail(state, state.center);
            if (horizontalDistanceSq(state.center, state.destination) > 0.16D
                    || Math.abs(state.center.y - state.destination.y) > 0.65D) {
                state.route = TacticalPathfinder.Route.EMPTY;
                state.routeIndex = 0;
                state.routeGoal = null;
            }
        } else if (state.routeIndex >= state.route.points().size()) {
            state.pendingRouteContinuity = state.lastTravelVelocity.x * state.lastTravelVelocity.x
                    + state.lastTravelVelocity.z * state.lastTravelVelocity.z > 1.0E-6D;
            state.pendingRouteDistance = 0.0D;
            state.route = TacticalPathfinder.Route.EMPTY;
            state.routeIndex = 0;
            state.routeGoal = null;
        }
    }

    private static Vec3 continueWhileRoutePending(
            ServerLevel level,
            Mob representative,
            State state,
            double requestedStep
    ) {
        double remaining = MAX_PENDING_ROUTE_CONTINUITY - state.pendingRouteDistance;
        if (remaining <= 1.0E-5D || requestedStep <= 1.0E-5D) return null;
        Vec3 tangent = new Vec3(state.lastTravelVelocity.x, 0.0D, state.lastTravelVelocity.z);
        if (tangent.lengthSqr() < 1.0E-6D) return null;
        double step = Math.min(requestedStep, remaining);
        Vec3 proposed = state.center.add(tangent.normalize().scale(step));
        Vec3 supported = TacticalPathfinder.standableAt(level, representative,
                new Vec3(proposed.x, state.center.y, proposed.z));
        if (supported == null) return null;
        double elevation = supported.y - state.center.y;
        if (elevation > 1.25D || elevation < -0.60D) return null;
        return new Vec3(proposed.x, supported.y, proposed.z);
    }

    /** Resume ahead of the nearest route point after movement continued during planning. */
    private static int routeResumeIndex(List<Vec3> points, Vec3 position) {
        if (points == null || points.isEmpty()) return 0;
        int nearest = 0;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < points.size(); i++) {
            Vec3 point = points.get(i);
            double distance = horizontalDistanceSq(point, position)
                    + Math.abs(point.y - position.y) * 0.20D;
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = i;
            }
        }
        return Math.min(points.size() - 1, nearest + 1);
    }

    private static Vec3 trailPosition(State state, int memberIndex) {
        if (state.trail.isEmpty()) return state.center;
        int behind = memberIndex * 5;
        int trailIndex = state.trail.size() - 1 - behind;
        if (trailIndex >= 0) return state.trail.get(trailIndex);
        double yaw = Math.toRadians(state.heading);
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw));
        return state.trail.get(0).add(forward.scale(trailIndex * 0.20D));
    }

    private static Vec3 effectiveDestination(State state) {
        if (state.route.complete() && !state.route.points().isEmpty()) {
            // Path cells are centered for safe traversal, but a translated formation may
            // have a sub-block destination. Preserve the resolved safe elevation while
            // completing the order at its exact commanded horizontal position.
            Vec3 resolved = state.route.points().get(state.route.points().size() - 1);
            Vec3 goal = state.routeGoal == null ? state.destination : state.routeGoal;
            return new Vec3(goal.x, resolved.y, goal.z);
        }
        return state.destination;
    }

    private static void rememberTrail(State state, Vec3 point) {
        if (!state.trail.isEmpty() && state.trail.last().distanceToSqr(point) < 0.025D) return;
        state.trail.add(point);
    }

    private static List<AbstractRecruitEntity> resolveMembers(MinecraftServer server, State state) {
        List<AbstractRecruitEntity> result = state.resolvedMembers;
        result.clear();
        ServerLevel level = server.getLevel(state.levelKey);
        if (level == null) return result;
        for (UUID id : state.orderedMemberIds) {
            Entity entity = level.getEntity(id);
            if (entity instanceof AbstractRecruitEntity recruit && recruit.isAlive() && !recruit.isRemoved()) {
                result.add(recruit);
            }
        }
        return result;
    }

    private static AbstractRecruitEntity resolve(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity instanceof AbstractRecruitEntity recruit && recruit.isAlive() && !recruit.isRemoved()) return recruit;
        }
        return null;
    }

    private static void claim(AbstractRecruitEntity recruit) {
        recruit.setShouldMovePos(false);
        recruit.clearMovePos();
        recruit.setShouldHoldPos(true);
        recruit.setFollowState(3);
        recruit.isInFormation = true;
        recruit.holdFormation = true;
    }

    private static void releaseMembers(MinecraftServer server, State state, boolean stop) {
        // A replaced or released state's queued path jobs must never write a path or steer again.
        state.routeGeneration++;
        RecruitAIScheduler.supersede(RecruitAIScheduler.WorkType.FORMATION_PATH, state.groupId);
        state.routePending = false;
        for (Map.Entry<UUID, Agent> entry : state.agents.entrySet()) {
            Agent agent = entry.getValue();
            agent.retired = true;
            if (agent.pathPending) RecruitAIScheduler.supersede(RecruitAIScheduler.WorkType.AGENT_PATH, entry.getKey());
            agent.pathPending = false;
            agent.clearPath();
        }
        if (server == null) return;
        releaseMountControls(state);
        for (UUID id : state.offsets.keySet()) {
            AbstractRecruitEntity recruit = resolve(server, id);
            if (recruit == null) continue;
            recruit.setShouldHoldPos(false);
            recruit.clearHoldPos();
            recruit.holdFormation = false;
            recruit.isInFormation = false;
            RecruitRuntimeRegistry.releaseFormation(recruit);
            if (stop) {
                Mob mover = controlledMob(recruit);
                if (mover != null) mover.getNavigation().stop();
                CommanderAnimationHints.clearMovement(recruit);
            }
        }
    }

    private static void removeOverlapping(MinecraftServer server, UUID replacement, Set<UUID> members) {
        for (Map.Entry<UUID, State> entry : List.copyOf(STATES.entrySet())) {
            if (entry.getKey().equals(replacement) || java.util.Collections.disjoint(entry.getValue().offsets.keySet(), members)) {
                continue;
            }
            if (STATES.remove(entry.getKey(), entry.getValue())) releaseMembers(server, entry.getValue(), false);
        }
    }

    private static void invalidateRoutes(State state) {
        invalidateRoutes(state, false);
    }

    private static void invalidateRoutes(State state, boolean preserveMomentum) {
        state.pendingRouteContinuity = preserveMomentum
                && state.lastTravelVelocity.x * state.lastTravelVelocity.x
                + state.lastTravelVelocity.z * state.lastTravelVelocity.z > 1.0E-6D;
        state.pendingRouteDistance = 0.0D;
        state.routeGeneration++;
        if (STATES.get(state.groupId) == state) state.movementGeneration = MovementGenerations.advance(state.groupId);
        // The old destination's search can never apply; free its slot so the new one starts now.
        RecruitAIScheduler.supersede(RecruitAIScheduler.WorkType.FORMATION_PATH, state.groupId);
        state.routePending = false;
        state.route = TacticalPathfinder.Route.EMPTY;
        state.routeGoal = null;
        state.routeIndex = 0;
        state.nextRouteAt = 0L;
        state.dispersed = false;
        state.agents.values().forEach(Agent::clearPath);
    }

    private static Entity controlled(AbstractRecruitEntity recruit) {
        return recruit.getVehicle() instanceof Mob ? recruit.getVehicle() : recruit;
    }

    private static Mob controlledMob(AbstractRecruitEntity recruit) {
        Entity controlled = controlled(recruit);
        return controlled instanceof Mob mob ? mob : null;
    }

    private static boolean reusableCenter(State old, List<AbstractRecruitEntity> units) {
        if (old == null || old.center == null || units.size() != old.offsets.size()) return false;
        for (AbstractRecruitEntity unit : units) {
            if (!old.offsets.containsKey(unit.getUUID())) return false;
        }
        return true;
    }

    private static Vec3 supportedFormationCenter(
            ServerLevel level,
            List<AbstractRecruitEntity> units,
            double fallbackY
    ) {
        double x = 0.0D, z = 0.0D;
        List<Double> elevations = new ArrayList<>(units.size());
        for (AbstractRecruitEntity unit : units) {
            Entity controlled = controlled(unit);
            x += controlled.getX();
            z += controlled.getZ();
            if (Double.isFinite(controlled.getY())) elevations.add(controlled.getY());
        }
        double inverse = 1.0D / units.size();
        elevations.sort(Double::compareTo);
        // Resolve the averaged horizontal centre onto a real surface. Pairing averaged X/Z
        // with a member's median Y can create a point in unsupported air when ranks span a
        // ledge, causing every later order to begin with an impossible route seed.
        double routeY = elevations.isEmpty() ? fallbackY : elevations.get((elevations.size() - 1) / 2);
        Vec3 candidate = new Vec3(x * inverse, routeY, z * inverse);
        return supportedRouteSeed(level, units, candidate);
    }

    private static Vec3 supportedRouteSeed(
            ServerLevel level,
            List<AbstractRecruitEntity> units,
            Vec3 candidate
    ) {
        Mob representative = units.stream()
                .map(NativeFormationController::controlledMob)
                .filter(java.util.Objects::nonNull)
                .min(Comparator.comparingDouble(mob -> horizontalDistanceSq(mob.position(), candidate)))
                .orElse(null);
        if (representative == null) return candidate;
        Vec3 supported = TacticalPathfinder.standableAt(level, representative, candidate);
        // Never turn an averaged centre above a cave into a route seeded on its floor.
        // If the averaged column has no same-level support, prefer nearby formation-level
        // support and finally the closest live member as a guaranteed physical start.
        if (supported != null && supported.y < candidate.y - 1.25D) supported = null;
        if (supported == null) {
            supported = TacticalPathfinder.nearestFormationStandable(level, representative, candidate);
        }
        return supported == null ? representative.position() : supported;
    }

    private static Vec3 average(Iterable<Vec3> positions) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        int count = 0;
        for (Vec3 position : positions) {
            if (position == null) continue;
            x += position.x;
            y += position.y;
            z += position.z;
            count++;
        }
        return count == 0 ? Vec3.ZERO : new Vec3(x / count, y / count, z / count);
    }

    private static List<FormationSlotMath.Point> worldSlotPoints(
            Vec3 center,
            float heading,
            List<FormationSlotMath.Offset> offsets
    ) {
        return offsets.stream().map(offset -> {
            Vec3 slot = worldSlot(center, heading, offset);
            return new FormationSlotMath.Point(slot.x, slot.z);
        }).toList();
    }

    private static Vec3 worldSlot(Vec3 center, float heading, FormationSlotMath.Offset offset) {
        double yaw = Math.toRadians(heading);
        Vec3 forward = new Vec3(-Math.sin(yaw), 0.0D, Math.cos(yaw));
        Vec3 right = new Vec3(forward.z, 0.0D, -forward.x);
        return center.add(right.scale(offset.right())).add(forward.scale(-offset.back()));
    }

    private static float headingTo(Vec3 from, Vec3 to, float fallback) {
        double dx = to.x - from.x;
        double dz = to.z - from.z;
        return dx * dx + dz * dz < 1.0E-6D
                ? fallback : (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /**
     * A mounted formation owns the horse's locomotion. This high-priority, flag-only goal
     * prevents horse wandering and panic goals from competing with the rider's formation
     * brain while leaving MoveControl, JumpControl and animation ticking available.
     */
    private static void syncMountControl(State state, AbstractRecruitEntity rider, Mob mover) {
        UUID riderId = rider.getUUID();
        MountControl lease = state.mountControls.get(riderId);
        if (mover == rider) {
            if (lease != null) {
                lease.release();
                state.mountControls.remove(riderId);
            }
            return;
        }
        if (lease == null || lease.mount != mover) {
            if (lease != null) lease.release();
            lease = new MountControl(rider, mover);
            state.mountControls.put(riderId, lease);
            ((MobGoalAccess) mover).rts$getGoals().addGoal(-10, lease.goal);
        }
        mover.setTarget(null);
    }

    private static void releaseMountControls(State state) {
        for (MountControl control : state.mountControls.values()) control.release();
        state.mountControls.clear();
    }

    /** Single rotation owner for both stable route travel and ordered final facing. */
    private static void applyFormationFacing(AbstractRecruitEntity recruit, Mob mover, float yaw) {
        float previousYaw = mover.getYRot();
        recruit.ownerRot = yaw;
        recruit.setYRot(yaw);
        recruit.setYBodyRot(yaw);
        recruit.setYHeadRot(yaw);
        recruit.yRotO = previousYaw;
        recruit.yBodyRotO = previousYaw;
        recruit.yHeadRotO = previousYaw;
        if (mover != recruit) {
            mover.setYRot(yaw);
            mover.setYBodyRot(yaw);
            mover.setYHeadRot(yaw);
            mover.yRotO = previousYaw;
            mover.yBodyRotO = previousYaw;
            mover.yHeadRotO = previousYaw;
        }
    }

    private static double navigationSpeed(AbstractRecruitEntity recruit) {
        if (recruit.getVehicle() != null) return MOUNTED_NAV_SPEED;
        return RTSMovementBoostManager.isHastyActive(recruit.getGroup()) ? 1.0D : FOOT_NAV_SPEED;
    }

    private static boolean carriesMoraleItem(AbstractRecruitEntity recruit) {
        return MoraleItemRegistry.carries(recruit);
    }

    private static double horizontalDistanceSq(Vec3 a, Vec3 b) {
        double dx = a.x - b.x;
        double dz = a.z - b.z;
        return dx * dx + dz * dz;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static final class State {
        final UUID groupId;
        final UUID ownerId;
        final ResourceKey<Level> levelKey;
        final FormationKind kind;
        final Map<UUID, FormationSlotMath.Offset> offsets;
        final Map<UUID, Float> facings;
        final Map<UUID, Integer> order = new HashMap<>();
        final Map<UUID, Agent> agents = new HashMap<>();
        final Map<UUID, MountControl> mountControls = new HashMap<>();
        final Set<UUID> locked = new HashSet<>();
        final List<UUID> orderedMemberIds = new ArrayList<>();
        final List<AbstractRecruitEntity> resolvedMembers = new ArrayList<>();
        final Vec3RingBuffer trail;
        final boolean hold;
        final float heading;
        Vec3 center;
        Vec3 destination;
        Vec3 velocity = Vec3.ZERO;
        Vec3 lastTravelVelocity = Vec3.ZERO;
        TacticalPathfinder.Route route = TacticalPathfinder.Route.EMPTY;
        Vec3 routeGoal;
        int routeIndex;
        int laggards;
        float travelHeading;
        int emptyTicks;
        int consecutiveFailures;
        boolean dispersed;
        boolean routePending;
        long routeGeneration;
        /** The regiment's movement generation this state was created for (see MovementGenerations). */
        long movementGeneration;
        long nextRouteAt;
        long lastRouteSyncAt = Long.MIN_VALUE;
        boolean lastSyncedMoving;
        Vec3 lastSlotSyncDestination;
        float lastSlotSyncHeading;
        int lastSlotSyncCount;
        long lastSlotSyncAt = Long.MIN_VALUE;
        float slotHeading;
        double cohesionScale = 0.20D;
        double rankDepth = -1.0D;
        double fileWidth = 1.0D;
        /** Widest body or mount among the members, sampled with the spacing. */
        double footprint = FormationIrregularity.DEFAULT_FOOTPRINT;
        Set<UUID> frontRankCache;
        long frontRankAt;
        boolean footprintSampled;
        double discipline = 30.0D;
        long disciplineSampledAt;
        long disciplineTick;
        double pendingRouteDistance;
        boolean pendingRouteContinuity;

        State(UUID groupId, UUID ownerId, ResourceKey<Level> levelKey, FormationKind kind,
              float heading, Vec3 center, Vec3 destination,
              Map<UUID, FormationSlotMath.Offset> offsets, Map<UUID, Float> facings, boolean hold) {
            this.groupId = groupId;
            this.ownerId = ownerId;
            this.levelKey = levelKey;
            this.kind = kind;
            this.heading = heading;
            this.travelHeading = heading;
            this.slotHeading = heading;
            this.center = center;
            this.destination = destination;
            this.offsets = new LinkedHashMap<>(offsets);
            this.facings = new HashMap<>(facings);
            this.hold = hold;
            rebuildTransitOrder(this);
            this.orderedMemberIds.addAll(this.offsets.keySet());
            this.orderedMemberIds.sort(Comparator.comparingInt(id -> this.order.getOrDefault(id, Integer.MAX_VALUE)));
            this.trail = new Vec3RingBuffer(Math.max(32, this.offsets.size() * 6));
            rememberTrail(this, center);
        }
    }

    /** Fixed-capacity trail with constant-time eviction; preserves the former indexed semantics. */
    private static final class Vec3RingBuffer {
        private final Vec3[] values;
        private int head;
        private int size;

        Vec3RingBuffer(int capacity) {
            values = new Vec3[Math.max(1, capacity)];
        }

        void add(Vec3 value) {
            if (size < values.length) {
                values[(head + size++) % values.length] = value;
            } else {
                values[head] = value;
                head = (head + 1) % values.length;
            }
        }

        Vec3 get(int index) {
            if (index < 0 || index >= size) throw new IndexOutOfBoundsException(index);
            return values[(head + index) % values.length];
        }

        Vec3 last() {
            return get(size - 1);
        }

        int size() { return size; }

        boolean isEmpty() { return size == 0; }

        void clear() {
            java.util.Arrays.fill(values, null);
            head = 0;
            size = 0;
        }
    }

    private static final class MountControl {
        final AbstractRecruitEntity rider;
        final Mob mount;
        final Goal goal;
        boolean released;

        MountControl(AbstractRecruitEntity rider, Mob mount) {
            this.rider = rider;
            this.mount = mount;
            RTSMountControlRegistry.claim(mount);
            this.goal = new Goal() {
                {
                    setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP, Flag.TARGET));
                }

                @Override
                public boolean canUse() {
                    return rider.isAlive() && !rider.isRemoved() && rider.getVehicle() == mount;
                }

                @Override
                public boolean canContinueToUse() {
                    return canUse();
                }

                @Override
                public void tick() {
                    mount.setTarget(null);
                }
            };
        }

        void release() {
            if (released) return;
            released = true;
            ((MobGoalAccess) mount).rts$getGoals().removeGoal(goal);
            RTSMountControlRegistry.release(mount);
        }
    }

    private static final class Agent {
        final int steeringPhase;
        /** Set when the owning formation state is replaced or released. */
        boolean retired;
        TacticalPathfinder.Route path = TacticalPathfinder.Route.EMPTY;
        Vec3 goal;
        int index;
        long plannedAt;
        long nextPlanAt;
        boolean pathPending;
        boolean manualControl;
        long pathGeneration;
        Vec3 lastProgressPosition;
        Vec3 lastProgressGoal;
        double lastProgressDistanceSq = Double.POSITIVE_INFINITY;
        long lastProgressAt;
        Vec3 directGoal;
        Boolean directSafe;
        long directStartRevision = Long.MIN_VALUE;
        long directGoalRevision = Long.MIN_VALUE;
        Vec3 groundingGoal;
        Vec3 groundedGoal;
        Vec3 steeringTarget;
        long groundingRevision = Long.MIN_VALUE;
        long directBlockedUntil;
        Vec3 waterRecoveryTarget;
        long nextWaterRecoveryProbe;

        Agent(UUID recruitId) {
            steeringPhase = Math.floorMod(recruitId.hashCode(), 10);
        }

        void beginManual(Mob mover) {
            if (!manualControl) {
                Vec3 momentum = mover.getDeltaMovement();
                mover.getNavigation().stop();
                // Navigation ownership changes must not create a one-tick zero velocity
                // pulse that restarts custom walking or galloping animations.
                mover.setDeltaMovement(momentum);
                manualControl = true;
            }
        }

        void clearPath() {
            pathGeneration++;
            path = TacticalPathfinder.Route.EMPTY;
            goal = null;
            index = 0;
        }

        void resetProgress(Vec3 position, Vec3 destination, long now) {
            lastProgressPosition = position;
            lastProgressGoal = destination;
            lastProgressDistanceSq = position.distanceToSqr(destination);
            lastProgressAt = now;
        }

        boolean stuck(Vec3 position, Vec3 destination, long now) {
            double distanceSq = position.distanceToSqr(destination);
            if (lastProgressPosition == null || lastProgressGoal == null
                    // A walking slot can advance only a few hundredths of a block per
                    // tick. Treat that as movement instead of forcing a path-controller
                    // reset every fourteen ticks.
                    || horizontalDistanceSq(lastProgressGoal, destination) > 0.01D * 0.01D
                    || horizontalDistanceSq(lastProgressPosition, position) > 0.03D * 0.03D
                    || distanceSq + 0.0025D < lastProgressDistanceSq) {
                lastProgressPosition = position;
                lastProgressGoal = destination;
                lastProgressDistanceSq = distanceSq;
                lastProgressAt = now;
                return false;
            }
            return now - lastProgressAt >= 30L;
        }

        double pathDeviationSq(Vec3 position) {
            if (path.points().isEmpty()) return Double.POSITIVE_INFINITY;
            double nearest = Double.POSITIVE_INFINITY;
            int start = Math.max(0, index - 1);
            int end = Math.min(path.points().size(), index + 3);
            for (int i = start; i < end; i++) {
                nearest = Math.min(nearest, horizontalDistanceSq(position, path.points().get(i)));
            }
            return nearest;
        }

        Boolean canSteerDirect(ServerLevel level, Mob mover, Vec3 destination, long now) {
            if (now < directBlockedUntil) return Boolean.FALSE;
            long startRevision = TacticalTerrainRevisions.revisionAt(level, mover.position());
            long goalRevision = TacticalTerrainRevisions.revisionAt(level, destination);
            boolean goalMoved = directGoal == null || directGoal.distanceToSqr(destination) > 1.5D * 1.5D;
            boolean terrainChanged = startRevision != directStartRevision || goalRevision != directGoalRevision;
            if (goalMoved || terrainChanged) {
                directGoal = destination;
                directSafe = TacticalPathfinder.canSteerDirect(level, mover, destination);
                directStartRevision = startRevision;
                directGoalRevision = goalRevision;
            } else if (Math.floorMod(now, 10L) == steeringPhase) {
                directSafe = TacticalPathfinder.canSteerDirect(level, mover, destination);
            }
            return directSafe;
        }

        Vec3 grounded(ServerLevel level, Mob mover, Vec3 desired) {
            long revision = TacticalTerrainRevisions.revisionAt(level, desired);
            boolean movedColumn = groundingGoal == null
                    || horizontalDistanceSq(groundingGoal, desired) > 0.35D * 0.35D
                    || Math.abs(groundingGoal.y - desired.y) > 0.55D;
            if (movedColumn || revision != groundingRevision) {
                groundingGoal = desired;
                groundingRevision = revision;
                groundedGoal = TacticalPathfinder.standableAt(level, mover, desired);
                if (groundedGoal != null && groundedGoal.y < desired.y - 1.25D) groundedGoal = null;
                if (groundedGoal == null) {
                    groundedGoal = TacticalPathfinder.nearestFormationStandable(level, mover, desired);
                }
                // A wide formation may place an outer slot over a cave even though its
                // centre route is safe. Hold this member on its present supported column
                // until the moving stencil offers a safe slot; never path toward air.
                if (groundedGoal == null) {
                    groundedGoal = TacticalPathfinder.standableAt(level, mover, mover.position());
                    if (groundedGoal == null) groundedGoal = mover.position();
                }
            }
            return groundedGoal;
        }
    }
}
