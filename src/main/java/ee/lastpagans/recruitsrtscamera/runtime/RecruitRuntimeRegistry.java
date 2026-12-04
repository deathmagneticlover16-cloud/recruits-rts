package ee.lastpagans.recruitsrtscamera.runtime;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Event-maintained recruit index; callers never need to rediscover managed recruits globally.
 *
 * <p>Threading: {@link #brain} is reached from Recruit goal gates, which performance mods may
 * tick on worker threads, so lookups and lazy registration use concurrent collections.
 * Lifecycle removals (leave/death) are owned by the server thread through
 * {@link ServerThreadGate}; snapshots are immutable and rebuilt per tick.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RecruitRuntimeRegistry {
    private static final Map<UUID, RecruitRuntimeBrain> BRAINS = new ConcurrentHashMap<>();
    private static final Map<UUID, Set<UUID>> BY_GROUP = new ConcurrentHashMap<>();
    /** One immutable army snapshot per level/tick, shared by every runtime manager. */
    private static final Map<ServerLevel, LoadedSnapshot> LOADED_SNAPSHOTS = new ConcurrentHashMap<>();
    private static final AtomicLong ROSTER_REVISION = new AtomicLong();

    private RecruitRuntimeRegistry() {
    }

    public static RecruitRuntimeBrain brain(AbstractRecruitEntity recruit) {
        RecruitRuntimeBrain brain = BRAINS.get(recruit.getUUID());
        if (brain == null) {
            if (!recruit.isAlive() || recruit.isRemoved()) {
                // A worker-thread goal may still query a recruit whose removal is queued. Never
                // resurrect it in the registry; hand back a detached brain instead.
                return new RecruitRuntimeBrain(recruit);
            }
            RecruitRuntimeBrain created = new RecruitRuntimeBrain(recruit);
            brain = BRAINS.putIfAbsent(recruit.getUUID(), created);
            if (brain == null) {
                brain = created;
                rosterChanged();
            }
        }
        synchronized (brain) {
            UUID oldGroup = brain.groupId();
            brain.attach(recruit);
            if (oldGroup != null && !oldGroup.equals(brain.groupId())) {
                removeFromGroup(oldGroup, recruit.getUUID());
                rosterChanged();
            }
            if (brain.groupId() != null && BY_GROUP.computeIfAbsent(brain.groupId(),
                    ignored -> ConcurrentHashMap.newKeySet()).add(recruit.getUUID())) {
                rosterChanged();
            }
        }
        return brain;
    }

    public static List<RecruitRuntimeBrain> group(UUID groupId) {
        Set<UUID> ids = BY_GROUP.get(groupId);
        if (ids == null || ids.isEmpty()) return List.of();
        List<RecruitRuntimeBrain> result = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            RecruitRuntimeBrain brain = BRAINS.get(id);
            if (brain != null) result.add(brain);
        }
        return List.copyOf(result);
    }

    public static List<AbstractRecruitEntity> loaded(ServerLevel level) {
        if (level == null) return List.of();
        LoadedSnapshot cached = LOADED_SNAPSHOTS.get(level);
        long gameTime = level.getGameTime();
        long revision = ROSTER_REVISION.get();
        if (cached != null && cached.gameTime == gameTime && cached.rosterRevision == revision) {
            return cached.recruits;
        }
        List<AbstractRecruitEntity> result = new ArrayList<>();
        for (RecruitRuntimeBrain brain : BRAINS.values()) {
            AbstractRecruitEntity recruit = brain.recruit();
            if (recruit != null && recruit.level() == level && recruit.isAlive() && !recruit.isRemoved()) {
                result.add(recruit);
            }
        }
        List<AbstractRecruitEntity> snapshot = List.copyOf(result);
        LOADED_SNAPSHOTS.put(level, new LoadedSnapshot(gameTime, revision, snapshot));
        return snapshot;
    }

    public static int brainCount() {
        return BRAINS.size();
    }

    public static long authorityCount(RecruitRuntimeBrain.MovementAuthority authority) {
        return BRAINS.values().stream().filter(brain -> brain.authority() == authority).count();
    }

    public static long simulationCount(RecruitRuntimeBrain.SimulationState simulation) {
        return BRAINS.values().stream().filter(brain -> brain.simulation() == simulation).count();
    }

    public static void claimFormation(AbstractRecruitEntity recruit, Vec3 slot, Vec3 velocity) {
        brain(recruit).claimFormation(slot, velocity, recruit.level().getGameTime());
    }

    public static void releaseFormation(AbstractRecruitEntity recruit) {
        brain(recruit).releaseFormation(recruit.level().getGameTime());
    }

    public static void wakeUnderFire(AbstractRecruitEntity recruit, Entity attacker) {
        brain(recruit).underFire(recruit.level().getGameTime(), attacker == null ? null : attacker.getUUID());
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        for (RecruitRuntimeBrain member : group(groupId)) {
            if (!member.recruitId().equals(recruit.getUUID())) {
                member.underFire(recruit.level().getGameTime(), attacker == null ? null : attacker.getUUID());
            }
        }
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof AbstractRecruitEntity recruit) brain(recruit);
    }

    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof AbstractRecruitEntity recruit) {
            ServerThreadGate.defer(event.getLevel(), () -> remove(recruit));
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof AbstractRecruitEntity recruit) {
            ServerThreadGate.defer(recruit.level(), () -> remove(recruit));
        }
    }

    private static void remove(AbstractRecruitEntity recruit) {
        RecruitRuntimeBrain brain = BRAINS.remove(recruit.getUUID());
        if (brain != null && brain.groupId() != null) removeFromGroup(brain.groupId(), recruit.getUUID());
        if (brain != null) rosterChanged();
    }

    private static void removeFromGroup(UUID groupId, UUID recruitId) {
        BY_GROUP.computeIfPresent(groupId, (ignored, members) -> {
            members.remove(recruitId);
            return members.isEmpty() ? null : members;
        });
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        BRAINS.clear();
        BY_GROUP.clear();
        LOADED_SNAPSHOTS.clear();
        ROSTER_REVISION.set(0L);
    }

    private static void rosterChanged() {
        // Snapshots are keyed by revision, so a racing rebuild is merely discarded next lookup.
        ROSTER_REVISION.incrementAndGet();
    }

    private record LoadedSnapshot(long gameTime, long rosterRevision, List<AbstractRecruitEntity> recruits) { }
}
