package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerIntegration;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginResult;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerServiceSummary;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.persistence.RTSOfficerSavedData;
import ee.lastpagans.recruitsrtscamera.regiment.BattleRecord;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CommandMath;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerRecord;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;
import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import ee.lastpagans.recruitsrtscamera.troops.SoldierTrainingStore;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Officer assignment, the officer's temporary command term, officer expertise and service
 * summaries.
 *
 * <p>Owns: who commands which regiment ({@link RTSOfficerSavedData}), the officer's personal
 * expertise (persisted on the Commander Recruit as {@value #KEY}), the live command presence
 * (a present, eligible, in-range, same-dimension assigned officer adds a temporary command term
 * to his soldiers' capabilities, see {@link CommandMath}), credible battle service awards and
 * the external officer-origin integration calls. There is no passive training: soldiers gain
 * proficiency only in an explicit drill session ({@link DrillService}), which calls
 * {@link #drill} once per accrual batch. Server thread only, except {@link #commandContribution}
 * which only reads an immutable presence snapshot.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class OfficerService {
    public static final String KEY = "RecruitsRTSOfficer";
    private static final int RECONCILE_INTERVAL_TICKS = 100;
    private static final int PRESENCE_INTERVAL_TICKS = 20;
    /** A presence older than this is ignored (officer gone, regiment unloaded, sampler stalled). */
    private static final long PRESENCE_MAX_AGE_TICKS = 50L;
    private static final long SUMMARY_FLUSH_TICKS = 20L * 60L;
    private static final double SUMMARY_MINUTES = 30.0D;

    /**
     * Live command presence per regiment: the officer's expertise and position at the last
     * presence sample. Immutable snapshot, read from capability evaluation.
     */
    private record Presence(UUID officerId, TrainingMath.Expertise expertise, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension,
                            double x, double y, double z, long sampled) { }
    private static final Map<UUID, Presence> PRESENCE = new ConcurrentHashMap<>();

    /** Latest provider answer per officer (cache only: never authoritative dynasty state). */
    private static final Map<UUID, OfficerOriginResult> ORIGINS = new ConcurrentHashMap<>();

    private OfficerService() { }

    /** One regiment as sampled by BattleMechanicsManager this step. */
    public record Regiment(UUID groupId, UUID ownerId, ServerLevel level, List<AbstractRecruitEntity> members,
                           boolean inCombat, boolean routing, double exhaustion, double foodPerMan) { }

    public static void onSample(List<Regiment> regiments, long now) {
        if (now % RECONCILE_INTERVAL_TICKS < 5) {
            for (Regiment regiment : regiments) reconcile(regiment, now);
        }
        if (now % PRESENCE_INTERVAL_TICKS < 5) {
            java.util.Set<UUID> live = new java.util.HashSet<>();
            for (Regiment regiment : regiments) {
                live.add(regiment.groupId());
                updatePresence(regiment, now);
            }
            PRESENCE.keySet().retainAll(live);
        }
        if (now % SUMMARY_FLUSH_TICKS < 5 && !regiments.isEmpty()) deliverSummaries(regiments.get(0).level());
    }

    private static void updatePresence(Regiment regiment, long now) {
        CommanderEntity officer = regiment.routing() ? null : officer(regiment.level(), regiment.groupId(), regiment.ownerId());
        if (officer == null) {
            PRESENCE.remove(regiment.groupId());
            return;
        }
        PRESENCE.put(regiment.groupId(), new Presence(officer.getUUID(), read(officer).expertise(),
                officer.level().dimension(), officer.getX(), officer.getY(), officer.getZ(), now));
    }

    /**
     * Temporary command term for one soldier: only from his regiment's assigned, eligible officer
     * in the same dimension and within command range, sampled within the last few ticks. Never the
     * officer himself, never a routing soldier. Read-only; any thread.
     */
    public static Map<Capability, Double> commandContribution(AbstractRecruitEntity recruit, CommandMath.Role role) {
        if (recruit == null || role == null || recruit.getGroup() == null) return Map.of();
        Presence presence = PRESENCE.get(recruit.getGroup());
        if (presence == null || presence.officerId().equals(recruit.getUUID())) return Map.of();
        if (recruit.level().dimension() != presence.dimension()) return Map.of();
        if (recruit.level().getGameTime() - presence.sampled() > PRESENCE_MAX_AGE_TICKS) return Map.of();
        double range = RTSServerConfig.COMMAND_RANGE.get();
        double dx = recruit.getX() - presence.x(), dy = recruit.getY() - presence.y(), dz = recruit.getZ() - presence.z();
        if (dx * dx + dy * dy + dz * dz > range * range) return Map.of();
        if (RoutedGroupManager.isRouting(recruit)) return Map.of();
        return CommandMath.contribution(presence.expertise(), role, RTSServerConfig.COMMAND_CONTRIBUTION_SCALE.get());
    }

    /** True while the regiment's assigned officer is present and contributing command. */
    public static boolean commandPresent(UUID groupId) { return groupId != null && PRESENCE.containsKey(groupId); }

    /** Drop the presence at once (officer died, was cleared or reassigned). */
    public static void invalidatePresence(UUID groupId) { if (groupId != null) PRESENCE.remove(groupId); }

    /** Valid, loaded officer currently assigned to this regiment, or null. */
    public static CommanderEntity officer(ServerLevel level, UUID groupId, UUID ownerId) {
        UUID officerId = RTSOfficerSavedData.get(level).officer(groupId);
        if (officerId == null) return null;
        Entity entity = level.getEntity(officerId);
        return entity instanceof CommanderEntity commander && eligible(commander, groupId, ownerId, level) ? commander : null;
    }

    static boolean eligible(CommanderEntity commander, UUID groupId, UUID ownerId, ServerLevel level) {
        return commander.isAlive() && !commander.isRemoved() && commander.level() == level
                && ownerId != null && ownerId.equals(commander.getOwnerUUID())
                && groupId.equals(commander.getGroup()) && !RoutedGroupManager.isRouting(commander);
    }

    private static void reconcile(Regiment regiment, long now) {
        RTSOfficerSavedData data = RTSOfficerSavedData.get(regiment.level());
        UUID assigned = data.officer(regiment.groupId());
        if (assigned != null) {
            Entity entity = regiment.level().getEntity(assigned);
            if (entity instanceof CommanderEntity commander) {
                if (!eligible(commander, regiment.groupId(), regiment.ownerId(), regiment.level())
                        && !RoutedGroupManager.isRouting(commander)) {
                    // Changed regiment, owner or died: the assignment ends. Unloaded officers
                    // (entity == null) keep it; an unload is not a dismissal.
                    data.clearGroup(regiment.groupId());
                    assigned = null;
                }
            } else if (entity != null) {
                data.clearGroup(regiment.groupId());
                assigned = null;
            }
        }
        if (assigned == null && RTSServerConfig.AUTO_ASSIGN_OFFICERS.get()) {
            CommanderEntity best = null;
            for (AbstractRecruitEntity member : regiment.members()) {
                if (member instanceof CommanderEntity commander
                        && eligible(commander, regiment.groupId(), regiment.ownerId(), regiment.level())
                        && data.groupOf(commander.getUUID()) == null
                        && (best == null || commander.getUUID().compareTo(best.getUUID()) < 0)) best = commander;
            }
            if (best != null) data.assign(regiment.groupId(), best.getUUID());
        }
        CommanderEntity officer = officer(regiment.level(), regiment.groupId(), regiment.ownerId());
        if (officer != null) consultOrigin(regiment.level(), officer, now);
    }

    private static void consultOrigin(ServerLevel level, CommanderEntity officer, long now) {
        OfficerOriginResult result = OfficerIntegration.lookup(level.dimension().location().toString(), officer.getUUID(), now);
        ORIGINS.put(officer.getUUID(), result);
        OfficerRecord record = read(officer);
        if (record.applyOrigin(result)) {
            write(officer, record);
            RecruitsRTSCameraMod.LOGGER.info("Applied one-time officer origin knowledge to {} from {}",
                    officer.getUUID(), OfficerIntegration.providerModId());
        }
    }

    /**
     * One accrual batch of valid drill: soldiers' training advances toward the officer's ceilings
     * and the officer earns (slow) instruction expertise. Called only by {@link DrillService}.
     *
     * @param participants the present, eligible soldiers drilling (never the officer)
     * @param minutes elapsed valid simulation minutes covered by this batch (bounded)
     * @param efficiency optional facility training efficiency (1 = none)
     * @return true while any participant is still below his ceilings
     */
    static boolean drill(ServerLevel level, CommanderEntity officer, List<AbstractRecruitEntity> participants,
                         double minutes, double efficiency) {
        if (officer == null || participants.isEmpty() || !(minutes > 0.0D)) return false;
        OfficerRecord record = read(officer);
        TrainingMath.Expertise expertise = record.expertise();
        double scale = RTSServerConfig.TRAINING_RATE_SCALE.get() * Math.max(0.5D, Math.min(1.5D, efficiency));
        double batch = Math.min(minutes, 60.0D);
        boolean improving = false;
        EnumMap<TrainingMath.Role, Integer> roles = new EnumMap<>(TrainingMath.Role.class);
        for (AbstractRecruitEntity member : participants) {
            if (member == officer || !member.isAlive()) continue;
            TrainingMath.Role role = TroopStatService.role(member);
            roles.merge(role, 1, Integer::sum);
            double[] training = SoldierTrainingStore.read(member);
            boolean changed = false;
            for (int i = 0; i < Capability.TRAINABLE.length; i++) {
                Capability capability = Capability.TRAINABLE[i];
                double ceiling = TrainingMath.ceiling(expertise, role, capability);
                double next = TrainingMath.train(training[i], ceiling,
                        TrainingMath.ratePerMinute(expertise, role, capability, scale), batch);
                if (next > training[i] + 1.0E-6D) { training[i] = next; changed = true; }
                if (training[i] < ceiling - 0.05D) improving = true;
            }
            if (changed) {
                SoldierTrainingStore.write(member, training);
                TroopStatService.trainingChanged(member, training);
            }
        }
        // Officer instruction expertise: much slower than troop basics (configured share).
        int soldiers = roles.values().stream().mapToInt(Integer::intValue).sum();
        double expertiseScale = RTSServerConfig.OFFICER_EXPERTISE_RATE_SCALE.get()
                * RTSServerConfig.DRILL_OFFICER_EXPERTISE_SHARE.get();
        OfficerOriginResult origin = ORIGINS.get(officer.getUUID());
        for (Map.Entry<TrainingMath.Role, Integer> entry : roles.entrySet()) {
            MilitaryDomain domain = TrainingMath.domainFor(entry.getKey());
            double share = soldiers == 0 ? 0.0D : entry.getValue() / (double) soldiers;
            record.grow(domain, TrainingMath.serviceGain(expertise.get(domain), soldiers, share, batch)
                    * expertiseScale * OfficerRecord.potential(origin, domain), 0.0D);
        }
        record.grow(MilitaryDomain.LEADERSHIP, TrainingMath.serviceGain(expertise.get(MilitaryDomain.LEADERSHIP),
                soldiers, 0.5D, batch) * expertiseScale * OfficerRecord.potential(origin, MilitaryDomain.LEADERSHIP), batch);
        queueSummary(level, officer, record, OfficerServiceSummary.KIND_DRILL, false);
        write(officer, record);
        return improving;
    }

    /**
     * Credible battle service, once per encounter (battle record id), only for the regiment's
     * surviving assigned officer. The award follows the role distribution of the soldiers who
     * genuinely fought, diminishing with expertise, and is queued as a battle summary.
     */
    public static void onBattleEnded(ServerLevel level, UUID groupId, UUID ownerId, BattleRecord battle) {
        if (battle == null) return;
        CommanderEntity officer = officer(level, groupId, ownerId);
        if (officer == null) return;
        Map<TrainingMath.Role, Integer> roles = battle.participantRoles();
        int participants = roles.values().stream().mapToInt(Integer::intValue).sum();
        if (participants < 6 || battle.hostileExchanges() < participants) return;
        OfficerRecord record = read(officer);
        if (!record.claimBattle(battle.battleId)) return;
        double scale = RTSServerConfig.OFFICER_EXPERTISE_RATE_SCALE.get();
        OfficerOriginResult origin = ORIGINS.get(officer.getUUID());
        for (Map.Entry<TrainingMath.Role, Integer> entry : roles.entrySet()) {
            MilitaryDomain domain = TrainingMath.domainFor(entry.getKey());
            double share = entry.getValue() / (double) participants;
            record.grow(domain, TrainingMath.battleService(record.expertise().get(domain), participants, share)
                    * scale * OfficerRecord.potential(origin, domain), 0.0D);
        }
        record.grow(MilitaryDomain.LEADERSHIP, TrainingMath.battleService(record.expertise().get(MilitaryDomain.LEADERSHIP),
                participants, battle.routed() ? 0.25D : 0.5D) * scale * OfficerRecord.potential(origin, MilitaryDomain.LEADERSHIP), 0.0D);
        queueSummary(level, officer, record, OfficerServiceSummary.KIND_BATTLE, true);
        write(officer, record);
    }

    /**
     * Queue a summary with a stable id (officer + sequence: delivering it twice has no effect).
     * Drill summaries wait for {@value #SUMMARY_MINUTES} minutes of instruction; a battle summary
     * is queued at once. An officer whose expertise was overridden by an administrator never
     * offers summaries, so debug edits can not become dynastic knowledge.
     */
    private static void queueSummary(ServerLevel level, CommanderEntity officer, OfficerRecord record, String kind, boolean immediate) {
        if (record.originReceipt() == null || record.adminOverride()) return;
        if (!immediate && record.pendingMinutes() < SUMMARY_MINUTES) return;
        if (record.pendingGain().isEmpty() && record.pendingMinutes() <= 0.0D) return;
        RTSOfficerSavedData data = RTSOfficerSavedData.get(level);
        if (data.outboxFull()) return; // keep accumulating on the officer; nothing is lost or duplicated
        Map<MilitaryDomain, Double> gained = record.pendingGain();
        double minutes = record.pendingMinutes();
        long sequence = record.takeSummaryPeriod();
        UUID id = UUID.nameUUIDFromBytes((officer.getUUID() + "#" + sequence).getBytes(StandardCharsets.UTF_8));
        data.enqueue(new OfficerServiceSummary(id, record.originReceipt(), officer.getUUID(), sequence,
                Math.min(minutes, 24.0D * 60.0D), record.expertise().values(), gained, kind));
    }

    private static void deliverSummaries(ServerLevel level) {
        if (!OfficerIntegration.available()) return;
        RTSOfficerSavedData data = RTSOfficerSavedData.get(level);
        if (data.outbox().isEmpty()) return;
        data.acknowledge(OfficerIntegration.deliver(data.outbox(), 4));
    }

    /** Explicit, server-validated assignment from the owner. Returns a player-facing result. */
    public static String assign(ServerPlayer sender, UUID groupId, Entity candidate) {
        if (!(candidate instanceof CommanderEntity commander)) return "Only a Commander Recruit can be a regiment officer.";
        if (!eligible(commander, groupId, sender.getUUID(), sender.serverLevel())) {
            return "That commander must be alive, yours, and serving in this regiment.";
        }
        RTSOfficerSavedData.get(sender.serverLevel()).assign(groupId, commander.getUUID());
        invalidatePresence(groupId);
        return commander.getName().getString() + " now commands this regiment.";
    }

    /**
     * Owner-only identity of a regiment's assigned officer, from the RTS assignment authority.
     * Null only when no officer is assigned. An assigned officer that is not loaded is still
     * reported (loaded=false) with its last verified name, or a null name if never sampled.
     * The officer's expertise and origin stay on the server.
     */
    public static GroupBattleSnapshot.OfficerView view(ServerLevel level, UUID groupId, UUID ownerId) {
        RTSOfficerSavedData data = RTSOfficerSavedData.get(level);
        UUID officerId = data.officer(groupId);
        if (officerId == null) return null;
        CommanderEntity officer = officer(level, groupId, ownerId);
        if (officer != null) data.rememberName(officerId, officer.getName().getString());
        return new GroupBattleSnapshot.OfficerView(officerId, data.officerName(officerId), officer != null);
    }

    // --- persistence of personal expertise on the Commander Recruit ---

    public static OfficerRecord read(CommanderEntity officer) {
        OfficerRecord record = new OfficerRecord();
        CompoundTag root = officer.getPersistentData();
        if (!root.contains(KEY, Tag.TAG_COMPOUND)) return record;
        CompoundTag tag = root.getCompound(KEY);
        if (tag.getInt("v") > OfficerRecord.SCHEMA) return record;
        record.restore(new TrainingMath.Expertise(RTSOfficerSavedData.domains(tag.getCompound("expertise"))),
                tag.contains("receipt") ? tag.getString("receipt") : null,
                tag.contains("revision") ? tag.getLong("revision") : -1L,
                tag.getDouble("pendingMinutes"), tag.getLong("sequence"),
                tag.contains("battle") ? tag.getLong("battle") : Long.MIN_VALUE,
                RTSOfficerSavedData.domains(tag.getCompound("gained")));
        record.restoreOverride(tag.getBoolean("admin"));
        return record;
    }

    public static void write(CommanderEntity officer, OfficerRecord record) {
        CompoundTag existing = officer.getPersistentData().getCompound(KEY);
        if (existing.getInt("v") > OfficerRecord.SCHEMA) return;
        CompoundTag tag = new CompoundTag();
        tag.putInt("v", OfficerRecord.SCHEMA);
        tag.put("expertise", RTSOfficerSavedData.domains(record.expertise().values()));
        if (record.originReceipt() != null) {
            tag.putString("receipt", record.originReceipt());
            tag.putLong("revision", record.originRevision());
        }
        tag.putDouble("pendingMinutes", record.pendingMinutes());
        tag.putLong("sequence", record.summarySequence());
        if (record.lastAwardedBattle() != Long.MIN_VALUE) tag.putLong("battle", record.lastAwardedBattle());
        tag.put("gained", RTSOfficerSavedData.domains(record.pendingGain()));
        if (record.adminOverride()) tag.putBoolean("admin", true);
        officer.getPersistentData().put(KEY, tag);
    }

    /**
     * Called by BattleMechanicsManager after it has resolved the death's morale consequences
     * (it must read the assignment first). Command ends at once; soldiers keep what they learned.
     */
    static void onOfficerDeath(ServerLevel level, UUID officerId) {
        RTSOfficerSavedData data = RTSOfficerSavedData.get(level);
        UUID group = data.groupOf(officerId);
        data.clearOfficer(officerId);
        invalidatePresence(group);
        ORIGINS.remove(officerId);
        OfficerIntegration.invalidate(officerId);
        if (group != null) DrillService.onOfficerLost(group);
    }

    public static void forgetGroup(UUID groupId) { PRESENCE.remove(groupId); }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        PRESENCE.clear();
        ORIGINS.clear();
        OfficerIntegration.clearCache();
    }
}
