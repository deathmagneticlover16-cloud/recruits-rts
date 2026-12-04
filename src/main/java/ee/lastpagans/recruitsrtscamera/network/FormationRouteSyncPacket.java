package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.client.RTSCameraController;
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
 * Server-authoritative remaining formation route used by the commander hover preview.
 * {@code finalSlots} (nullable: unchanged since the last sync) are the exact end-state slots
 * the group forms at its destination, facing {@code facing}.
 */
public record FormationRouteSyncPacket(UUID groupId, Vec3 center, Vec3 destination,
                                       List<Vec3> waypoints, boolean moving,
                                       float facing, List<Vec3> finalSlots) {
    private static final int MAX_POINTS = 256;
    public static final int MAX_SLOTS = 4096;

    public FormationRouteSyncPacket {
        waypoints = List.copyOf(waypoints.subList(0, Math.min(MAX_POINTS, waypoints.size())));
        finalSlots = finalSlots == null ? null
                : List.copyOf(finalSlots.subList(0, Math.min(MAX_SLOTS, finalSlots.size())));
    }

    public static void encode(FormationRouteSyncPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.groupId);
        writeVec(buffer, packet.center);
        writeVec(buffer, packet.destination);
        buffer.writeBoolean(packet.moving);
        buffer.writeVarInt(packet.waypoints.size());
        for (Vec3 point : packet.waypoints) writeVec(buffer, point);
        buffer.writeFloat(packet.facing);
        buffer.writeBoolean(packet.finalSlots != null);
        if (packet.finalSlots != null) {
            // Relative float offsets: 12 bytes per slot instead of 24.
            buffer.writeVarInt(packet.finalSlots.size());
            for (Vec3 slot : packet.finalSlots) {
                buffer.writeFloat((float) (slot.x - packet.destination.x));
                buffer.writeFloat((float) (slot.y - packet.destination.y));
                buffer.writeFloat((float) (slot.z - packet.destination.z));
            }
        }
    }

    public static FormationRouteSyncPacket decode(FriendlyByteBuf buffer) {
        UUID groupId = buffer.readUUID();
        Vec3 center = readVec(buffer);
        Vec3 destination = readVec(buffer);
        boolean moving = buffer.readBoolean();
        int declared = Math.max(0, Math.min(MAX_POINTS, buffer.readVarInt()));
        List<Vec3> points = new ArrayList<>(declared);
        for (int i = 0; i < declared; i++) points.add(readVec(buffer));
        float facing = buffer.readFloat();
        List<Vec3> slots = null;
        if (buffer.readBoolean()) {
            int count = Math.max(0, Math.min(MAX_SLOTS, buffer.readVarInt()));
            slots = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                slots.add(destination.add(buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));
            }
        }
        return new FormationRouteSyncPacket(groupId, center, destination, points, moving, facing, slots);
    }

    public static void handle(FormationRouteSyncPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                RTSCameraController.applyFormationRouteSync(
                        packet.groupId, packet.center, packet.destination, packet.waypoints, packet.moving,
                        packet.facing, packet.finalSlots)));
        context.setPacketHandled(true);
    }

    private static void writeVec(FriendlyByteBuf buffer, Vec3 point) {
        buffer.writeDouble(point.x);
        buffer.writeDouble(point.y);
        buffer.writeDouble(point.z);
    }

    private static Vec3 readVec(FriendlyByteBuf buffer) {
        return new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble());
    }
}
