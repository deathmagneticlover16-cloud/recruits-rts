package ee.lastpagans.recruitsrtscamera.client.group;

import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Compact selection list opened by the native group editor's "Subtype" row. Lives inside the
 * same editor screen; while open it covers the whole screen for input so no button behind it can
 * be activated. Category headings are labels, never selectable. Scrolls with the mouse wheel.
 * Vanilla fills and the vanilla font only (no new assets).
 */
public final class SubtypePicker extends AbstractWidget {
    private static final int ROW = 11;
    private static final int PAD = 3;

    private record Row(String id, String text, boolean heading) { }

    private final List<Row> rows = new ArrayList<>();
    private final Consumer<String> onPick;
    private boolean open;
    private int scroll;
    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;
    private String selected = RegimentSubtype.AUTO_ID;

    public SubtypePicker(Consumer<String> onPick) {
        super(0, 0, 0, 0, Component.literal("Subtype"));
        this.onPick = onPick;
        rows.add(new Row(RegimentSubtype.AUTO_ID, "Auto", false));
        for (RegimentSubtype.Category category : RegimentSubtype.Category.values()) {
            rows.add(new Row(null, category.label(), true));
            for (RegimentSubtype subtype : RegimentSubtype.inCategory(category)) {
                rows.add(new Row(subtype.id(), subtype.label(), false));
            }
        }
        this.visible = false;
    }

    public boolean isOpen() { return open; }

    /** Open below (or above) the anchor row, constrained to the screen. */
    public void open(int anchorX, int anchorY, int anchorW, int anchorH, int screenW, int screenH, String current) {
        selected = current == null ? RegimentSubtype.AUTO_ID : current;
        panelW = anchorW;
        int wanted = rows.size() * ROW + PAD * 2;
        int below = screenH - (anchorY + anchorH) - 4;
        int above = anchorY - 4;
        panelH = Math.min(wanted, Math.max(below, above));
        panelH = Math.max(ROW * 4 + PAD * 2, panelH);
        panelX = Math.max(2, Math.min(anchorX, screenW - panelW - 2));
        panelY = below >= Math.min(wanted, above) ? anchorY + anchorH + 1 : anchorY - panelH - 1;
        panelY = Math.max(2, Math.min(panelY, screenH - panelH - 2));
        int index = 0;
        for (int i = 0; i < rows.size(); i++) if (selected.equals(rows.get(i).id())) index = i;
        scroll = clampScroll(index * ROW - panelH / 2);
        open = true;
        visible = true;
        setX(0);
        setY(0);
        setWidth(screenW);
        setHeight(screenH);
    }

    public void close() {
        open = false;
        visible = false;
        setWidth(0);
        setHeight(0);
    }

    private int clampScroll(int value) {
        int max = Math.max(0, rows.size() * ROW + PAD * 2 - panelH);
        return Math.max(0, Math.min(max, value));
    }

    @Override
    public boolean isMouseOver(double x, double y) { return open; }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (!open) return false;
        if (x < panelX || x >= panelX + panelW || y < panelY || y >= panelY + panelH) {
            close();
            return true;
        }
        int index = (int) ((y - panelY - PAD + scroll) / ROW);
        if (index >= 0 && index < rows.size() && !rows.get(index).heading()) {
            selected = rows.get(index).id();
            close();
            onPick.accept(selected);
        }
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (!open) return false;
        scroll = clampScroll(scroll - (int) Math.round(delta * ROW * 2));
        return true;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // Drawn explicitly by the editor after its own foreground, so it sits on top.
    }

    public void renderOnTop(GuiGraphics graphics, int mouseX, int mouseY) {
        if (!open) return;
        Font font = Minecraft.getInstance().font;
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);
        graphics.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xFFA0A0A0);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xF0101010);
        graphics.enableScissor(panelX, panelY + 1, panelX + panelW, panelY + panelH - 1);
        for (int i = 0; i < rows.size(); i++) {
            int y = panelY + PAD + i * ROW - scroll;
            if (y + ROW < panelY || y > panelY + panelH) continue;
            Row row = rows.get(i);
            boolean hovered = !row.heading() && mouseX >= panelX && mouseX < panelX + panelW
                    && mouseY >= y && mouseY < y + ROW && mouseY >= panelY && mouseY < panelY + panelH;
            if (hovered) graphics.fill(panelX + 1, y, panelX + panelW - 1, y + ROW, 0x50FFFFFF);
            int color = row.heading() ? 0xFFA0A0A0 : selected.equals(row.id()) ? 0xFFFFD866 : 0xFFFFFFFF;
            String text = row.heading() ? row.text() : "  " + row.text();
            graphics.drawString(font, font.plainSubstrByWidth(text, panelW - 10), panelX + 4, y + 2, color, false);
        }
        graphics.disableScissor();
        int content = rows.size() * ROW + PAD * 2;
        if (content > panelH) {
            int track = panelH - 2;
            int thumb = Math.max(8, track * panelH / content);
            int top = panelY + 1 + (track - thumb) * scroll / Math.max(1, content - panelH);
            graphics.fill(panelX + panelW - 3, top, panelX + panelW - 1, top + thumb, 0xFF808080);
        }
        graphics.pose().popPose();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
