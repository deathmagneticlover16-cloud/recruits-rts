package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierCatalog;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierDefinition;
import ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect;

import ee.lastpagans.recruitsrtscamera.formation.FormationKind;
import ee.lastpagans.recruitsrtscamera.formation.ArmyPreset;
import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import ee.lastpagans.recruitsrtscamera.math.ScreenProjection;
import ee.lastpagans.recruitsrtscamera.battle.GroupBattleSnapshot;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Private-server Total War command interface.
 *
 * <p>The overlay is rendered directly over the battlefield rather than opening a normal
 * Minecraft Screen. This keeps RTS camera/selection/orders live while the interface is visible.</p>
 */
public final class CommanderOverlay {
    private static final Minecraft MC = Minecraft.getInstance();

    private static final int MARGIN = 4;
    private static final int PANEL_HEIGHT = 116;
    private static final int COMMAND_BAR_HEIGHT = 22;
    private static final int COMMAND_BUTTON_GAP = 3;
    private static final int COMMAND_BUTTON_SIZE = 18;
    private static final int COMMAND_ICON_SIZE = 16;
    // Cards are intentionally narrow and tall enough to preserve the authored 32x32
    // tactical sprites and chevrons at native cell size.
    private static final int CARD_WIDTH = 46;
    private static final int CARD_HEIGHT = 84;
    private static final int CARD_GAP = 3;
    private static final int NAV_WIDTH = 18;
    private static final int CELL = 32;
    private static final int BADGE_RENDER_SIZE = 16;
    private static final int CHEVRON_RENDER_SIZE = 16;
    private static final int CARD_MORALE_HEIGHT = 2;
    private static final int CARD_FATIGUE_HEIGHT = 2;
    private static final int MORALE_STATUS_RENDER_SIZE = 12;
    private static final int FORMATION_ICON_SIZE = 16;
    private static final int FORMATION_BUTTON_SIZE = 23;
    private static final int FORMATION_GRID_GAP = 2;
    private static final int BANNER_RENDER_WIDTH = 32;
    private static final int BANNER_RENDER_HEIGHT = 64;
    private static final int BANNER_SOURCE_WIDTH = 64;
    private static final int BANNER_SOURCE_HEIGHT = 128;
    private static final int UNIT_ICON_SHEET_HEIGHT = 256;
    private static final int HOVER_STATS_WIDTH = 190;
    private static final int HOVER_STAT_BAR_WIDTH = 84;
    private static final int HOVER_STAT_BAR_HEIGHT = 10;
    private static final int HOVER_STAT_ROW_GAP = 3;

    private static final int GOLD = 0xFFE1C46F;
    private static final int TEXT = 0xFFE8E2D4;
    private static final int MUTED = 0xFFAFA99B;

    private static int page;
    private static boolean formationMenuOpen;
    private static boolean selectionMenuOpen;
    private static boolean settingsMenuOpen;
    private static Layout lastLayout = Layout.EMPTY;
    private static Boolean enemyBannersVisibleOverride;
    private static Boolean unitStatisticsVisibleOverride;
    private static UUID cardSelectionAnchor;
    private static UUID draggedCardId;
    private static UUID dragTargetCardId;
    private static int cardDragStartX;
    private static int cardDragStartY;
    private static boolean cardDragActive;
    private static boolean dragAfterTarget;

    private CommanderOverlay() {
    }

    public static void reset() {
        page = 0;
        formationMenuOpen = false;
        selectionMenuOpen = false;
        settingsMenuOpen = false;
        lastLayout = Layout.EMPTY;
        enemyBannersVisibleOverride = null;
        unitStatisticsVisibleOverride = null;
        cardSelectionAnchor = null;
        clearCardDrag();
    }

    public static void render(GuiGraphics graphics) {
        renderInternal(graphics, false);
    }

    /** Rendered after ChatScreen so chat can never visually cover the Commander controls. */
    public static void renderOverChat(GuiGraphics graphics) {
        if (!(MC.screen instanceof ChatScreen)) return;
        renderInternal(graphics, true);
    }

    /** Row under the pointer in this frame's inspector, resolved once per frame. */
    private static UUID frameInspectionGroup;
    private static InspectionPolicy.Field frameInspectionField;

    private static void renderInternal(GuiGraphics graphics, boolean chatMode) {
        // With chat open the normal pass bails out and the chat pass renders the panel: only the
        // pass that actually draws the inspector decides the hover, so it never flips per frame.
        boolean decides = chatMode || !(MC.screen instanceof ChatScreen);
        frameInspectionGroup = null;
        frameInspectionField = null;
        try {
            renderPanels(graphics, chatMode);
        } finally {
            if (decides) RegimentInspectionState.updateHover(frameInspectionGroup, frameInspectionField);
        }
    }

    private static void renderPanels(GuiGraphics graphics, boolean chatMode) {
        CommanderUiRegistry.beginFrame();
        if (!RTSCommandFacade.active() || MC.font == null) {
            lastLayout = Layout.EMPTY;
            return;
        }
        if (!chatMode && MC.screen != null) {
            lastLayout = Layout.EMPTY;
            return;
        }

        float scale = commanderScale();
        graphics.pose().pushPose();
        graphics.pose().scale(scale, scale, 1.0F);
        try {
            List<RTSCommandFacade.UnitCardView> groups = RTSCommandFacade.unitCards();
            Layout layout = buildLayout(groups.size(), chatMode);
            lastLayout = layout;
            page = Math.max(0, Math.min(page, Math.max(0, layout.pageCount() - 1)));

            renderShell(graphics, layout);
            renderUnitCards(graphics, groups, layout);
            renderSelectedLabel(graphics, layout);
            renderCommandPanel(graphics, layout);
            if (formationMenuOpen) renderFormationMenu(graphics, layout);
            updateSelectionMenuHover(layout);
            if (selectionMenuOpen) renderSelectionMenu(graphics, layout);
            renderSettingsButton(graphics);
            if (settingsMenuOpen) renderSettingsMenu(graphics);
            renderHoveredUnitStats(graphics, groups);
        } finally {
            graphics.pose().popPose();
        }
    }

