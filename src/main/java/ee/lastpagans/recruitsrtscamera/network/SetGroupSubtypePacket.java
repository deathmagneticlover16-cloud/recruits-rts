package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Owner request from the native group editor: set a group's subtype ("auto" or a stable id).
 * Sent only by the editor's own Add or Save action. Untrusted: the server checks the id,
 * ownership and the authoritative roster at the moment it applies the change.
 *
 * @param creating the request accompanies the native Add of a new group (the group may not
 *                 exist yet when this packet is handled)
 */
public record SetGroupSubtypePacket(UUID groupId, String subtype, boolean creating) {
    private static final int MAX_ID = 32;
    private static final Map<UUID, long[]> RATE = new ConcurrentHashMap<>();

    public static void encode(SetGroupSubtypePacket p, FriendlyByteBuf b) {
        b.writeUUID(p.groupId);
        b.writeUtf(p.subtype == null ? RegimentSubtype.AUTO_ID : p.subtype, MAX_ID);
        b.writeBoolean(p.creating);
    }

    public static SetGroupSubtypePacket decode(FriendlyByteBuf b) {
        return new SetGroupSubtypePacket(b.readUUID(), b.readUtf(MAX_ID), b.readBoolean());
    }

    public static void handle(SetGroupSubtypePacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        ServerPlayer sender = context.getSender();
        context.enqueueWork(() -> {
            if (sender == null || !rateOk(sender.getUUID())) return;
            RegimentSubtype target = RegimentSubtype.byId(p.subtype);
            boolean auto = RegimentSubtype.AUTO_ID.equals(p.subtype);
            if (target == null && !auto) {
                RegimentSubtypes.tell(sender, "Subtype not changed: unknown subtype");
                return;
            }
            RegimentSubtypes.requestChange(sender, p.groupId, target, p.creating);
        });
        context.setPacketHandled(true);
    }

    private static boolean rateOk(UUID player) {
        long now = System.currentTimeMillis();
        long[] window = RATE.computeIfAbsent(player, id -> new long[]{now, 0});
        synchronized (window) {
            if (now - window[0] > 1000L) {
                window[0] = now;
                window[1] = 0;
            }
            return ++window[1] <= 10;
        }
    }
}
