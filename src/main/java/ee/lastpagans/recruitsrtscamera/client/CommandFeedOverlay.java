package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.network.CommandFeedPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.List;

/**
 * Top-left battlefield command log: at most six lines in the native font with shadow, no box.
 * One line per command id, updated in place (sent → acknowledged/refused). Settled lines fade
 * after a few seconds; unsettled ones stay until the server resolves them.
 */
public final class CommandFeedOverlay {
    private static final Minecraft MC = Minecraft.getInstance();
    public static final int MAX_VISIBLE = 6;
    private static final int MAX_KEPT = 24;
    private static final int HOLD_TICKS = 20 * 6;
    private static final int FADE_TICKS = 30;
    /** Unsettled lines expire anyway if the server never resolves them (e.g. a lost login). */
    private static final int STALE_TICKS = 20 * 60;

    private static final List<Line> LINES = new ArrayList<>();
    private static long tick;

    private static final class Line {
        final long id;
        int style;
        String text;
        boolean settled;
        long updatedAt;

        Line(long id) { this.id = id; }
    }

    private CommandFeedOverlay() { }

    public static void accept(CommandFeedPacket packet) {
        Line line = null;
        for (Line existing : LINES) if (existing.id == packet.id()) { line = existing; break; }
        if (line == null) {
            line = new Line(packet.id());
            LINES.add(line);
            while (LINES.size() > MAX_KEPT) LINES.remove(0);
        }
        line.style = packet.style();
        line.text = packet.text();
        line.settled = packet.settled();
        line.updatedAt = tick;
    }

    public static void tick() {
        tick++;
        LINES.removeIf(line -> tick - line.updatedAt > (line.settled ? HOLD_TICKS + FADE_TICKS : STALE_TICKS));
    }

    public static void reset() {
        LINES.clear();
    }

    public static void render(GuiGraphics graphics) {
        if (LINES.isEmpty() || MC.font == null || MC.options.hideGui) return;
        int start = Math.max(0, LINES.size() - MAX_VISIBLE);
        int x = 6;
        int y = 6;
        int maxWidth = Math.max(120, MC.getWindow().getGuiScaledWidth() / 2 - 12);
        for (int i = start; i < LINES.size(); i++) {
            Line line = LINES.get(i);
            float alpha = 1.0F;
            if (line.settled) {
                long age = tick - line.updatedAt;
                if (age > HOLD_TICKS) alpha = Math.max(0.0F, 1.0F - (age - HOLD_TICKS) / (float) FADE_TICKS);
            }
            if (alpha <= 0.04F) continue;
            String text = line.text;
            if (MC.font.width(text) > maxWidth) {
                text = MC.font.plainSubstrByWidth(text, Math.max(0, maxWidth - MC.font.width("..."))) + "...";
            }
            int a = Math.max(8, Math.round(alpha * 255.0F));
            graphics.drawString(MC.font, text, x, y, (a << 24) | color(line.style), true);
            y += MC.font.lineHeight + 2;
        }
    }

    private static int color(int style) {
        return switch (style) {
            case CommandFeedPacket.ACKNOWLEDGED, CommandFeedPacket.GOOD -> 0x7FD67A;
            case CommandFeedPacket.REFUSED, CommandFeedPacket.CRITICAL -> 0xFF6B5E;
            case CommandFeedPacket.CANCELLED -> 0xA8A8A0;
            default -> 0xD2B85B;
        };
    }
}