    public static boolean handleMouseButton(int button, int action, int modifiers) {
        if (!RTSCommandFacade.active() || !RTSCommandFacade.commandCursor() || MC.screen != null) {
            return false;
        }

        int mouseX = guiMouseX();
        int mouseY = guiMouseY();
        Layout layout = currentLayout();

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_RELEASE && draggedCardId != null) {
            if (cardDragActive && dragTargetCardId != null) {
                RTSCommandFacade.reorderUnitCard(draggedCardId, dragTargetCardId, dragAfterTarget);
            }
            clearCardDrag();
            return true;
        }
        Bounds popup = formationPopupBounds(layout);
        boolean overPopup = formationMenuOpen && popup.contains(mouseX, mouseY);
        boolean overSelectionPopup = selectionMenuOpen && selectionPopupBounds(layout).contains(mouseX, mouseY);
        boolean overSettings = settingsButtonBounds().contains(mouseX, mouseY);
        boolean overSettingsPopup = settingsMenuOpen && settingsPopupBounds().contains(mouseX, mouseY);

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS && overSettings) {
            settingsMenuOpen = !settingsMenuOpen;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS && overSettingsPopup) {
            List<Bounds> rows = settingsChoiceBounds();
            if (rows.get(0).contains(mouseX, mouseY)) toggleEnemyBanners();
            else if (rows.get(1).contains(mouseX, mouseY)) OfficerReportOverlay.toggleEnabled();
            else if (rows.get(2).contains(mouseX, mouseY)) toggleUnitStatistics();
            else if (rows.get(3).contains(mouseX, mouseY)) {
                RTSClientConfig.BLACK_POWDER_SMOKE_RESOLUTION.set(
                        RTSClientConfig.BLACK_POWDER_SMOKE_RESOLUTION.get().next());
            }
            return true;
        }

        // Floating banners are genuine RTS hit targets, not decoration. Friendly LMB selects;
        // hostile RMB issues the same attack order as right-clicking one of that group's recruits.
        if (action == GLFW.GLFW_PRESS) {
            for (BannerHitbox banner : bannerHitboxes(layout)) {
                if (!banner.bounds().contains(mouseX, mouseY)) continue;
                if (!banner.enemy() && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    boolean additive = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
                    RTSCommandFacade.selectUnit(banner.groupId(), additive);
                } else if (banner.enemy() && button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    RTSCommandFacade.attackEntityId(banner.representativeEntityId());
                }
                return true;
            }
        }

        if (!layout.contains(mouseX, mouseY) && !overPopup && !overSelectionPopup && !overSettings && !overSettingsPopup) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS && formationMenuOpen) {
                formationMenuOpen = false;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && action == GLFW.GLFW_PRESS) settingsMenuOpen = false;
            return false;
        }

        // Any mouse input over the fixed Commander UI belongs to the UI, never the battlefield.
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT || action != GLFW.GLFW_PRESS) {
            return true;
        }

        if (overPopup) {
            for (ArmyPresetHitbox hitbox : formationHitboxes(layout)) {
                if (hitbox.bounds().contains(mouseX, mouseY)) {
                    RTSCommandFacade.applyArmyPreset(hitbox.preset());
                    formationMenuOpen = false;
                    return true;
                }
            }
            return true;
        }

        if (overSelectionPopup) {
            List<Bounds> choices = selectionChoiceBounds(layout);
            if (choices.get(0).contains(mouseX, mouseY)) {
                RTSCommandFacade.makeSelectionGroup();
                selectionMenuOpen = false;
            } else if (choices.get(1).contains(mouseX, mouseY)
                    && RTSCommandFacade.selectedGroupCount() == 1) {
                RTSCommandFacade.beginGroupHotkeyAssignment();
                selectionMenuOpen = false;
            } else if (choices.get(2).contains(mouseX, mouseY) && RTSCommandFacade.selectionHasBinding()) {
                RTSCommandFacade.unbindSelectionGroups();
                selectionMenuOpen = false;
            }
            return true;
        }

        if (layout.pageCount() > 1 && layout.prevButton().contains(mouseX, mouseY)) {
            page = Math.floorMod(page - 1, layout.pageCount());
            return true;
        }
        if (layout.pageCount() > 1 && layout.nextButton().contains(mouseX, mouseY)) {
            page = Math.floorMod(page + 1, layout.pageCount());
            return true;
        }

        if (layout.formationButton().contains(mouseX, mouseY)) {
            formationMenuOpen = !formationMenuOpen;
            settingsMenuOpen = false;
            return true;
        }
        if (layout.selectionGroupButton().contains(mouseX, mouseY)) return true;
        if (layout.paceButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleMovementPace();
            return true;
        }
        if (layout.haltButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.halt();
            return true;
        }
        if (RTSCommandFacade.selectedHasCavalryMajority() && layout.mountButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleMount();
            return true;
        }
        if (layout.looseSpacingButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleLooseSpacing();
            return true;
        }
        if (RTSCommandFacade.selectedHasRangedWeapons() && layout.fireControlButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleFireControl();
            return true;
        }
        if (RTSCommandFacade.selectedHasRangedMajority() && layout.skirmishButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleSkirmish();
            return true;
        }
        if (layout.bodyguardButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleBodyguard();
            return true;
        }
        if (layout.bodyguardFollowButton().contains(mouseX, mouseY)) {
            RTSCommandFacade.toggleBodyguardFollow();
            return true;
        }
        FormationKind special = RTSCommandFacade.selectedSpecializedFormation();
        if (special != null && layout.cavalryWedgeButton().contains(mouseX, mouseY)) {
            FormationKind current = RTSCommandFacade.commonSelectedFormationKind();
            // Toggle back to the shape each specialized formation came from.
            RTSCommandFacade.setFormation(current == special
                    ? (special == FormationKind.CAVALRY_WEDGE ? FormationKind.SQUARE : FormationKind.LINE)
                    : special);
            return true;
        }
        List<RTSCommandFacade.UnitCardView> groups = RTSCommandFacade.unitCards();
        for (CardHitbox hitbox : cardHitboxes(groups, layout)) {
            if (hitbox.bounds().contains(mouseX, mouseY)) {
                if (hitbox.view().moraleState() >= 2) return true;
                boolean additive = (modifiers & GLFW.GLFW_MOD_CONTROL) != 0;
                boolean range = (modifiers & GLFW.GLFW_MOD_SHIFT) != 0;
                UUID clicked = hitbox.view().groupId();
                if (range && cardSelectionAnchor != null
                        && RTSCommandFacade.selectCardRange(cardSelectionAnchor, clicked, additive)) {
                    return true;
                }
                RTSCommandFacade.selectUnit(clicked, additive);
                // Ctrl toggles and Shift ranges preserve the last plain-click anchor.
                if (!additive && !range) cardSelectionAnchor = clicked;
                draggedCardId = clicked;
                dragTargetCardId = clicked;
                cardDragStartX = mouseX;
                cardDragStartY = mouseY;
                cardDragActive = false;
                dragAfterTarget = false;
                return true;
            }
        }
        return true;
    }

    public static boolean handleMouseScroll(double delta) {
        if (!RTSCommandFacade.active() || !RTSCommandFacade.commandCursor() || MC.screen != null) {
            return false;
        }
        Layout layout = currentLayout();
        int mouseX = guiMouseX();
        int mouseY = guiMouseY();
        if (!layout.contains(mouseX, mouseY)
                && !(formationMenuOpen && formationPopupBounds(layout).contains(mouseX, mouseY))
                && !(selectionMenuOpen && selectionPopupBounds(layout).contains(mouseX, mouseY))
                && !settingsButtonBounds().contains(mouseX, mouseY)
                && !(settingsMenuOpen && settingsPopupBounds().contains(mouseX, mouseY))) {
            return false;
        }
        if (layout.pageCount() > 1 && Math.abs(delta) > 0.001D) {
            page = Math.floorMod(page + (delta < 0.0D ? 1 : -1), layout.pageCount());
        }
        return true;
    }

    /** The stats panel drawn last frame (HUD hit region; null when hidden). */
    private static Bounds lastStatsPanel;
    private static UUID lastStatsFocus;

    /**
     * The single regiment the stats panel, its tooltips and the inspection overlays describe.
     * Locked to the selection; world hover never changes it (see {@link StatsFocus}).
     */
    public static UUID statsFocusGroup() {
        java.util.Set<UUID> selected = RTSCameraController.commanderSelectedGroups();
        UUID focus = StatsFocus.resolve(selected, RTSCameraController.commanderMostRecentSelectedGroup(),
                lastStatsFocus, selected.isEmpty() ? hoveredFriendlyGroupId() : null);
        lastStatsFocus = focus;
        return focus;
    }

    public static boolean isMouseOver() {
        Layout layout = currentLayout();
        int x = guiMouseX();
        int y = guiMouseY();
        if (lastStatsPanel != null && lastStatsPanel.contains(x, y)) return true;
        if (layout.contains(x, y) || (formationMenuOpen && formationPopupBounds(layout).contains(x, y))
                || (selectionMenuOpen && selectionPopupBounds(layout).contains(x, y))
                || settingsButtonBounds().contains(x, y)
                || (settingsMenuOpen && settingsPopupBounds().contains(x, y))) return true;
        for (BannerHitbox banner : bannerHitboxes(layout)) if (banner.bounds().contains(x, y)) return true;
        return false;
    }

    /** Friendly group currently hovered through a unit card or friendly floating banner. */
    static java.util.UUID hoveredFriendlyGroupId() {
        if (!RTSCommandFacade.active() || !RTSCommandFacade.commandCursor() || MC.screen != null) return null;
        Layout layout = currentLayout();
        int x = guiMouseX();
        int y = guiMouseY();
        for (CardHitbox hitbox : cardHitboxes(RTSCommandFacade.unitCards(), layout)) {
            if (hitbox.bounds().contains(x, y)) return hitbox.view().groupId();
        }
        for (BannerHitbox banner : bannerHitboxes(layout)) {
            if (!banner.enemy() && banner.bounds().contains(x, y)) return banner.groupId();
        }
        return null;
    }

    private static void renderShell(GuiGraphics graphics, Layout layout) {
        int panelWidth = layout.panelRight() - layout.panelX();
        int panelHeight = layout.panelBottom() - layout.panelY();
        CommanderUiRegistry.record(CommanderUiElementIds.MAIN_PANEL,
                layout.panelX(), layout.panelY(), panelWidth, panelHeight);
        blitScaled(graphics, CommanderGuiTextures.MAIN_COMMAND_BAR,
                layout.panelX(), layout.panelY(), panelWidth, panelHeight, 512, 110);

        // 0.9.8: the Commander UI no longer burns a permanent left information column
        // or a right orders column. Unit cards own the full upper strip, while one long
        // Total War-style command bar spans underneath them.
        Bounds commandBar = commandBarBounds(layout);
        recordUi(CommanderUiElementIds.MAIN_COMMAND_BAR, commandBar);
        // Keep this prototype bar pixel-clean. Stretching the old tall orders-panel texture
        // down to a thin strip eats one-pixel borders, so the strip is drawn directly until
        // the dedicated human-made command-bar asset arrives.
        graphics.fill(commandBar.x1(), commandBar.y1(), commandBar.x2(), commandBar.y2(), 0xE8161614);
        drawBorder(graphics, commandBar, 0xFF6F6544);
    }

    private static void renderUnitCards(
            GuiGraphics graphics,
            List<RTSCommandFacade.UnitCardView> groups,
            Layout layout
    ) {
        if (groups.isEmpty()) {
            graphics.drawCenteredString(MC.font,
                    "No commandable Recruits groups",
                    (layout.cardsX() + layout.cardsRight()) / 2,
                    layout.panelY() + 52,
                    0xFFAAA69B);
            return;
        }

        List<CardHitbox> hitboxes = cardHitboxes(groups, layout);
        pendingTooltipGroup = null;
        CommanderUiRegistry.record(CommanderUiElementIds.MAIN_UNIT_CARDS,
                layout.cardsX(), layout.panelY(), layout.cardsRight() - layout.cardsX(), CARD_HEIGHT + 6);
        int mouseX = guiMouseX();
        int mouseY = guiMouseY();
        updateCardDrag(hitboxes, mouseX, mouseY);

        for (CardHitbox hitbox : hitboxes) {
            Bounds b = hitbox.bounds();
            RTSCommandFacade.UnitCardView view = hitbox.view();
            CommanderUiRegistry.record(CommanderUiElementIds.UNIT_CARD, view.groupId(),
                    b.x1(), b.y1(), b.width(), b.height(), Float.NaN);
            boolean hovered = b.contains(mouseX, mouseY) && RTSCommandFacade.commandCursor();
            boolean dragging = cardDragActive && view.groupId().equals(draggedCardId);
            graphics.pose().pushPose();
            if (dragging) {
                float dx = (mouseX - cardDragStartX) * 0.92F;
                float dy = (mouseY - cardDragStartY) * 0.92F - 3.0F;
                float cx = (b.x1() + b.x2()) * 0.5F;
                float cy = (b.y1() + b.y2()) * 0.5F;
                graphics.pose().translate(dx, dy, 100.0F);
                graphics.pose().translate(cx, cy, 0.0F);
                graphics.pose().scale(1.04F, 1.04F, 1.0F);
                graphics.pose().translate(-cx, -cy, 0.0F);
            }

            // Never draw an opaque selection texture over the user's card artwork.
            // Selection/hover live outside the exact runtime card texture.
            if (view.selected()) {
                drawBorder(graphics, new Bounds(b.x1() - 2, b.y1() - 2, b.x2() + 2, b.y2() + 2), 0xFFFFE58A);
                drawBorder(graphics, new Bounds(b.x1() - 1, b.y1() - 1, b.x2() + 1, b.y2() + 1), GOLD);
            } else if (hovered) {
                drawBorder(graphics, new Bounds(b.x1() - 1, b.y1() - 1, b.x2() + 1, b.y2() + 1), 0xFFB6B2A7);
            }
            graphics.blit(CommanderGuiTextures.CARD_BACKGROUND,
                    b.x1(), b.y1(), 0, 0, CARD_WIDTH, CARD_HEIGHT, CARD_WIDTH, CARD_HEIGHT);

            // Restore the compact Total War card composition: small tactical type left,
            // small veterancy chevrons right. Source cells remain the author's full 32x32;
            // they are only scaled at render time and are never rewritten/compressed on disk.
            int iconX = b.x1() + 4;
            int iconY = b.y1() + 4;
            drawNative32CellScaled(graphics, CommanderGuiTextures.UNIT_ICONS,
                    iconX, iconY, view.unitType().spriteRow(), UNIT_ICON_SHEET_HEIGHT, BADGE_RENDER_SIZE);

            int chevronRow = RTSCommandFacade.chevronRow(view.averageLevel());
            if (chevronRow >= 0) {
                int chevronX = b.x2() - 4 - CHEVRON_RENDER_SIZE;
                int chevronY = b.y1() + 4;
                drawNative32CellScaled(graphics, CommanderGuiTextures.CHEVRONS,
                        chevronX, chevronY, chevronRow, 288, CHEVRON_RENDER_SIZE);
            }

            if (ClientCommanderState.isBodyguard(view.groupId())) {
                // Temporary crown remains only on the unit card. Floating banners receive no
                // special General trim/marker until the user's dedicated top-piece is supplied.
                drawStandalone32Scaled(graphics, CommanderGuiTextures.BODYGUARD_CROWN,
                        b.x1() + (CARD_WIDTH - 16) / 2, b.y1() - 12, 16);
            }
            if (view.moraleState() > 0) {
                int row = view.moraleState() >= 2 ? 0 : 1;
                // Temporary battle-state markers own the quiet bottom row of the card.
                // This keeps WAVERING/ROUTING away from the group name and tactical badge.
                int sx = b.x1() + 4;
                int sy = b.y2() - MORALE_STATUS_RENDER_SIZE - 3;
                drawStatusCell(graphics, sx, sy, row);
            }

            String name = view.name() == null || view.name().isBlank() ? "Unnamed" : view.name();
            drawCenteredTrimmed(graphics, name,
                    b.x1() + 3, b.y1() + 29, CARD_WIDTH - 6,
                    view.selected() ? 0xFFFFE8AC : TEXT);

            String count = Integer.toString(view.troopCount());
            int countX = b.x1() + (CARD_WIDTH - MC.font.width(count)) / 2;
            graphics.drawString(MC.font, count, countX, b.y1() + 44,
                    view.selected() ? GOLD : 0xFFC8C3B7, false);

            if (view.averageMorale() >= 0.0F) {
                CommanderUiRegistry.record(CommanderUiElementIds.COND_MORALE, view.groupId(),
                        b.x1() + 5, b.y2() + 1, CARD_WIDTH - 10, CARD_MORALE_HEIGHT, view.averageMorale());
                renderMoraleBar(graphics, b.x1() + 5, b.y2() + 1,
                        CARD_WIDTH - 10, view.averageMorale());
            }
            if (view.averageFatigue() >= 0.0F) {
                CommanderUiRegistry.record(CommanderUiElementIds.COND_EXHAUSTION, view.groupId(),
                        b.x1() + 5, b.y2() + 4, CARD_WIDTH - 10, CARD_FATIGUE_HEIGHT, view.averageFatigue());
                renderFatigueBar(graphics, b.x1() + 5, b.y2() + 4,
                        CARD_WIDTH - 10, view.averageFatigue());
            }
            if (renderPendingClock(graphics, view.groupId(), b, mouseX, mouseY)) pendingTooltipGroup = view.groupId();
            if (view.moraleState() == 3) {
                double phase = (MC.level.getGameTime() + MC.getFrameTime()) * 0.44D;
                int alpha = 36 + (int) Math.round((Math.sin(phase) * 0.5D + 0.5D) * 92.0D);
                graphics.fill(b.x1(), b.y1(), b.x2(), b.y2(), alpha << 24 | 0x00FFFFFF);
            } else if (view.moraleState() >= 2) {
                graphics.fill(b.x1(), b.y1(), b.x2(), b.y2(), 0x66FFFFFF);
            } else if (view.moraleState() == 1) {
                double phase = (MC.level.getGameTime() + MC.getFrameTime()) * 0.32D;
                int alpha = 24 + (int) Math.round((Math.sin(phase) * 0.5D + 0.5D) * 82.0D);
                graphics.fill(b.x1(), b.y1(), b.x2(), b.y2(), alpha << 24 | 0x00FFFFFF);
            }
            graphics.pose().popPose();
        }

        renderCardDropIndicator(graphics, hitboxes);
        if (pendingTooltipGroup != null) renderPendingTooltip(graphics, pendingTooltipGroup);

        // Draw the shared frame last so selected-card and hover borders cannot erase its
        // continuous outer edge. The frame and tab occur once for the whole visible bundle.
        renderSelectionBundleFrames(graphics, hitboxes);

        if (layout.pageCount() > 1) {
            renderNavButton(graphics, layout.prevButton(), "<");
            renderNavButton(graphics, layout.nextButton(), ">");
            String pageText = (page + 1) + "/" + layout.pageCount();
            int px = layout.nextButton().x2() - MC.font.width(pageText);
            graphics.drawString(MC.font, pageText, px, layout.panelY() + 7, MUTED, false);
        }
    }

    private static final int CLOCK_SIZE = 10;
    private static final net.minecraft.world.item.ItemStack CLOCK_ICON = new net.minecraft.world.item.ItemStack(
            net.minecraft.world.item.Items.CLOCK);
    private static UUID pendingTooltipGroup;

    /**
     * Small vanilla clock and countdown in the card's free lower-right corner while an order
     * is on its way (one icon, the soonest instruction). Returns true when it is hovered.
     */
    private static boolean renderPendingClock(GuiGraphics graphics, UUID groupId, Bounds b, int mouseX, int mouseY) {
        var entry = ClientPendingOrders.primary(groupId);
        if (entry == null) return false;
        int x = b.x2() - 3 - CLOCK_SIZE;
        int y = b.y2() - 3 - CLOCK_SIZE;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(CLOCK_SIZE / 16.0F, CLOCK_SIZE / 16.0F, 1.0F);
        graphics.renderItem(CLOCK_ICON, 0, 0);
        graphics.pose().popPose();
        String text = ClientPendingOrders.countdown(entry);
        int color = entry.phase() == ee.lastpagans.recruitsrtscamera.network.PendingOrdersSyncPacket.PREPARING
                ? 0xFF9FD98E : 0xFFD2B85B;
        int tx = x - 1 - MC.font.width(text);
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 200.0F);
        graphics.drawString(MC.font, text, tx, y + 2, color, true);
        graphics.pose().popPose();
        CommanderUiRegistry.record(CommanderUiElementIds.UNIT_CARD + ".pending_clock", groupId,
                tx, y, x + CLOCK_SIZE - tx, CLOCK_SIZE, Float.NaN);
        return RTSCommandFacade.commandCursor() && mouseX >= tx && mouseX < x + CLOCK_SIZE
                && mouseY >= y && mouseY < y + CLOCK_SIZE;
    }

    private static void renderPendingTooltip(GuiGraphics graphics, UUID groupId) {
        List<String> lines = new ArrayList<>(ClientPendingOrders.tooltip(groupId));
        if (lines.isEmpty()) return;
        lines.add(0, "ORDERS IN TRANSIT");
        int width = 0;
        for (String line : lines) width = Math.max(width, MC.font.width(line));
        width += 10;
        int height = 6 + lines.size() * 10;
        int x = Math.max(4, Math.min(guiMouseX() + 8, virtualGuiWidth() - width - 4));
        int y = Math.max(4, guiMouseY() - height - 6);
        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 300.0F);
        graphics.fill(x, y, x + width, y + height, 0xEE11110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        int ty = y + 4;
        for (int i = 0; i < lines.size(); i++) {
            drawTooltipText(graphics, lines.get(i), x + 5, ty, i == 0 ? GOLD : TEXT);
            ty += 10;
        }
        graphics.pose().popPose();
    }

    /**
     * Middle-right regiment inspector: Conditions (Morale, Cohesion, Exhaustion, Ammunition when
     * relevant), then the nine capabilities, then Encumbrance and Food per man, then officer and
     * reason lines. Everything comes from the server snapshot; nothing is invented client-side.
     */
    private static void renderHoveredUnitStats(
            GuiGraphics graphics,
            List<RTSCommandFacade.UnitCardView> groups
    ) {
        lastStatsPanel = null;
        if (!unitStatisticsVisible()) return;
        UUID hoveredGroup = statsFocusGroup();
        if (hoveredGroup == null) return;

        RTSCommandFacade.UnitCardView hovered = null;
        for (RTSCommandFacade.UnitCardView view : groups) {
            if (hoveredGroup.equals(view.groupId())) {
                hovered = view;
                break;
            }
        }
        if (hovered == null) return;
        GroupBattleSnapshot battle = ClientBattleState.get(hovered.groupId());

        boolean ammoRow = battle != null && battle.ammunitionPerShooter() >= 0.0F;
        int conditionRows = 3 + (ammoRow ? 1 : 0);
        int rowStep = HOVER_STAT_BAR_HEIGHT + HOVER_STAT_ROW_GAP;
        List<String> reasons = battle == null ? List.of() : reasonLines(battle);
        // Encumbrance, Food per man, Experience and the single Officer line: 10 px each.
        int managementLines = 4;
        List<ActiveModifier> modifiers = battle == null ? List.of() : battle.modifiers();
        int modifierRow = modifiers.isEmpty() ? 0 : MODIFIER_ICON + 4;
        int panelHeight = 18 + 11 + conditionRows * rowStep + 11 + Capability.values().length * rowStep
                + 6 + managementLines * 10 + reasons.size() * 10 + modifierRow + 8;
        int x = Math.max(6, virtualGuiWidth() - HOVER_STATS_WIDTH - 8);
        int preferredY = (virtualGuiHeight() - panelHeight) / 2;
        int bottomLimit = virtualGuiHeight() - PANEL_HEIGHT - 8;
        int y = Math.max(6, Math.min(preferredY, bottomLimit - panelHeight));
        Bounds panel = new Bounds(x, y, x + HOVER_STATS_WIDTH, y + panelHeight);
        lastStatsPanel = panel;

        CommanderUiRegistry.record(CommanderUiElementIds.HOVER_STATS_PANEL, hovered.groupId(),
                panel.x1(), panel.y1(), panel.width(), panel.height(), Float.NaN);
        graphics.fill(panel.x1(), panel.y1(), panel.x2(), panel.y2(), 0xE8161614);
        drawBorder(graphics, panel, 0xFF6F6544);
        graphics.fill(panel.x1() + 1, panel.y1() + 1, panel.x1() + 3, panel.y2() - 1, GOLD);

        String groupName = hovered.name() == null || hovered.name().isBlank()
                ? hovered.unitType().displayName() : hovered.name();
        String title = groupName + " [" + hovered.troopCount() + "]";
        CommanderUiRegistry.record(CommanderUiElementIds.HOVER_GROUP_TITLE, hovered.groupId(),
                panel.x1() + 8, panel.y1() + 7, panel.width() - 16, 10, Float.NaN);
        drawCenteredTrimmed(graphics, title, panel.x1() + 8, panel.y1() + 7,
                panel.width() - 16, 0xFFFFE8AC);

        int left = panel.x1() + 8;
        int rowY = panel.y1() + 20;
        int mouseX = guiMouseX();
        int mouseY = guiMouseY();
        String[] tooltip = null;

        graphics.drawString(MC.font, "Conditions", left, rowY, GOLD, false);
        rowY += 11;
        if (battle == null) {
            graphics.drawString(MC.font, "Awaiting server report...", left, rowY, MUTED, false);
            rowY += conditionRows * rowStep;
        } else {
            float morale = battle.morale();
            String[] t = conditionRow(graphics, CommanderUiElementIds.COND_MORALE, hovered.groupId(), left, rowY,
                    "Morale", morale, 100.0F, Integer.toString(Math.round(morale)),
                    morale < ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.ROUT + 5.0F ? 0xFFD35B42
                            : morale < ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.WAVER_EXIT ? 0xFFD7A84C : 0xFF6EA86A,
                    new String[]{"Morale", "Willingness to keep fighting (native Recruit morale, 0-100).",
                            String.format(java.util.Locale.ROOT, "Shocks are reduced by each man's Resolve; wavers below %.0f, routs below %.0f (%.0f for archers caught in melee).",
                                    ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.WAVER_ENTER, ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.ROUT,
                                    ee.lastpagans.recruitsrtscamera.regiment.MoraleMath.ROUT_TRAPPED_MISSILE),
                            "State: " + moraleStateName(battle.moraleState())}, mouseX, mouseY);
            if (t != null) tooltip = t;
            rowY += rowStep;
            float cohesion = battle.cohesion() * 100.0F;
            t = conditionRow(graphics, CommanderUiElementIds.COND_COHESION, hovered.groupId(), left, rowY,
                    "Cohesion", cohesion, 100.0F, Math.round(cohesion) + "%",
                    cohesion < 40.0F ? 0xFFD35B42 : cohesion < 70.0F ? 0xFFD7A84C : 0xFF6EA86A,
                    new String[]{"Cohesion", "How well the regiment keeps its order right now.",
                            "Falls when men leave their places, scatter or are hit by a charge;",
                            "recovers at a rate set by Discipline. Feeds charge impact and bracing."}, mouseX, mouseY);
            if (t != null) tooltip = t;
            rowY += rowStep;
            float exhaustion = battle.exhaustion();
            t = conditionRow(graphics, CommanderUiElementIds.COND_EXHAUSTION, hovered.groupId(), left, rowY,
                    "Exhaustion", exhaustion, 100.0F, Integer.toString(Math.round(exhaustion)),
                    exhaustion >= 75.0F ? 0xFFD35B42 : exhaustion >= 45.0F ? 0xFFD7A84C : 0xFF6EA86A,
                    new String[]{"Exhaustion", "Builds with running, fighting and heavy loads; Endurance slows it.",
                            "Winded 32, Tired 58, Exhausted 82: slower movement and lower skills.",
                            "Recovers while resting."}, mouseX, mouseY);
            if (t != null) tooltip = t;
            rowY += rowStep;
            if (ammoRow) {
                float ammo = battle.ammunitionPerShooter();
                t = conditionRow(graphics, CommanderUiElementIds.COND_AMMUNITION, hovered.groupId(), left, rowY,
                        "Ammunition", Math.min(ammo, 64.0F), 64.0F, oneDecimal(ammo) + "/man",
                        ammo <= 0.0F ? 0xFFD35B42 : ammo < 8.0F ? 0xFFD7A84C : 0xFF6EA86A,
                        new String[]{"Ammunition", "Real rounds carried, averaged over the regiment's shooters.",
                                Math.round(battle.missileShare() * 100.0F) + "% of the men carry a ranged weapon."},
                        mouseX, mouseY);
                if (t != null) tooltip = t;
                rowY += rowStep;
            }
        }

        rowY += 2;
        graphics.drawString(MC.font, "Capabilities", left, rowY, GOLD, false);
        rowY += 11;
        for (Capability capability : Capability.values()) {
            CapabilityValue value = battle == null ? CapabilityValue.unavailable(capability)
                    : battle.capabilities().get(capability);
            renderCapabilityRow(graphics, hovered.groupId(), capability, value, left, rowY);
            Bounds row = new Bounds(left, rowY, panel.x2() - 8, rowY + HOVER_STAT_BAR_HEIGHT);
            if (RTSCommandFacade.commandCursor() && row.contains(mouseX, mouseY)) {
                tooltip = capabilityTooltip(capability, value);
            }
            rowY += rowStep;
        }

        rowY += 4;
        Encumbrance encumbrance = battle == null ? Encumbrance.LIGHT : battle.encumbrance();
        String load = battle == null ? "Encumbrance —" : "Encumbrance: " + encumbrance.label();
        CommanderUiRegistry.record(CommanderUiElementIds.STAT_ENCUMBRANCE, hovered.groupId(),
                left, rowY, panel.width() - 16, 9, battle == null ? Float.NaN : battle.pooledLoadRatio());
        graphics.drawString(MC.font, load, left, rowY, switch (encumbrance) {
            case LIGHT -> 0xFF6EA86A;
            case MODERATE -> TEXT;
            case HEAVY -> 0xFFD7A84C;
            case OVERBURDENED -> 0xFFE07A70;
        }, false);
        if (battle != null && RTSCommandFacade.commandCursor()
                && new Bounds(left, rowY, panel.x2() - 8, rowY + 9).contains(mouseX, mouseY)) {
            tooltip = new String[]{"Encumbrance: " + encumbrance.label(), encumbrance.effect(),
                    "Carried " + oneDecimal(battle.carriedWeight()) + " of " + oneDecimal(battle.carryCapacity())
                            + " per man (armour, weapons and inventory)."};
        }
        rowY += 10;
        String food = battle == null ? "Food per man —" : "Food per man: " + oneDecimal(battle.foodPerMan());
        CommanderUiRegistry.record(CommanderUiElementIds.STAT_FOOD_SUPPLY, hovered.groupId(),
                left, rowY, panel.width() - 16, 9, battle == null ? Float.NaN : battle.foodPerMan());
        graphics.drawString(MC.font, food, left, rowY, MUTED, false);
        if (battle != null && RTSCommandFacade.commandCursor()
                && new Bounds(left, rowY, panel.x2() - 8, rowY + 9).contains(mouseX, mouseY)) {
            tooltip = new String[]{"Food per man: " + oneDecimal(battle.foodPerMan()),
                    "Real food items carried, averaged over the men. Hover to inspect each man:",
                    "red = short of food (below the server's minimum supply), yellow = enough food but",
                    "the food itself is a real burden, green = food supply is satisfactory.",
                    "Green says nothing about the rest of his kit; movement uses the regiment's pooled load."};
        }
        rowY += 10;

        double experience = battle == null ? -1.0D : battle.experience();
        String experienceText = experience < 0.0D ? "Experience —" : "Experience: " + Math.round(experience);
        CommanderUiRegistry.record(CommanderUiElementIds.STAT_EXPERIENCE, hovered.groupId(),
                left, rowY, panel.width() - 16, 9, experience < 0.0D ? Float.NaN : (float) experience);
        graphics.drawString(MC.font, experienceText, left, rowY, MUTED, false);
        if (RTSCommandFacade.commandCursor() && new Bounds(left, rowY, panel.x2() - 8, rowY + 9).contains(mouseX, mouseY)) {
            tooltip = new String[]{"Experience",
                    "Acquired military proficiency relevant to the recruit's current role. This is not native XP or a new combat modifier.",
                    "Average of each man's index (0-100). Hover to see every man: under 15 red, under 50 yellow."};
        }
        rowY += 10;

        // One compact officer line. Expertise, training status and origin are not shown here.
        String officerText = officerLine(battle);
        CommanderUiRegistry.record(CommanderUiElementIds.HOVER_OFFICER, hovered.groupId(),
                left, rowY, panel.width() - 16, 9, Float.NaN);
        drawTrimmed(graphics, officerText, left, rowY, panel.width() - 16,
                battle != null && battle.officer() != null ? 0xFFFFAA00 : MUTED);
        if (RTSCommandFacade.commandCursor() && new Bounds(left, rowY, panel.x2() - 8, rowY + 9).contains(mouseX, mouseY)) {
            String full = officerTooltip(battle);
            if (full != null) tooltip = new String[]{full};
        }
        rowY += 10;
        if (!reasons.isEmpty()) {
            CommanderUiRegistry.record(CommanderUiElementIds.HOVER_REASONS, hovered.groupId(),
                    left, rowY, panel.width() - 16, reasons.size() * 10, Float.NaN);
            for (String reason : reasons) {
                drawTrimmed(graphics, reason, left, rowY, panel.width() - 16, 0xFFE0B070);
                rowY += 10;
            }
        }
        boolean modifierHover = !modifiers.isEmpty()
                && renderModifierRow(graphics, hovered.groupId(), modifiers, left, panel.y2() - 6 - MODIFIER_ICON, mouseX, mouseY);
        resolveInspectionHover(hovered.groupId(), battle, mouseX, mouseY);
        if (modifierHover) renderModifierTooltip(graphics, modifiers);
        else if (tooltip != null) renderLinesTooltip(graphics, tooltip);
    }

    /** Edge of a modifier icon in GUI pixels (16 px vanilla item art drawn at 0.75). */
    private static final int MODIFIER_ICON = 12;
    private static final int MODIFIER_GAP = 3;
    private static final java.util.Map<String, net.minecraft.world.item.ItemStack> MODIFIER_ICONS = new java.util.HashMap<>();

    private static net.minecraft.world.item.ItemStack modifierIcon(ModifierDefinition definition) {
        return MODIFIER_ICONS.computeIfAbsent(definition.icon(), id -> {
            net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(id);
            net.minecraft.world.item.Item item = key == null ? null
                    : net.minecraft.core.registries.BuiltInRegistries.ITEM.get(key);
            return item == null ? net.minecraft.world.item.ItemStack.EMPTY : new net.minecraft.world.item.ItemStack(item);
        });
    }

    /**
     * One small vanilla icon per active modifier source, left to right along the panel's bottom
     * edge. Inactive sources are never in the snapshot, so there are no empty slots. Returns
     * whether the pointer is over any icon (every icon opens the same shared tooltip).
     */
    private static boolean renderModifierRow(GuiGraphics graphics, UUID groupId, List<ActiveModifier> modifiers,
                                             int left, int y, int mouseX, int mouseY) {
        int x = left;
        boolean hovered = false;
        for (ActiveModifier modifier : modifiers) {
            ModifierDefinition definition = ModifierCatalog.get(modifier.id());
            if (definition == null) continue;
            net.minecraft.world.item.ItemStack icon = modifierIcon(definition);
            if (icon.isEmpty()) continue;
            CommanderUiRegistry.record(CommanderUiElementIds.HOVER_MODIFIER_PREFIX + modifier.id(), groupId,
                    x, y, MODIFIER_ICON, MODIFIER_ICON, Float.NaN);
            graphics.pose().pushPose();
            graphics.pose().translate(x, y, 0.0F);
            graphics.pose().scale(MODIFIER_ICON / 16.0F, MODIFIER_ICON / 16.0F, 1.0F);
            graphics.renderItem(icon, 0, 0);
            graphics.pose().popPose();
            if (RTSCommandFacade.commandCursor() && mouseX >= x && mouseX < x + MODIFIER_ICON
                    && mouseY >= y && mouseY < y + MODIFIER_ICON) hovered = true;
            x += MODIFIER_ICON + MODIFIER_GAP;
        }
        return hovered;
    }

    /** Shared tooltip: every active source with its server-calculated effects, colour by benefit. */
    private static void renderModifierTooltip(GuiGraphics graphics, List<ActiveModifier> modifiers) {
        List<String> text = new ArrayList<>();
        List<Integer> colours = new ArrayList<>();
        for (ActiveModifier modifier : modifiers) {
            ModifierDefinition definition = ModifierCatalog.get(modifier.id());
            if (definition == null) continue;
            if (!text.isEmpty()) { text.add(""); colours.add(TEXT); }
            text.add(modifierHeading(definition, modifier));
            colours.add(GOLD);
            for (ModifierEffect effect : modifier.effects()) {
                text.add("  " + effect.describe());
                colours.add(effect.beneficial() ? 0xFF6EA86A : 0xFFD35B42);
            }
        }
        if (text.isEmpty()) return;
        int width = 0;
        for (String line : text) width = Math.max(width, MC.font.width(line));
        width += 10;
        int height = 8 + text.size() * 10;
        int x = Math.max(4, Math.min(guiMouseX() - width - 8, virtualGuiWidth() - width - 4));
        int y = Math.max(4, Math.min(guiMouseY() - height / 2, virtualGuiHeight() - height - 4));
        graphics.fill(x, y, x + width, y + height, 0xF011110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        int lineY = y + 5;
        for (int i = 0; i < text.size(); i++) {
            graphics.drawString(MC.font, text.get(i), x + 5, lineY, colours.get(i), false);
            lineY += 10;
        }
    }

    /** "Standard Bearer:" or, when only part of the regiment is reached, "Standard Bearer (24/40 men):". */
    static String modifierHeading(ModifierDefinition definition, ActiveModifier modifier) {
        return definition.displayName()
                + (modifier.partial() ? " (" + modifier.covered() + "/" + modifier.strength() + " men)" : "") + ":";
    }

    /**
     * Choose the inspection mode from the row under the pointer, using exactly the bounds this
     * frame recorded for the shown regiment. Rows that would show nothing (ammunition without
     * shooters, no report yet) never activate inspection.
     */
    private static void resolveInspectionHover(UUID groupId, GroupBattleSnapshot battle, int mouseX, int mouseY) {
        if (battle == null || groupId == null || !RTSCommandFacade.commandCursor()) return;
        CommanderUiRegistry.Element row = CommanderUiRegistry.hit(mouseX, mouseY, groupId,
                id -> InspectionPolicy.Field.fromUiId(id) != null);
        if (row == null) return;
        InspectionPolicy.Field field = InspectionPolicy.Field.fromUiId(row.id());
        if (field == InspectionPolicy.Field.AMMUNITION && battle.ammunitionPerShooter() < 0.0F) return;
        if (field == InspectionPolicy.Field.OFFICER && battle.officer() == null) return;
        frameInspectionGroup = groupId;
        frameInspectionField = field;
    }

    static String officerLine(GroupBattleSnapshot battle) {
        if (battle == null) return "Officer: —";
        GroupBattleSnapshot.OfficerView officer = battle.officer();
        if (officer == null) return "Officer: None";
        if (officer.name() == null) return "Officer: (unknown)";
        return "Officer: " + officer.name();
    }

    private static String officerTooltip(GroupBattleSnapshot battle) {
        if (battle == null || battle.officer() == null) return null;
        GroupBattleSnapshot.OfficerView officer = battle.officer();
        String name = officer.name() == null ? "Name not yet known" : officer.name();
        return officer.loaded() ? name : name + " (not currently loaded)";
    }

    private static String[] conditionRow(GuiGraphics graphics, String id, UUID groupId, int x, int y, String label,
                                         float value, float maximum, String number, int color, String[] tooltip,
                                         int mouseX, int mouseY) {
        float clamped = Math.max(0.0F, Math.min(maximum, Float.isFinite(value) ? value : 0.0F));
        int fill = Math.round((HOVER_STAT_BAR_WIDTH - 2) * clamped / maximum);
        graphics.fill(x, y, x + HOVER_STAT_BAR_WIDTH, y + HOVER_STAT_BAR_HEIGHT, 0xFF292824);
        graphics.fill(x + 1, y + 1, x + 1 + fill, y + HOVER_STAT_BAR_HEIGHT - 1, color);
        drawBorder(graphics, new Bounds(x, y, x + HOVER_STAT_BAR_WIDTH, y + HOVER_STAT_BAR_HEIGHT), 0xFF786D49);
        graphics.drawString(MC.font, number, x + (HOVER_STAT_BAR_WIDTH - MC.font.width(number)) / 2, y + 1, 0xFFFFFFFF, true);
        graphics.drawString(MC.font, label, x + HOVER_STAT_BAR_WIDTH + 7, y + 1, TEXT, false);
        CommanderUiRegistry.record(id, groupId, x, y, HOVER_STATS_WIDTH - 16, HOVER_STAT_BAR_HEIGHT, clamped);
        boolean over = RTSCommandFacade.commandCursor()
                && new Bounds(x, y, x + HOVER_STATS_WIDTH - 16, y + HOVER_STAT_BAR_HEIGHT).contains(mouseX, mouseY);
        return over ? tooltip : null;
    }

    private static void renderCapabilityRow(GuiGraphics graphics, UUID groupId, Capability capability,
                                            CapabilityValue value, int x, int y) {
        graphics.fill(x, y, x + HOVER_STAT_BAR_WIDTH, y + HOVER_STAT_BAR_HEIGHT, 0xFF292824);
        String number;
        float shown = Float.NaN;
        if (value != null && value.available()) {
            shown = (float) capability.clamp(value.value());
            float maximum = (float) capability.maximum();
            int fill = Math.round((HOVER_STAT_BAR_WIDTH - 2) * Math.min(shown, maximum) / maximum);
            graphics.fill(x + 1, y + 1, x + 1 + fill, y + HOVER_STAT_BAR_HEIGHT - 1, 0xFFB8943D);
            number = Integer.toString(Math.round(shown));
        } else {
            number = "n/a";
        }
        drawBorder(graphics, new Bounds(x, y, x + HOVER_STAT_BAR_WIDTH, y + HOVER_STAT_BAR_HEIGHT), 0xFF786D49);
        graphics.drawString(MC.font, number, x + (HOVER_STAT_BAR_WIDTH - MC.font.width(number)) / 2, y + 1,
                value != null && value.available() ? 0xFFFFFFFF : MUTED, true);
        graphics.drawString(MC.font, capability.displayName(), x + HOVER_STAT_BAR_WIDTH + 7, y + 1,
                value != null && value.available() ? TEXT : MUTED, false);
        CommanderUiRegistry.record(capability.uiId(), groupId, x, y, HOVER_STATS_WIDTH - 16, HOVER_STAT_BAR_HEIGHT, shown);
    }

    private static String[] capabilityTooltip(Capability capability, CapabilityValue value) {
        if (value == null || !value.available()) {
            return new String[]{capability.displayName(), capability.description(),
                    "Not available: no man in this regiment can use it."};
        }
        return new String[]{capability.displayName() + ": " + Math.round(value.value()), capability.description(),
                "Base " + signed(value.base()) + "   Training " + signed(value.training()),
                "Equipment " + signed(value.equipment()) + "   Condition " + signed(value.condition()),
                "Officer command " + signed(value.command()) + " (temporary, while he is present)"};
    }

    private static String signed(double value) {
        long rounded = Math.round(value);
        return rounded > 0 ? "+" + rounded : Long.toString(rounded);
    }

    private static List<String> reasonLines(GroupBattleSnapshot battle) {
        List<String> lines = new ArrayList<>();
        int r = battle.reasons();
        if ((r & GroupBattleSnapshot.REASON_ROUTED) != 0) lines.add("Routing: will not obey until rallied");
        if ((r & GroupBattleSnapshot.REASON_WITHDRAWING) != 0) lines.add("Withdrawing: will rally, then hold");
        if ((r & GroupBattleSnapshot.REASON_RALLYING) != 0) lines.add("Rallying: re-forming the line");
        if ((r & GroupBattleSnapshot.REASON_WAVERING) != 0) lines.add("Wavering: will not charge, ranks loosen");
        if ((r & GroupBattleSnapshot.REASON_FLANKED) != 0) lines.add("Pressed on the flank or rear");
        if ((r & GroupBattleSnapshot.REASON_OUTNUMBERED) != 0) lines.add("Outnumbered");
        if ((r & GroupBattleSnapshot.REASON_UNDER_FIRE) != 0) lines.add("Under fire");
        if ((r & GroupBattleSnapshot.REASON_ISOLATED) != 0) lines.add("Men cut off from the body");
        if ((r & GroupBattleSnapshot.REASON_CHARGING) != 0) lines.add("Charging");
        if ((r & GroupBattleSnapshot.REASON_CHARGE_FAILED) != 0) lines.add("Charge stalled against a braced front");
        if ((r & GroupBattleSnapshot.REASON_SHOCKED) != 0) lines.add("Shaken by a recent shock");
        if ((r & GroupBattleSnapshot.REASON_DISORGANIZED) != 0) lines.add("Disorganised: ranks have broken up");
        if ((r & GroupBattleSnapshot.REASON_FRAGMENTED) != 0) lines.add("Men are scattered from the body");
        if ((r & GroupBattleSnapshot.REASON_EXHAUSTED) != 0) lines.add("Exhausted: rest to recover");
        if ((r & GroupBattleSnapshot.REASON_OUT_OF_AMMUNITION) != 0) lines.add("Out of ammunition");
        return lines.size() > 4 ? lines.subList(0, 4) : lines;
    }

    private static String moraleStateName(int state) {
        return switch (state) {
            case 1 -> "Wavering";
            case 2 -> "Routing";
            case 3 -> "Rallying";
            default -> "Steady";
        };
    }

    private static void renderLinesTooltip(GuiGraphics graphics, String[] lines) {
        int maximumWidth = 230;
        List<net.minecraft.util.FormattedCharSequence> body = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            body.addAll(MC.font.split(net.minecraft.network.chat.Component.literal(lines[i]), maximumWidth));
        }
        int width = MC.font.width(lines[0]);
        for (net.minecraft.util.FormattedCharSequence line : body) width = Math.max(width, MC.font.width(line));
        width += 10;
        int height = 16 + body.size() * 10;
        int x = Math.max(4, Math.min(guiMouseX() - width - 8, virtualGuiWidth() - width - 4));
        int y = Math.max(4, Math.min(guiMouseY() - height / 2, virtualGuiHeight() - height - 4));
        graphics.fill(x, y, x + width, y + height, 0xF011110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        graphics.drawString(MC.font, lines[0], x + 5, y + 4, GOLD, false);
        int lineY = y + 14;
        for (net.minecraft.util.FormattedCharSequence line : body) {
            graphics.drawString(MC.font, line, x + 5, lineY, TEXT, false);
            lineY += 10;
        }
    }

    private static void renderSelectionBundleFrames(GuiGraphics graphics, List<CardHitbox> hitboxes) {
        java.util.Map<Integer, List<CardHitbox>> bundles = new java.util.LinkedHashMap<>();
        for (CardHitbox hitbox : hitboxes) {
            int slot = RTSCommandFacade.selectionGroupSlot(hitbox.view().groupId());
            if (slot > 0) bundles.computeIfAbsent(slot, ignored -> new ArrayList<>()).add(hitbox);
        }
        for (java.util.Map.Entry<Integer, List<CardHitbox>> entry : bundles.entrySet()) {
            int slot = entry.getKey();
            List<CardHitbox> cards = entry.getValue();
            int left = cards.stream().mapToInt(card -> card.bounds().x1()).min().orElse(0);
            int top = cards.stream().mapToInt(card -> card.bounds().y1()).min().orElse(0);
            int right = cards.stream().mapToInt(card -> card.bounds().x2()).max().orElse(0);
            int bottom = cards.stream().mapToInt(card -> card.bounds().y2()).max().orElse(0);
            int color = RTSCommandFacade.selectionGroupColor(cards.get(0).view().groupId());
            drawBorder(graphics, new Bounds(left - 3, top - 3, right + 3, bottom + 3), color);
            drawBorder(graphics, new Bounds(left - 2, top - 2, right + 2, bottom + 2), color);
            int tabX = left - 3;
            int tabY = top - 13;
            graphics.fill(tabX, tabY, tabX + 13, top - 2, color);
            drawBorder(graphics, new Bounds(tabX, tabY, tabX + 13, top - 2), 0xFF171714);
            String label = RTSCommandFacade.selectionGroupLabel(slot);
            graphics.drawString(MC.font, label, tabX + (13 - MC.font.width(label)) / 2, tabY + 1,
                    0xFFFFFFFF, false);
        }
    }

    private static void renderFloatingBanners(
            GuiGraphics graphics,
            List<RTSCommandFacade.UnitCardView> groups,
            Layout layout
    ) {
        if (enemyBannersVisible()) {
            for (RTSCommandFacade.EnemyBannerView view : RTSCommandFacade.enemyBanners()) {
                Bounds bounds = bannerBounds(view.centerX(), view.anchorY(), view.centerZ(), layout);
                if (bounds == null) continue;
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, view.visibilityAlpha());
                drawStaticBanner(graphics, bounds.x1(), bounds.y1(), view.unitType(),
                        view.teamColorIndex(), legacyTrimRow(view.teamColorIndex()));
                com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            }
        }

        for (RTSCommandFacade.UnitCardView view : groups) {
            Bounds bounds = bannerBounds(view.centerX(), view.anchorY(), view.centerZ(), layout);
            if (bounds == null) continue;
            if (view.selected()) {
                drawBorder(graphics,
                        new Bounds(bounds.x1() - 1, bounds.y1() - 1, bounds.x2() + 1, bounds.y2() + 1),
                        0xFFE8D26A);
            }
            // General/Bodyguard uses exactly the same banner as the rest of its faction.
            // A dedicated top-piece will be added only when the user supplies that artwork.
            drawStaticBanner(graphics, bounds.x1(), bounds.y1(), view.unitType(),
                    view.teamColorIndex(), legacyTrimRow(view.teamColorIndex()));
        }
    }

    /**
     * Restore the older trim palette. The new cloth sheets use a different row order, so this
     * table is the old Minecraft-team-colour rule translated onto the new 16-row assets.
     * In particular both light red and dark red deliberately use GOLD trim.
     */
    private static int legacyTrimRow(int colorRow) {
        return switch (Math.max(0, Math.min(15, colorRow))) {
            case 0, 1, 2, 4, 5, 8, 9 -> 1;       // black
            case 3, 6, 10, 11, 12, 13 -> 2;     // gold
            case 7, 14, 15 -> 0;                 // silver
            default -> 0;
        };
    }

    private static ResourceLocation bannerColors(CommanderUnitType.BannerShape shape) {
        return switch (shape) {
            case POINTED -> CommanderGuiTextures.BANNER_POINTED_COLORS;
            case ROUNDED -> CommanderGuiTextures.BANNER_ROUNDED_COLORS;
            case SQUARE -> CommanderGuiTextures.BANNER_SQUARE_COLORS;
        };
    }

    private static ResourceLocation bannerTrims(CommanderUnitType.BannerShape shape) {
        return switch (shape) {
            case POINTED -> CommanderGuiTextures.BANNER_POINTED_TRIMS;
            case ROUNDED -> CommanderGuiTextures.BANNER_ROUNDED_TRIMS;
            case SQUARE -> CommanderGuiTextures.BANNER_SQUARE_TRIMS;
        };
    }

    /**
     * Static Minecraft-style 2D banner with the user's trim-matched 64x128 emblem layered
     * directly over the cloth/trim. The emblem source canvas is already aligned to the
     * supplied banners, so it is never cropped/repacked or destructively resized.
     */
    private static void drawStaticBanner(
            GuiGraphics graphics, int x, int y, CommanderUnitType unitType, int colorRow, int trimRow
    ) {
        CommanderUnitType.BannerShape shape = unitType.bannerShape();
        ResourceLocation colors = bannerColors(shape);
        ResourceLocation trims = bannerTrims(shape);
        int safeColor = Math.max(0, Math.min(15, colorRow));
        int safeTrim = Math.max(0, Math.min(2, trimRow));
        ResourceLocation emblem = switch (safeTrim) {
            case 0 -> CommanderGuiTextures.BANNER_ICONS_SILVER;
            case 2 -> CommanderGuiTextures.BANNER_ICONS_GOLD;
            default -> CommanderGuiTextures.BANNER_ICONS_GRAY;
        };
        int emblemRow = Math.max(0, Math.min(7, unitType.spriteRow()));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(0.5F, 0.5F, 1.0F);
        graphics.blit(colors, 0, 0, 0, safeColor * BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT * 16);
        graphics.blit(trims, 0, 0, 0, safeTrim * BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT * 3);
        graphics.blit(emblem, 0, 0, 0, emblemRow * BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT,
                BANNER_SOURCE_WIDTH, BANNER_SOURCE_HEIGHT * 8);
        graphics.pose().popPose();
    }

    private static Bounds bannerBounds(double worldX, double worldY, double worldZ, Layout layout) {
        if (!Double.isFinite(worldX) || !Double.isFinite(worldY) || !Double.isFinite(worldZ)) return null;
        ScreenProjection.ProjectedPoint point = RTSCameraController.commanderProjectWorld(
                worldX, worldY + 6.4D, worldZ);
        if (point == null || point.depth() <= 0.0D || point.depth() > 180.0D) return null;
        int centerX = (int) Math.round(point.x() * virtualGuiWidth() / Math.max(1, MC.getWindow().getScreenWidth()));
        int centerY = (int) Math.round(point.y() * virtualGuiHeight() / Math.max(1, MC.getWindow().getScreenHeight()));
        int x = centerX - BANNER_RENDER_WIDTH / 2;
        int y = centerY - BANNER_RENDER_HEIGHT / 2;
        if (x + BANNER_RENDER_WIDTH < 0 || x >= virtualGuiWidth() || y + BANNER_RENDER_HEIGHT < 0) return null;
        if (y + BANNER_RENDER_HEIGHT >= layout.panelY()) return null;
        return new Bounds(x, y, x + BANNER_RENDER_WIDTH, y + BANNER_RENDER_HEIGHT);
    }

    private static List<BannerHitbox> bannerHitboxes(Layout layout) {
        List<BannerHitbox> result = new ArrayList<>();
        for (RTSCommandFacade.UnitCardView view : RTSCommandFacade.unitCards()) {
            Bounds bounds = bannerBounds(view.centerX(), view.anchorY(), view.centerZ(), layout);
            if (bounds != null) result.add(new BannerHitbox(bounds, false, view.groupId(), -1));
        }
        if (enemyBannersVisible()) {
            for (RTSCommandFacade.EnemyBannerView view : RTSCommandFacade.enemyBanners()) {
                Bounds bounds = bannerBounds(view.centerX(), view.anchorY(), view.centerZ(), layout);
                if (bounds != null) result.add(new BannerHitbox(bounds, true, view.groupId(), view.representativeEntityId()));
            }
        }
        return result;
    }

    private static boolean enemyBannersVisible() {
        return enemyBannersVisibleOverride != null
                ? enemyBannersVisibleOverride.booleanValue()
                : RTSClientConfig.ENEMY_BANNERS_DEFAULT.get();
    }

    /** World renderer shares the same user-facing enemy-marker setting as banner hit testing. */
    public static boolean worldEnemyBannersVisible() {
        return enemyBannersVisible();
    }

    private static void toggleEnemyBanners() {
        enemyBannersVisibleOverride = !enemyBannersVisible();
    }

    private static boolean unitStatisticsVisible() {
        return unitStatisticsVisibleOverride != null
                ? unitStatisticsVisibleOverride.booleanValue()
                : RTSClientConfig.UNIT_STATISTICS_DEFAULT.get();
    }

    private static void toggleUnitStatistics() {
        unitStatisticsVisibleOverride = !unitStatisticsVisible();
    }

    private static void updateSelectionMenuHover(Layout layout) {
        int x = guiMouseX();
        int y = guiMouseY();
        selectionMenuOpen = layout.selectionGroupButton().contains(x, y)
                || selectionMenuOpen && selectionPopupBounds(layout).contains(x, y);
    }

    private static Bounds selectionPopupBounds(Layout layout) {
        int width = 66;
        int height = 24;
        int x1 = layout.selectionGroupButton().x1();
        int y2 = layout.selectionGroupButton().y1();
        return new Bounds(x1, y2 - height, x1 + width, y2);
    }

    private static List<Bounds> selectionChoiceBounds(Layout layout) {
        Bounds popup = selectionPopupBounds(layout);
        return List.of(
                new Bounds(popup.x1() + 3, popup.y1() + 3, popup.x1() + 21, popup.y2() - 3),
                new Bounds(popup.x1() + 24, popup.y1() + 3, popup.x1() + 42, popup.y2() - 3),
                new Bounds(popup.x1() + 45, popup.y1() + 3, popup.x2() - 3, popup.y2() - 3)
        );
    }

    private static void renderSelectionMenu(GuiGraphics graphics, Layout layout) {
        Bounds popup = selectionPopupBounds(layout);
        graphics.fill(popup.x1(), popup.y1(), popup.x2(), popup.y2(), 0xEE181816);
        drawBorder(graphics, popup, GOLD);
        List<Bounds> choices = selectionChoiceBounds(layout);
        for (int i = 0; i < choices.size(); i++) {
            Bounds row = choices.get(i);
            boolean enabled = i == 0 ? RTSCommandFacade.selectedGroupCount() > 0
                    : i == 1 ? RTSCommandFacade.selectedGroupCount() == 1
                    : RTSCommandFacade.selectionHasBinding();
            boolean hovered = enabled && row.contains(guiMouseX(), guiMouseY());
            graphics.fill(row.x1(), row.y1(), row.x2(), row.y2(), hovered ? 0xCC3A3934 : 0xAA24231F);
            drawBorder(graphics, row, enabled ? (hovered ? GOLD : 0xFF777166) : 0xFF4D4A43);
            graphics.renderItem(new net.minecraft.world.item.ItemStack(i == 0
                    ? net.minecraft.world.item.Items.BUNDLE : i == 1 ? net.minecraft.world.item.Items.TRIPWIRE_HOOK
                    : net.minecraft.world.item.Items.SHEARS),
                    row.x1() + 1, row.y1() + 1);
        }
        if (choices.get(0).contains(guiMouseX(), guiMouseY())) {
            renderHotkeyTooltip(graphics, RTSCameraKeyMappings.SELECTION_GROUP,
                    "Bundles the selected groups into the next numbered slot");
        } else if (choices.get(1).contains(guiMouseX(), guiMouseY())) {
            renderCommandTooltip(graphics, "Add Hotkey",
                    RTSCommandFacade.selectedGroupCount() == 1
                            ? "Press an unused key to assign it; Backspace removes its hotkey."
                            : "Select exactly one group first.");
        } else if (choices.get(2).contains(guiMouseX(), guiMouseY())) {
            renderCommandTooltip(graphics, "Unbind",
                    RTSCommandFacade.selectionHasBinding()
                            ? "Removes the selected groups from their numbered selection group and hotkey."
                            : "The selected groups have no selection group or hotkey.");
        }
    }

    private static Bounds settingsButtonBounds() {
        int right = virtualGuiWidth() - 5;
        return new Bounds(right - 18, 5, right, 23);
    }

    private static Bounds settingsPopupBounds() {
        Bounds button = settingsButtonBounds();
        return new Bounds(button.x2() - 154, button.y2() + 2, button.x2(), button.y2() + 82);
    }

    private static List<Bounds> settingsChoiceBounds() {
        Bounds popup = settingsPopupBounds();
        return List.of(
                new Bounds(popup.x1() + 2, popup.y1() + 2, popup.x2() - 2, popup.y1() + 20),
                new Bounds(popup.x1() + 2, popup.y1() + 21, popup.x2() - 2, popup.y1() + 39),
                new Bounds(popup.x1() + 2, popup.y1() + 40, popup.x2() - 2, popup.y1() + 58),
                new Bounds(popup.x1() + 2, popup.y1() + 59, popup.x2() - 2, popup.y2() - 2)
        );
    }

    private static void renderSettingsButton(GuiGraphics graphics) {
        Bounds button = settingsButtonBounds();
        recordUi(CommanderUiElementIds.SETTINGS_BUTTON, button);
        boolean hovered = button.contains(guiMouseX(), guiMouseY());
        graphics.fill(button.x1(), button.y1(), button.x2(), button.y2(), hovered ? 0xDD3A3934 : 0xCC181816);
        drawBorder(graphics, button, settingsMenuOpen ? GOLD : 0xFF8F825C);
        graphics.drawCenteredString(MC.font, "⚙", (button.x1() + button.x2()) / 2, button.y1() + 5, TEXT);
    }

    private static void renderSettingsMenu(GuiGraphics graphics) {
        Bounds popup = settingsPopupBounds();
        recordUi(CommanderUiElementIds.SETTINGS_PANEL, popup);
        graphics.fill(popup.x1(), popup.y1(), popup.x2(), popup.y2(), 0xEE181816);
        drawBorder(graphics, popup, 0xFF8F825C);
        List<Bounds> rows = settingsChoiceBounds();
        for (Bounds row : rows) if (row.contains(guiMouseX(), guiMouseY()))
            graphics.fill(row.x1(), row.y1(), row.x2(), row.y2(), 0xCC34332F);
        String label = "Enemy Banners: " + (enemyBannersVisible() ? "ON" : "OFF");
        graphics.drawString(MC.font, label, rows.get(0).x1() + 3, rows.get(0).y1() + 5,
                enemyBannersVisible() ? GOLD : MUTED, false);
        String reports = "Officer Reports: " + (OfficerReportOverlay.enabled() ? "ON" : "OFF");
        graphics.drawString(MC.font, reports, rows.get(1).x1() + 3, rows.get(1).y1() + 5,
                OfficerReportOverlay.enabled() ? GOLD : MUTED, false);
        Bounds statisticsRow = rows.get(2);
        CommanderUiRegistry.record(CommanderUiElementIds.SETTINGS_UNIT_STATISTICS,
                statisticsRow.x1(), statisticsRow.y1(), statisticsRow.width(), statisticsRow.height());
        String statistics = "Unit Statistics: " + (unitStatisticsVisible() ? "ON" : "OFF");
        graphics.drawString(MC.font, statistics, statisticsRow.x1() + 3, statisticsRow.y1() + 5,
                unitStatisticsVisible() ? GOLD : MUTED, false);
        Bounds smokeRow = rows.get(3);
        CommanderUiRegistry.record(CommanderUiElementIds.SETTINGS_SMOKE_RESOLUTION,
                smokeRow.x1(), smokeRow.y1(), smokeRow.width(), smokeRow.height());
        graphics.drawString(MC.font,
                "Smoke Detail: " + RTSClientConfig.BLACK_POWDER_SMOKE_RESOLUTION.get().name(),
                smokeRow.x1() + 3, smokeRow.y1() + 5, GOLD, false);
    }

    private static void renderFormationMenu(GuiGraphics graphics, Layout layout) {
        Bounds popup = formationPopupBounds(layout);
        graphics.fill(popup.x1(), popup.y1(), popup.x2(), popup.y2(), 0xE0181816);
        drawBorder(graphics, popup, 0xFFD7B84F);

        int mouseX = guiMouseX();
        int mouseY = guiMouseY();
        ArmyPresetHitbox hovered = null;

        for (ArmyPresetHitbox hitbox : formationHitboxes(layout)) {
            Bounds b = hitbox.bounds();
            boolean isHovered = b.contains(mouseX, mouseY);
            int fill = isHovered ? 0xCC3A3934 : 0xAA24231F;
            graphics.fill(b.x1(), b.y1(), b.x2(), b.y2(), fill);
            drawBorder(graphics, b, isHovered ? GOLD : 0xFF777166);

            int iconX = b.x1() + (b.width() - FORMATION_ICON_SIZE) / 2;
            int iconY = b.y1() + (b.height() - FORMATION_ICON_SIZE) / 2;
            drawArmyPresetIcon(graphics, hitbox.preset(), iconX, iconY);
            if (isHovered) hovered = hitbox;
        }

        if (hovered != null) {
            renderArmyPresetTooltip(graphics, hovered.preset(), popup);
        }
    }

    private static void drawArmyPresetIcon(GuiGraphics graphics, ArmyPreset preset, int x, int y) {
        FormationKind[] icons = {FormationKind.LINE, FormationKind.LINE,
                FormationKind.TRIANGLE, FormationKind.VEE, FormationKind.HOLLOW_SQUARE};
        drawFormationIcon(graphics, icons[Math.min(preset.ordinal(), icons.length - 1)], x, y);
    }

    private static void drawFormationIcon(GuiGraphics graphics, FormationKind kind, int x, int y) {
        // The authored sheet has the original nine rows. Cavalry wedge deliberately reuses
        // the triangle artwork while remaining a separate command and runtime formation.
        int row = kind != null && kind.specialized() ? kind.iconShape().ordinal()
                : Math.max(0, Math.min(8, kind.ordinal()));
        graphics.blit(
                CommanderGuiTextures.FORMATION_ICONS,
                x, y,
                0, row * FORMATION_ICON_SIZE,
                FORMATION_ICON_SIZE, FORMATION_ICON_SIZE,
                FORMATION_ICON_SIZE, FORMATION_ICON_SIZE * 9
        );
    }

    private static void renderFormationTooltip(GuiGraphics graphics, FormationKind kind, Bounds popup) {
        List<String> lines = new ArrayList<>();
        lines.add(kind.displayName().toUpperCase(java.util.Locale.ROOT));
        lines.addAll(RTSCommandFacade.formationTooltip(kind));

        int width = 0;
        for (String line : lines) width = Math.max(width, MC.font.width(line));
        width += 10;
        int height = 6 + lines.size() * 10;
        int x = Math.max(4, popup.x1() - width - 4);
        int y = Math.max(4, Math.min(guiMouseY() - 6, virtualGuiHeight() - height - 4));

        graphics.fill(x, y, x + width, y + height, 0xEE11110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        int ty = y + 4;
        for (int i = 0; i < lines.size(); i++) {
            int color = i == 0 ? GOLD : (lines.get(i).startsWith("+") ? 0xFF91D982
                    : lines.get(i).startsWith("-") ? 0xFFE07A70 : TEXT);
            drawTooltipText(graphics, lines.get(i), x + 5, ty, color);
            ty += 10;
        }
    }

    private static void renderArmyPresetTooltip(GuiGraphics graphics, ArmyPreset preset, Bounds popup) {
        List<String> lines = List.of(preset.displayName().toUpperCase(java.util.Locale.ROOT), preset.description());
        int width = Math.max(MC.font.width(lines.get(0)), MC.font.width(lines.get(1))) + 10;
        int height = 26;
        int x = Math.max(4, popup.x1() - width - 4);
        int y = Math.max(4, Math.min(guiMouseY() - 6, virtualGuiHeight() - height - 4));
        graphics.fill(x, y, x + width, y + height, 0xEE11110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        drawTooltipText(graphics, lines.get(0), x + 5, y + 4, GOLD);
        drawTooltipText(graphics, lines.get(1), x + 5, y + 14, TEXT);
    }

    private static Bounds formationPopupBounds(Layout layout) {
        int cols = 3;
        int rows = (ArmyPreset.values().length + cols - 1) / cols;
        int innerW = cols * FORMATION_BUTTON_SIZE + (cols - 1) * FORMATION_GRID_GAP;
        int innerH = rows * FORMATION_BUTTON_SIZE + (rows - 1) * FORMATION_GRID_GAP;
        int width = innerW + 8;
        int height = innerH + 8;
        int x2 = layout.formationButton().x2();
        int x1 = x2 - width;
        int y2 = layout.panelY() - 3;
        int y1 = y2 - height;
        return new Bounds(x1, y1, x2, y2);
    }

    private static List<ArmyPresetHitbox> formationHitboxes(Layout layout) {
        Bounds popup = formationPopupBounds(layout);
        List<ArmyPresetHitbox> result = new ArrayList<>();
        ArmyPreset[] values = ArmyPreset.values();
        for (int i = 0; i < values.length; i++) {
            int col = i % 3;
            int row = i / 3;
            int x = popup.x1() + 4 + col * (FORMATION_BUTTON_SIZE + FORMATION_GRID_GAP);
            int y = popup.y1() + 4 + row * (FORMATION_BUTTON_SIZE + FORMATION_GRID_GAP);
            result.add(new ArmyPresetHitbox(
                    new Bounds(x, y, x + FORMATION_BUTTON_SIZE, y + FORMATION_BUTTON_SIZE),
                    values[i]
            ));
        }
        return result;
    }

    private static void renderCommandPanel(GuiGraphics graphics, Layout layout) {
        boolean hasSelection = RTSCommandFacade.selectedGroupCount() > 0;
        boolean running = RTSCommandFacade.selectedRunning();
        boolean loose = RTSCommandFacade.selectedLooseSpacing();
        boolean ranged = RTSCommandFacade.selectedHasRangedWeapons();
        boolean rangedMajority = RTSCommandFacade.selectedHasRangedMajority();
        FormationKind special = RTSCommandFacade.selectedSpecializedFormation();
        boolean cavalryMajority = special != null;
        boolean mountableCavalry = RTSCommandFacade.selectedHasMountableCavalry();
        boolean mounted = mountableCavalry && RTSCommandFacade.selectedCavalryMounted();
        boolean fireAtWill = ranged && RTSCommandFacade.selectedFireAtWill();
        boolean skirmishing = rangedMajority && RTSCommandFacade.selectedSkirmishing();
        boolean canBodyguard = RTSCommandFacade.canToggleBodyguard();
        boolean bodyguard = RTSCommandFacade.selectedIsBodyguard();
        boolean canFollowBodyguard = RTSCommandFacade.canToggleBodyguardFollow();
        boolean followBodyguard = RTSCommandFacade.bodyguardFollowsPlayer();

        recordUi(CommanderUiElementIds.COMMAND_PACE, layout.paceButton());
        recordUi(CommanderUiElementIds.COMMAND_FORMATION, layout.formationButton());
        recordUi(CommanderUiElementIds.COMMAND_SELECTION_GROUP, layout.selectionGroupButton());
        recordUi(CommanderUiElementIds.COMMAND_HALT, layout.haltButton());
        if (mountableCavalry) recordUi(CommanderUiElementIds.COMMAND_MOUNT, layout.mountButton());
        recordUi(CommanderUiElementIds.COMMAND_SPACING, layout.looseSpacingButton());
        if (ranged) recordUi(CommanderUiElementIds.COMMAND_FIRE_CONTROL, layout.fireControlButton());
        if (rangedMajority) recordUi(CommanderUiElementIds.COMMAND_SKIRMISH, layout.skirmishButton());
        recordUi(CommanderUiElementIds.COMMAND_BODYGUARD, layout.bodyguardButton());
        recordUi(CommanderUiElementIds.COMMAND_BODYGUARD_FOLLOW, layout.bodyguardFollowButton());
        if (cavalryMajority) recordUi(special == FormationKind.SPEAR_HEDGE ? CommanderUiElementIds.COMMAND_SPEAR_HEDGE
                : special == FormationKind.PIKE_BLOCK ? CommanderUiElementIds.COMMAND_PIKE_BLOCK
                : CommanderUiElementIds.COMMAND_CAVALRY_WEDGE, layout.cavalryWedgeButton());

        renderTextCommandButton(graphics, layout.paceButton(), running ? "<<" : "<", hasSelection, running);
        renderIconCommandButton(graphics, layout.formationButton(),
                CommanderGuiTextures.COMMAND_FORMATION, hasSelection, formationMenuOpen);
        renderItemButton(graphics, layout.selectionGroupButton(), net.minecraft.world.item.Items.NAME_TAG, false);
        renderIconCommandButton(graphics, layout.haltButton(),
                CommanderGuiTextures.COMMAND_HALT, hasSelection, false);
        if (mountableCavalry) renderItemButton(graphics, layout.mountButton(),
                net.minecraft.world.item.Items.SADDLE, mounted);
        renderIconCommandButton(graphics, layout.looseSpacingButton(),
                CommanderGuiTextures.COMMAND_LOOSE_SPACING, hasSelection, loose);
        if (ranged) renderIconCommandButton(graphics, layout.fireControlButton(),
                fireAtWill ? CommanderGuiTextures.COMMAND_FIRE_AT_WILL
                        : CommanderGuiTextures.COMMAND_HOLD_FIRE, true, fireAtWill);
        if (rangedMajority) renderItemButton(graphics, layout.skirmishButton(),
                net.minecraft.world.item.Items.BOW, skirmishing);
        renderIconCommandButton(graphics, layout.bodyguardButton(),
                CommanderGuiTextures.COMMAND_BODYGUARD, canBodyguard, bodyguard);
        renderIconCommandButton(graphics, layout.bodyguardFollowButton(),
                CommanderGuiTextures.COMMAND_BODYGUARD_FOLLOW, canFollowBodyguard, followBodyguard);
        if (cavalryMajority) renderFormationCommandButton(graphics, layout.cavalryWedgeButton(),
                special, RTSCommandFacade.commonSelectedFormationKind() == special);

        if (!RTSCommandFacade.commandCursor()) return;
        int mx = guiMouseX();
        int my = guiMouseY();
        if (layout.paceButton().contains(mx, my)) {
            renderHotkeyTooltip(graphics, RTSCameraKeyMappings.MOVEMENT_PACE,
                    "Toggles the selected group(s) between walk and run");
        } else if (layout.formationButton().contains(mx, my)) {
            renderHotkeyTooltip(graphics, RTSCameraKeyMappings.ARMY_PRESET,
                    "Opens or applies Army Presets");
        } else if (layout.selectionGroupButton().contains(mx, my)) {
            renderHotkeyTooltip(graphics, RTSCameraKeyMappings.SELECTION_GROUP,
                    "Creates a numbered Selection Group");
        } else if (layout.haltButton().contains(mx, my)) {
            renderHotkeyTooltip(graphics, RTSCameraKeyMappings.HALT, "Halts the selected group(s)");
        } else if (mountableCavalry && layout.mountButton().contains(mx, my)) {
            renderCommandTooltip(graphics, mounted ? "Dismount" : "Mount",
                    mounted ? "Dismount the selected cavalry or chariot crews."
                            : "Mount cavalry; Horsemen drive nearby hitched chariots and missile troops crew them.");
        } else if (layout.looseSpacingButton().contains(mx, my)) {
            renderCommandTooltip(graphics, loose ? "Loose Spacing: ON" : "Loose Spacing",
                    "Toggle wider spacing for preset formations.");
        } else if (ranged && layout.fireControlButton().contains(mx, my)) {
            renderHotkeyTooltip(graphics,
                    fireAtWill ? RTSCameraKeyMappings.HOLD_FIRE : RTSCameraKeyMappings.FIRE_AT_WILL,
                    fireAtWill ? "Orders weapon-bearing groups to hold fire"
                            : "Allows weapon-bearing groups to fire at will");
        } else if (rangedMajority && layout.skirmishButton().contains(mx, my)) {
            renderCommandTooltip(graphics, skirmishing ? "Skirmish: ON" : "Skirmish",
                    skirmishing ? "Order ranged-majority groups to stand and fight."
                            : "Order ranged-majority groups to keep firing distance.");
        } else if (layout.bodyguardButton().contains(mx, my)) {
            renderCommandTooltip(graphics, bodyguard ? "General / Bodyguard" : "Designate Bodyguard",
                    canBodyguard ? "Toggle the selected group as the General's Bodyguard."
                            : "Select exactly one owned group.");
        } else if (layout.bodyguardFollowButton().contains(mx, my)) {
            renderCommandTooltip(graphics, followBodyguard ? "Bodyguard Follows: ON" : "Bodyguard Follows",
                    canFollowBodyguard ? "Toggle whether the Bodyguard follows your real player."
                            : "Assign a General's Bodyguard first.");
        } else if (cavalryMajority && layout.cavalryWedgeButton().contains(mx, my)) {
            if (special == FormationKind.SPEAR_HEDGE) {
                renderCommandTooltip(graphics, "Spear Hedge",
                        "Compact 2-4 rank spear block at 0.75x pace; front-rank shields up. Braces only when halted, facing the enemy and in order.");
            } else if (special == FormationKind.PIKE_BLOCK) {
                renderCommandTooltip(graphics, "Pike Block",
                        "Ordered 3-6 rank pike block, pikes in front. Braces only with real pikes, halted, facing the enemy and in order.");
            } else {
                renderCommandTooltip(graphics, "Cavalry Wedge",
                        "A cavalry-only wedge that builds speed while it keeps moving.");
            }
        }
    }

    private static void renderFormationCommandButton(
            GuiGraphics graphics, Bounds bounds, FormationKind kind, boolean active
    ) {
        graphics.fill(bounds.x1(), bounds.y1(), bounds.x2(), bounds.y2(), active ? 0xCC554817 : 0xB824231F);
        drawBorder(graphics, bounds, active ? GOLD : 0xFF6F6544);
        drawFormationIcon(graphics, kind, bounds.x1() + 1, bounds.y1() + 1);
    }

    private static void renderTextCommandButton(
            GuiGraphics graphics, Bounds bounds, String text, boolean enabled, boolean selected
    ) {
        boolean hovered = enabled && bounds.contains(guiMouseX(), guiMouseY());
        int fill = !enabled ? 0xAA181816 : selected ? 0xCC554817 : hovered ? 0xCC3A3934 : 0xB824231F;
        int border = !enabled ? 0xFF4D4A43 : selected ? GOLD : hovered ? 0xFF9B927F : 0xFF6F6544;
        graphics.fill(bounds.x1(), bounds.y1(), bounds.x2(), bounds.y2(), fill);
        drawBorder(graphics, bounds, border);
        graphics.drawCenteredString(MC.font, text, (bounds.x1() + bounds.x2()) / 2, bounds.y1() + 5,
                enabled ? TEXT : MUTED);
    }

    private static void renderIconCommandButton(
            GuiGraphics graphics,
            Bounds bounds,
            ResourceLocation icon,
            boolean enabled,
            boolean selected
    ) {
        boolean hovered = enabled && bounds.contains(guiMouseX(), guiMouseY()) && RTSCommandFacade.commandCursor();
        int fill = !enabled ? 0xAA181816
                : selected ? 0xCC554817
                : hovered ? 0xCC3A3934
                : 0xB824231F;
        int border = !enabled ? 0xFF4D4A43 : selected ? GOLD : (hovered ? 0xFF9B927F : 0xFF6F6544);
        graphics.fill(bounds.x1(), bounds.y1(), bounds.x2(), bounds.y2(), fill);
        drawBorder(graphics, bounds, border);

        int x = bounds.x1() + (bounds.width() - COMMAND_ICON_SIZE) / 2;
        int y = bounds.y1() + (bounds.height() - COMMAND_ICON_SIZE) / 2;
        graphics.blit(icon, x, y, 0, 0, COMMAND_ICON_SIZE, COMMAND_ICON_SIZE,
                COMMAND_ICON_SIZE, COMMAND_ICON_SIZE);
    }

    private static void renderSpriteCommandButton(
            GuiGraphics graphics,
            Bounds bounds,
            ResourceLocation texture,
            int row,
            int textureHeight,
            boolean enabled,
            boolean selected
    ) {
        boolean hovered = enabled && bounds.contains(guiMouseX(), guiMouseY()) && RTSCommandFacade.commandCursor();
        int fill = !enabled ? 0xAA181816
                : selected ? 0xCC554817
                : hovered ? 0xCC3A3934
                : 0xB824231F;
        int border = !enabled ? 0xFF4D4A43 : selected ? GOLD : (hovered ? 0xFF9B927F : 0xFF6F6544);
        graphics.fill(bounds.x1(), bounds.y1(), bounds.x2(), bounds.y2(), fill);
        drawBorder(graphics, bounds, border);
        int x = bounds.x1() + (bounds.width() - COMMAND_ICON_SIZE) / 2;
        int y = bounds.y1() + (bounds.height() - COMMAND_ICON_SIZE) / 2;
        drawNative32CellScaled(graphics, texture, x, y, row, textureHeight, COMMAND_ICON_SIZE);
    }

    private static void renderCommandTooltip(GuiGraphics graphics, String title, String description) {
        int width = Math.max(MC.font.width(title), MC.font.width(description)) + 10;
        int height = 26;
        int x = Math.max(4, Math.min(guiMouseX() + 8,
                virtualGuiWidth() - width - 4));
        int y = Math.max(4, guiMouseY() - height - 8);
        graphics.fill(x, y, x + width, y + height, 0xEE11110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        drawTooltipText(graphics, title, x + 5, y + 4, GOLD);
        drawTooltipText(graphics, description, x + 5, y + 14, TEXT);
    }

    private static void renderHotkeyTooltip(
            GuiGraphics graphics, net.minecraft.client.KeyMapping mapping, String description
    ) {
        String line = "<" + hotkey(mapping) + "> " + description;
        int width = MC.font.width(line) + 10;
        int height = 16;
        int x = Math.max(4, Math.min(guiMouseX() + 8, virtualGuiWidth() - width - 4));
        int y = Math.max(4, guiMouseY() - height - 8);
        graphics.fill(x, y, x + width, y + height, 0xEE11110F);
        drawBorder(graphics, new Bounds(x, y, x + width, y + height), 0xFF8F825C);
        drawTooltipText(graphics, line, x + 5, y + 4, TEXT);
    }

    /** Draw angle-bracketed key hints in yellow while retaining ordinary tooltip text color. */
    private static void drawTooltipText(GuiGraphics graphics, String text, int x, int y, int color) {
        if (text == null || text.isEmpty()) return;
        int cursor = 0;
        int drawX = x;
        while (cursor < text.length()) {
            int keyStart = text.indexOf('<', cursor);
            if (keyStart < 0) {
                graphics.drawString(MC.font, text.substring(cursor), drawX, y, color, false);
                return;
            }
            if (keyStart > cursor) {
                String ordinary = text.substring(cursor, keyStart);
                graphics.drawString(MC.font, ordinary, drawX, y, color, false);
                drawX += MC.font.width(ordinary);
            }
            int keyEnd = text.indexOf('>', keyStart + 1);
            if (keyEnd < 0) {
                graphics.drawString(MC.font, text.substring(keyStart), drawX, y, color, false);
                return;
            }
            String key = text.substring(keyStart, keyEnd + 1);
            graphics.drawString(MC.font, key, drawX, y, GOLD, false);
            drawX += MC.font.width(key);
            cursor = keyEnd + 1;
        }
    }

    private static String hotkey(net.minecraft.client.KeyMapping mapping) {
        return mapping == null ? "?" : mapping.getTranslatedKeyMessage().getString();
    }

    private static void renderSelectedLabel(GuiGraphics graphics, Layout layout) {
        String label = RTSCommandFacade.selectedGroupLabel();
        if (label == null || label.isBlank()) return;
        int x = layout.panelRight() - 8 - MC.font.width(label);
        int y = Math.max(3, layout.panelY() - 10);
        graphics.drawString(MC.font, label, x, y, GOLD, true);
    }

    private static void drawStatusCell(GuiGraphics graphics, int x, int y, int row) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float scale = MORALE_STATUS_RENDER_SIZE / 16.0F;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(CommanderGuiTextures.MORALE_STATUS, 0, 0, 0, row * 16, 16, 16, 16, 32);
        graphics.pose().popPose();
    }

    private static void renderFatigueBar(GuiGraphics graphics, int x, int y, int width, float fatigue) {
        float clamped = Math.max(0.0F, Math.min(100.0F, fatigue));
        graphics.fill(x, y, x + width, y + CARD_FATIGUE_HEIGHT, 0xFF1B1A17);
        int fill = Math.round(width * clamped / 100.0F);
        if (fill > 0) graphics.fill(x, y, x + fill, y + CARD_FATIGUE_HEIGHT, 0xFFE4B74A);
    }

    private static void renderMoraleBar(GuiGraphics graphics, int x, int y, int width, float morale) {
        float clamped = Math.max(0.0F, Math.min(100.0F, morale));
        blitScaled(graphics, CommanderGuiTextures.MORALE_BAR_BACKGROUND,
                x, y, width, CARD_MORALE_HEIGHT, 36, 3);
        int filled = Math.round(width * (clamped / 100.0F));
        if (filled > 0) {
            blitScaled(graphics, CommanderGuiTextures.MORALE_BAR_FILL,
                    x, y, filled, CARD_MORALE_HEIGHT, 36, 3);
        }
    }

    /** Draw one authored 32x32 sprite-sheet cell exactly 1:1. */
    private static void drawNative32Cell(
            GuiGraphics graphics,
            ResourceLocation texture,
            int x,
            int y,
            int row,
            int textureHeight
    ) {
        graphics.blit(texture, x, y, 0, row * CELL, CELL, CELL, CELL, textureHeight);
    }

    private static void drawNative32CellScaled(
            GuiGraphics graphics, ResourceLocation texture, int x, int y, int row, int textureHeight, int renderSize
    ) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float scale = renderSize / (float) CELL;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(texture, 0, 0, 0, row * CELL, CELL, CELL, CELL, textureHeight);
        graphics.pose().popPose();
    }

    private static void drawStandalone32Scaled(
            GuiGraphics graphics,
            ResourceLocation texture,
            int x,
            int y,
            int renderSize
    ) {
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        float scale = renderSize / (float) CELL;
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.blit(texture, 0, 0, 0, 0, CELL, CELL, CELL, CELL);
        graphics.pose().popPose();
    }

    private static void blitScaled(
            GuiGraphics graphics,
            ResourceLocation texture,
            int x,
            int y,
            int destWidth,
            int destHeight,
            int sourceWidth,
            int sourceHeight
    ) {
        if (destWidth <= 0 || destHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(destWidth / (float) sourceWidth, destHeight / (float) sourceHeight, 1.0F);
        graphics.blit(texture, 0, 0, 0, 0, sourceWidth, sourceHeight, sourceWidth, sourceHeight);
        graphics.pose().popPose();
    }

    private static void renderNavButton(GuiGraphics graphics, Bounds bounds, String text) {
        boolean hovered = bounds.contains(guiMouseX(), guiMouseY()) && RTSCommandFacade.commandCursor();
        ResourceLocation texture = hovered
                ? CommanderGuiTextures.NAV_BUTTON_HOVER
                : CommanderGuiTextures.NAV_BUTTON_IDLE;
        blitScaled(graphics, texture, bounds.x1(), bounds.y1(), bounds.width(), bounds.height(), 18, 25);
        int x = bounds.x1() + (bounds.width() - MC.font.width(text)) / 2;
        int y = bounds.y1() + (bounds.height() - 8) / 2;
        graphics.drawString(MC.font, text, x, y, TEXT, false);
    }

    private static List<CardHitbox> cardHitboxes(
            List<RTSCommandFacade.UnitCardView> groups,
            Layout layout
    ) {
        if (groups.isEmpty() || layout.cardsPerPage() <= 0) {
            return List.of();
        }
        int start = page * layout.cardsPerPage();
        int end = Math.min(groups.size(), start + layout.cardsPerPage());
        List<CardHitbox> result = new ArrayList<>(Math.max(0, end - start));
        for (int i = start; i < end; i++) {
            int local = i - start;
            int x = layout.cardsX() + local * (CARD_WIDTH + CARD_GAP);
            int y = layout.panelY() + 3;
            result.add(new CardHitbox(
                    new Bounds(x, y, x + CARD_WIDTH, y + CARD_HEIGHT),
                    groups.get(i)
            ));
        }
        return result;
    }

    private static void updateCardDrag(List<CardHitbox> hitboxes, int mouseX, int mouseY) {
        if (draggedCardId == null) return;
        int dx = mouseX - cardDragStartX;
        int dy = mouseY - cardDragStartY;
        if (!cardDragActive && dx * dx + dy * dy >= 16) cardDragActive = true;
        if (!cardDragActive || hitboxes.isEmpty()) return;
        CardHitbox nearest = null;
        int best = Integer.MAX_VALUE;
        for (CardHitbox hitbox : hitboxes) {
            int center = (hitbox.bounds().x1() + hitbox.bounds().x2()) / 2;
            int distance = Math.abs(mouseX - center);
            if (distance < best) {
                best = distance;
                nearest = hitbox;
            }
        }
        if (nearest != null) {
            dragTargetCardId = nearest.view().groupId();
            dragAfterTarget = mouseX > (nearest.bounds().x1() + nearest.bounds().x2()) / 2;
        }
    }

    private static void renderCardDropIndicator(GuiGraphics graphics, List<CardHitbox> hitboxes) {
        if (!cardDragActive || dragTargetCardId == null) return;
        for (CardHitbox hitbox : hitboxes) {
            if (!dragTargetCardId.equals(hitbox.view().groupId())) continue;
            int x = dragAfterTarget ? hitbox.bounds().x2() + 1 : hitbox.bounds().x1() - 2;
            graphics.fill(x, hitbox.bounds().y1() - 2, x + 2, hitbox.bounds().y2() + 2, 0xFF7DB7FF);
            return;
        }
    }

    private static void clearCardDrag() {
        draggedCardId = null;
        dragTargetCardId = null;
        cardDragActive = false;
        dragAfterTarget = false;
    }

    private static Layout currentLayout() {
        int count = RTSCommandFacade.unitCards().size();
        Layout built = buildLayout(count, false);
        lastLayout = built;
        page = Math.max(0, Math.min(page, Math.max(0, built.pageCount() - 1)));
        return built;
    }

    private static Layout buildLayout(int groupCount, boolean chatMode) {
        int width = virtualGuiWidth();
        int height = virtualGuiHeight();
        int panelX = MARGIN;
        int panelRight = Math.max(panelX + 360, width - MARGIN);
        int chatLift = 0;
        int panelY = Math.max(MARGIN, height - PANEL_HEIGHT - MARGIN - chatLift);
        int panelBottom = height - MARGIN - chatLift;

        int panelWidth = panelRight - panelX;
        int cardsX = panelX + 8;
        int cardsRight = panelRight - 8;
        int cardsArea = Math.max(CARD_WIDTH, cardsRight - cardsX);

        int withoutNav = Math.max(1, cardsArea / (CARD_WIDTH + CARD_GAP));
        boolean needsPaging = groupCount > withoutNav;
        int navSpace = needsPaging ? NAV_WIDTH * 2 + CARD_GAP * 2 + 2 : 0;
        int cardsAvailable = Math.max(CARD_WIDTH, cardsArea - navSpace);
        int cardsPerPage = Math.max(1, cardsAvailable / (CARD_WIDTH + CARD_GAP));
        int pageCount = Math.max(1, (groupCount + cardsPerPage - 1) / cardsPerPage);

        int navBaseX = cardsRight - (NAV_WIDTH * 2 + CARD_GAP);
        int navY1 = panelY + 34;
        int navY2 = navY1 + 25;
        Bounds prev = new Bounds(navBaseX, navY1, navBaseX + NAV_WIDTH, navY2);
        Bounds next = new Bounds(navBaseX + NAV_WIDTH + CARD_GAP, navY1,
                navBaseX + NAV_WIDTH * 2 + CARD_GAP, navY2);

        boolean showMount = RTSCommandFacade.selectedHasCavalryMajority();
        boolean showFire = RTSCommandFacade.selectedHasRangedWeapons();
        boolean showSkirmish = RTSCommandFacade.selectedHasRangedMajority();
        boolean showSpecial = RTSCommandFacade.selectedSpecializedFormation() != null;
        int commandCount = 7 + (showMount ? 1 : 0) + (showSpecial ? 1 : 0) + (showFire ? 1 : 0) + (showSkirmish ? 1 : 0);
        int totalButtons = COMMAND_BUTTON_SIZE * commandCount + COMMAND_BUTTON_GAP * (commandCount - 1);
        int buttonX = panelX + Math.max(8, (panelWidth - totalButtons) / 2);
        int buttonY1 = panelBottom - COMMAND_BAR_HEIGHT + 2;
        int buttonY2 = buttonY1 + COMMAND_BUTTON_SIZE;

        Bounds pace = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds formation = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds selectionGroup = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds halt = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds mount = new Bounds(0, 0, 0, 0);
        if (showMount) {
            mount = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
            buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        }
        Bounds looseSpacing = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds fireControl = new Bounds(0, 0, 0, 0);
        if (showFire) {
            fireControl = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
            buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        }
        Bounds skirmish = new Bounds(0, 0, 0, 0);
        if (showSkirmish) {
            skirmish = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
            buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        }
        Bounds bodyguard = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds bodyguardFollow = new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2);
        buttonX += COMMAND_BUTTON_SIZE + COMMAND_BUTTON_GAP;
        Bounds cavalryWedge = showSpecial
                ? new Bounds(buttonX, buttonY1, buttonX + COMMAND_BUTTON_SIZE, buttonY2)
                : new Bounds(0, 0, 0, 0);

        return new Layout(
                panelX, panelY, panelRight, panelBottom,
                0, 0,
                cardsX, cardsRight - navSpace,
                cardsPerPage, pageCount,
                prev, next, pace, formation, selectionGroup, halt, mount,
                looseSpacing, fireControl, skirmish, bodyguard, bodyguardFollow, cavalryWedge
        );
    }


    private static void renderItemButton(GuiGraphics graphics, Bounds bounds, net.minecraft.world.item.Item item, boolean active) {
        graphics.fill(bounds.x1(), bounds.y1(), bounds.x2(), bounds.y2(), active ? 0xCC554817 : 0xB824231F);
        drawBorder(graphics, bounds, active ? GOLD : 0xFF6F6544);
        graphics.renderItem(new net.minecraft.world.item.ItemStack(item), bounds.x1() + 1, bounds.y1() + 1);
    }

    private static Bounds commandBarBounds(Layout layout) {
        return new Bounds(
                layout.panelX() + 4,
                layout.panelBottom() - COMMAND_BAR_HEIGHT,
                layout.panelRight() - 4,
                layout.panelBottom()
        );
    }

    /** Screen-GUI pixels reserved at the bottom while Commander mode is active. */
    public static int reservedChatPixels() {
        return Math.max(24, (int) Math.ceil((PANEL_HEIGHT + MARGIN + 4) * commanderScale()));
    }

    private static int guiMouseX() {
        double normal = MC.mouseHandler.xpos() * MC.getWindow().getGuiScaledWidth()
                / Math.max(1.0D, MC.getWindow().getScreenWidth());
        return (int) Math.floor(normal / commanderScale());
    }

    private static int guiMouseY() {
        double normal = MC.mouseHandler.ypos() * MC.getWindow().getGuiScaledHeight()
                / Math.max(1.0D, MC.getWindow().getScreenHeight());
        return (int) Math.floor(normal / commanderScale());
    }

    private static float commanderScale() {
        double guiScale = MC.getWindow().getGuiScale();
        return guiScale > 2.0D ? (float) (2.0D / guiScale) : 1.0F;
    }

    private static int virtualGuiWidth() {
        return Math.max(1, (int) Math.floor(MC.getWindow().getGuiScaledWidth() / commanderScale()));
    }

    private static int virtualGuiHeight() {
        return Math.max(1, (int) Math.floor(MC.getWindow().getGuiScaledHeight() / commanderScale()));
    }

    private static String oneDecimal(float value) {
        return String.format(java.util.Locale.ROOT, "%.1f", value);
    }

    private static void drawTrimmed(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color) {
        if (text == null || maxWidth <= 0) {
            return;
        }
        String shown = MC.font.width(text) <= maxWidth
                ? text
                : MC.font.plainSubstrByWidth(text, Math.max(0, maxWidth - MC.font.width("..."))) + "...";
        graphics.drawString(MC.font, shown, x, y, color, false);
    }

    private static void drawCenteredTrimmed(GuiGraphics graphics, String text, int x, int y, int maxWidth, int color) {
        if (text == null || maxWidth <= 0) {
            return;
        }
        String shown = MC.font.width(text) <= maxWidth
                ? text
                : MC.font.plainSubstrByWidth(text, Math.max(0, maxWidth - MC.font.width("..."))) + "...";
        int tx = x + (maxWidth - MC.font.width(shown)) / 2;
        graphics.drawString(MC.font, shown, tx, y, color, false);
    }

    private static void drawBorder(GuiGraphics graphics, Bounds b, int color) {
        graphics.fill(b.x1(), b.y1(), b.x2(), b.y1() + 1, color);
        graphics.fill(b.x1(), b.y2() - 1, b.x2(), b.y2(), color);
        graphics.fill(b.x1(), b.y1(), b.x1() + 1, b.y2(), color);
        graphics.fill(b.x2() - 1, b.y1(), b.x2(), b.y2(), color);
    }

    private static void recordUi(String id, Bounds bounds) {
        CommanderUiRegistry.record(id, bounds.x1(), bounds.y1(), bounds.width(), bounds.height());
    }

    private record CardHitbox(Bounds bounds, RTSCommandFacade.UnitCardView view) {
    }

    private record ArmyPresetHitbox(Bounds bounds, ArmyPreset preset) {
    }

    private record BannerHitbox(Bounds bounds, boolean enemy, java.util.UUID groupId, int representativeEntityId) {
    }

    private record Bounds(int x1, int y1, int x2, int y2) {
        boolean contains(int x, int y) {
            return x >= x1 && x < x2 && y >= y1 && y < y2;
        }

        int width() {
            return x2 - x1;
        }

        int height() {
            return y2 - y1;
        }
    }

    private record Layout(
            int panelX,
            int panelY,
            int panelRight,
            int panelBottom,
            int infoWidth,
            int commandWidth,
            int cardsX,
            int cardsRight,
            int cardsPerPage,
            int pageCount,
            Bounds prevButton,
            Bounds nextButton,
            Bounds paceButton,
            Bounds formationButton,
            Bounds selectionGroupButton,
            Bounds haltButton,
            Bounds mountButton,
            Bounds looseSpacingButton,
            Bounds fireControlButton,
            Bounds skirmishButton,
            Bounds bodyguardButton,
            Bounds bodyguardFollowButton,
            Bounds cavalryWedgeButton
    ) {
        private static final Layout EMPTY = new Layout(0, 0, 0, 0, 0, 0, 0, 0, 1, 1,
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0),
                new Bounds(0, 0, 0, 0), new Bounds(0, 0, 0, 0));

        boolean contains(int x, int y) {
            return x >= panelX && x < panelRight && y >= panelY && y < panelBottom;
        }
    }
}
