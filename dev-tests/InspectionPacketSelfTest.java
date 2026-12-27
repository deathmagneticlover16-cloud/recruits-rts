import ee.lastpagans.recruitsrtscamera.battle.GroupBattleSnapshot;
import ee.lastpagans.recruitsrtscamera.network.BattleStateSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.InspectionReportPacket;
import ee.lastpagans.recruitsrtscamera.network.InspectionRequestPacket;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Wire round-trips and bounds for the inspection exchange and the owner-only group report. */
public final class InspectionPacketSelfTest {
    private static int checks;

    public static void main(String[] args) {
        requestRoundTrip();
        forgedRequest();
        reportRoundTrip();
        chunking();
        malformedReports();
        groupReportOfficer();
        System.out.println("InspectionPacketSelfTest passed " + checks + " checks.");
    }

    private static void requestRoundTrip() {
        UUID group = UUID.randomUUID();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        InspectionRequestPacket.encode(new InspectionRequestPacket(InspectionRequestPacket.Action.START, group,
                InspectionPolicy.Field.COHESION.ordinal(), 12345), buffer);
        InspectionRequestPacket decoded = InspectionRequestPacket.decode(buffer);
        check(decoded.action() == InspectionRequestPacket.Action.START && decoded.groupId().equals(group)
                && decoded.field() == InspectionPolicy.Field.COHESION.ordinal() && decoded.generation() == 12345,
                "request round-trips");
        check(buffer.readableBytes() == 0, "request leaves no trailing bytes");
    }

    private static void forgedRequest() {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        buffer.writeByte(250);
        buffer.writeUUID(UUID.randomUUID());
        buffer.writeByte(200);
        buffer.writeVarInt(-7);
        InspectionRequestPacket decoded = InspectionRequestPacket.decode(buffer);
        check(decoded.action() == null, "a forged action decodes to null (server ignores it)");
        check(InspectionPolicy.Field.fromWire(decoded.field()) == null, "a forged field decodes to no field");
    }

    private static void reportRoundTrip() {
        UUID group = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID();
        List<InspectionReportPacket.Entry> entries = List.of(
                new InspectionReportPacket.Entry(a, InspectionPolicy.Status.WARNING, 38.0F, InspectionPolicy.FLAG_FOOD_BURDEN),
                new InspectionReportPacket.Entry(b, InspectionPolicy.Status.UNAVAILABLE, Float.POSITIVE_INFINITY, 0));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        InspectionReportPacket.encode(new InspectionReportPacket(group, 0, 7, 3, 0, 1, entries), buffer);
        InspectionReportPacket decoded = InspectionReportPacket.decode(buffer);
        check(decoded.groupId().equals(group) && decoded.generation() == 7 && decoded.sequence() == 3, "report header round-trips");
        check(decoded.entries().size() == 2 && decoded.entries().get(0).value() == 38.0F
                && decoded.entries().get(0).status() == InspectionPolicy.Status.WARNING
                && decoded.entries().get(0).flags() == InspectionPolicy.FLAG_FOOD_BURDEN, "entry round-trips");
        check(Float.isNaN(decoded.entries().get(1).value()), "non-finite values become NaN (unavailable)");
        check(InspectionReportPacket.sanitize(-5.0F) == 0.0F, "negative values are clamped");
    }

    private static void chunking() {
        UUID group = UUID.randomUUID();
        List<InspectionReportPacket.Entry> all = new ArrayList<>();
        for (int i = 0; i < 300; i++) all.add(new InspectionReportPacket.Entry(UUID.randomUUID(), InspectionPolicy.Status.GOOD, i, 0));
        List<InspectionReportPacket> packets = InspectionReportPacket.chunks(group, 1, 2, 3, all);
        int total = 0;
        int maxBytes = 0;
        for (InspectionReportPacket packet : packets) {
            total += packet.entries().size();
            check(packet.chunkCount() == packets.size(), "every chunk names the same count");
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            InspectionReportPacket.encode(packet, buffer);
            maxBytes = Math.max(maxBytes, buffer.readableBytes());
        }
        check(packets.size() == 2 && total == 300, "a 300-man regiment is sent whole in two chunks");
        check(maxBytes < 8 * 1024, "each chunk stays under 8 KB");
        List<InspectionReportPacket> empty = InspectionReportPacket.chunks(group, 1, 2, 3, List.of());
        check(empty.size() == 1 && empty.get(0).entries().isEmpty(), "an empty regiment still completes a snapshot");
        List<InspectionReportPacket.Entry> huge = new ArrayList<>();
        for (int i = 0; i < InspectionReportPacket.MAX_MEMBERS + 50; i++) {
            huge.add(new InspectionReportPacket.Entry(UUID.randomUUID(), InspectionPolicy.Status.GOOD, 1, 0));
        }
        check(InspectionReportPacket.chunks(group, 1, 2, 3, huge).size() == InspectionReportPacket.MAX_CHUNKS,
                "pathological sizes are bounded, never an unbounded packet");
    }

