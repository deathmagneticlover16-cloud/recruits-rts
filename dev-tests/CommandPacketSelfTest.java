import ee.lastpagans.recruitsrtscamera.network.CommandFeedPacket;
import ee.lastpagans.recruitsrtscamera.network.OfficerReportPacket;
import ee.lastpagans.recruitsrtscamera.network.PendingOrdersSyncPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Wire round-trips and bounds of the Update 3 command packets. */
public final class CommandPacketSelfTest {
    private static int checks;

    public static void main(String[] args) {
        feed();
        pending();
        report();
        System.out.println("CommandPacketSelfTest passed " + checks + " checks.");
    }

    private static void feed() {
        String longName = "H.V.L Rüge II " + "x".repeat(400);
        CommandFeedPacket packet = new CommandFeedPacket(42L, CommandFeedPacket.ACKNOWLEDGED, "[Acknowledged 2/4] 4 regiments: Hold " + longName, false);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CommandFeedPacket.encode(packet, buf);
        CommandFeedPacket back = CommandFeedPacket.decode(buf);
        check(back.equals(packet), "feed entry round-trips");
        check(back.text().length() <= CommandFeedPacket.MAX_TEXT, "feed text is bounded");
        check(back.text().contains("Rüge"), "non-ASCII regiment names survive");
        check(new CommandFeedPacket(1, 99, null, true).style() == CommandFeedPacket.GOOD, "style is clamped");
    }

    private static void pending() {
        List<PendingOrdersSyncPacket.Entry> entries = new ArrayList<>();
        UUID group = UUID.randomUUID();
        entries.add(new PendingOrdersSyncPacket.Entry(group, 0, "Charge", PendingOrdersSyncPacket.IN_TRANSIT, 80, 3,
                new Vec3(1.5D, 64.0D, -3.25D), new Vec3(1.5D, 64.0D, -3.25D)));
        entries.add(new PendingOrdersSyncPacket.Entry(group, 4, "Cease fire", PendingOrdersSyncPacket.PREPARING, 20, 0,
                Vec3.ZERO, Vec3.ZERO));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        PendingOrdersSyncPacket.encode(new PendingOrdersSyncPacket(entries), buf);
        PendingOrdersSyncPacket back = PendingOrdersSyncPacket.decode(buf);
        check(back.entries().size() == 2, "both entries arrive");
        check(back.entries().get(0).label().equals("Charge") && back.entries().get(0).remainingTicks() == 80, "transit entry");
        check(back.entries().get(1).phase() == PendingOrdersSyncPacket.PREPARING, "preparing phase survives");
        check(Math.abs(back.entries().get(0).a().z + 3.25D) < 1.0E-4D, "preview geometry survives");
        check(buf.readableBytes() == 0, "no trailing bytes");
        FriendlyByteBuf bad = new FriendlyByteBuf(Unpooled.buffer());
        bad.writeVarInt(PendingOrdersSyncPacket.MAX_ENTRIES + 1);
        boolean rejected = false;
        try { PendingOrdersSyncPacket.decode(bad); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "oversized pending lists are rejected");
    }

    private static void report() {
        OfficerReportPacket packet = new OfficerReportPacket(UUID.randomUUID(), 1234, "Captain Aldric", "1st Spears",
                "We cannot hold much longer!", 7);
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        OfficerReportPacket.encode(packet, buf);
        check(OfficerReportPacket.decode(buf).equals(packet), "officer report round-trips");
        check(new OfficerReportPacket(UUID.randomUUID(), 1, null, null, "y".repeat(500), 40).text().length()
                <= OfficerReportPacket.MAX_TEXT, "report text bounded");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
