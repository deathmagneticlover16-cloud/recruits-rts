package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.FactionEvents;
import com.talhanation.recruits.RecruitEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.IStrategicFire;
import com.talhanation.recruits.util.FormationUtils;
import com.talhanation.recruits.world.RecruitsGroup;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.animation.CommanderAnimationHints;
import ee.lastpagans.recruitsrtscamera.api.RoutedDesertersEvent;
import ee.lastpagans.recruitsrtscamera.combat.RTSGroupAttackManager;
import ee.lastpagans.recruitsrtscamera.combat.ThrowableWeaponManager;
import ee.lastpagans.recruitsrtscamera.formation.FormationRuntime;
import ee.lastpagans.recruitsrtscamera.formation.CustomFormationExecutor;
import ee.lastpagans.recruitsrtscamera.mixin.MobGoalAccess;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import ee.lastpagans.recruitsrtscamera.persistence.RTSRoutingSavedData;
import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The single escape authority: routed groups (and ordered withdrawals) retreat, then either
 * rally under friendly numerical support or desert.
 *
 * <p>On rout every order, charge, target lease, cavalry run and volley is cancelled and the
 * formation released. Each man flees individually: the regiment's outward heading blended with
 * his own way away from the nearest local threat. Safety is judged for the group as a whole
 * (survivors, threats near the body, pursuit, recent damage) over a continuous safe window with
 * hysteresis. The rally centre is the survivor nearest the body's median, pushed away from any
 * enemy line; the rally finishes when a sufficient body has formed (not every last man), and
 * command returns in Hold facing back toward the danger.</p>
 *
 * <p>Threading: all routing state ({@link #ACTIVE}, {@link RTSRoutingSavedData}, escape goals)
 * is owned by the server thread. Living ticks, deaths and unloads that a performance mod fires
 * on worker threads only read state; their mutations are queued through
 * {@link ServerThreadGate} and replayed on the server thread before the next routing pass.
 * The 0.24.15 crash (ArrayIndexOutOfBounds in onLevelTick) was a worker-thread
 * {@code ACTIVE.put} resizing the HashMap while the server thread copied its values.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RoutedGroupManager {
    private static final String KEY = "RecruitsRTSCameraRout";
    private static final double ESCAPE_SPEED = 1.0D;
    private static final int ESCAPE_REPATH_TICKS = 10;
    /** A threat inside this radius of the body resets the safe window. */
    private static final double DANGER_RADIUS = 24.0D;
    /** No threat may be inside this radius for the safe window to grow (24..32 holds it: hysteresis). */
    private static final double SAFE_RADIUS = 32.0D;
    private static final double MIN_ESCAPE_DISTANCE = 24.0D;
    private static final long RECENT_DAMAGE_TICKS = 100L;
    /** Share of loaded rallying men that must stand in their places for the rally to finish. */
    private static final double RALLY_ASSEMBLED_SHARE = 0.70D;
    private static final int RALLY_TIMEOUT_TICKS = 20 * 30;
    private static final double RALLY_TIMEOUT_SHARE = 0.50D;
    private static final double LOCAL_FLEE_RADIUS = 16.0D;
    /** Continuous verified-safe seconds per routing group (runtime; rebuilt after restart). */
    private static final Map<UUID, Double> SAFE_SECONDS = new ConcurrentHashMap<>();
    /** Written only on the server thread; concurrent so worker-thread reads stay consistent. */
    private static final Map<UUID, EscapeGoal> ACTIVE = new ConcurrentHashMap<>();
    /** Recruits whose off-thread living tick already queued one server-thread enforcement. */
    private static final Set<UUID> ENFORCE_QUEUED = ConcurrentHashMap.newKeySet();

    private RoutedGroupManager() { }

    public static boolean isRouting(AbstractRecruitEntity recruit) {
        if (recruit == null || !(recruit.level() instanceof ServerLevel level)) return false;
        UUID id = recruit.getUUID();
        if (RTSRoutingSavedData.get(level).member(id) != null || ACTIVE.containsKey(id)) return true;
        // The entity NBT marker only matters for stale cleanup, which enforce() performs on the
        // server thread. Never read another entity's CompoundTag from a worker thread.
        return ServerThreadGate.onServerThread(level) && recruit.getPersistentData().contains(KEY);
    }

    public static boolean isGroupRouting(UUID id) {
        var server = ServerLifecycleHooks.getCurrentServer();
        return id != null && server != null && RTSRoutingSavedData.get(server.overworld()).containsGroup(id);
    }

    public static boolean isGroupRallying(UUID id) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (id == null || server == null) return false;
        RTSRoutingSavedData.Rout rout = RTSRoutingSavedData.get(server.overworld()).group(id);
        return rout != null && rout.rallying;
    }

    /** True while the group is executing an ordered withdrawal (not an involuntary rout). */
    public static boolean isVoluntary(UUID id) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (id == null || server == null) return false;
        RTSRoutingSavedData.Rout rout = RTSRoutingSavedData.get(server.overworld()).group(id);
        return rout != null && rout.voluntary;
    }

    public static void begin(ServerLevel level, UUID groupId, UUID ownerId,
                             List<AbstractRecruitEntity> loaded) {
        begin(level, groupId, ownerId, loaded, false);
    }

    /**
     * Start an escape. Rout and withdrawal share this one movement/rally pipeline; a voluntary
     * withdrawal differs only in that its survivors always rally (no desertion) and it costs no
     * rout shock. A rout that begins while withdrawing escalates the existing record.
     */
    /** Who started an escape: panic, the player's order, or the officer's own decision. */
    public enum Origin { ROUT, PLAYER_ORDER, OFFICER_INITIATIVE }

    private static final java.util.Map<UUID, Origin> ORIGINS = new java.util.concurrent.ConcurrentHashMap<>();

    /** Origin of the regiment's current escape, or null when it is not escaping. */
    public static Origin origin(UUID groupId) {
        return groupId == null || !isGroupRouting(groupId) ? null : ORIGINS.get(groupId);
    }

    public static void begin(ServerLevel level, UUID groupId, UUID ownerId,
                             List<AbstractRecruitEntity> loaded, boolean voluntary) {
        begin(level, groupId, ownerId, loaded, voluntary, voluntary ? Origin.PLAYER_ORDER : Origin.ROUT);
    }

    public static void begin(ServerLevel level, UUID groupId, UUID ownerId,
                             List<AbstractRecruitEntity> loaded, boolean voluntary, Origin origin) {
        if (!ServerThreadGate.onServerThread(level)) {
            List<AbstractRecruitEntity> copy = List.copyOf(loaded);
            ServerThreadGate.later(() -> begin(level, groupId, ownerId, copy, voluntary, origin));
            return;
        }
        if (RTSRoutingSavedData.get(level).containsGroup(groupId)) {
            if (!voluntary) {
                RTSRoutingSavedData.get(level).escalate(groupId);
                ORIGINS.put(groupId, Origin.ROUT);
                ee.lastpagans.recruitsrtscamera.command.OrderTransmission.cancelGroup(groupId, "Routing");
            }
            return;
        }
        Set<UUID> members = new LinkedHashSet<>();
        RecruitsGroup nativeGroup = RecruitEvents.recruitsGroupsManager == null ? null
                : RecruitEvents.recruitsGroupsManager.getGroup(groupId);
        if (nativeGroup != null && nativeGroup.members != null) members.addAll(nativeGroup.members);
        for (AbstractRecruitEntity recruit : loaded) members.add(recruit.getUUID());
        double angle = (groupId.getLeastSignificantBits() & 65535L) * (Math.PI * 2.0D / 65536.0D);
        Vec3 direction = new Vec3(Math.cos(angle), 0.0D, Math.sin(angle));
        if (!loaded.isEmpty()) {
            AbstractRecruitEntity sample = loaded.get(0);
            LivingEntity enemy = nearestThreat(sample, 48.0D);
            if (enemy != null) direction = horizontal(sample.position().subtract(enemy.position())).normalize();
        }
        RTSRoutingSavedData.get(level).begin(groupId, ownerId, members, direction, voluntary);
        ORIGINS.put(groupId, origin == null ? (voluntary ? Origin.PLAYER_ORDER : Origin.ROUT) : origin);
        // Undelivered orders are obsolete once the regiment escapes; nothing resurrects them.
        ee.lastpagans.recruitsrtscamera.command.OrderTransmission.cancelGroup(groupId, voluntary ? "Withdrawing" : "Routing");
        ChargeManager.end(groupId, ee.lastpagans.recruitsrtscamera.regiment.ChargeSession.EndReason.ROUTED, level.getGameTime());
        RTSMovementBoostManager.cancelForcedOrders(List.of(groupId));
        RTSGroupAttackManager.cancel(List.of(groupId));
        ee.lastpagans.recruitsrtscamera.combat.TacticalCombatManager.cancelGroup(groupId);
        ee.lastpagans.recruitsrtscamera.combat.CavalryTacticalController.cancelGroup(groupId);
        DrillService.stop(groupId, ee.lastpagans.recruitsrtscamera.regiment.DrillStatus.ROUTED, true);
        SAFE_SECONDS.remove(groupId);
        FormationRuntime.haltFormation(groupId);
        CustomFormationExecutor.releaseForAttack(groupId, loaded);
        for (AbstractRecruitEntity recruit : loaded) {
            ThrowableWeaponManager.cancel(recruit);
            enforce(recruit);
        }

        // Keep native bookkeeping while the retreat is visible. Command resolution is already
        // blocked by RTSRoutingSavedData, so deleting the group here only made its Commander
        // card and open command UI collapse. Remove it after the last deserter escapes or dies.
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof AbstractRecruitEntity recruit) || !isRouting(recruit)) return;
        if (ServerThreadGate.onServerThread(recruit.level())) {
            tickRouted(recruit);
        } else if (ENFORCE_QUEUED.add(recruit.getUUID())) {
            // One queued pass per recruit per tick; replayed before onLevelTick reads ACTIVE.
            ServerThreadGate.later(() -> {
                ENFORCE_QUEUED.remove(recruit.getUUID());
                if (!recruit.isRemoved()) tickRouted(recruit);
            });
        }
    }

    private static void tickRouted(AbstractRecruitEntity recruit) {
        enforce(recruit);
        if (!recruit.getPersistentData().contains(KEY)) return;
        CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
        rout.putInt("ticks", Math.min(1_000_000, rout.getInt("ticks") + 1));
    }

    /** Server thread only: installs/removes escape goals and writes {@link #ACTIVE}. */
    private static void enforce(AbstractRecruitEntity recruit) {
        if (!recruit.isAlive() || !(recruit.level() instanceof ServerLevel level)) return;
        if (!ServerThreadGate.onServerThread(level)) {
            ServerThreadGate.later(() -> enforce(recruit));
            return;
        }
        var record = RTSRoutingSavedData.get(level).member(recruit.getUUID());
        if (record == null && recruit.getPersistentData().contains(KEY)) {
            // The authoritative group was already finished while this entity's chunk was
            // unloading. Never leave a stale entity in permanent local routing state.
            CompoundTag stale = recruit.getPersistentData().getCompound(KEY);
            if (stale.hasUUID("group")) recruit.setGroupUUID(stale.getUUID("group"));
            recruit.getPersistentData().remove(KEY);
            EscapeGoal staleGoal = ACTIVE.remove(recruit.getUUID());
            if (staleGoal != null) ((MobGoalAccess) recruit).rts$getGoals().removeGoal(staleGoal);
            recruit.setListen(true);
            recruit.setFleeing(false);
            return;
        }
        if (!recruit.getPersistentData().contains(KEY)) {
            if (record == null) return;
            CompoundTag rout = new CompoundTag();
            rout.putUUID("group", record.groupId);
            rout.putUUID("owner", record.ownerId);
            Vec3 origin = controlled(recruit).position();
            rout.putDouble("x", origin.x);
            rout.putDouble("z", origin.z);
            rout.putDouble("dx", record.direction.x);
            rout.putDouble("dz", record.direction.z);
            recruit.getPersistentData().put(KEY, rout);
        }
        CompoundTag routData = recruit.getPersistentData().getCompound(KEY);
        if (record != null && record.rallying && !routData.getBoolean("rallying")) {
            routData.putBoolean("rallying", true);
            routData.putDouble("sx", record.rallyCenter.x);
            routData.putDouble("sy", record.rallyCenter.y);
            routData.putDouble("sz", record.rallyCenter.z);
            routData.putInt("rallyTicks", 0);
        }
        if (!ACTIVE.containsKey(recruit.getUUID())) {
            MobGoalAccess goals = (MobGoalAccess) recruit;
            // Keep native goals installed. The all-flags escape goal suppresses them while
            // routing and can be removed intact if the unit rallies later.
            recruit.getNavigation().stop();
            EscapeGoal escape = new EscapeGoal(recruit);
            goals.rts$getGoals().addGoal(-100, escape);
            ACTIVE.put(recruit.getUUID(), escape);
            ThrowableWeaponManager.cleanup(recruit.getUUID());
        }
        if (record != null && record.rallying) {
            prepareRallyMember(recruit, record.groupId);
        } else {
            recruit.setGroupUUID(null);
        }
        recruit.needsGroupUpdate = false;
        recruit.setListen(false);
        recruit.setAggroState(3); // Native passive state, reinforced by the target/command gates.
        recruit.setFollowState(0);
        recruit.setShouldFollow(false);
        recruit.setShouldProtect(false);
        recruit.setIsFollowing(false);
        recruit.setShouldRest(false);
        recruit.setShouldRanged(false);
        recruit.setShouldBlock(false);
        recruit.setShouldMovePos(false);
        recruit.setShouldHoldPos(false);
        recruit.clearMovePos();
        recruit.clearHoldPos();
        recruit.holdFormation = false;
        recruit.isInFormation = false;
        recruit.setFleeing(record == null || !record.rallying);
        recruit.setTarget(null);
        recruit.setLastHurtByMob(null);
        recruit.stopUsingItem();
        if (recruit instanceof IStrategicFire strategic) strategic.setShouldStrategicFire(false);
        CommanderAnimationHints.offer(recruit, CommanderAnimationHints.Hint.ROUTING, 12);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTarget(LivingChangeTargetEvent event) {
        AbstractRecruitEntity routed = routedController(event.getEntity());
        if (routed != null) event.setNewTarget(null);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(LivingAttackEvent event) {
        // This also catches a previously launched projectile or an integration trying to
        // attack directly without a target. Victims can still damage routed soldiers.
        if (!event.getEntity().level().isClientSide
                && routedController(event.getSource().getEntity()) != null) event.setCanceled(true);
    }

    private static AbstractRecruitEntity routedController(Entity entity) {
        if (entity instanceof AbstractRecruitEntity recruit && isRouting(recruit)) return recruit;
        if (entity != null) for (Entity passenger : entity.getPassengers()) {
            if (passenger instanceof AbstractRecruitEntity recruit && isRouting(recruit)) return recruit;
        }
        return null;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || level.getGameTime() % 20 != 0) return;
        Map<UUID, List<AbstractRecruitEntity>> fleeing = new HashMap<>();
        Map<UUID, List<AbstractRecruitEntity>> assembling = new HashMap<>();
        // Server thread (LevelTickEvent). ACTIVE is mutated only here or by work drained from
        // ServerThreadGate before this point, so the snapshot cannot be torn.
        for (EscapeGoal goal : new ArrayList<>(ACTIVE.values())) {
            AbstractRecruitEntity recruit = goal.recruit;
            if (recruit.level() != level || !recruit.isAlive() || recruit.isRemoved()) continue;
            CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
            if (!rout.hasUUID("group")) continue;
            (rout.getBoolean("rallying") ? assembling : fleeing)
                    .computeIfAbsent(rout.getUUID("group"), ignored -> new ArrayList<>()).add(recruit);
        }
        for (var entry : fleeing.entrySet()) {
            UUID groupId = entry.getKey();
            List<AbstractRecruitEntity> survivors = entry.getValue();
            if (assembling.containsKey(groupId)) continue;
            Safety safety = groupSafety(level, survivors);
            double window = SAFE_SECONDS.getOrDefault(groupId, 0.0D);
            if (safety == Safety.DANGER) window = 0.0D;
            else if (safety == Safety.SAFE) window += 1.0D;
            SAFE_SECONDS.put(groupId, window);
            if (window < ee.lastpagans.recruitsrtscamera.config.RTSServerConfig.RALLY_SAFE_SECONDS.get()) continue;
            SAFE_SECONDS.remove(groupId);
            if (isVoluntary(groupId) || numbersSupportRally(level, survivors)) startRally(level, groupId);
            else removeEscaped(level, groupId, survivors);
        }
        for (var entry : assembling.entrySet()) finishRallyIfReady(level, entry.getKey(), entry.getValue());
        SAFE_SECONDS.keySet().removeIf(id -> !fleeing.containsKey(id) && !RTSRoutingSavedData.get(level).containsGroup(id));
    }

    private enum Safety { DANGER, HOLD, SAFE }

    /**
     * Group-level safety: the body has run far enough, nothing hostile is near it, nothing is
     * pursuing it and nobody was hurt recently. A threat between {@value #DANGER_RADIUS} and
     * {@value #SAFE_RADIUS} blocks holds the window (hysteresis) instead of resetting it.
     */
    private static Safety groupSafety(ServerLevel level, List<AbstractRecruitEntity> survivors) {
        if (survivors.isEmpty()) return Safety.HOLD;
        long now = level.getGameTime();
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        double y = 0.0D, travelled = 0.0D;
        int young = 0;
        for (AbstractRecruitEntity recruit : survivors) {
            Entity mover = controlled(recruit);
            minX = Math.min(minX, mover.getX()); maxX = Math.max(maxX, mover.getX());
            minZ = Math.min(minZ, mover.getZ()); maxZ = Math.max(maxZ, mover.getZ());
            y += mover.getY();
            CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
            travelled += Math.hypot(mover.getX() - rout.getDouble("x"), mover.getZ() - rout.getDouble("z"));
            if (rout.getInt("ticks") < 80) young++;
            if (recruit.getLastHurtByMob() != null && now - recruit.getLastHurtByMobTimestamp() < RECENT_DAMAGE_TICKS
                    && recruit.tickCount - recruit.getLastHurtByMobTimestamp() < RECENT_DAMAGE_TICKS) return Safety.DANGER;
        }
        if (young * 2 > survivors.size()) return Safety.HOLD;
        if (travelled / survivors.size() < MIN_ESCAPE_DISTANCE) return Safety.HOLD;
        y /= survivors.size();
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(minX - SAFE_RADIUS, y - 16.0D, minZ - SAFE_RADIUS,
                maxX + SAFE_RADIUS, y + 16.0D, maxZ + SAFE_RADIUS);
        if (box.getXsize() > 192.0D || box.getZsize() > 192.0D) {
            Vec3 c = new Vec3((minX + maxX) * 0.5D, y, (minZ + maxZ) * 0.5D);
            box = new net.minecraft.world.phys.AABB(c, c).inflate(96.0D, 16.0D, 96.0D);
        }
        AbstractRecruitEntity sample = survivors.get(0);
        Safety result = Safety.SAFE;
        int checked = 0;
        for (LivingEntity threat : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (checked++ > 256) break;
            if (!isThreat(sample, threat)) continue;
            if (threat instanceof Mob mob && mob.getTarget() instanceof AbstractRecruitEntity hunted && survivors.contains(hunted)) {
                return Safety.DANGER; // pursuit
            }
            double nearest = Double.MAX_VALUE;
            for (AbstractRecruitEntity recruit : survivors) nearest = Math.min(nearest, controlled(recruit).distanceToSqr(threat));
            if (nearest < DANGER_RADIUS * DANGER_RADIUS) return Safety.DANGER;
            if (nearest < SAFE_RADIUS * SAFE_RADIUS) result = Safety.HOLD;
        }
        return result;
    }

    private static boolean numbersSupportRally(ServerLevel level, List<AbstractRecruitEntity> survivors) {
        if (survivors == null || survivors.size() < 3) return false;
        AbstractRecruitEntity sample = survivors.get(0);
        Entity center = controlled(sample);
        int friendly = survivors.size();
        int hostile = 0;
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class,
                center.getBoundingBox().inflate(72.0D, 28.0D, 72.0D))) {
            if (entity instanceof AbstractRecruitEntity recruit && recruit.isAlive()
                    && sample.getOwnerUUID() != null && sample.getOwnerUUID().equals(recruit.getOwnerUUID())
                    && !isRouting(recruit)) friendly++;
            else if (isThreat(sample, entity)) hostile++;
        }
        return friendly >= hostile;
    }

    private static void startRally(ServerLevel level, UUID groupId) {
        List<AbstractRecruitEntity> members = ACTIVE.values().stream().map(goal -> goal.recruit)
                .filter(recruit -> recruit.level() == level && recruit.isAlive())
                .filter(recruit -> {
                    CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
                    return tag.hasUUID("group") && groupId.equals(tag.getUUID("group"));
                }).sorted((a, b) -> a.getUUID().compareTo(b.getUUID())).toList();
        if (members.isEmpty()) return;
        RTSRoutingSavedData.Rout record = RTSRoutingSavedData.get(level).group(groupId);
        Vec3 escape = record == null || record.direction.lengthSqr() < 1.0E-6D ? new Vec3(1.0D, 0.0D, 0.0D)
                : horizontal(record.direction).normalize();
        Vec3 center = rallyCenter(level, members, escape);
        RTSRoutingSavedData.get(level).beginRally(groupId, center, level.getGameTime());
        // The line faces back toward the danger (against the escape heading); rear ranks stand
        // further from it.
        Vec3 right = new Vec3(-escape.z, 0.0D, escape.x);
        int columns = Math.max(1, (int) Math.ceil(members.size() / 3.0D));
        for (int i = 0; i < members.size(); i++) {
            AbstractRecruitEntity recruit = members.get(i);
            int rank = i / columns;
            int column = i % columns;
            Vec3 slot = center.add(right.scale((column - (columns - 1) * 0.5D) * 1.35D)).add(escape.scale(rank * 1.35D));
            CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
            tag.putBoolean("rallying", true);
            tag.putDouble("sx", slot.x);
            tag.putDouble("sy", slot.y);
            tag.putDouble("sz", slot.z);
            tag.putDouble("fx", -escape.x);
            tag.putDouble("fz", -escape.z);
            tag.putInt("rallyTicks", 0);
            prepareRallyMember(recruit, groupId);
        }
    }

    /**
     * The survivor nearest the body's (component-wise) median, so one far straggler cannot drag
     * the rally point. If a threat is near it, the point is pushed further along the escape
     * heading, never back into the enemy line.
     */
    static Vec3 rallyCenter(ServerLevel level, List<AbstractRecruitEntity> members, Vec3 escape) {
        double[] xs = new double[members.size()], zs = new double[members.size()];
        for (int i = 0; i < members.size(); i++) {
            Entity mover = controlled(members.get(i));
            xs[i] = mover.getX();
            zs[i] = mover.getZ();
        }
        java.util.Arrays.sort(xs);
        java.util.Arrays.sort(zs);
        double mx = xs[xs.length / 2], mz = zs[zs.length / 2];
        Entity best = controlled(members.get(0));
        double bestDistance = Double.MAX_VALUE;
        for (AbstractRecruitEntity member : members) {
            Entity mover = controlled(member);
            double d = Math.hypot(mover.getX() - mx, mover.getZ() - mz);
            if (d < bestDistance) { bestDistance = d; best = mover; }
        }
        Vec3 center = best.position();
        AbstractRecruitEntity sample = members.get(0);
        for (int attempt = 0; attempt < 3; attempt++) {
            LivingEntity threat = null;
            for (LivingEntity other : level.getEntitiesOfClass(LivingEntity.class,
                    new net.minecraft.world.phys.AABB(center, center).inflate(SAFE_RADIUS, 12.0D, SAFE_RADIUS))) {
                if (isThreat(sample, other)) { threat = other; break; }
            }
            if (threat == null) break;
            center = center.add(escape.scale(12.0D));
        }
        BlockPos surface = FormationUtils.getPositionOrSurface(level, BlockPos.containing(center));
        return new Vec3(center.x, surface.getY(), center.z);
    }

    private static void prepareRallyMember(AbstractRecruitEntity recruit, UUID groupId) {
        recruit.setGroupUUID(groupId);
        recruit.setFleeing(false);
        recruit.setTarget(null);
        recruit.setShouldMovePos(false);
        recruit.setShouldFollow(false);
        recruit.stopUsingItem();
    }

    private static void finishRallyIfReady(ServerLevel level, UUID groupId,
                                           List<AbstractRecruitEntity> members) {
        RTSRoutingSavedData.Rout record = RTSRoutingSavedData.get(level).group(groupId);
        if (record == null || !record.rallying || members.isEmpty()) return;
        // Finish when a sufficient body has formed, not when every last man has: stragglers
        // simply walk to their places under the restored Hold.
        int inPlace = 0;
        for (AbstractRecruitEntity member : members) {
            CompoundTag tag = member.getPersistentData().getCompound(KEY);
            Vec3 slot = new Vec3(tag.getDouble("sx"), tag.getDouble("sy"), tag.getDouble("sz"));
            if (horizontal(controlled(member).position().subtract(slot)).lengthSqr() <= 1.5D * 1.5D) inPlace++;
        }
        boolean timedOut = level.getGameTime() - record.rallyStarted > RALLY_TIMEOUT_TICKS;
        double share = inPlace / (double) members.size();
        if (share < RALLY_ASSEMBLED_SHARE && !(timedOut && share >= RALLY_TIMEOUT_SHARE)) return;
        RTSRoutingSavedData.get(level).finishGroup(groupId);
        for (AbstractRecruitEntity recruit : members) {
            EscapeGoal goal = ACTIVE.remove(recruit.getUUID());
            if (goal != null) ((MobGoalAccess) recruit).rts$getGoals().removeGoal(goal);
            CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
            Vec3 slot = new Vec3(tag.getDouble("sx"), tag.getDouble("sy"), tag.getDouble("sz"));
            recruit.getPersistentData().remove(KEY);
            recruit.setGroupUUID(groupId);
            recruit.setListen(true);
            recruit.setAggroState(2);
            recruit.setFollowState(3);
            recruit.setFleeing(false);
            recruit.setHoldPos(slot);
            recruit.setShouldHoldPos(true);
            recruit.holdFormation = true;
            recruit.isInFormation = true;
            double fx = tag.getDouble("fx"), fz = tag.getDouble("fz");
            if (fx * fx + fz * fz > 1.0E-6D) {
                // Face the defensible direction: back toward the danger the regiment fled.
                float yaw = (float) Math.toDegrees(Math.atan2(-fx, fz));
                recruit.setYRot(yaw);
                recruit.setYHeadRot(yaw);
                recruit.setYBodyRot(yaw);
            }
        }
        BattleMechanicsManager.onGroupRallied(level, groupId, members);
        // Command returns as Hold, never as the order that preceded the rout.
        RegimentOrderRegistry.onRallied(groupId);
    }

    private static void removeEscaped(ServerLevel level, UUID groupId, List<AbstractRecruitEntity> survivors) {
        UUID owner = survivors.get(0).getPersistentData().getCompound(KEY).getUUID("owner");
        Vec3 center = Vec3.ZERO;
        for (AbstractRecruitEntity recruit : survivors) center = center.add(controlled(recruit).position());
        MinecraftForge.EVENT_BUS.post(new RoutedDesertersEvent(level, groupId, owner,
                survivors.stream().map(Entity::getUUID).toList(), center.scale(1.0D / survivors.size())));
        for (AbstractRecruitEntity recruit : survivors) {
            // Native death events handle actual casualties. Only living escaped survivors
            // receive this accounting path, once, after the campaign hook has inspected them.
            RTSRoutingSavedData.get(level).removeMember(recruit.getUUID());
            if (recruit.isRemoved() || !recruit.isAlive()) continue;
            if (RecruitEvents.recruitsPlayerUnitManager != null && recruit.getOwnerUUID() != null) {
                RecruitEvents.recruitsPlayerUnitManager.removeRecruits(recruit.getOwnerUUID(), 1);
            }
            if (recruit.getTeam() != null) {
                FactionEvents.addNPCToData(level, recruit.getTeam().getName(), -1);
                FactionEvents.removeRecruitFromTeam(recruit, recruit.getTeam(), level);
            }
            recruit.setOwnerUUID(Optional.empty());
            recruit.setIsOwned(false);
            recruit.stopRiding();
            recruit.discard();
        }
        removeNativeGroupIfRoutFinished(level, groupId, owner);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof AbstractRecruitEntity recruit
                && recruit.level() instanceof ServerLevel level && isRouting(recruit)) {
            ServerThreadGate.defer(level, () -> routedMemberDied(level, recruit));
        }
    }

    private static void routedMemberDied(ServerLevel level, AbstractRecruitEntity recruit) {
        RTSRoutingSavedData data = RTSRoutingSavedData.get(level);
        RTSRoutingSavedData.Rout record = data.member(recruit.getUUID());
        CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
        UUID groupId = rout.hasUUID("group") ? rout.getUUID("group") : record == null ? null : record.groupId;
        UUID ownerId = rout.hasUUID("owner") ? rout.getUUID("owner") : record == null ? null : record.ownerId;
        data.removeMember(recruit.getUUID());
        EscapeGoal goal = ACTIVE.remove(recruit.getUUID());
        if (goal != null) ((MobGoalAccess) recruit).rts$getGoals().removeGoal(goal);
        removeNativeGroupIfRoutFinished(level, groupId, ownerId);
    }

    private static void removeNativeGroupIfRoutFinished(ServerLevel level, UUID groupId, UUID ownerId) {
        if (level == null || groupId == null || RTSRoutingSavedData.get(level).containsGroup(groupId)
                || RecruitEvents.recruitsGroupsManager == null) return;
        RecruitEvents.recruitsGroupsManager.removeGroup(groupId);
        RecruitEvents.recruitsGroupsManager.save(level);
        if (ownerId != null) RecruitEvents.recruitsGroupsManager.broadCastGroupsToPlayer(level, ownerId);
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        UUID id = event.getEntity().getUUID();
        ServerThreadGate.defer(event.getLevel(), () -> {
            ACTIVE.remove(id);
            ENFORCE_QUEUED.remove(id);
        });
        // Do not remove persisted membership here: unloading is not a death or an escape.
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        ORIGINS.clear();
        ACTIVE.clear();
        SAFE_SECONDS.clear();
        ENFORCE_QUEUED.clear();
        RTSRoutingSavedData.forget();
    }

    private static Entity controlled(AbstractRecruitEntity recruit) {
        return recruit.getVehicle() instanceof Mob mob ? mob : recruit;
    }

    private static boolean isThreat(AbstractRecruitEntity recruit, LivingEntity other) {
        if (other == recruit || other == recruit.getVehicle() || !other.isAlive() || other.isRemoved()) return false;
        if (other instanceof AbstractRecruitEntity ally && recruit.getOwnerUUID() != null
                && recruit.getOwnerUUID().equals(ally.getOwnerUUID())) return false;
        return !recruit.isAlliedTo(other) && (RecruitEvents.canAttack(recruit, other)
                || (other instanceof Mob mob && mob.getTarget() == recruit));
    }

    private static LivingEntity nearestThreat(AbstractRecruitEntity recruit, double radius) {
        LivingEntity closest = null;
        double distance = radius * radius;
        for (LivingEntity other : recruit.level().getEntitiesOfClass(LivingEntity.class,
                controlled(recruit).getBoundingBox().inflate(radius, 16.0D, radius))) {
            if (!isThreat(recruit, other)) continue;
            double current = recruit.distanceToSqr(other);
            if (current < distance) { distance = current; closest = other; }
        }
        return closest;
    }

    private static Vec3 horizontal(Vec3 v) { return new Vec3(v.x, 0.0D, v.z); }

    private static final class EscapeGoal extends Goal {
        final AbstractRecruitEntity recruit;
        int repath;

        EscapeGoal(AbstractRecruitEntity recruit) {
            this.recruit = recruit;
            setFlags(EnumSet.allOf(Flag.class));
        }

        @Override public boolean canUse() { return recruit.isAlive() && isRouting(recruit); }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            Entity mover = controlled(recruit);
            CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
            if (rout.getBoolean("rallying")) {
                rout.putInt("rallyTicks", rout.getInt("rallyTicks") + 1);
                if (++repath % 5 == 1) {
                    Vec3 slot = new Vec3(rout.getDouble("sx"), rout.getDouble("sy"), rout.getDouble("sz"));
                    BlockPos surface = FormationUtils.getPositionOrSurface((ServerLevel) recruit.level(),
                            BlockPos.containing(slot));
                    recruit.getNavigation().moveTo(slot.x, surface.getY(), slot.z, 0.90D);
                }
                return;
            }
            // Routing is a retreat, not a forced march. The old 1.6 value made foot
            // soldiers sprint faster than ordinary recruits, and also leaked into mounted
            // navigation. Keep the native/default pace for both cases.
            recruit.setSprinting(false);
            recruit.moveSpeed = (float) ESCAPE_SPEED;
            if (++repath % ESCAPE_REPATH_TICKS != 1) return;
            Vec3 direction = new Vec3(rout.getDouble("dx"), 0.0D, rout.getDouble("dz"));
            if (direction.lengthSqr() < 0.001D) direction = new Vec3(1.0D, 0.0D, 0.0D);
            direction = direction.normalize();
            // Each man flees individually: the stored outward heading (stable, so separate
            // enemies cannot pull the route back and forth) blended with his own way away from
            // the nearest local threat. Never replaced by it: no shuttle.
            Vec3 personal = direction;
            LivingEntity threat = nearestThreat(recruit, LOCAL_FLEE_RADIUS);
            if (threat != null) {
                Vec3 away = horizontal(mover.position().subtract(threat.position()));
                if (away.lengthSqr() > 1.0E-4D) {
                    Vec3 blended = direction.scale(0.6D).add(away.normalize().scale(0.4D));
                    if (blended.lengthSqr() > 1.0E-4D) personal = blended.normalize();
                }
            }
            // A small fixed per-man spread so the body does not funnel into one file.
            double spread = ((recruit.getUUID().getLeastSignificantBits() & 255L) / 255.0D - 0.5D) * 0.5D;
            personal = new Vec3(personal.x - personal.z * spread, 0.0D, personal.z + personal.x * spread).normalize();
            Vec3 desired = mover.position().add(personal.scale(16.0D));
            BlockPos surface = FormationUtils.getPositionOrSurface((ServerLevel) recruit.level(), BlockPos.containing(desired));
            recruit.getNavigation().moveTo(desired.x, surface.getY(), desired.z, ESCAPE_SPEED);
            if (mover instanceof Mob mount && mover != recruit) {
                mount.setTarget(null);
                mount.setSprinting(false);
                mount.getNavigation().moveTo(desired.x, surface.getY(), desired.z, ESCAPE_SPEED);
            }
        }
    }
}
