package ee.lastpagans.recruitsrtscamera.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Authoritative regiment subtype facts of the owner's native groups, sent right after the
 * native Recruits group broadcast. Stable string ids only (never ordinals).
 *
 * @param entries one per group: state id, subtype id ("" unless typed), the number of fighting
 *                or unverified soldiers in the native roster (0 = the subtype may be changed),
 *                and a short legacy detail
 */
public record GroupSubtypeSyncPacket(List<Entry> entries) {
    public static final int MAX_ENTRIES = 512;
    private static final int MAX_ID = 32;
    private static final int MAX_DETAIL = 96;

    public record Entry(UUID groupId, String state, String subtype, int fighting, String detail) {
        public Entry {
            state = clip(state, MAX_ID);
            subtype = clip(subtype, MAX_ID);
            fighting = Math.max(0, fighting);
            detail = clip(detail, MAX_DETAIL);
        }
    }

    public GroupSubtypeSyncPacket {
        entries = entries == null ? List.of() : List.copyOf(entries.size() > MAX_ENTRIES ? entries.subList(0, MAX_ENTRIES) : entries);
    }

    private static String clip(String text, int max) {
        if (text == null) return "";
        return text.length() > max ? text.substring(0, max) : text;
    }

    public static void encode(GroupSubtypeSyncPacket p, FriendlyByteBuf b) {
        b.writeVarInt(p.entries.size());
        for (Entry e : p.entries) {
            b.writeUUID(e.groupId());
            b.writeUtf(e.state(), MAX_ID);
            b.writeUtf(e.subtype(), MAX_ID);
            b.writeVarInt(e.fighting());
            b.writeUtf(e.detail(), MAX_DETAIL);
        }
    }

    public static GroupSubtypeSyncPacket decode(FriendlyByteBuf b) {
        int size = b.readVarInt();
        if (size < 0 || size > MAX_ENTRIES) throw new IllegalArgumentException("Too many subtype entries: " + size);
        List<Entry> entries = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            entries.add(new Entry(b.readUUID(), b.readUtf(MAX_ID), b.readUtf(MAX_ID), b.readVarInt(), b.readUtf(MAX_DETAIL)));
        }
        return new GroupSubtypeSyncPacket(entries);
    }

    public static void handle(GroupSubtypeSyncPacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ee.lastpagans.recruitsrtscamera.client.ClientGroupSubtypes.accept(p)));
        context.setPacketHandled(true);
    }
}
