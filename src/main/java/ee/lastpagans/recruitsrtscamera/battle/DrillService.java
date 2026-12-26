package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.api.training.LocalTrainingGrounds;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundDecision;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundIntegration;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundLease;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundRequest;
import ee.lastpagans.recruitsrtscamera.battle.GroupBattleSnapshot;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.persistence.RTSTrainingGroundSavedData;
import ee.lastpagans.recruitsrtscamera.regiment.DrillStatus;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleMath;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Explicit, owner-started drill and rest sessions. Not a battle order: the five routine orders
 * stay Move, Engage, Hold, Follow and Charge, and any of them ends a session.
 *
 * <p>A drill session needs the regiment's assigned, present officer and an authorized location:
 * an administrator-defined ground, a training-ground provider lease (for example Settlements),
 * or open field only when {@code allowFieldDrill} is true. Rest always needs an authorized camp
 * or settlement. Sessions are revalidated every second and stop on threat, a battle order, a
 * rout, officer loss or leaving the ground; they pause on fatigue, hunger or reaching the
 * officer's ceilings and never restart by themselves. Valid time accrues as simulation time and
 * is applied in one-minute batches (training writes, the single drill food cost and officer
 * expertise). Runtime only: a server restart ends every session (leases are released on
 * shutdown and expire on the provider side otherwise). Server thread only.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class DrillService {
    private static final long REVALIDATE_TICKS = 20L;
    private static final long BATCH_TICKS = 20L * 60L;
    private static final long RENEW_MARGIN_TICKS = 20L * 30L;
    private static final long UNLOADED_GRACE_TICKS = 20L * 10L;
    private static final double EXHAUSTION_RESUME_MARGIN = 15.0D;
    private static final float HUNGRY = 20.0F;
    private static final int MIN_DRILL_PARTICIPANTS = 2;

    public record Status(int activity, int reason) {
        public static final Status IDLE = new Status(GroupBattleSnapshot.ACTIVITY_IDLE, DrillStatus.NONE);
    }

    private enum Source { LOCAL, PROVIDER, FIELD }

    private static final class Session {
        final UUID groupId;
        final UUID ownerId;
        final TrainingActivity activity;
        final ResourceKey<Level> dimension;
        final long started;
        UUID officerId;
        Source source;
        TrainingGroundLease lease;
        long validTicks;
        long lastSeen;
        int participants;
        int pauseReason;
        double totalMinutes;

        Session(UUID groupId, UUID ownerId, TrainingActivity activity, ResourceKey<Level> dimension, long now) {
            this.groupId = groupId;
            this.ownerId = ownerId;
            this.activity = activity;
            this.dimension = dimension;
            this.started = now;
            this.lastSeen = now;
        }
    }

    private static final Map<UUID, Session> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Integer> LAST_REASON = new ConcurrentHashMap<>();
    private static final LocalTrainingGrounds LOCAL = new LocalTrainingGrounds();

    private DrillService() { }

    public static boolean isDrilling(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        return s != null && s.activity == TrainingActivity.DRILL && s.pauseReason == DrillStatus.NONE;
    }

    public static boolean isResting(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        return s != null && s.activity == TrainingActivity.REST && s.pauseReason == DrillStatus.NONE;
    }

    public static boolean active(UUID groupId) { return groupId != null && SESSIONS.containsKey(groupId); }

    /** Snapshot status: Drilling / paused / Resting / Idle, with the explaining reason. */
    public static Status status(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        if (s == null) {
            Integer last = groupId == null ? null : LAST_REASON.get(groupId);
            return last == null ? Status.IDLE : new Status(GroupBattleSnapshot.ACTIVITY_IDLE, last);
        }
        if (s.activity == TrainingActivity.REST) {
            return new Status(s.pauseReason == DrillStatus.NONE ? GroupBattleSnapshot.ACTIVITY_RESTING
                    : GroupBattleSnapshot.ACTIVITY_DRILL_PAUSED, s.pauseReason);
        }
        return new Status(s.pauseReason == DrillStatus.NONE ? GroupBattleSnapshot.ACTIVITY_DRILLING
                : GroupBattleSnapshot.ACTIVITY_DRILL_PAUSED, s.pauseReason);
    }

    // --- start / stop ---------------------------------------------------------------------

    /** Owner request (validated packet or command). Returns a player-facing message. */
    public static String start(ServerPlayer owner, UUID groupId, TrainingActivity activity) {
        if (owner == null || groupId == null || activity == null) return "Nothing to train.";
        ServerLevel level = owner.serverLevel();
        List<AbstractRecruitEntity> members = members(level, groupId, owner.getUUID());
        if (members.isEmpty()) return refuse(groupId, DrillStatus.NOT_LOADED);
        if (activity == TrainingActivity.DRILL && !RTSServerConfig.DRILL_ENABLED.get()) return refuse(groupId, DrillStatus.DISABLED);
        if (RoutedGroupManager.isGroupRouting(groupId) || BattleMechanicsManager.moraleState(groupId) == MoraleMath.State.ROUTED) {
            return refuse(groupId, DrillStatus.ROUTED);
        }
        if (BattleMechanicsManager.threatened(groupId)) return refuse(groupId, DrillStatus.THREAT);
        long now = level.getGameTime();
        Vec3 centre = centre(members);
        Session session = new Session(groupId, owner.getUUID(), activity, level.dimension(), now);
        int participants = members.size();
        if (activity == TrainingActivity.DRILL) {
            CommanderEntity officer = OfficerService.officer(level, groupId, owner.getUUID());
            if (officer == null) return refuse(groupId, DrillStatus.NO_OFFICER);
            if (officer.position().distanceTo(centre) > RTSServerConfig.COMMAND_RANGE.get()) return refuse(groupId, DrillStatus.OFFICER_AWAY);
            session.officerId = officer.getUUID();
            participants = (int) members.stream().filter(m -> m != officer).count();
            if (participants < MIN_DRILL_PARTICIPANTS) return refuse(groupId, DrillStatus.TOO_FEW);
        }
        stop(groupId, DrillStatus.STOPPED, false);
        int denial = authorize(level, session, centre, participants, now);
        if (denial != DrillStatus.NONE) return refuse(groupId, denial);
        session.participants = participants;
        SESSIONS.put(groupId, session);
        LAST_REASON.remove(groupId);
        RecruitsRTSCameraMod.LOGGER.info("Regiment {} began {} ({}{})", groupId, activity,
                session.source, session.lease == null ? "" : " " + session.lease.facilityId());
        return activity == TrainingActivity.DRILL ? "The regiment begins drilling." : "The regiment makes camp and rests.";
    }

    /** Owner stop request. */
    public static String stopByOwner(ServerPlayer owner, UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        if (s == null || owner == null || !owner.getUUID().equals(s.ownerId)) return "That regiment is not drilling or resting.";
        stop(groupId, DrillStatus.STOPPED, true);
        return "Drill stopped.";
    }

    private static String refuse(UUID groupId, int reason) {
        LAST_REASON.put(groupId, reason);
        return "Cannot train: " + DrillStatus.text(reason) + ".";
    }

    /** End a session, flushing accrued time and releasing its lease exactly once. */
    static void stop(UUID groupId, int reason, boolean flush) {
        Session session = groupId == null ? null : SESSIONS.remove(groupId);
        if (session == null) return;
        if (flush && session.validTicks > 0) {
            ServerLevel level = levelOf(session);
            if (level != null) applyBatch(level, session, session.validTicks / (double) BATCH_TICKS);
        }
        release(session);
        LAST_REASON.put(groupId, reason);
        RecruitsRTSCameraMod.LOGGER.info("Regiment {} ended {} after {} valid minutes: {}", groupId, session.activity,
                String.format(java.util.Locale.ROOT, "%.1f", session.totalMinutes), DrillStatus.text(reason));
    }

    /** Administrator stop (logged by the command). */
    public static void stopForAdmin(UUID groupId) { stop(groupId, DrillStatus.STOPPED, true); }

    public static void onOrder(UUID groupId) { if (active(groupId)) stop(groupId, DrillStatus.ORDER_ISSUED, true); }

    static void onOfficerLost(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        if (s != null && s.activity == TrainingActivity.DRILL) stop(groupId, DrillStatus.OFFICER_LOST, true);
    }

    // --- authorization -------------------------------------------------------------------

    private static TrainingGroundRequest request(Session session, Vec3 centre, int participants, long now) {
        BlockPos pos = BlockPos.containing(centre);
        return new TrainingGroundRequest(session.groupId, session.ownerId, session.officerId,
                session.dimension.location().toString(), pos.getX(), pos.getY(), pos.getZ(), participants,
                session.activity, now);
    }

    private static List<LocalTrainingGrounds.Ground> localGrounds(ServerLevel level) {
        List<LocalTrainingGrounds.Ground> out = new ArrayList<>();
        for (RTSTrainingGroundSavedData.Ground g : RTSTrainingGroundSavedData.get(level).grounds()) {
            out.add(new LocalTrainingGrounds.Ground(g.id(), g.dimension(), g.region(), g.capacity(), g.activities()));
        }
        return out;
    }

    /** Admin grounds first, then the trusted provider, then open field (drill only, if allowed). Fails closed. */
    private static int authorize(ServerLevel level, Session session, Vec3 centre, int participants, long now) {
        TrainingGroundRequest request = request(session, centre, participants, now);
        TrainingGroundDecision local = LOCAL.reserve(localGrounds(level), request);
        if (local instanceof TrainingGroundDecision.Granted granted) {
            session.source = Source.LOCAL;
            session.lease = granted.lease();
            return DrillStatus.NONE;
        }
        boolean localFull = local instanceof TrainingGroundDecision.Denied d && "capacity".equals(d.code());
        if (TrainingGroundIntegration.available()) {
            TrainingGroundDecision answer = TrainingGroundIntegration.reserve(request);
            if (answer instanceof TrainingGroundDecision.Granted granted) {
                session.source = Source.PROVIDER;
                session.lease = granted.lease();
                return DrillStatus.NONE;
            }
            TrainingGroundDecision.Denied denied = (TrainingGroundDecision.Denied) answer;
            if (localFull || "capacity".equals(denied.code())) return DrillStatus.GROUND_FULL;
            return "no_facility".equals(denied.code()) ? DrillStatus.NO_GROUND : DrillStatus.REFUSED;
        }
        if (localFull) return DrillStatus.GROUND_FULL;
        if (session.activity == TrainingActivity.DRILL && RTSServerConfig.ALLOW_FIELD_DRILL.get()) {
            session.source = Source.FIELD;
            return DrillStatus.NONE;
        }
        return DrillStatus.NO_GROUND;
    }

    private static void release(Session session) {
        TrainingGroundLease lease = session.lease;
        session.lease = null;
        if (lease == null) return;
        if (session.source == Source.LOCAL) LOCAL.release(lease.token());
        else if (session.source == Source.PROVIDER) TrainingGroundIntegration.release(lease.token());
    }

    // --- cadence -------------------------------------------------------------------------

    public static void onSample(List<OfficerService.Regiment> regiments, long now) {
        if (SESSIONS.isEmpty() || now % REVALIDATE_TICKS >= 5) return;
        Map<UUID, OfficerService.Regiment> byGroup = new java.util.HashMap<>();
        for (OfficerService.Regiment regiment : regiments) byGroup.put(regiment.groupId(), regiment);
        for (Session session : List.copyOf(SESSIONS.values())) {
            OfficerService.Regiment regiment = byGroup.get(session.groupId);
            if (regiment == null) {
                if (RoutedGroupManager.isGroupRouting(session.groupId)) stop(session.groupId, DrillStatus.ROUTED, true);
                else if (now - session.lastSeen > UNLOADED_GRACE_TICKS) stop(session.groupId, DrillStatus.NOT_LOADED, true);
                continue;
            }
            session.lastSeen = now;
            revalidate(session, regiment, now);
        }
    }

    private static void revalidate(Session session, OfficerService.Regiment regiment, long now) {
        ServerLevel level = regiment.level();
        UUID groupId = session.groupId;
        if (level.dimension() != session.dimension) { stop(groupId, DrillStatus.LEFT_GROUND, true); return; }
        if (regiment.routing() || BattleMechanicsManager.moraleState(groupId) == MoraleMath.State.ROUTED) {
            stop(groupId, DrillStatus.ROUTED, true);
            return;
        }
        if (regiment.inCombat() || BattleMechanicsManager.threatened(groupId)) { stop(groupId, DrillStatus.THREAT, true); return; }
        List<AbstractRecruitEntity> members = regiment.members();
        Vec3 centre = centre(members);
        CommanderEntity officer = null;
        if (session.activity == TrainingActivity.DRILL) {
            officer = OfficerService.officer(level, groupId, session.ownerId);
            if (officer == null || !officer.getUUID().equals(session.officerId)) { stop(groupId, DrillStatus.OFFICER_LOST, true); return; }
        }
        if (session.lease != null) {
            if (!session.lease.region().contains(centre.x, centre.y, centre.z)) { stop(groupId, DrillStatus.LEFT_GROUND, true); return; }
            if (session.lease.expiresAt() - now < RENEW_MARGIN_TICKS) {
                int participants = session.activity == TrainingActivity.DRILL ? Math.max(1, members.size() - 1) : members.size();
                TrainingGroundRequest current = request(session, centre, participants, now);
                TrainingGroundDecision answer = session.source == Source.LOCAL
                        ? LOCAL.renew(localGrounds(level), session.lease, current)
                        : TrainingGroundIntegration.renew(session.lease, current);
                if (answer instanceof TrainingGroundDecision.Granted granted) {
                    session.lease = granted.lease();
                } else {
                    TrainingGroundDecision.Denied denied = (TrainingGroundDecision.Denied) answer;
                    stop(groupId, "outside".equals(denied.code()) ? DrillStatus.LEFT_GROUND
                            : "capacity".equals(denied.code()) ? DrillStatus.GROUND_FULL : DrillStatus.REFUSED, true);
                    return;
                }
            }
        }
        // Pauses: men keep their place, nothing accrues, the session resumes when the cause passes.
        int pause = DrillStatus.NONE;
        if (session.activity == TrainingActivity.DRILL) {
            double max = RTSServerConfig.DRILL_MAX_EXHAUSTION.get();
            boolean wasExhausted = session.pauseReason == DrillStatus.EXHAUSTED;
            if (regiment.exhaustion() > max || (wasExhausted && regiment.exhaustion() > max - EXHAUSTION_RESUME_MARGIN)) {
                pause = DrillStatus.EXHAUSTED;
            } else if (officer.position().distanceTo(centre) > RTSServerConfig.COMMAND_RANGE.get()) {
                pause = DrillStatus.OFFICER_AWAY;
            } else if (session.pauseReason == DrillStatus.AT_CEILING) {
                pause = DrillStatus.AT_CEILING;
            }
        }
        if (pause == DrillStatus.NONE && hungry(members, regiment.foodPerMan())) pause = DrillStatus.HUNGRY;
        session.pauseReason = pause;
        if (pause != DrillStatus.NONE) return;
        session.validTicks += REVALIDATE_TICKS;
        if (session.validTicks >= BATCH_TICKS) {
            double minutes = session.validTicks / (double) BATCH_TICKS;
            session.validTicks = 0L;
            applyBatch(level, session, minutes);
        }
    }

    private static boolean hungry(List<AbstractRecruitEntity> members, double foodPerMan) {
        if (members.isEmpty() || foodPerMan >= 0.5D) return false;
        int hungry = 0;
        for (AbstractRecruitEntity member : members) if (member.getHunger() < HUNGRY) hungry++;
        return hungry * 2 >= members.size();
    }

    /**
     * Apply one batch of valid time. Drill: training and officer expertise, plus the single food
     * cost (native hunger; the native eating goal then consumes real carried food). Exhaustion
     * is charged by the exhaustion owner while drilling. Rest: recovery is applied by the morale
     * owner while the session is active, so a batch only records time.
     */
    private static void applyBatch(ServerLevel level, Session session, double minutes) {
        double bounded = Math.max(0.0D, Math.min(60.0D, minutes));
        if (bounded <= 0.0D) return;
        session.totalMinutes += bounded;
        if (session.activity != TrainingActivity.DRILL) return;
        CommanderEntity officer = OfficerService.officer(level, session.groupId, session.ownerId);
        if (officer == null) return;
        List<AbstractRecruitEntity> participants = new ArrayList<>();
        for (AbstractRecruitEntity member : members(level, session.groupId, session.ownerId)) {
            if (member != officer) participants.add(member);
        }
        float hunger = (float) (RTSServerConfig.DRILL_HUNGER_PER_MINUTE.get() * bounded);
        for (AbstractRecruitEntity member : participants) member.setHunger(Math.max(0.0F, member.getHunger() - hunger));
        double efficiency = session.lease == null ? 1.0D : session.lease.efficiency();
        boolean improving = OfficerService.drill(level, officer, participants, bounded, efficiency);
        if (!improving) session.pauseReason = DrillStatus.AT_CEILING;
    }

    /** Administrator: apply {@code minutes} of valid drill at once (logged by the command). */
    public static String advance(ServerLevel level, UUID groupId, double minutes) {
        Session session = SESSIONS.get(groupId);
        if (session == null) return "That regiment has no drill session.";
        double remaining = Math.max(0.0D, Math.min(24.0D * 60.0D, minutes));
        while (remaining > 0.0D) {
            double step = Math.min(60.0D, remaining);
            applyBatch(level, session, step);
            remaining -= step;
        }
        return "Advanced " + String.format(java.util.Locale.ROOT, "%.0f", minutes) + " minutes of drill.";
    }

    /** Diagnostics line. */
    public static String describe(UUID groupId) {
        Session s = SESSIONS.get(groupId);
        if (s == null) {
            Integer last = LAST_REASON.get(groupId);
            return "Idle" + (last == null ? "" : " (last: " + DrillStatus.text(last) + ")");
        }
        return s.activity + " via " + s.source + (s.lease == null ? "" : " " + s.lease.facilityId())
                + ", participants " + s.participants + ", valid minutes " + String.format(java.util.Locale.ROOT, "%.1f",
                s.totalMinutes + s.validTicks / (double) BATCH_TICKS)
                + (s.pauseReason == DrillStatus.NONE ? "" : ", paused: " + DrillStatus.text(s.pauseReason));
    }

    public static int localLeases() { return LOCAL.active(); }
    public static int sessions() { return SESSIONS.size(); }

    // --- helpers -------------------------------------------------------------------------

    private static List<AbstractRecruitEntity> members(ServerLevel level, UUID groupId, UUID ownerId) {
        List<AbstractRecruitEntity> out = new ArrayList<>();
        for (AbstractRecruitEntity member : RecruitSpatialIndex.group(level, groupId)) {
            if (member.isAlive() && groupId.equals(member.getGroup()) && ownerId.equals(member.getOwnerUUID())
                    && !RoutedGroupManager.isRouting(member)) out.add(member);
        }
        return out;
    }

    private static Vec3 centre(List<AbstractRecruitEntity> members) {
        double x = 0.0D, y = 0.0D, z = 0.0D;
        for (AbstractRecruitEntity m : members) { x += m.getX(); y += m.getY(); z += m.getZ(); }
        int n = Math.max(1, members.size());
        return new Vec3(x / n, y / n, z / n);
    }

    private static ServerLevel levelOf(Session session) {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.getLevel(session.dimension);
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        // The trusted provider must have registered during mod setup; the window closes now.
        TrainingGroundIntegration.closeRegistration();
        LOCAL.clear();
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID groupId : List.copyOf(SESSIONS.keySet())) stop(groupId, DrillStatus.STOPPED, true);
        SESSIONS.clear();
        LAST_REASON.clear();
        LOCAL.clear();
    }
}
