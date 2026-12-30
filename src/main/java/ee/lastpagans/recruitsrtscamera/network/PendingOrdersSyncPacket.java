package ee.lastpagans.recruitsrtscamera.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The complete set of the recipient's undelivered battlefield instructions, sent whenever it
 * changes. Remaining time is the server's own tick estimate at send time; the client only
 * displays it and never treats a local countdown as delivery.
 */
public record PendingOrdersSyncPacket(List<Entry> entries) {
    public static final int MAX_ENTRIES = 512;
    public static final int MAX_LABEL = 48;
    public static final int IN_TRANSIT = 0;
    public static final int PREPARING = 1;

    public record Entry(UUID groupId, int channel, String label, int phase, int remainingTicks,
                        int previewKind, Vec3 a, Vec3 b) { }

    public PendingOrdersSyncPacket {
        entries = entries == null ? List.of() : List.copyOf(entries.subList(0, Math.min(MAX_ENTRIES, entries.size())));
    }

    public static void encode(PendingOrdersSyncPacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.entries.size());
        for (Entry e : p.entries) {
            b.writeUUID(e.groupId());
            b.writeByte(e.channel());
            b.writeUtf(e.label().length() > MAX_LABEL ? e.label().substring(0, MAX_LABEL) : e.label(), MAX_LABEL);
            b.writeByte(e.phase());
            b.writeVarInt(Math.max(0, Math.min(20 * 120, e.remainingTicks())));
            b.writeByte(e.previewKind());
            if (e.previewKind() != 0) {
                writeVec(b, e.a());
                writeVec(b, e.b());
            }
        }
    }

    public static PendingOrdersSyncPacket decode(FriendlyByteBuf b) {
        int size = b.readVarInt();
        if (size < 0 || size > MAX_ENTRIES) throw new IllegalArgumentException("Invalid pending order count");
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            UUID group = b.readUUID();
            int channel = b.readByte();
            String label = b.readUtf(MAX_LABEL);
            int phase = b.readByte() == PREPARING ? PREPARING : IN_TRANSIT;
            int remaining = Math.max(0, Math.min(20 * 120, b.readVarInt()));
            int kind = b.readByte();
            Vec3 a = Vec3.ZERO, c = Vec3.ZERO;
            if (kind != 0) {
                a = readVec(b);
                c = readVec(b);
                if (!finite(a) || !finite(c) || kind < 0 || kind > 3) { kind = 0; a = Vec3.ZERO; c = Vec3.ZERO; }
            }
            entries.add(new Entry(group, channel, label, phase, remaining, kind, a, c));
        }
        return new PendingOrdersSyncPacket(entries);
    }

    public static void handle(PendingOrdersSyncPacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ee.lastpagans.recruitsrtscamera.client.ClientPendingOrders.accept(p)));
        context.setPacketHandled(true);
    }

    private static void writeVec(FriendlyByteBuf b, Vec3 v) {
        b.writeFloat((float) v.x);
        b.writeFloat((float) v.y);
        b.writeFloat((float) v.z);
    }

    private static Vec3 readVec(FriendlyByteBuf b) {
        return new Vec3(b.readFloat(), b.readFloat(), b.readFloat());
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z);
    }
}
