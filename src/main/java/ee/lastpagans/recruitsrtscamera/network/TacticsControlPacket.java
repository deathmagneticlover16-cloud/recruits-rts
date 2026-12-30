package ee.lastpagans.recruitsrtscamera.network;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.combat.TacticalOrders;
import ee.lastpagans.recruitsrtscamera.server.ServerPacketGuard;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;
import java.util.*;
import java.util.function.Supplier;

public record TacticsControlPacket(List<UUID> groupIds, Action action) {
    public enum Action {
        SKIRMISH_ON, SKIRMISH_OFF, MOUNT, DISMOUNT, WITHDRAW
    }
    public TacticsControlPacket {
        groupIds = List.copyOf(groupIds.subList(0, Math.min(groupIds.size(), ServerGroupResolver.MAX_GROUPS_PER_ORDER)));
    }
    public static void encode(TacticsControlPacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.groupIds.size());
        p.groupIds.forEach(b::writeUUID);
        b.writeEnum(p.action);
    }
    public static TacticsControlPacket decode(FriendlyByteBuf b) {
        int size = b.readVarInt();
        if (size < 0 || size > ServerGroupResolver.MAX_GROUPS_PER_ORDER) throw new IllegalArgumentException("Invalid group count");
        List<UUID> ids = new ArrayList<>(size);
        for (int i = 0; i < size; i++) ids.add(b.readUUID());
        return new TacticsControlPacket(ids, b.readEnum(Action.class));
    }
    public static void handle(TacticsControlPacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        // Battlefield instructions travel to the regiment: OrderIntake plans them now and
        // OrderTransmission delivers each regiment's part on its own due tick.
        context.enqueueWork(() -> OrderIntake.submit(context.getSender(), p));
        context.setPacketHandled(true);
    }
    static void execute(TacticsControlPacket p, ServerPlayer sender) {
        Map<UUID, List<AbstractRecruitEntity>> groups = ServerGroupResolver.resolve(sender, p.groupIds);
        if (groups.isEmpty()) return;
        if (p.action == Action.WITHDRAW) {
            // Withdraw is an emergency action, not a routine order: the rout pipeline carries
            // it out, the survivors always rally, and routine orders are refused meanwhile.
            for (var entry : groups.entrySet()) {
                ee.lastpagans.recruitsrtscamera.battle.RoutedGroupManager.begin(sender.serverLevel(), entry.getKey(),
                        sender.getUUID(), entry.getValue(), true);
            }
            sender.displayClientMessage(net.minecraft.network.chat.Component.literal(
                    "Withdrawing " + groups.size() + " regiment(s); they will rally and hold."), true);
            return;
        }
        TacticalOrders.execute(sender, groups, p.action);
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> sender), TacticsStateSyncPacket.forPlayer(sender));
    }
}