    private static void malformedReports() {
        FriendlyByteBuf oversize = new FriendlyByteBuf(Unpooled.buffer());
        oversize.writeUUID(UUID.randomUUID());
        oversize.writeByte(0);
        oversize.writeVarInt(1);
        oversize.writeVarInt(1);
        oversize.writeByte(0);
        oversize.writeByte(1);
        oversize.writeVarInt(1_000_000);
        check(throwsOnDecode(oversize), "an oversized entry count is rejected before allocation");
        FriendlyByteBuf badChunk = new FriendlyByteBuf(Unpooled.buffer());
        badChunk.writeUUID(UUID.randomUUID());
        badChunk.writeByte(0);
        badChunk.writeVarInt(1);
        badChunk.writeVarInt(1);
        badChunk.writeByte(5);
        badChunk.writeByte(2);
        badChunk.writeVarInt(0);
        check(throwsOnDecode(badChunk), "a chunk index outside its count is rejected");
    }

    private static boolean throwsOnDecode(FriendlyByteBuf buffer) {
        try {
            InspectionReportPacket.decode(buffer);
            return false;
        } catch (RuntimeException expected) {
            return true;
        }
    }

    private static void groupReportOfficer() {
        UUID group = UUID.randomUUID(), officer = UUID.randomUUID();
        GroupBattleSnapshot named = snapshot(new GroupBattleSnapshot.OfficerView(officer, "Albert IV", true), 37.5F);
        GroupBattleSnapshot unnamed = snapshot(new GroupBattleSnapshot.OfficerView(officer, null, false), -1.0F);
        GroupBattleSnapshot none = snapshot(null, 12.0F);
        UUID g2 = UUID.randomUUID(), g3 = UUID.randomUUID();
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        BattleStateSyncPacket.encode(new BattleStateSyncPacket(Map.of(group, named, g2, unnamed, g3, none)), buffer);
        Map<UUID, GroupBattleSnapshot> decoded = BattleStateSyncPacket.decode(buffer).groups();
        check(decoded.get(group).officer().officerId().equals(officer) && "Albert IV".equals(decoded.get(group).officer().name())
                && decoded.get(group).officer().loaded(), "officer identity and name round-trip");
        check(decoded.get(g2).officer() != null && decoded.get(g2).officer().name() == null && !decoded.get(g2).officer().loaded(),
                "assigned-but-unknown officer stays distinct from no officer");
        check(decoded.get(g3).officer() == null, "no officer round-trips as none");
        check(decoded.get(group).experience() == 37.5F && decoded.get(g2).experience() == -1.0F,
                "experience aggregate round-trips, with -1 for unavailable");
        var mods = decoded.get(group).modifiers();
        check(mods.size() == 2, "inactive and unknown modifier sources are not transmitted or drawn");
        check(mods.get(0).id().equals("officer_presence") && mods.get(0).effects().size() == 1
                && mods.get(0).effects().get(0).describe().equals("+7.5 Resolve"), "flat officer effect round-trips; zero effects are hidden");
        check(mods.get(1).effects().get(0).describe().equals("-15% Incoming Morale Shock") && mods.get(1).effects().get(0).beneficial()
                && mods.get(1).covered() == 24 && mods.get(1).strength() == 40, "percentage standard effect and coverage round-trip");
        check(buffer.readableBytes() == 0, "group report leaves no trailing bytes");
    }

    private static final java.util.List<ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier> MODIFIERS = java.util.List.of(
            ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.whole("officer_presence", java.util.List.of(
                    ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.RESOLVE, 7.5),
                    ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.DISCIPLINE, 0.0))),
            new ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier("standard_bearer", java.util.List.of(
                    ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.percent(
                            ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.INCOMING_MORALE_SHOCK, -15.0, true)), 24, 40),
            ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.whole("unknown_future_source", java.util.List.of(
                    ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.MOBILITY, -5.0))),
            ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.whole("field_marshal_presence", java.util.List.of()));

    private static GroupBattleSnapshot snapshot(GroupBattleSnapshot.OfficerView officer, float experience) {
        return new GroupBattleSnapshot(10, 10, false, 70.0F, 0, 0.9F, 20.0F, -1.0F, 0.0F, Map.of(), 10.0F, 40.0F,
                0.25F, Encumbrance.LIGHT, 8.0F, experience, 0, 0, 0, MODIFIERS, officer);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
