package ee.lastpagans.recruitsrtscamera.network;

import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Server to client (PLAY_TO_CLIENT), sent only to the requesting owner: one bounded chunk of an
 * authoritative per-recruit inspection snapshot for one regiment and field. Large regiments are
 * split into chunks; the client assembles chunks of one (group, field, generation, sequence) and
 * ignores anything stale.
 *
 * <p>Each entry carries only what the overlay draws: recruit UUID, diagnostic status, one display
 * value and short reason flags. No inventories, training vectors, officer data or other players'
 * information.</p>
 */
public record InspectionReportPacket(UUID groupId, int field, int generation, int sequence,
                                     int chunk, int chunkCount, List<Entry> entries) {
    /** Entries per packet: ~22 bytes each, so a chunk stays near 6 KB. */
    public static final int MAX_PER_CHUNK = 256;
    /** Chunks per snapshot: 32 × 256 = 8192 members, well above a 300+ man formation. */
    public static final int MAX_CHUNKS = 32;
    public static final int MAX_MEMBERS = MAX_PER_CHUNK * MAX_CHUNKS;

    public record Entry(UUID recruitId, InspectionPolicy.Status status, float value, int flags) {
        public Entry {
            status = status == null ? InspectionPolicy.Status.UNAVAILABLE : status;
            value = sanitize(value);
            flags = flags & 0xFFFF;
        }
    }

    public InspectionReportPacket {
        entries = List.copyOf(entries.size() > MAX_PER_CHUNK ? entries.subList(0, MAX_PER_CHUNK) : entries);
        chunkCount = Math.max(1, Math.min(MAX_CHUNKS, chunkCount));
        chunk = Math.max(0, Math.min(chunkCount - 1, chunk));
    }

    /** Non-finite values mean "unavailable"; negative values never occur and are clamped. */
    public static float sanitize(float value) {
        if (!Float.isFinite(value)) return Float.NaN;
        return Math.max(0.0F, Math.min(99_999.0F, value));
    }

    /** Split a full snapshot into bounded chunks sharing one sequence number. */
    public static List<InspectionReportPacket> chunks(UUID groupId, int field, int generation, int sequence,
                                                      List<Entry> all) {
        int total = Math.min(MAX_MEMBERS, all.size());
        int count = Math.max(1, (total + MAX_PER_CHUNK - 1) / MAX_PER_CHUNK);
        List<InspectionReportPacket> packets = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int from = i * MAX_PER_CHUNK, to = Math.min(total, from + MAX_PER_CHUNK);
            packets.add(new InspectionReportPacket(groupId, field, generation, sequence, i, count,
                    from >= to ? List.of() : all.subList(from, to)));
        }
        return packets;
    }

    public static void encode(InspectionReportPacket packet, FriendlyByteBuf buffer) {
        buffer.writeUUID(packet.groupId);
        buffer.writeByte(packet.field);
        buffer.writeVarInt(packet.generation);
        buffer.writeVarInt(packet.sequence);
        buffer.writeByte(packet.chunk);
        buffer.writeByte(packet.chunkCount);
        buffer.writeVarInt(packet.entries.size());
        for (Entry entry : packet.entries) {
            buffer.writeUUID(entry.recruitId());
            buffer.writeByte(entry.status().ordinal());
            buffer.writeFloat(entry.value());
            buffer.writeVarInt(entry.flags());
        }
    }

    /**
     * Bounds every count before allocating. A malformed chunk header or oversized entry list
     * throws, which Forge treats as a bad packet; it never allocates an unbounded list.
     */
    public static InspectionReportPacket decode(FriendlyByteBuf buffer) {
        UUID groupId = buffer.readUUID();
        int field = buffer.readUnsignedByte();
        int generation = buffer.readVarInt();
        int sequence = buffer.readVarInt();
        int chunk = buffer.readUnsignedByte();
        int chunkCount = buffer.readUnsignedByte();
        int size = buffer.readVarInt();
        if (chunkCount < 1 || chunkCount > MAX_CHUNKS || chunk >= chunkCount || size < 0 || size > MAX_PER_CHUNK) {
            throw new IllegalArgumentException("malformed inspection report");
        }
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            UUID id = buffer.readUUID();
            int status = buffer.readUnsignedByte();
            float value = buffer.readFloat();
            int flags = buffer.readVarInt();
            entries.add(new Entry(id, InspectionPolicy.Status.fromWire(status), value, flags));
        }
        return new InspectionReportPacket(groupId, field, generation, sequence, chunk, chunkCount, entries);
    }

    public static void handle(InspectionReportPacket packet, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> net.minecraftforge.fml.DistExecutor.unsafeRunWhenOn(
                net.minecraftforge.api.distmarker.Dist.CLIENT,
                () -> () -> ee.lastpagans.recruitsrtscamera.client.RegimentInspectionState.acceptReport(packet)));
        context.setPacketHandled(true);
    }
}
