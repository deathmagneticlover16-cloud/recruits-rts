package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.network.PendingOrdersSyncPacket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Display copy of the server's undelivered orders for this player. Countdowns are the
 * server's remaining-tick estimate minus client ticks since it arrived; when that reaches zero
 * before the server confirms, the order shows as awaiting confirmation. Nothing here ever
 * triggers gameplay: only the server delivers.
 */
public final class ClientPendingOrders {
    public static final int CHANNEL_MOVEMENT = 0;

    private static Map<UUID, List<PendingOrdersSyncPacket.Entry>> byGroup = Map.of();
    private static long clientTick;
    private static long receivedAt;

    private ClientPendingOrders() { }

    public static void accept(PendingOrdersSyncPacket packet) {
        Map<UUID, List<PendingOrdersSyncPacket.Entry>> next = new HashMap<>();
        for (PendingOrdersSyncPacket.Entry entry : packet.entries()) {
            next.computeIfAbsent(entry.groupId(), id -> new ArrayList<>()).add(entry);
        }
        byGroup = next;
        receivedAt = clientTick;
        RTSCameraController.markTacticalSceneDirty();
    }

    public static void tick() {
        clientTick++;
        if (!byGroup.isEmpty() && clientTick % 2 == 0) RTSCameraController.markTacticalSceneDirty();
    }

    public static void reset() {
        byGroup = Map.of();
    }

    public static boolean hasAny() { return !byGroup.isEmpty(); }

    public static Set<UUID> groups() { return byGroup.keySet(); }

    public static List<PendingOrdersSyncPacket.Entry> entries(UUID groupId) {
        List<PendingOrdersSyncPacket.Entry> list = groupId == null ? null : byGroup.get(groupId);
        return list == null ? List.of() : list;
    }

    /** Remaining ticks of an entry's current phase as shown now (0 = awaiting confirmation). */
    public static int remainingTicks(PendingOrdersSyncPacket.Entry entry) {
        return (int) Math.max(0L, entry.remainingTicks() - (clientTick - receivedAt));
    }

    /** The primary (soonest) pending entry of a regiment, for the card countdown. */
    public static PendingOrdersSyncPacket.Entry primary(UUID groupId) {
        PendingOrdersSyncPacket.Entry best = null;
        for (PendingOrdersSyncPacket.Entry entry : entries(groupId)) {
            if (best == null || remainingTicks(entry) < remainingTicks(best)) best = entry;
        }
        return best;
    }

    /** The pending movement/attack whose geometry is previewed on the battlefield. */
    public static PendingOrdersSyncPacket.Entry previewFor(UUID groupId) {
        for (PendingOrdersSyncPacket.Entry entry : entries(groupId)) {
            if (entry.channel() == CHANNEL_MOVEMENT && entry.previewKind() != 0) return entry;
        }
        return null;
    }

    public static String countdown(PendingOrdersSyncPacket.Entry entry) {
        int ticks = remainingTicks(entry);
        if (ticks <= 0) return "…";
        return Math.max(1, (int) Math.ceil(ticks / 20.0D)) + "s";
    }

    /** Tooltip lines such as "Charge — in transit (4s)". */
    public static List<String> tooltip(UUID groupId) {
        List<String> lines = new ArrayList<>();
        for (PendingOrdersSyncPacket.Entry entry : entries(groupId)) {
            int ticks = remainingTicks(entry);
            String phase = entry.phase() == PendingOrdersSyncPacket.PREPARING ? "received, preparing" : "in transit";
            String time = ticks <= 0 ? "awaiting confirmation" : Math.max(1, (int) Math.ceil(ticks / 20.0D)) + "s";
            lines.add(entry.label() + " — " + phase + " (" + time + ")");
        }
        return lines;
    }
}
