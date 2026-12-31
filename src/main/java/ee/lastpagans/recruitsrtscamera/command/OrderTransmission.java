package ee.lastpagans.recruitsrtscamera.command;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager;
import ee.lastpagans.recruitsrtscamera.battle.OfficerService;
import ee.lastpagans.recruitsrtscamera.battle.RegimentOrderRegistry;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.network.CommandFeedPacket;
import ee.lastpagans.recruitsrtscamera.network.PendingOrdersSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The one RTS-owned delivery path of player battlefield instructions.
 *
 * <p>A command is planned once when it is issued (each regiment's share of a multi-group plan
 * is fixed then), split into immutable per-regiment {@link GroupIntent}s, and each intent
 * travels independently: {@code issued → received} (transmission, from the commander's body
 * to the officer or regiment centre) {@code → due} (the regiment's short reaction). On the due
 * tick the intent is revalidated and handed to the existing handler of its packet type; only
 * then does {@link RegimentOrderRegistry} record it as the regiment's order, so the current
 * order (and an active charge) continues until the replacement actually takes effect.</p>
 *
 * <p>Pending work is keyed by (regiment, {@link OrderChannel}). A newer instruction in the same
 * channel supersedes the older; an identical one is coalesced without restarting the timer;
 * instructions in other channels (Cease Fire under a new Move) are kept. Rout or withdrawal
 * cancels everything pending for the regiment. Nothing is persisted: logout, dimension change
 * and server stop discard in-flight orders.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class OrderTransmission {
    /** Hard bound of undelivered intents per commander (256 groups × a few channels). */
    public static final int MAX_PENDING_PER_PLAYER = 768;
    private static final int RESYNC_INTERVAL = 20;
    /** Orders faster than this are near-instant: no transient log line, no card clock. */
    static final int QUIET_TICKS = 12;

    private static final Map<UUID, Map<UUID, EnumMap<OrderChannel, Pending>>> PENDING = new HashMap<>();
    private static final Map<Long, Command> COMMANDS = new LinkedHashMap<>();
    private static final Set<UUID> DIRTY = new HashSet<>();
    private static long nextCommandId = 1L;
    private static long sequence;

    private OrderTransmission() { }

    private static final class Pending {
        final GroupIntent intent;
        final long commandId;
        final long issuedTick;
        final long receivedTick;
        final long dueTick;
        final long sequence;
        final ServerLevel level;
        boolean received;

        Pending(GroupIntent intent, long commandId, long issuedTick, long receivedTick, long dueTick, long sequence, ServerLevel level) {
            this.intent = intent;
            this.commandId = commandId;
            this.issuedTick = issuedTick;
            this.receivedTick = receivedTick;
            this.dueTick = dueTick;
            this.sequence = sequence;
            this.level = level;
        }
    }

    private static final class Command {
        final long id;
        final UUID sender;
        final String subject;
        final String label;
        final int total;
        int received;
        int executed;
        int refused;
        int cancelled;
        String lastReason;
        String lastName;
        boolean quiet;

        Command(long id, UUID sender, String subject, String label, int total) {
            this.id = id;
            this.sender = sender;
            this.subject = subject;
            this.label = label;
            this.total = total;
        }

        boolean settled() { return executed + refused + cancelled >= total; }
    }

    /**
     * Submit one player command already split into per-regiment intents. Groups the sender
     * does not own are dropped here (they were already filtered by the packet's validation).
     */
    public static void submit(ServerPlayer sender, List<? extends GroupIntent> intents) {
        if (sender == null || intents == null || intents.isEmpty()) return;
        ServerLevel level = sender.serverLevel();
        long now = level.getGameTime();
        if (!RTSServerConfig.COMMUNICATION_ENABLED.get()) {
            for (GroupIntent intent : intents) {
                String refusal = revalidate(sender, level, intent);
                if (refusal == null) intent.execute(sender);
                else feed(sender, nextCommandId++, CommandFeedPacket.REFUSED,
                        "[Order refused] " + GroupLookup.name(level, intent.groupId()) + ": " + refusal, true);
            }
            return;
        }
        Map<UUID, EnumMap<OrderChannel, Pending>> mine = PENDING.computeIfAbsent(sender.getUUID(), id -> new HashMap<>());
        List<GroupIntent> fresh = new ArrayList<>();
        int refusedAtIssue = 0;
        String issueReason = null;
        String issueName = null;
        for (GroupIntent intent : intents) {
            if (intent == null || intent.groupId() == null) continue;
            // Obviously invalid now (routing, withdrawing, not yours): refused at once, not sent.
            String refusal = revalidate(sender, level, intent);
            if (refusal != null) {
                refusedAtIssue++;
                issueReason = refusal;
                issueName = GroupLookup.name(level, intent.groupId());
                continue;
            }
            EnumMap<OrderChannel, Pending> channels = mine.get(intent.groupId());
            Pending existing = channels == null ? null : channels.get(intent.channel());
            // Repeating the identical pending instruction neither restarts nor hastens it.
            if (existing != null && existing.intent.equals(intent)) continue;
            fresh.add(intent);
        }
        if (refusedAtIssue > 0) {
            String label = intents.get(0).label();
            String subject = refusedAtIssue == 1 ? issueName : refusedAtIssue + " regiments";
            feed(sender, nextCommandId++, CommandFeedPacket.REFUSED,
                    "[Order refused] " + subject + ": " + (fresh.isEmpty() ? issueReason : label + " · " + issueReason), true);
        }
        if (fresh.isEmpty()) return;
        if (count(mine) + fresh.size() > MAX_PENDING_PER_PLAYER) {
            feed(sender, nextCommandId++, CommandFeedPacket.REFUSED, "[Order refused] Too many orders in transit", true);
            return;
        }

        long commandId = nextCommandId++;
        String label = fresh.get(0).label();
        String subject = fresh.size() == 1 ? GroupLookup.name(level, fresh.get(0).groupId())
                : fresh.size() + " regiments";
        Command command = new Command(commandId, sender.getUUID(), subject, label, fresh.size());
        COMMANDS.put(commandId, command);
        trimCommands();
        CommunicationMath.OrderTiming timing = orderTiming();
        int longest = 0;
        for (GroupIntent intent : fresh) {
            EnumMap<OrderChannel, Pending> channels = mine.computeIfAbsent(intent.groupId(), id -> new EnumMap<>(OrderChannel.class));
            Pending old = channels.remove(intent.channel());
            if (old != null) resolve(sender, old, Outcome.SUPERSEDED, null);
            // Distance from the commander's physical body (never the camera) to the recipient.
            Vec3 at = GroupLookup.representative(level, intent.groupId(), sender.getUUID());
            double distance = at == null ? 0.0D : at.distanceTo(sender.position());
            int strength = ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes.primaryStrength(level, intent.groupId());
            boolean officer = OfficerService.commandPresent(intent.groupId());
            boolean disorganized = BattleMechanicsManager.cohesion(intent.groupId()) < 0.4D;
            CommunicationMath.OrderDelay delay = CommunicationMath.orderDelay(distance, strength, officer,
                    BattleMechanicsManager.discipline(intent.groupId()), disorganized, complexity(intent), timing);
            longest = Math.max(longest, delay.dueTicks());
            // The schedule is frozen at acceptance; it is never recomputed while pending.
            channels.put(intent.channel(), new Pending(intent, commandId, now, now + delay.receivedTicks(),
                    now + delay.dueTicks(), ++sequence, level));
        }
        command.quiet = longest < QUIET_TICKS;
        // Near-instant orders do not clutter the log with a transient "sent" line.
        if (!command.quiet) feed(sender, commandId, CommandFeedPacket.PENDING, "[Order sent] " + subject + ": " + label, false);
        DIRTY.add(sender.getUUID());
    }

    static CommunicationMath.OrderTiming orderTiming() {
        CommunicationMath.OrderTiming d = CommunicationMath.OrderTiming.DEFAULT;
        try {
            return new CommunicationMath.OrderTiming(
                    RTSServerConfig.ORDER_LOCAL_RADIUS.get(), RTSServerConfig.ORDER_BLOCKS_PER_SECOND.get(),
                    RTSServerConfig.ORDER_MAX_DISTANCE_SECONDS.get(),
                    CommunicationMath.Curve.parse(RTSServerConfig.ORDER_COORDINATION_ANCHORS.get(), d.coordination()),
                    CommunicationMath.Curve.parse(RTSServerConfig.ORDER_OFFICER_COORDINATION_ANCHORS.get(), d.officerCoordination()),
                    RTSServerConfig.ORDER_SIMPLE_FACTOR.get(), RTSServerConfig.ORDER_COMPLEX_FACTOR.get(),
                    RTSServerConfig.ORDER_MAX_SECONDS.get());
        } catch (IllegalStateException notLoaded) {
            return d;
        }
    }

    /** Simple urgent orders pass faster than coordinated manoeuvres. */
    static CommunicationMath.Complexity complexity(GroupIntent intent) {
        String label = intent.label() == null ? "" : intent.label().toLowerCase(java.util.Locale.ROOT);
        if (intent.channel() == OrderChannel.FIRE && (label.contains("hold") || label.contains("cease"))) {
            return CommunicationMath.Complexity.SIMPLE;
        }
        if (intent.channel() == OrderChannel.MOVEMENT && intent.order() == RegimentOrders.Order.HOLD) {
            return CommunicationMath.Complexity.SIMPLE;
        }
        if (intent.channel() == OrderChannel.FORMATION) return CommunicationMath.Complexity.COMPLEX;
        RegimentOrders.Order order = intent.order();
        if (order == RegimentOrders.Order.CHARGE || order == RegimentOrders.Order.ENGAGE) return CommunicationMath.Complexity.COMPLEX;
        if (label.startsWith("route") || label.startsWith("deploy")) return CommunicationMath.Complexity.COMPLEX;
        return CommunicationMath.Complexity.NORMAL;
    }

    /** Cancel everything pending for a regiment that began to rout or withdraw. */
    public static void cancelGroup(UUID groupId, String reason) {
        if (groupId == null) return;
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        for (Map.Entry<UUID, Map<UUID, EnumMap<OrderChannel, Pending>>> entry : PENDING.entrySet()) {
            EnumMap<OrderChannel, Pending> channels = entry.getValue().remove(groupId);
            if (channels == null || channels.isEmpty()) continue;
            ServerPlayer sender = server == null ? null : server.getPlayerList().getPlayer(entry.getKey());
            for (Pending pending : channels.values()) resolve(sender, pending, Outcome.CANCELLED, reason);
            DIRTY.add(entry.getKey());
        }
    }

    /** Pending (undelivered) instruction labels for a regiment, server-side (debug/tests). */
    public static List<String> pendingLabels(UUID owner, UUID groupId) {
        Map<UUID, EnumMap<OrderChannel, Pending>> mine = PENDING.get(owner);
        EnumMap<OrderChannel, Pending> channels = mine == null ? null : mine.get(groupId);
        if (channels == null) return List.of();
        List<String> labels = new ArrayList<>();
        for (Pending p : channels.values()) labels.add(p.intent.label());
        return labels;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty() && DIRTY.isEmpty()) return;
        MinecraftServer server = event.getServer();
        List<Map.Entry<UUID, Pending>> due = new ArrayList<>();
        for (Iterator<Map.Entry<UUID, Map<UUID, EnumMap<OrderChannel, Pending>>>> players = PENDING.entrySet().iterator(); players.hasNext(); ) {
            Map.Entry<UUID, Map<UUID, EnumMap<OrderChannel, Pending>>> player = players.next();
            ServerPlayer sender = server.getPlayerList().getPlayer(player.getKey());
            for (Iterator<EnumMap<OrderChannel, Pending>> groups = player.getValue().values().iterator(); groups.hasNext(); ) {
                EnumMap<OrderChannel, Pending> channels = groups.next();
                for (Iterator<Pending> it = channels.values().iterator(); it.hasNext(); ) {
                    Pending pending = it.next();
                    long now = pending.level.getGameTime();
                    if (sender == null || sender.serverLevel() != pending.level) {
                        // The commander left or changed dimension: the order is lost, never executed later.
                        it.remove();
                        resolve(sender, pending, Outcome.CANCELLED, "Commander out of contact");
                        DIRTY.add(player.getKey());
                        continue;
                    }
                    if (!pending.received && now >= pending.receivedTick) {
                        pending.received = true;
                        resolve(sender, pending, Outcome.RECEIVED, null);
                        DIRTY.add(player.getKey());
                    }
                    if (now >= pending.dueTick) {
                        it.remove();
                        due.add(Map.entry(player.getKey(), pending));
                        DIRTY.add(player.getKey());
                    }
                }
                if (channels.isEmpty()) groups.remove();
            }
            if (player.getValue().isEmpty()) players.remove();
        }
        due.sort(Comparator.comparingLong(entry -> entry.getValue().sequence));
        for (Map.Entry<UUID, Pending> entry : due) {
            ServerPlayer sender = server.getPlayerList().getPlayer(entry.getKey());
            Pending pending = entry.getValue();
            if (sender == null) continue;
            String refusal = revalidate(sender, pending.level, pending.intent);
            if (refusal != null) {
                resolve(sender, pending, Outcome.REFUSED, refusal);
                continue;
            }
            try {
                pending.intent.execute(sender);
                resolve(sender, pending, Outcome.EXECUTED, null);
            } catch (RuntimeException exception) {
                RecruitsRTSCameraMod.LOGGER.warn("Delivered order failed for group {}", pending.intent.groupId(), exception);
                resolve(sender, pending, Outcome.REFUSED, "Could not carry out the order");
            }
        }
        if (!DIRTY.isEmpty() || server.getTickCount() % RESYNC_INTERVAL == 0) {
            Set<UUID> recipients = new HashSet<>(DIRTY);
            if (server.getTickCount() % RESYNC_INTERVAL == 0) recipients.addAll(PENDING.keySet());
            DIRTY.clear();
            for (UUID id : recipients) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null) sync(player);
            }
        }
    }

    /** Null when the intent may execute now, otherwise an accurate short refusal. */
    private static String revalidate(ServerPlayer sender, ServerLevel level, GroupIntent intent) {
        if (sender.serverLevel() != level) return "Commander out of contact";
        RecruitsGroup group = GroupLookup.find(level, intent.groupId());
        if (!GroupLookup.ownedBy(group, sender.getUUID())) return "No longer under your command";
        boolean loaded = false;
        for (AbstractRecruitEntity recruit : RecruitSpatialIndex.group(level, intent.groupId())) {
            if (recruit.isAlive() && !recruit.isRemoved() && sender.getUUID().equals(recruit.getOwnerUUID())) {
                loaded = true;
                break;
            }
        }
        if (!loaded) return "Out of contact";
        RegimentOrders.Order order = intent.order();
        RegimentOrders.Command state = RegimentOrderRegistry.command(intent.groupId());
        if (order == null) {
            // A setting is not obeyed by men who are routing or withdrawing either.
            if (state == RegimentOrders.Command.ROUTED) return "Routing";
            if (state == RegimentOrders.Command.WITHDRAWING) return "Withdrawing";
            return null;
        }
        RegimentOrders.Verdict verdict = RegimentOrderRegistry.verdict(intent.groupId(), order);
        if (verdict == RegimentOrders.Verdict.REJECTED_CHARGE_RECOVERING && BattleMechanicsManager.isWavering(intent.groupId())) {
            return "Wavering";
        }
        return verdict == RegimentOrders.Verdict.ACCEPTED ? null : RegimentOrderRegistry.shortReason(verdict);
    }

    private enum Outcome { RECEIVED, EXECUTED, REFUSED, CANCELLED, SUPERSEDED }

    private static void resolve(ServerPlayer sender, Pending pending, Outcome outcome, String reason) {
        Command command = COMMANDS.get(pending.commandId);
        if (command == null) return;
        String name = GroupLookup.name(pending.level, pending.intent.groupId());
        switch (outcome) {
            case RECEIVED -> command.received++;
            case EXECUTED -> {
                if (!pending.received) command.received++;
                command.executed++;
            }
            case REFUSED -> {
                command.refused++;
                command.lastReason = reason;
                command.lastName = name;
            }
            case CANCELLED, SUPERSEDED -> {
                command.cancelled++;
                if (outcome == Outcome.CANCELLED) {
                    command.lastReason = reason;
                    command.lastName = name;
                }
            }
        }
        if (sender == null) {
            if (command.settled()) COMMANDS.remove(command.id);
            return;
        }
        int acknowledged = Math.min(command.total, command.received);
        boolean settled = command.settled() || command.received + command.refused + command.cancelled >= command.total;
        int style;
        String text;
        if (command.refused > 0 && acknowledged == 0 && command.refused + command.cancelled >= command.total) {
            style = CommandFeedPacket.REFUSED;
            text = "[Order refused] " + (command.total == 1 ? command.lastName : command.subject) + ": "
                    + (command.lastReason == null ? "Refused" : command.lastReason);
        } else if (command.refused == 0 && acknowledged == 0 && command.cancelled >= command.total) {
            style = CommandFeedPacket.CANCELLED;
            text = "[Order cancelled] " + command.subject + ": " + command.label
                    + (command.lastReason == null ? "" : " · " + command.lastReason);
        } else if (acknowledged == 0) {
            style = CommandFeedPacket.PENDING;
            text = "[Order sent] " + command.subject + ": " + command.label;
        } else {
            boolean partial = command.total > 1 && acknowledged < command.total;
            style = command.refused > 0 && acknowledged < command.total ? CommandFeedPacket.REFUSED : CommandFeedPacket.ACKNOWLEDGED;
            text = (partial ? "[Acknowledged " + acknowledged + "/" + command.total + "] " : "[Acknowledged] ")
                    + command.subject + ": " + command.label
                    + (command.refused > 0 ? " · " + command.refused + " refused" + (command.lastReason == null ? "" : " (" + command.lastReason + ")") : "");
        }
        feed(sender, command.id, style, text, settled);
        if (command.settled()) COMMANDS.remove(command.id);
    }

    private static void sync(ServerPlayer player) {
        Map<UUID, EnumMap<OrderChannel, Pending>> mine = PENDING.get(player.getUUID());
        List<PendingOrdersSyncPacket.Entry> entries = new ArrayList<>();
        if (mine != null) {
            for (Map.Entry<UUID, EnumMap<OrderChannel, Pending>> group : mine.entrySet()) {
                for (Pending p : group.getValue().values()) {
                    long now = p.level.getGameTime();
                    boolean received = p.received || now >= p.receivedTick;
                    if (p.dueTick - p.issuedTick < QUIET_TICKS) continue;
                    // The authoritative time until the regiment begins to carry the order out.
                    int remaining = (int) Math.max(0L, p.dueTick - now);
                    GroupIntent.Preview preview = p.intent.preview();
                    entries.add(new PendingOrdersSyncPacket.Entry(group.getKey(), p.intent.channel().ordinal(),
                            p.intent.label(), received ? PendingOrdersSyncPacket.PREPARING : PendingOrdersSyncPacket.IN_TRANSIT,
                            remaining, preview.kind(), preview.a(), preview.b()));
                    if (entries.size() >= PendingOrdersSyncPacket.MAX_ENTRIES) break;
                }
            }
        }
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PendingOrdersSyncPacket(entries));
    }

    static void feed(ServerPlayer player, long id, int style, String text, boolean settled) {
        if (player == null) return;
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new CommandFeedPacket(id, style, text, settled));
    }

    /** A new log line id for server-originated feed entries (critical events). */
    public static synchronized long nextFeedId() { return nextCommandId++; }

    private static int count(Map<UUID, EnumMap<OrderChannel, Pending>> mine) {
        int n = 0;
        for (EnumMap<OrderChannel, Pending> channels : mine.values()) n += channels.size();
        return n;
    }

    private static void trimCommands() {
        while (COMMANDS.size() > 4096) {
            Iterator<Long> it = COMMANDS.keySet().iterator();
            it.next();
            it.remove();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PENDING.remove(id);
        DIRTY.remove(id);
        ee.lastpagans.recruitsrtscamera.network.OrderIntake.forget(id);
        COMMANDS.values().removeIf(command -> command.sender.equals(id));
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        // Handled on the next tick as "out of contact" so the log entry resolves honestly.
        DIRTY.add(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        PENDING.clear();
        COMMANDS.clear();
        DIRTY.clear();
    }
}
