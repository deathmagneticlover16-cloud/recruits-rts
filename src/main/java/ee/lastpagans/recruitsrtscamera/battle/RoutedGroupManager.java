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
 * Routed groups retreat, then either rally under friendly numerical support or desert.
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
    public static void begin(ServerLevel level, UUID groupId, UUID ownerId,
                             List<AbstractRecruitEntity> loaded, boolean voluntary) {
        if (!ServerThreadGate.onServerThread(level)) {
            List<AbstractRecruitEntity> copy = List.copyOf(loaded);
            ServerThreadGate.later(() -> begin(level, groupId, ownerId, copy, voluntary));
            return;
        }
        if (RTSRoutingSavedData.get(level).containsGroup(groupId)) {
            if (!voluntary) RTSRoutingSavedData.get(level).escalate(groupId);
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
        ChargeManager.end(groupId, ee.lastpagans.recruitsrtscamera.regiment.ChargeSession.EndReason.ROUTED, level.getGameTime());
        RTSMovementBoostManager.cancelForcedOrders(List.of(groupId));
        RTSGroupAttackManager.cancel(List.of(groupId));
        FormationRuntime.haltFormation(groupId);
        CustomFormationExecutor.releaseForAttack(groupId, loaded);
        for (AbstractRecruitEntity recruit : loaded) enforce(recruit);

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
        Map<UUID, List<AbstractRecruitEntity>> escaped = new HashMap<>();
        Map<UUID, List<AbstractRecruitEntity>> assembling = new HashMap<>();
        // Server thread (LevelTickEvent). ACTIVE is mutated only here or by work drained from
        // ServerThreadGate before this point, so the snapshot cannot be torn.
        for (EscapeGoal goal : new ArrayList<>(ACTIVE.values())) {
            AbstractRecruitEntity recruit = goal.recruit;
            if (recruit.level() != level || !recruit.isAlive() || recruit.isRemoved()) continue;
            CompoundTag rout = recruit.getPersistentData().getCompound(KEY);
            if (rout.hasUUID("group") && rout.getBoolean("rallying")) {
                assembling.computeIfAbsent(rout.getUUID("group"), ignored -> new ArrayList<>()).add(recruit);
                continue;
            }
            if (!rout.hasUUID("group") || rout.getInt("ticks") < 80) continue;
            Entity mover = controlled(recruit);
            if (Math.hypot(mover.getX() - rout.getDouble("x"), mover.getZ() - rout.getDouble("z")) < 30.0D) continue;
            boolean safe = true;
            for (LivingEntity threat : level.getEntitiesOfClass(LivingEntity.class,
                    mover.getBoundingBox().inflate(56.0D, 24.0D, 56.0D))) {
                if (isThreat(recruit, threat)
                        && (threat.distanceToSqr(mover) < 900.0D || threat.hasLineOfSight(recruit))) {
                    safe = false;
                    break;
                }
            }
            if (safe) escaped.computeIfAbsent(rout.getUUID("group"), ignored -> new ArrayList<>()).add(recruit);
        }
        for (var entry : escaped.entrySet()) {
            if (isVoluntary(entry.getKey()) || numbersSupportRally(level, entry.getValue())) startRally(level, entry.getKey());
            else removeEscaped(level, entry.getKey(), entry.getValue());
        }
        for (var entry : assembling.entrySet()) finishRallyIfReady(level, entry.getKey(), entry.getValue());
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
        Vec3 center = Vec3.ZERO;
        for (AbstractRecruitEntity member : members) center = center.add(controlled(member).position());
        center = center.scale(1.0D / members.size());
        RTSRoutingSavedData.get(level).beginRally(groupId, center, level.getGameTime());
        int columns = Math.max(1, (int) Math.ceil(members.size() / 3.0D));
        for (int i = 0; i < members.size(); i++) {
            AbstractRecruitEntity recruit = members.get(i);
            int rank = i / columns;
            int column = i % columns;
            Vec3 slot = center.add((column - (columns - 1) * 0.5D) * 1.35D, 0.0D, rank * 1.35D);
            CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
            tag.putBoolean("rallying", true);
            tag.putDouble("sx", slot.x);
            tag.putDouble("sy", slot.y);
            tag.putDouble("sz", slot.z);
            tag.putInt("rallyTicks", 0);
            prepareRallyMember(recruit, groupId);
        }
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
        if (members.size() < record.members().size()) return;
        boolean assembled = true;
        for (AbstractRecruitEntity member : members) {
            CompoundTag tag = member.getPersistentData().getCompound(KEY);
            Vec3 slot = new Vec3(tag.getDouble("sx"), tag.getDouble("sy"), tag.getDouble("sz"));
            if (horizontal(controlled(member).position().subtract(slot)).lengthSqr() > 0.85D * 0.85D) {
                assembled = false;
            }
        }
        if (!assembled) return;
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
        ACTIVE.clear();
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
            // Keep the original escape heading. Replacing it with the current nearest
            // threat made separate enemies pull the route back and forth; alternating
            // +/-60-degree stall corrections made the classic 10-block shuttle even worse.
            // PathNavigation is allowed to route around terrain while the strategic heading
            // remains outward from the battle.
            rout.putDouble("dx", direction.x);
            rout.putDouble("dz", direction.z);
            Vec3 desired = mover.position().add(direction.scale(16.0D));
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
