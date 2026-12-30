package ee.lastpagans.recruitsrtscamera.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * A short text report from a regiment's assigned officer, owner-only. Carries his verified
 * name and entity id so the client can draw his live portrait when he is in render range; the
 * client never infers an officer itself.
 */
public record OfficerReportPacket(UUID groupId, int officerEntityId, String officerName, String regiment,
                                  String text, int priority) {
    public static final int MAX_NAME = 48;
    public static final int MAX_TEXT = 140;

    public OfficerReportPacket {
        officerName = clip(officerName, MAX_NAME);
        regiment = clip(regiment, MAX_NAME);
        text = clip(text, MAX_TEXT);
        priority = Math.max(0, Math.min(9, priority));
    }

    public static void encode(OfficerReportPacket p, FriendlyByteBuf b) {
        b.writeUUID(p.groupId);
        b.writeVarInt(p.officerEntityId);
        b.writeUtf(p.officerName, MAX_NAME);
        b.writeUtf(p.regiment, MAX_NAME);
        b.writeUtf(p.text, MAX_TEXT);
        b.writeByte(p.priority);
    }

    public static OfficerReportPacket decode(FriendlyByteBuf b) {
        return new OfficerReportPacket(b.readUUID(), b.readVarInt(), b.readUtf(MAX_NAME), b.readUtf(MAX_NAME),
                b.readUtf(MAX_TEXT), b.readByte());
    }

    public static void handle(OfficerReportPacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ee.lastpagans.recruitsrtscamera.client.OfficerReportOverlay.accept(p)));
        context.setPacketHandled(true);
    }

    private static String clip(String value, int max) {
        if (value == null) return "";
        return value.length() > max ? value.substring(0, max) : value;
    }
}
