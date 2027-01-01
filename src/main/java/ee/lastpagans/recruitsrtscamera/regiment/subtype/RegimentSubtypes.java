package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import com.talhanation.recruits.RecruitEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsManager;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.network.GroupSubtypeSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.persistence.RTSRegimentSubtypeSavedData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Server authority for regiment subtypes (Update 4).
 *
 * <p>Membership is always the native {@code RecruitsGroup.members} list (unloaded soldiers
 * included); this service only stores subtype metadata per native group UUID and each soldier's
 * assigned role ({@link RTSRegimentSubtypeSavedData}). Every native membership path calls
 * {@link #checkAdmission} / {@link #commitAdmission} through narrow mixins on the server thread,
 * at the moment of mutation, so validation and the mutation share one boundary. Subtype facts
 * reach clients right after the native group broadcast ({@link #afterNativeBroadcast}).
 * Event-driven: no per-tick scans of groups or entities.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RegimentSubtypes {
    private static final Logger LOGGER = LoggerFactory.getLogger("RecruitsRTS/Subtypes");
    private static final int PRUNE_INTERVAL_TICKS = 20 * 300;
    private static final int DRAFT_TTL_TICKS = 100;
    private static final Map<UUID, Draft> DRAFTS = new HashMap<>();
    private static final Set<UUID> DIRTY_OWNERS = new HashSet<>();
    private static long tick;

    private record Draft(UUID owner, RegimentSubtype target, boolean auto, long expires) { }

    private RegimentSubtypes() { }

    // ------------------------------------------------------------------------------------
    // Native access
    // ------------------------------------------------------------------------------------

    public static RecruitsGroupsManager manager() { return RecruitEvents.recruitsGroupsManager; }

    public static RecruitsGroup nativeGroup(UUID groupId) {
        RecruitsGroupsManager manager = manager();
        return manager == null || groupId == null ? null : manager.getGroup(groupId);
    }

    private static ServerLevel storageLevel() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.overworld();
    }

    private static RTSRegimentSubtypeSavedData data(ServerLevel any) {
        ServerLevel level = any != null ? any : storageLevel();
        return level == null ? null : RTSRegimentSubtypeSavedData.get(level);
    }

    // ------------------------------------------------------------------------------------
    // Queries
    // ------------------------------------------------------------------------------------

    /** The authoritative type of a native group (migrating it lazily the first time it is seen). */
    public static SubtypeRules.GroupType type(ServerLevel level, UUID groupId) {
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null || groupId == null) return SubtypeRules.GroupType.AUTO;
        RecruitsGroup group = nativeGroup(groupId);
        UUID id = group != null ? group.getUUID() : groupId;
        SubtypeRules.GroupType type = data.group(id);
        if (type != null) return type;
        if (group == null) return SubtypeRules.GroupType.AUTO;
        SubtypeRules.GroupType migrated = SubtypeRules.migrate(roster(level, group, true));
        data.putGroup(id, migrated);
        return migrated;
    }

    /** Concrete subtype of a group, or null (Auto, legacy, unknown group). */
    public static RegimentSubtype subtype(ServerLevel level, UUID groupId) {
        SubtypeRules.GroupType type = type(level, groupId);
        return type.state() == SubtypeRules.State.TYPED ? type.subtype() : null;
    }

    /** A soldier's assigned role, or null when not verified yet. */
    public static SubtypeRules.Role role(ServerLevel level, UUID recruitId) {
        RTSRegimentSubtypeSavedData data = data(level);
        return data == null ? null : data.role(recruitId);
    }

    /**
     * Authoritative primary strength: native roster size minus verified support roles. Unloaded
     * soldiers count; the spatial index is never consulted. O(members).
     */
    public static int primaryStrength(ServerLevel level, UUID groupId) {
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null || group.members == null) return 0;
        RTSRegimentSubtypeSavedData data = data(level);
        int strength = 0;
        for (UUID member : group.members) {
            SubtypeRules.Role role = data == null ? null : data.role(member);
            if (role == null || !role.isSupport()) strength++;
        }
        return strength;
    }

    /**
     * Roster of a native group from recorded roles; with {@code verifyLoaded}, loaded members
     * without a recorded role are classified now and recorded (migration / first verification).
     */
    public static SubtypeRules.Roster roster(ServerLevel level, RecruitsGroup group, boolean verifyLoaded) {
        List<SubtypeRules.Role> roles = new ArrayList<>();
        if (group == null || group.members == null) return SubtypeRules.Roster.of(roles);
        RTSRegimentSubtypeSavedData data = data(level);
        for (UUID member : List.copyOf(group.members)) {
            SubtypeRules.Role role = data == null ? null : data.role(member);
            if (role == null && verifyLoaded) {
                AbstractRecruitEntity loaded = loadedRecruit(member);
                if (loaded != null) {
                    role = RecruitClassifier.classify(loaded);
                    if (data != null) data.putRole(member, role);
                }
            }
            roles.add(role);
        }
        return SubtypeRules.Roster.of(roles);
    }

    public static AbstractRecruitEntity loadedRecruit(UUID id) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || id == null) return null;
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity instanceof AbstractRecruitEntity recruit && recruit.isAlive()) return recruit;
        }
        return null;
    }

    // ------------------------------------------------------------------------------------
    // Admission (the one policy for every native path)
    // ------------------------------------------------------------------------------------

    /** Result of checking one recruit against one group; nothing is committed. */
    public record Check(SubtypeRules.Verdict verdict, SubtypeRules.Role role, UUID groupId) {
        public boolean accepted() { return verdict.accepted(); }

        public String reason() { return verdict.reason(); }
    }

    /**
     * Check whether {@code recruit} may join {@code groupId}. The recruit is classified fresh
     * from his current verified archetype and equipment: joining a regiment is the definitive
     * (re)assignment point of a soldier's battle role. Already a member: always accepted.
     */
    public static Check checkAdmission(ServerLevel level, UUID groupId, AbstractRecruitEntity recruit) {
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null) return new Check(rejectUnknown(), null, groupId);
        UUID id = group.getUUID();
        if (recruit == null) return new Check(rejectUnknown(), null, id);
        if (group.members != null && group.members.contains(recruit.getUUID())) {
            SubtypeRules.Role role = role(level, recruit.getUUID());
            return new Check(new SubtypeRules.Verdict(true, type(level, id), ""), role, id);
        }
        SubtypeRules.Role role = RecruitClassifier.classify(recruit);
        return new Check(SubtypeRules.admit(type(level, id), role), role, id);
    }

    /** Check by UUID only (unloaded soldier): uses his recorded role; unknown is refused. */
    public static Check checkAdmission(ServerLevel level, UUID groupId, UUID recruitId) {
        AbstractRecruitEntity loaded = loadedRecruit(recruitId);
        if (loaded != null) return checkAdmission(level, groupId, loaded);
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null) return new Check(rejectUnknown(), null, groupId);
        SubtypeRules.Role role = role(level, recruitId);
        if (role == null) {
            return new Check(new SubtypeRules.Verdict(false, type(level, group.getUUID()), "Soldier is not loaded and not verified"),
                    null, group.getUUID());
        }
        return new Check(SubtypeRules.admit(type(level, group.getUUID()), role), role, group.getUUID());
    }

    private static SubtypeRules.Verdict rejectUnknown() {
        return new SubtypeRules.Verdict(false, SubtypeRules.GroupType.AUTO, "Unknown regiment");
    }

    /** Commit an accepted admission: the role is assigned and an Auto group resolves atomically. */
    public static void commitAdmission(ServerLevel level, UUID recruitId, Check check) {
        if (check == null || !check.accepted()) return;
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null) return;
        if (check.role() != null) data.putRole(recruitId, check.role());
        data.putGroup(check.groupId(), check.verdict().after());
        RecruitsGroup group = nativeGroup(check.groupId());
        if (group != null) DIRTY_OWNERS.add(group.getPlayerUUID());
    }

    /** Short feedback through the existing action bar channel (no popups, no chat spam). */
    public static void tell(Player player, String message) {
        if (player != null && message != null && !message.isEmpty()) {
            player.displayClientMessage(Component.literal(message), true);
        }
    }

    public static void tellOwner(UUID owner, String message) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || owner == null) return;
        tell(server.getPlayerList().getPlayer(owner), message);
    }

    /** Deterministic order for bulk admission: nearest first, ties by UUID. */
    public static Comparator<AbstractRecruitEntity> bulkOrder(Entity origin) {
        return Comparator.<AbstractRecruitEntity>comparingDouble(r -> origin == null ? 0.0D : r.distanceToSqr(origin))
                .thenComparing(Entity::getUUID);
    }

    // ------------------------------------------------------------------------------------
    // Merge and split
    // ------------------------------------------------------------------------------------

    public static SubtypeRules.Verdict checkMerge(ServerLevel level, RecruitsGroup source, RecruitsGroup target) {
        if (source == null || target == null) return rejectUnknown();
        return SubtypeRules.merge(type(level, target.getUUID()), roster(level, target, true),
                type(level, source.getUUID()), roster(level, source, true));
    }

    public static void commitMerge(ServerLevel level, UUID sourceId, UUID targetId, SubtypeRules.Verdict verdict) {
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null || verdict == null || !verdict.accepted()) return;
        data.putGroup(targetId, verdict.after());
        data.removeGroup(sourceId);
        RecruitsGroup target = nativeGroup(targetId);
        if (target != null) DIRTY_OWNERS.add(target.getPlayerUUID());
    }

    /** After a native split: children of a valid regiment keep its type; legacy children resolve. */
    public static void afterSplit(ServerLevel level, UUID parentId, SubtypeRules.GroupType parentType, List<UUID> children) {
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null) return;
        for (UUID child : children) {
            RecruitsGroup group = nativeGroup(child);
            if (group == null) continue;
            SubtypeRules.Roster childRoster = roster(level, group, true);
            data.putGroup(group.getUUID(), SubtypeRules.splitChild(parentType, childRoster));
            DIRTY_OWNERS.add(group.getPlayerUUID());
        }
    }

    // ------------------------------------------------------------------------------------
    // Subtype change requests (native editor)
    // ------------------------------------------------------------------------------------

    /**
     * Owner request to set a group's subtype (null = Auto). Validated under the same boundary as
     * admission: the authoritative roster must hold no fighting or unverified soldier.
     */
    public static void requestChange(ServerPlayer sender, UUID groupId, RegimentSubtype target, boolean creating) {
        if (sender == null || groupId == null) return;
        ServerLevel level = sender.serverLevel();
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null) {
            if (creating) {
                DRAFTS.put(groupId, new Draft(sender.getUUID(), target, target == null, tick + DRAFT_TTL_TICKS));
            } else {
                tell(sender, "Subtype not changed: unknown regiment");
            }
            return;
        }
        if (!sender.getUUID().equals(group.getPlayerUUID())) {
            tell(sender, "Subtype not changed: not your regiment");
            syncTo(sender);
            return;
        }
        SubtypeRules.GroupType current = type(level, group.getUUID());
        SubtypeRules.Verdict verdict = SubtypeRules.change(current, roster(level, group, true), target);
        if (!verdict.accepted()) {
            tell(sender, "Subtype not changed: " + verdict.reason());
        } else {
            RTSRegimentSubtypeSavedData data = data(level);
            if (data != null) data.putGroup(group.getUUID(), verdict.after());
        }
        syncTo(sender);
    }

    // ------------------------------------------------------------------------------------
    // Lifecycle, reconciliation and sync
    // ------------------------------------------------------------------------------------

    /** Native group explicitly removed by its owner (or disbanded): drop its metadata only. */
    public static void onGroupRemoved(UUID groupId) {
        RTSRegimentSubtypeSavedData data = data(null);
        if (data != null) data.removeGroup(groupId);
        DRAFTS.remove(groupId);
    }

    /**
     * Called right after every native {@code broadCastGroupsToPlayer}: apply creation drafts,
     * reconcile legacy groups whose roster changed, then send the subtype facts of the same
     * groups to the same player.
     */
    public static void afterNativeBroadcast(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) return;
        applyDrafts(serverPlayer);
        syncTo(serverPlayer);
    }

    private static void applyDrafts(ServerPlayer player) {
        if (DRAFTS.isEmpty()) return;
        ServerLevel level = player.serverLevel();
        RTSRegimentSubtypeSavedData data = data(level);
        for (Iterator<Map.Entry<UUID, Draft>> it = DRAFTS.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Draft> entry = it.next();
            Draft draft = entry.getValue();
            if (draft.expires() < tick) { it.remove(); continue; }
            if (!draft.owner().equals(player.getUUID())) continue;
            RecruitsGroup group = nativeGroup(entry.getKey());
            if (group == null) continue;
            it.remove();
            if (!player.getUUID().equals(group.getPlayerUUID()) || data == null) continue;
            SubtypeRules.Verdict verdict = SubtypeRules.change(type(level, group.getUUID()), roster(level, group, true),
                    draft.auto() ? null : draft.target());
            if (verdict.accepted()) data.putGroup(group.getUUID(), verdict.after());
            else tell(player, "Subtype not set: " + verdict.reason());
        }
    }

    /** Send the authoritative subtype facts of all of this player's native groups. */
    public static void syncTo(ServerPlayer player) {
        RecruitsGroupsManager manager = manager();
        if (manager == null || player == null) return;
        ServerLevel level = player.serverLevel();
        List<GroupSubtypeSyncPacket.Entry> entries = new ArrayList<>();
        for (RecruitsGroup group : List.copyOf(manager.getAllGroups())) {
            if (group == null || group.removed || !player.getUUID().equals(group.getPlayerUUID())) continue;
            SubtypeRules.Roster roster = roster(level, group, false);
            SubtypeRules.GroupType type = type(level, group.getUUID());
            if (type.state().legacy()) {
                SubtypeRules.GroupType reconciled = SubtypeRules.reconcile(type, roster(level, group, true));
                if (!reconciled.equals(type)) {
                    RTSRegimentSubtypeSavedData data = data(level);
                    if (data != null) data.putGroup(group.getUUID(), reconciled);
                    type = reconciled;
                }
            }
            entries.add(new GroupSubtypeSyncPacket.Entry(group.getUUID(), type.state().id(),
                    type.subtype() == null ? "" : type.subtype().id(), roster.fightingOrUnknown(), type.detail()));
            if (entries.size() >= GroupSubtypeSyncPacket.MAX_ENTRIES) break;
        }
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new GroupSubtypeSyncPacket(entries));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        DRAFTS.clear();
        DIRTY_OWNERS.clear();
        migrateAll(event.getServer());
    }

    /**
     * One-time migration of pre-existing groups: idempotent (groups that already carry metadata
     * are never re-derived) and non-destructive (no member is moved, renamed or removed).
     */
    public static void migrateAll(MinecraftServer server) {
        RecruitsGroupsManager manager = manager();
        if (server == null || manager == null) return;
        ServerLevel level = server.overworld();
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null) return;
        int typed = 0;
        int legacy = 0;
        for (RecruitsGroup group : List.copyOf(manager.getAllGroups())) {
            if (group == null || data.hasGroup(group.getUUID())) continue;
            SubtypeRules.GroupType type = SubtypeRules.migrate(roster(level, group, true));
            data.putGroup(group.getUUID(), type);
            if (type.state() == SubtypeRules.State.TYPED) typed++;
            else if (type.state().legacy()) legacy++;
        }
        data.markMigrated();
        if (typed + legacy > 0) {
            LOGGER.info("Regiment subtypes: migrated {} homogeneous regiment(s); {} kept as legacy (mixed or not yet verified)",
                    typed, legacy);
        }
    }

    /** Admissions of soldiers that were not yet in the world: recruit -> (group, expiry tick). */
    private static final Map<UUID, PendingAdmission> PENDING = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long PENDING_TTL_TICKS = 200L;

    private record PendingAdmission(UUID groupId, long expires) { }

    /**
     * True when an admission must wait: the soldier is not in any loaded level and has no recorded
     * role, which is exactly the state of a recruit being spawned from a (copied) spawn egg. Such a
     * request used to be refused as "not loaded", dropping the recruit's regiment.
     */
    public static boolean deferUntilJoined(ServerLevel level, UUID groupId, UUID recruitId) {
        if (recruitId == null || groupId == null || loadedRecruit(recruitId) != null) return false;
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null || (group.members != null && group.members.contains(recruitId))) return false;
        if (role(level, recruitId) != null) return false;
        PENDING.put(recruitId, new PendingAdmission(group.getUUID(), tick + PENDING_TTL_TICKS));
        return true;
    }

    private static void admitPending(ServerLevel level, AbstractRecruitEntity recruit, PendingAdmission pending) {
        // One tick later the entity is registered in the level, so the native call passes through
        // the ordinary gate (classified from its real equipment) and Recruits saves and broadcasts.
        level.getServer().execute(() -> {
            if (!recruit.isAlive() || manager() == null) return;
            RecruitsGroup group = nativeGroup(pending.groupId());
            if (group == null) return;
            manager().addMember(group.getUUID(), recruit.getUUID(), level);
            if (group.members == null || !group.members.contains(recruit.getUUID())) {
                LOGGER.debug("Spawned recruit {} was refused by regiment {}", recruit.getUUID(), group.getUUID());
            }
        });
    }

    /** First verification of a soldier whose role was never recorded (e.g. unloaded at migration). */
    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof AbstractRecruitEntity recruit)) return;
        PendingAdmission pending = PENDING.remove(recruit.getUUID());
        if (pending != null && pending.expires() >= tick) {
            admitPending((ServerLevel) event.getLevel(), recruit, pending);
            return;
        }
        UUID groupId = recruit.getGroup();
        if (groupId == null) return;
        ServerLevel level = (ServerLevel) event.getLevel();
        RTSRegimentSubtypeSavedData data = data(level);
        if (data == null || data.role(recruit.getUUID()) != null) return;
        RecruitsGroup group = nativeGroup(groupId);
        if (group == null || group.members == null || !group.members.contains(recruit.getUUID())) return;
        // Deferred one tick: equipment and mount are restored after the entity joins.
        level.getServer().execute(() -> {
            if (!recruit.isAlive() || data.role(recruit.getUUID()) != null) return;
            data.putRole(recruit.getUUID(), RecruitClassifier.classify(recruit));
            SubtypeRules.GroupType type = type(level, group.getUUID());
            if (type.state().legacy()) DIRTY_OWNERS.add(group.getPlayerUUID());
        });
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) syncTo(player);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        tick++;
        if (!DIRTY_OWNERS.isEmpty()) {
            MinecraftServer server = event.getServer();
            for (UUID owner : List.copyOf(DIRTY_OWNERS)) {
                ServerPlayer player = owner == null ? null : server.getPlayerList().getPlayer(owner);
                if (player != null) syncTo(player);
            }
            DIRTY_OWNERS.clear();
        }
        if (tick % PRUNE_INTERVAL_TICKS == 0) prune();
        if (!PENDING.isEmpty() && tick % 20 == 0) PENDING.values().removeIf(p -> p.expires() < tick);
    }

    /** Drop metadata of native groups that no longer exist (never touches native data). */
    private static void prune() {
        RecruitsGroupsManager manager = manager();
        RTSRegimentSubtypeSavedData data = data(null);
        if (manager == null || data == null) return;
        Set<UUID> live = new HashSet<>();
        Set<UUID> members = new HashSet<>();
        for (RecruitsGroup group : List.copyOf(manager.getAllGroups())) {
            live.add(group.getUUID());
            if (group.members != null) members.addAll(group.members);
        }
        if (live.isEmpty()) return;
        List<UUID> stale = new ArrayList<>();
        for (UUID id : data.groups().keySet()) if (!live.contains(id) && !DRAFTS.containsKey(id)) stale.add(id);
        stale.forEach(data::removeGroup);
        List<UUID> staleRoles = new ArrayList<>();
        for (UUID id : data.roles().keySet()) if (!members.contains(id)) staleRoles.add(id);
        staleRoles.forEach(data::removeRole);
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        DRAFTS.clear();
        DIRTY_OWNERS.clear();
    }
}
