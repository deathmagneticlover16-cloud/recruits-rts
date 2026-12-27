package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundDecision;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundIntegration;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundLease;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundRequest;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingStartResult;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.regiment.DrillStatus;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleMath;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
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
 * Executes drill and rest sessions. RTS never authorizes ordinary training: a session starts
 * only when the registered training provider (Settlements) calls
 * {@code TrainingAuthority.begin} with a lease it reserved, or through an administrator debug
 * command. Without a provider there is no ordinary training. Nothing in the RTS interface starts,
 * stops or reports a session. Not a battle order: the five routine orders stay Move, Engage,
 * Hold, Follow and Charge, and any of them ends a session.
 *
 * <p>A drill session needs the regiment's assigned, present officer. Sessions are revalidated
 * every second and stop on threat, a battle order, a rout, officer loss, leaving the leased
 * region or a denied lease renewal; they pause on fatigue, hunger or reaching the officer's
 * ceilings and never restart by themselves. Valid time accrues as simulation time and is applied
 * in one-minute batches (training writes, the single drill food cost and officer expertise).
 * Every ended provider session releases its lease exactly once. Runtime only: a server restart
 * ends every session. Server thread only.</p>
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

    /** PROVIDER: started by the trusted training provider. ADMIN: administrator debug command. */
    private enum Source { PROVIDER, ADMIN }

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
    private DrillService() { }

    /** Install RTS as the executor behind the provider's TrainingAuthority (mod init). */
    public static void installExecutor() {
        TrainingGroundIntegration.installExecutor(new TrainingGroundIntegration.SessionExecutor() {
            @Override public TrainingStartResult begin(UUID groupId, TrainingActivity activity, TrainingGroundLease lease) {
                return beginForProvider(groupId, activity, lease);
            }
            @Override public boolean end(UUID groupId) {
                if (!onServerThread() || !active(groupId)) return false;
                stop(groupId, DrillStatus.PROVIDER_ENDED, true);
                return true;
            }
            @Override public boolean active(UUID groupId) { return DrillService.active(groupId); }
        });
    }

    public static boolean isDrilling(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        return s != null && s.activity == TrainingActivity.DRILL && s.pauseReason == DrillStatus.NONE;
    }

    public static boolean isResting(UUID groupId) {
        Session s = groupId == null ? null : SESSIONS.get(groupId);
        return s != null && s.activity == TrainingActivity.REST && s.pauseReason == DrillStatus.NONE;
    }

    public static boolean active(UUID groupId) { return groupId != null && SESSIONS.containsKey(groupId); }

    // --- start / stop ---------------------------------------------------------------------

    private record Candidate(ServerLevel level, UUID ownerId, List<AbstractRecruitEntity> members, Vec3 centre) { }

    private static Candidate candidate(net.minecraft.server.MinecraftServer server, UUID groupId) {
        for (ServerLevel level : server.getAllLevels()) {
            UUID ownerId = null;
            for (AbstractRecruitEntity member : RecruitSpatialIndex.group(level, groupId)) {
                if (member.isAlive() && groupId.equals(member.getGroup()) && member.getOwnerUUID() != null) {
                    ownerId = member.getOwnerUUID();
                    break;
                }
            }
            if (ownerId == null) continue;
            List<AbstractRecruitEntity> members = members(level, groupId, ownerId);
            if (!members.isEmpty()) return new Candidate(level, ownerId, members, centre(members));
        }
        return null;
    }

    /** The mechanics' own preconditions, shared by provider and administrator starts. */
    private static int preconditions(Candidate c, UUID groupId, TrainingActivity activity, Session session) {
        if (activity == TrainingActivity.DRILL && !RTSServerConfig.DRILL_ENABLED.get()) return DrillStatus.DISABLED;
        if (RoutedGroupManager.isGroupRouting(groupId) || BattleMechanicsManager.moraleState(groupId) == MoraleMath.State.ROUTED) {
            return DrillStatus.ROUTED;
        }
        if (BattleMechanicsManager.threatened(groupId)) return DrillStatus.THREAT;
        session.participants = c.members().size();
        if (activity == TrainingActivity.DRILL) {
            CommanderEntity officer = OfficerService.officer(c.level(), groupId, c.ownerId());
            if (officer == null) return DrillStatus.NO_OFFICER;
            if (officer.position().distanceTo(c.centre()) > RTSServerConfig.COMMAND_RANGE.get()) return DrillStatus.OFFICER_AWAY;
            session.officerId = officer.getUUID();
            session.participants = (int) c.members().stream().filter(m -> m != officer).count();
            if (session.participants < MIN_DRILL_PARTICIPANTS) return DrillStatus.TOO_FEW;
        }
        return DrillStatus.NONE;
    }

    /** Provider start: the only ordinary way a session begins. */
    static TrainingStartResult beginForProvider(UUID groupId, TrainingActivity activity, TrainingGroundLease lease) {
        if (!onServerThread()) return TrainingStartResult.refused(DrillStatus.code(DrillStatus.WRONG_THREAD), null);
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (groupId == null || activity == null || lease == null) return TrainingStartResult.refused("invalid_lease", "missing argument");
        Candidate c = candidate(server, groupId);
        if (c == null) return TrainingStartResult.refused(DrillStatus.code(DrillStatus.NOT_LOADED), null);
        long now = c.level().getGameTime();
        Session session = new Session(groupId, c.ownerId(), activity, c.level().dimension(), now);
        int reason = preconditions(c, groupId, activity, session);
        if (reason != DrillStatus.NONE) {
            LAST_REASON.put(groupId, reason);
            return TrainingStartResult.refused(DrillStatus.code(reason), DrillStatus.text(reason));
        }
        String problem = TrainingGroundIntegration.validateForStart(lease, request(session, c.centre(), session.participants, now));
        if (problem != null) {
            LAST_REASON.put(groupId, DrillStatus.INVALID_LEASE);
            return TrainingStartResult.refused(DrillStatus.code(DrillStatus.INVALID_LEASE), problem);
        }
        stop(groupId, DrillStatus.STOPPED, true);
        session.source = Source.PROVIDER;
        session.lease = lease;
        SESSIONS.put(groupId, session);
        LAST_REASON.remove(groupId);
        RecruitsRTSCameraMod.LOGGER.info("Regiment {} began {} at {} (provider {})", groupId, activity,
                lease.facilityId(), TrainingGroundIntegration.providerModId());
        return TrainingStartResult.ok();
    }

    /** Administrator debug start (permission level 3, logged by the command). No lease, no provider. */
    public static String startForAdmin(net.minecraft.server.MinecraftServer server, UUID groupId, TrainingActivity activity) {
        if (server == null || groupId == null || activity == null) return "Nothing to train.";
        Candidate c = candidate(server, groupId);
        if (c == null) return "Cannot start: " + DrillStatus.text(DrillStatus.NOT_LOADED) + ".";
        Session session = new Session(groupId, c.ownerId(), activity, c.level().dimension(), c.level().getGameTime());
        int reason = preconditions(c, groupId, activity, session);
        if (reason != DrillStatus.NONE) return "Cannot start: " + DrillStatus.text(reason) + ".";
        stop(groupId, DrillStatus.STOPPED, true);
        session.source = Source.ADMIN;
        SESSIONS.put(groupId, session);
        LAST_REASON.remove(groupId);
        return "Debug " + activity.name().toLowerCase(java.util.Locale.ROOT) + " session started for "
                + session.participants + " men.";
    }

    private static boolean onServerThread() {
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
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

    private static TrainingGroundRequest request(Session session, Vec3 centre, int participants, long now) {
        BlockPos pos = BlockPos.containing(centre);
        return new TrainingGroundRequest(session.groupId, session.ownerId, session.officerId,
                session.dimension.location().toString(), pos.getX(), pos.getY(), pos.getZ(), participants,
                session.activity, now);
    }

    private static void release(Session session) {
        TrainingGroundLease lease = session.lease;
        session.lease = null;
        if (lease != null && session.source == Source.PROVIDER) TrainingGroundIntegration.release(lease.token());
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
                TrainingGroundDecision answer = TrainingGroundIntegration.renew(session.lease, current);
                if (answer instanceof TrainingGroundDecision.Granted granted) {
                    session.lease = granted.lease();
                } else {
                    TrainingGroundDecision.Denied denied = (TrainingGroundDecision.Denied) answer;
                    stop(groupId, "outside".equals(denied.code()) ? DrillStatus.LEFT_GROUND : DrillStatus.REFUSED, true);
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
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        for (UUID groupId : List.copyOf(SESSIONS.keySet())) stop(groupId, DrillStatus.STOPPED, true);
        SESSIONS.clear();
        LAST_REASON.clear();
    }
}
