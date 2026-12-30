package ee.lastpagans.recruitsrtscamera.network;

import com.talhanation.recruits.CommandEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Aggressive / passive stance of the selected regiments. Replaces the RTS facade's direct
 * native {@code MessageAggro} send, which executed at once and bypassed order transmission;
 * the delivered intent applies the stance through the same native command handler.
 */
public record AggroStancePacket(List<UUID> groupIds, int state) {
    public AggroStancePacket {
        groupIds = List.copyOf(groupIds.subList(0, Math.min(groupIds.size(), ServerGroupResolver.MAX_GROUPS_PER_ORDER)));
        state = Math.max(0, Math.min(3, state));
    }

    public static void encode(AggroStancePacket packet, FriendlyByteBuf buffer) {
        buffer.writeVarInt(packet.groupIds.size());
        for (UUID id : packet.groupIds) buffer.writeUUID(id);
        buffer.writeByte(packet.state);
    }

    public static AggroStancePacket decode(FriendlyByteBuf buffer) {
        int size = Math.max(0, Math.min(ServerGroupResolver.MAX_GROUPS_PER_ORDER, buffer.readVarInt()));
        List<UUID> ids = new ArrayList<>(size);
        for (int i = 0; i < size; i++) ids.add(buffer.readUUID());
        return new AggroStancePacket(ids, buffer.readByte());
    }

    public static void handle(AggroStancePacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> OrderIntake.submit(context.getSender(), packet));
        context.setPacketHandled(true);
    }

    static void execute(AggroStancePacket packet, ServerPlayer sender) {
        Map<UUID, List<AbstractRecruitEntity>> groups = ServerGroupResolver.resolve(sender, packet.groupIds);
        for (Map.Entry<UUID, List<AbstractRecruitEntity>> entry : groups.entrySet()) {
            for (AbstractRecruitEntity recruit : entry.getValue()) {
                CommandEvents.onAggroCommand(sender.getUUID(), recruit, packet.state, entry.getKey(), false);
            }
        }
    }

    static String label(int state) {
        return switch (state) {
            case 0 -> "Neutral stance";
            case 1 -> "Aggressive stance";
            case 2 -> "Raid stance";
            default -> "Passive stance";
        };
    }
}
