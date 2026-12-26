package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.battle.DrillService;
import ee.lastpagans.recruitsrtscamera.server.ServerPacketGuard;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Owner request to start drill, start rest or stop the session of one regiment. Not a battle
 * order. The server validates ownership through the usual group resolver and decides
 * everything else (officer, location, capacity); the client only asks.
 */
public record DrillRequestPacket(UUID groupId, int action) {
    public static final int DRILL = 0;
    public static final int REST = 1;
    public static final int STOP = 2;

    public static void encode(DrillRequestPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.groupId);
        buffer.writeByte(packet.action);
    }

    public static DrillRequestPacket decode(FriendlyByteBuf buffer) {
        return new DrillRequestPacket(buffer.readUUID(), buffer.readByte());
    }

    public static void handle(DrillRequestPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        // enqueueWork already runs on the server thread: execute directly, never re-dispatch.
        context.enqueueWork(() -> execute(packet, context.getSender()));
        context.setPacketHandled(true);
    }

    private static void execute(DrillRequestPacket packet, ServerPlayer sender) {
        if (!ServerPacketGuard.allow(sender) || packet.groupId == null) return;
        if (packet.action < DRILL || packet.action > STOP) return;
        if (!ServerGroupResolver.resolve(sender, List.of(packet.groupId)).containsKey(packet.groupId)) return;
        String message = switch (packet.action) {
            case DRILL -> DrillService.start(sender, packet.groupId, TrainingActivity.DRILL);
            case REST -> DrillService.start(sender, packet.groupId, TrainingActivity.REST);
            default -> DrillService.stopByOwner(sender, packet.groupId);
        };
        sender.displayClientMessage(Component.literal(message), true);
    }
}
