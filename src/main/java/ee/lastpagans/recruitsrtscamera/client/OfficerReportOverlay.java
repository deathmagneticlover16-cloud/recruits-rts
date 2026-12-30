package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.network.OfficerReportPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Upper-right officer report: the real assigned officer's live portrait (his own model and
 * equipment, drawn from the entity when it is within render range) beside his wrapped text
 * report. No portrait when the officer is not loaded on this client. Text only; no voice.
 */
public final class OfficerReportOverlay {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final int PORTRAIT = 46;
    private static final int SHOW_TICKS = 20 * 6;
    private static final int MAX_QUEUE = 4;
    private static final int TEXT_WIDTH = 170;

    private static final List<OfficerReportPacket> QUEUE = new ArrayList<>();
    private static OfficerReportPacket active;
    private static int activeTicks;
    private static boolean enabled = true;

    private OfficerReportOverlay() { }

    public static void accept(OfficerReportPacket packet) {
        if (!enabled || packet == null || packet.text().isEmpty()) return;
        if (active != null && packet.priority() > active.priority() + 2) {
            QUEUE.add(0, active);
            active = null;
        }
        // One pending report per regiment: the newer replaces the older.
        QUEUE.removeIf(queued -> queued.groupId().equals(packet.groupId()) && queued.priority() <= packet.priority());
        QUEUE.add(packet);
        QUEUE.sort((a, b) -> Integer.compare(b.priority(), a.priority()));
        while (QUEUE.size() > MAX_QUEUE) QUEUE.remove(QUEUE.size() - 1);
        if (active == null) next();
    }

    public static void tick() {
        if (active == null) return;
        if (--activeTicks <= 0) {
            active = null;
            next();
        }
    }

    private static void next() {
        if (QUEUE.isEmpty()) return;
        active = QUEUE.remove(0);
        activeTicks = SHOW_TICKS;
    }

    public static void reset() {
        QUEUE.clear();
        active = null;
        activeTicks = 0;
    }

    public static boolean enabled() { return enabled; }

    public static void toggleEnabled() {
        enabled = !enabled;
        if (!enabled) reset();
    }

    public static void render(GuiGraphics graphics) {
        OfficerReportPacket report = active;
        if (!enabled || report == null || graphics == null || MC.font == null || MC.level == null || MC.options.hideGui) return;
        int screenWidth = MC.getWindow().getGuiScaledWidth();
        int x = screenWidth - PORTRAIT - 8;
        int y = 8;
        LivingEntity officer = officerEntity(report);
        boolean portrait = officer != null;
        int textRight = portrait ? x - 6 : screenWidth - 8;

        List<FormattedCharSequence> lines = new ArrayList<>();
        lines.addAll(MC.font.split(Component.literal(report.officerName() + ", " + report.regiment()), TEXT_WIDTH));
        int header = lines.size();
        lines.addAll(MC.font.split(Component.literal(report.text()), TEXT_WIDTH));
        int width = 0;
        for (FormattedCharSequence line : lines) width = Math.max(width, MC.font.width(line));
        int textX = textRight - width;
        int textY = y + 4;
        float alpha = activeTicks < 20 ? Math.max(0.1F, activeTicks / 20.0F) : 1.0F;
        int a = Math.round(alpha * 255.0F) << 24;
        for (int i = 0; i < lines.size(); i++) {
            int color = i < header ? 0xD2B85B : 0xF1E8CE;
            graphics.drawString(MC.font, lines.get(i), textX, textY, a | color, true);
            textY += MC.font.lineHeight + 1;
        }
        if (portrait) drawPortrait(graphics, officer, x, y);
    }

    /** The verified officer entity, only if it is the same living recruit the server named. */
    private static LivingEntity officerEntity(OfficerReportPacket report) {
        Entity entity = MC.level.getEntity(report.officerEntityId());
        if (!(entity instanceof LivingEntity living) || !living.isAlive()) return null;
        UUID group = report.groupId();
        if (entity instanceof com.talhanation.recruits.entities.AbstractRecruitEntity recruit
                && group != null && !group.equals(recruit.getGroup())) return null;
        return living;
    }

    private static void drawPortrait(GuiGraphics graphics, LivingEntity officer, int x, int y) {
        graphics.fill(x - 1, y - 1, x + PORTRAIT + 1, y + PORTRAIT + 1, 0x90141412);
        graphics.fill(x - 1, y - 1, x + PORTRAIT + 1, y, 0xFFD2B85B);
        graphics.fill(x - 1, y + PORTRAIT, x + PORTRAIT + 1, y + PORTRAIT + 1, 0xFFD2B85B);
        graphics.fill(x - 1, y - 1, x, y + PORTRAIT + 1, 0xFFD2B85B);
        graphics.fill(x + PORTRAIT, y - 1, x + PORTRAIT + 1, y + PORTRAIT + 1, 0xFFD2B85B);
        // Head and shoulders: draw the whole model large and crop it to the frame.
        int scale = Math.round(PORTRAIT / 0.95F);
        int feetY = y + 3 + Math.round(scale * officer.getBbHeight() * 1.02F);
        int centerX = x + PORTRAIT / 2;
        graphics.enableScissor(x, y, x + PORTRAIT, y + PORTRAIT);
        try {
            InventoryScreen.renderEntityInInventoryFollowsMouse(graphics, centerX, feetY, scale,
                    centerX - 12.0F, y + 6.0F, officer);
        } catch (RuntimeException ignored) {
            // A broken modded renderer must not take the HUD down; the text report remains.
        } finally {
            graphics.disableScissor();
        }
    }
}
