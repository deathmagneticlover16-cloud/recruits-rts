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
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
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
import net.minecraftforge.event.entity.living.LivingDeathEvent;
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
 * Officer assignment, passive regiment training and officer expertise.
 *
 * <p>Owns: who trains which regiment ({@link RTSOfficerSavedData}), the officer's personal
 * expertise (persisted on the Commander Recruit as {@value #KEY}), soldier training writes
 * (through {@link SoldierTrainingStore}) and the external officer-origin integration calls.
 * Driven by BattleMechanicsManager's regiment sample; training accrues in one-minute batches,
 * never per tick. Server thread only.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class OfficerService {
    public static final String KEY = "RecruitsRTSOfficer";
    public static final int TRAINING_INTERVAL_TICKS = 20 * 60;
    private static final int RECONCILE_INTERVAL_TICKS = 100;
    private static final double SUMMARY_MINUTES = 30.0D;
    private static final double EXHAUSTION_LIMIT = 70.0D;

    /** Latest status per regiment for the snapshot (reconstructable runtime cache). */
    /** Server-side training status per regiment (kept for a future officer interface; not synced). */
    private static final Map<UUID, Integer> STATUS = new ConcurrentHashMap<>();
    public static final int TRAINING_ACTIVE = 0;
    public static final int TRAINING_NOT_LOADED = 1;
    public static final int TRAINING_IN_COMBAT = 2;
    public static final int TRAINING_ROUTING = 3;
    public static final int TRAINING_EXHAUSTED = 4;
    public static final int TRAINING_DISABLED = 5;
    public static final int TRAINING_AT_CEILING = 6;

    /** Training status of a regiment, server side. */
    public static int trainingStatus(UUID groupId) { return STATUS.getOrDefault(groupId, TRAINING_NOT_LOADED); }
    /** Latest provider answer per officer (cache only: never authoritative dynasty state). */
    private static final Map<UUID, OfficerOriginResult> ORIGINS = new ConcurrentHashMap<>();

    private OfficerService() { }

    /** One regiment as sampled by BattleMechanicsManager this step. */
    public record Regiment(UUID groupId, UUID ownerId, ServerLevel level, List<AbstractRecruitEntity> members,
                           boolean inCombat, boolean routing, double exhaustion) { }

    public static void onSample(List<Regiment> regiments, long now) {
        if (now % RECONCILE_INTERVAL_TICKS < 5) {
            for (Regiment regiment : regiments) reconcile(regiment, now);
        }
        if (now % TRAINING_INTERVAL_TICKS < 5) {
            for (Regiment regiment : regiments) train(regiment, now);
            if (!regiments.isEmpty()) deliverSummaries(regiments.get(0).level());
        }
    }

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

    private static void train(Regiment regiment, long now) {
        CommanderEntity officer = officer(regiment.level(), regiment.groupId(), regiment.ownerId());
        UUID assigned = RTSOfficerSavedData.get(regiment.level()).officer(regiment.groupId());
        int status;
        if (assigned == null) { STATUS.remove(regiment.groupId()); return; }
        if (!RTSServerConfig.TRAINING_ENABLED.get()) status = TRAINING_DISABLED;
        else if (officer == null) status = TRAINING_NOT_LOADED;
        else if (regiment.routing()) status = TRAINING_ROUTING;
        else if (regiment.inCombat()) status = TRAINING_IN_COMBAT;
        else if (regiment.exhaustion() > EXHAUSTION_LIMIT) status = TRAINING_EXHAUSTED;
        else status = drill(regiment, officer);
        STATUS.put(regiment.groupId(), status);
    }

    private static int drill(Regiment regiment, CommanderEntity officer) {
        OfficerRecord record = read(officer);
        TrainingMath.Expertise expertise = record.expertise();
        double scale = RTSServerConfig.TRAINING_RATE_SCALE.get();
        double minutes = TRAINING_INTERVAL_TICKS / 1200.0D;
        boolean improving = false;
        EnumMap<TrainingMath.Role, Integer> roles = new EnumMap<>(TrainingMath.Role.class);
        int soldiers = 0;
        for (AbstractRecruitEntity member : regiment.members()) {
            if (member == officer || !member.isAlive() || RoutedGroupManager.isRouting(member)) continue;
            soldiers++;
            TrainingMath.Role role = TroopStatService.role(member);
            roles.merge(role, 1, Integer::sum);
            double[] training = SoldierTrainingStore.read(member);
            boolean changed = false;
            for (int i = 0; i < Capability.TRAINABLE.length; i++) {
                Capability capability = Capability.TRAINABLE[i];
                double ceiling = TrainingMath.ceiling(expertise, role, capability);
                double next = TrainingMath.train(training[i], ceiling,
                        TrainingMath.ratePerMinute(expertise, role, capability, scale), minutes);
                if (next > training[i] + 1.0E-6D) { training[i] = next; changed = true; }
                if (training[i] < ceiling - 0.05D) improving = true;
            }
            if (changed) {
                SoldierTrainingStore.write(member, training);
                TroopStatService.trainingChanged(member, training);
            }
        }
        // Officer personal expertise from credible service: bounded, diminishing, needs real men.
        double expertiseScale = RTSServerConfig.OFFICER_EXPERTISE_RATE_SCALE.get();
        OfficerOriginResult origin = ORIGINS.get(officer.getUUID());
        for (Map.Entry<TrainingMath.Role, Integer> entry : roles.entrySet()) {
            MilitaryDomain domain = TrainingMath.domainFor(entry.getKey());
            double share = soldiers == 0 ? 0.0D : entry.getValue() / (double) soldiers;
            record.grow(domain, TrainingMath.serviceGain(expertise.get(domain), soldiers, share, minutes)
                    * expertiseScale * OfficerRecord.potential(origin, domain), 0.0D);
        }
        record.grow(MilitaryDomain.LEADERSHIP, TrainingMath.serviceGain(expertise.get(MilitaryDomain.LEADERSHIP),
                soldiers, 0.5D, minutes) * expertiseScale * OfficerRecord.potential(origin, MilitaryDomain.LEADERSHIP), minutes);
        queueSummary(regiment.level(), officer, record);
        write(officer, record);
        return improving ? TRAINING_ACTIVE : TRAINING_AT_CEILING;
    }

    /** Battle participation award, once per combat session, only for a surviving officer. */
    public static void onBattleEnded(ServerLevel level, UUID groupId, UUID ownerId, long sessionId, int engaged) {
        CommanderEntity officer = officer(level, groupId, ownerId);
        if (officer == null) return;
        OfficerRecord record = read(officer);
        if (!record.claimBattle(sessionId)) return;
        MilitaryDomain domain = TrainingMath.domainFor(TroopStatService.role(officer));
        record.grow(domain, TrainingMath.battleAward(record.expertise().get(domain), engaged, true)
                * RTSServerConfig.OFFICER_EXPERTISE_RATE_SCALE.get(), 0.0D);
        write(officer, record);
    }

    private static void queueSummary(ServerLevel level, CommanderEntity officer, OfficerRecord record) {
        if (record.originReceipt() == null || record.pendingMinutes() < SUMMARY_MINUTES) return;
        RTSOfficerSavedData data = RTSOfficerSavedData.get(level);
        if (data.outboxFull()) return; // keep accumulating on the officer; nothing is lost or duplicated
        Map<MilitaryDomain, Double> gained = record.pendingGain();
        double minutes = record.pendingMinutes();
        long sequence = record.takeSummaryPeriod();
        UUID id = UUID.nameUUIDFromBytes((officer.getUUID() + "#" + sequence).getBytes(StandardCharsets.UTF_8));
        data.enqueue(new OfficerServiceSummary(id, record.originReceipt(), officer.getUUID(), sequence,
                Math.min(minutes, 24.0D * 60.0D), record.expertise().values(), gained));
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
        return commander.getName().getString() + " now trains this regiment.";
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
        officer.getPersistentData().put(KEY, tag);
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof CommanderEntity commander) || !(commander.level() instanceof ServerLevel level)) return;
        // Training stops; soldiers keep what they learned. The morale event is BattleMechanicsManager's.
        ServerThreadGate.defer(level, () -> {
            RTSOfficerSavedData.get(level).clearOfficer(commander.getUUID());
            ORIGINS.remove(commander.getUUID());
            OfficerIntegration.invalidate(commander.getUUID());
        });
    }

    public static void forgetGroup(UUID groupId) { STATUS.remove(groupId); }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        STATUS.clear();
        ORIGINS.clear();
        OfficerIntegration.clearCache();
    }
}
