package ee.lastpagans.recruitsrtscamera.server;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsSaveData;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager;
import ee.lastpagans.recruitsrtscamera.battle.RoutedGroupManager;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.network.InspectionReportPacket;
import ee.lastpagans.recruitsrtscamera.network.InspectionRequestPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only individual regiment inspection, server side.
 *
 * <p>One subscription per player. A request names the hovered regiment, a field and a client
 * generation. It is accepted only from a permitted player in RTS mode who owns the regiment in
 * the native group registry, for a field that needs member data. While the client keeps the
 * subscription alive, the server pushes a fresh snapshot every {@link #PUSH_INTERVAL_TICKS}
 * ticks to that player only. A subscription that is not refreshed for {@link #TIMEOUT_TICKS}
 * ticks, or whose player leaves RTS mode, logs out or changes dimension, is dropped.</p>
 *
 * <p>Values come from the authoritative caches the battle sampler already filled (load and
 * capability sample, training, exhaustion store, native morale, cohesion geometry). Building a
 * snapshot never rescans an inventory, never samples stats and never writes to an entity.</p>
 *
 * <p>All entry points run on the server thread (packet {@code enqueueWork}, server tick), so
 * nothing is handed to the server-thread dispatcher again.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RegimentInspectionService {
    /** ~3.3 snapshots per second while a row is hovered. */
    public static final int PUSH_INTERVAL_TICKS = 6;
    /** The client refreshes every second; three missed refreshes end the subscription. */
    public static final int TIMEOUT_TICKS = 60;
    /** Cached stat samples older than this are reported as unavailable, never as stale values. */
    public static final long MAX_SAMPLE_AGE_TICKS = 40L;
    /** Requests (start/refresh/stop) per player per second; excess is ignored silently. */
    public static final int MAX_REQUESTS_PER_SECOND = 12;

    private static final Map<UUID, Subscription> SUBSCRIPTIONS = new HashMap<>();
    private static final Map<UUID, long[]> RATE = new HashMap<>();
    private static int sequence;

    private RegimentInspectionService() { }

    private static final class Subscription {
        final UUID groupId;
        final InspectionPolicy.Field field;
        final int generation;
        final ResourceKey<Level> dimension;
        long refreshedAt;
        long pushedAt = Long.MIN_VALUE / 4;

        Subscription(UUID groupId, InspectionPolicy.Field field, int generation, ResourceKey<Level> dimension, long now) {
            this.groupId = groupId;
            this.field = field;
            this.generation = generation;
            this.dimension = dimension;
            this.refreshedAt = now;
        }
    }

    /** Server thread (packet enqueueWork). */
    public static void handle(ServerPlayer sender, InspectionRequestPacket packet) {
        if (sender == null || packet == null || packet.action() == null || packet.groupId() == null) return;
        long now = sender.serverLevel().getGameTime();
        if (!withinRate(sender.getUUID(), System.currentTimeMillis())) return;
        if (packet.action() == InspectionRequestPacket.Action.STOP) {
            Subscription current = SUBSCRIPTIONS.get(sender.getUUID());
            if (current != null && current.generation == packet.generation()) SUBSCRIPTIONS.remove(sender.getUUID());
            return;
        }
        InspectionPolicy.Field field = InspectionPolicy.Field.fromWire(packet.field());
        if (field == null || !field.needsMemberSnapshot() || !authorized(sender, packet.groupId())) {
            SUBSCRIPTIONS.remove(sender.getUUID());
            return;
        }
        Subscription current = SUBSCRIPTIONS.get(sender.getUUID());
        if (packet.action() == InspectionRequestPacket.Action.REFRESH) {
            if (current != null && current.generation == packet.generation()
                    && current.groupId.equals(packet.groupId()) && current.field == field) {
                current.refreshedAt = now;
            }
            return;
        }
        Subscription started = new Subscription(packet.groupId(), field, packet.generation(), sender.level().dimension(), now);
        SUBSCRIPTIONS.put(sender.getUUID(), started); // replaces any previous subscription
        push(sender, started, now);
    }

    /** Owner of the regiment in the native group registry, permitted, in RTS mode. */
    static boolean authorized(ServerPlayer sender, UUID groupId) {
        if (!RTSPermissions.isAllowed(sender) || !BodyguardManager.isRtsActive(sender)) return false;
        for (RecruitsGroup group : RecruitsGroupsSaveData.get(sender.serverLevel()).getAllGroups()) {
            if (group != null && !group.removed && groupId.equals(group.getUUID())) {
                return sender.getUUID().equals(group.getPlayerUUID());
            }
        }
        return false;
    }

    private static boolean withinRate(UUID playerId, long millis) {
        long[] window = RATE.computeIfAbsent(playerId, ignored -> new long[]{millis, 0L});
        if (millis - window[0] >= 1000L) { window[0] = millis; window[1] = 0L; }
        return ++window[1] <= MAX_REQUESTS_PER_SECOND;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || SUBSCRIPTIONS.isEmpty()) return;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        for (Map.Entry<UUID, Subscription> entry : List.copyOf(SUBSCRIPTIONS.entrySet())) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            Subscription subscription = entry.getValue();
            if (player == null || player.level().dimension() != subscription.dimension) {
                SUBSCRIPTIONS.remove(entry.getKey());
                continue;
            }
            long now = player.serverLevel().getGameTime();
            if (now - subscription.refreshedAt > TIMEOUT_TICKS || !BodyguardManager.isRtsActive(player)) {
                SUBSCRIPTIONS.remove(entry.getKey());
                continue;
            }
            if (now - subscription.pushedAt < PUSH_INTERVAL_TICKS) continue;
            if (!authorized(player, subscription.groupId)) {
                SUBSCRIPTIONS.remove(entry.getKey());
                continue;
            }
            push(player, subscription, now);
        }
    }

    private static void push(ServerPlayer player, Subscription subscription, long now) {
        subscription.pushedAt = now;
        List<InspectionReportPacket.Entry> entries = collect(player.serverLevel(), player.getUUID(),
                subscription.groupId, subscription.field, now);
        sequence = (sequence + 1) & 0x3FFFFFFF;
        for (InspectionReportPacket packet : InspectionReportPacket.chunks(subscription.groupId,
                subscription.field.ordinal(), subscription.generation, sequence, entries)) {
            RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
        }
    }

    /** Builds one snapshot from caches only. Members not owned by {@code ownerId} are never included. */
    static List<InspectionReportPacket.Entry> collect(ServerLevel level, UUID ownerId, UUID groupId,
                                                      InspectionPolicy.Field field, long now) {
        List<AbstractRecruitEntity> members = RecruitSpatialIndex.group(level, groupId);
        List<InspectionReportPacket.Entry> entries = new ArrayList<>(Math.min(members.size(), InspectionReportPacket.MAX_MEMBERS));
        BattleMechanicsManager.MemberCohesion cohesion = field == InspectionPolicy.Field.COHESION
                ? BattleMechanicsManager.memberCohesion(groupId) : null;
        boolean cohesionFresh = cohesion != null && now - cohesion.tick() <= MAX_SAMPLE_AGE_TICKS;
        int minimumFood = RTSServerConfig.INSPECTION_MINIMUM_FOOD.get();
        boolean encumbrance = RTSServerConfig.ENCUMBRANCE_ENABLED.get();
        double maxPenalty = RTSServerConfig.ENCUMBRANCE_MAX_SPEED_PENALTY.get();
        for (AbstractRecruitEntity recruit : members) {
            if (entries.size() >= InspectionReportPacket.MAX_MEMBERS) break;
            if (!recruit.isAlive() || recruit.isRemoved() || !groupId.equals(recruit.getGroup())
                    || !ownerId.equals(recruit.getOwnerUUID())) continue;
            InspectionPolicy.Result result = switch (field) {
                case FOOD -> withStats(recruit, stats -> InspectionPolicy.food(stats.food(), stats.foodWeight(),
                        stats.carriedWeight(), stats.capacity(), minimumFood, encumbrance, maxPenalty));
                case EXPERIENCE -> withStats(recruit, stats ->
                        InspectionPolicy.experience(BattleMechanicsManager.experienceIndex(stats)));
                case ENCUMBRANCE -> withStats(recruit, stats ->
                        InspectionPolicy.encumbrance(stats.carriedWeight(), stats.capacity(), encumbrance));
                case AMMUNITION -> withStats(recruit, stats ->
                        InspectionPolicy.ammunition(stats.canShoot(), stats.ammunition(), stats.loaded()));
                case PROTECTION -> withStats(recruit, stats -> {
                    CapabilityValue value = stats.capabilities().get(Capability.PROTECTION);
                    return value == null || !value.available() ? InspectionPolicy.Result.unavailable()
                            : InspectionPolicy.protection(value.value());
                });
                case EXHAUSTION -> InspectionPolicy.exhaustion(BattleMechanicsManager.exhaustion(recruit),
                        recruit.getVehicle() instanceof LivingEntity);
                case MORALE -> InspectionPolicy.morale(recruit.getMorale(), RoutedGroupManager.isRouting(recruit));
                case COHESION -> {
                    int index = cohesionFresh ? cohesion.indexOf(recruit.getUUID()) : -1;
                    yield index < 0 ? InspectionPolicy.Result.unavailable()
                            : InspectionPolicy.cohesion(cohesion.slotControlled() ? cohesion.deviation()[index] : Double.NaN,
                            cohesion.tolerance(), cohesion.isolated()[index], true);
                }
                case OFFICER -> InspectionPolicy.Result.none();
            };
            entries.add(new InspectionReportPacket.Entry(recruit.getUUID(), result.status(), result.value(), result.flags()));
        }
        return entries;
    }

    private static InspectionPolicy.Result withStats(AbstractRecruitEntity recruit,
                                                     java.util.function.Function<TroopStatService.SoldierStats, InspectionPolicy.Result> body) {
        TroopStatService.SoldierStats stats = TroopStatService.cached(recruit, MAX_SAMPLE_AGE_TICKS);
        return stats == null ? InspectionPolicy.Result.unavailable() : body.apply(stats);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SUBSCRIPTIONS.remove(event.getEntity().getUUID());
        RATE.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        SUBSCRIPTIONS.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        SUBSCRIPTIONS.clear();
        RATE.clear();
    }
}
