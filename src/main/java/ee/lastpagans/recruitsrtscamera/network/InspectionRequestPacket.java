package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.server.RegimentInspectionService;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Client to server (PLAY_TO_SERVER): start, keep alive or stop the one read-only inspection
 * subscription for the regiment row the player is hovering. The server validates ownership,
 * RTS context and the field before it discloses anything; the client never submits values.
 */
public record InspectionRequestPacket(Action action, UUID groupId, int field, int generation) {
    public enum Action { START, REFRESH, STOP }

    public static void encode(InspectionRequestPacket packet, FriendlyByteBuf buffer) {
        buffer.writeByte(packet.action.ordinal());
        buffer.writeUUID(packet.groupId);
        buffer.writeByte(packet.field);
        buffer.writeVarInt(packet.generation);
    }

    /** Never throws on a forged action or field; the server rejects invalid values. */
    public static InspectionRequestPacket decode(FriendlyByteBuf buffer) {
        int action = buffer.readUnsignedByte();
        UUID groupId = buffer.readUUID();
        int field = buffer.readUnsignedByte();
        int generation = buffer.readVarInt();
        Action[] actions = Action.values();
        return new InspectionRequestPacket(action < actions.length ? actions[action] : null, groupId, field, generation);
    }

    public static void handle(InspectionRequestPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        // enqueueWork already runs on the server thread: handle the request directly, once.
        context.enqueueWork(() -> RegimentInspectionService.handle(context.getSender(), packet));
        context.setPacketHandled(true);
    }
}
