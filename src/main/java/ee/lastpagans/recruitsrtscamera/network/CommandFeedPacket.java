package ee.lastpagans.recruitsrtscamera.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * One upsert of the top-left battlefield command log, owner-only. The same id is updated in
 * place (sent, acknowledged, refused) so an order never produces near-duplicate lines.
 *
 * @param settled true when the entry no longer represents work in progress and may fade
 */
public record CommandFeedPacket(long id, int style, String text, boolean settled) {
    public static final int PENDING = 0;
    public static final int ACKNOWLEDGED = 1;
    public static final int REFUSED = 2;
    public static final int CANCELLED = 3;
    public static final int CRITICAL = 4;
    public static final int GOOD = 5;
    public static final int MAX_TEXT = 160;

    public CommandFeedPacket {
        style = Math.max(0, Math.min(GOOD, style));
        text = text == null ? "" : text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    public static void encode(CommandFeedPacket p, FriendlyByteBuf b) {
        b.writeLong(p.id);
        b.writeByte(p.style);
        b.writeUtf(p.text, MAX_TEXT);
        b.writeBoolean(p.settled);
    }

    public static CommandFeedPacket decode(FriendlyByteBuf b) {
        return new CommandFeedPacket(b.readLong(), b.readByte(), b.readUtf(MAX_TEXT), b.readBoolean());
    }

    public static void handle(CommandFeedPacket p, Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> ee.lastpagans.recruitsrtscamera.client.CommandFeedOverlay.accept(p)));
        context.setPacketHandled(true);
    }
}
