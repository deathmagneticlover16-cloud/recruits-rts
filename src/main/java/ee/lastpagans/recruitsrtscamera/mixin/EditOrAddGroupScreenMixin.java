package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.client.gui.group.EditOrAddGroupScreen;
import com.talhanation.recruits.client.gui.group.RecruitsGroupListScreen;
import com.talhanation.recruits.world.RecruitsGroup;
import ee.lastpagans.recruitsrtscamera.client.ClientGroupSubtypes;
import ee.lastpagans.recruitsrtscamera.client.group.SubtypePicker;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.network.SetGroupSubtypePacket;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.client.gui.widget.ExtendedButton;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * Extends the native Recruits "Add New Group" / "Edit Group" editor with exactly one new
 * full-width row, "Subtype: ...", directly under "Assign Nearby Recruits" and above the native
 * Add/Save and Cancel buttons. The native panel grows by one row (20 px + the native 5 px gap);
 * the bottom buttons and the bottom of the native background move down; everything else is the
 * native screen, unchanged. The selection is a local draft committed only by the native Add or
 * Save action; Cancel discards it. The server decides; the row shows the server's state.
 */
@Mixin(value = EditOrAddGroupScreen.class, remap = false)
public abstract class EditOrAddGroupScreenMixin extends Screen {
    @Unique private static final int RTS$ROW = 25;
    @Unique private static final int RTS$NATIVE_BOTTOM_ROW = 135;

    @Shadow private int leftPos;
    @Shadow private int topPos;
    @Shadow private int imageWidth;
    @Shadow private int imageHeight;
    @Shadow @Final private RecruitsGroup groupToEdit;
    @Shadow private EditBox groupNameField;
    @Shadow @Final private static ResourceLocation RESOURCE_LOCATION;

    @Unique private String rts$draft;
    @Unique private Button rts$button;
    @Unique private SubtypePicker rts$picker;
    @Unique private RecruitsGroup rts$created;

    protected EditOrAddGroupScreenMixin(Component title) {
        super(title);
    }

    @Inject(method = "<init>(Lcom/talhanation/recruits/client/gui/group/RecruitsGroupListScreen;)V", at = @At("TAIL"))
    private void rts$growAdd(RecruitsGroupListScreen parent, CallbackInfo ci) {
        imageHeight += RTS$ROW;
    }

    @Inject(method = "<init>(Lcom/talhanation/recruits/client/gui/group/RecruitsGroupListScreen;Lcom/talhanation/recruits/world/RecruitsGroup;)V",
            at = @At("TAIL"))
    private void rts$growEdit(RecruitsGroupListScreen parent, RecruitsGroup group, CallbackInfo ci) {
        imageHeight += RTS$ROW;
    }

    /** setWidgets clears and rebuilds every widget (also on resize), so this never duplicates. */
    @Inject(method = "setWidgets", at = @At("TAIL"))
    private void rts$addSubtypeRow(CallbackInfo ci) {
        int nativeBottom = topPos + RTS$NATIVE_BOTTOM_ROW;
        for (GuiEventListener child : List.copyOf(children())) {
            if (child instanceof AbstractWidget widget && widget.getY() == nativeBottom && widget.getHeight() == 20
                    && widget.getX() >= leftPos && widget.getX() < leftPos + imageWidth) {
                widget.setY(nativeBottom + RTS$ROW);
            }
        }
        if (rts$draft == null) rts$draft = rts$currentId();
        rts$button = new ExtendedButton(leftPos + 7, nativeBottom, 180, 20, rts$label(), button -> rts$openPicker());
        rts$refreshButton();
        addRenderableWidget(rts$button);
        rts$picker = new SubtypePicker(id -> {
            rts$draft = id;
            rts$refreshButton();
        });
        // First in the input list: while open it receives clicks and scrolling before anything else.
        ((ScreenChildrenAccess) this).recruitsRts$children().add(0, rts$picker);
    }

    @Unique
    private void rts$openPicker() {
        if (rts$picker == null || rts$button == null || !rts$button.active) return;
        rts$picker.open(rts$button.getX(), rts$button.getY(), rts$button.getWidth(), rts$button.getHeight(),
                width, height, rts$draft);
    }

    /** The server's current subtype id for the edited group; "auto" for a new group. */
    @Unique
    private String rts$currentId() {
        if (groupToEdit == null) return RegimentSubtype.AUTO_ID;
        ClientGroupSubtypes.View view = ClientGroupSubtypes.get(groupToEdit.getUUID());
        if (view == null || view.state() != SubtypeRules.State.TYPED || view.subtype() == null) return RegimentSubtype.AUTO_ID;
        return view.subtype().id();
    }

    @Unique
    private Component rts$label() {
        if (groupToEdit != null) {
            ClientGroupSubtypes.View view = ClientGroupSubtypes.get(groupToEdit.getUUID());
            if (view != null && view.state().legacy()) return Component.literal("Subtype: " + view.label());
        }
        RegimentSubtype subtype = RegimentSubtype.byId(rts$draft);
        return Component.literal("Subtype: " + (subtype == null ? "Auto" : subtype.label()));
    }

    @Unique
    private void rts$refreshButton() {
        if (rts$button == null) return;
        rts$button.setMessage(rts$label());
        if (groupToEdit == null) {
            rts$button.active = true;
            rts$button.setTooltip(Tooltip.create(Component.literal(
                    "Auto: the first soldier who joins sets the regiment's type. Or choose one now.")));
            return;
        }
        ClientGroupSubtypes.View view = ClientGroupSubtypes.get(groupToEdit.getUUID());
        if (view == null) {
            rts$button.active = false;
            rts$button.setTooltip(Tooltip.create(Component.literal("Waiting for the server...")));
        } else if (view.state().legacy()) {
            rts$button.active = view.changeable();
            rts$button.setTooltip(Tooltip.create(Component.literal(
                    (view.state() == SubtypeRules.State.LEGACY_CONFLICT ? "Mixed regiment from an older save" : "Not all soldiers verified yet")
                            + (view.detail().isEmpty() ? "" : ": " + view.detail())
                            + ". Use Split or move soldiers into single-type regiments; it resolves on its own.")));
        } else if (!view.changeable()) {
            rts$button.active = false;
            rts$button.setTooltip(Tooltip.create(Component.literal(
                    view.label() + ". The regiment must be empty before its subtype can be changed.")));
        } else {
            rts$button.active = true;
            rts$button.setTooltip(Tooltip.create(Component.literal(view.label() + ". The regiment is empty: choose a new subtype or Auto.")));
        }
    }

    @Inject(method = "renderBackground(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("HEAD"), cancellable = true)
    private void rts$tallerBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        // The native 195x160 panel texture, split at its uniform middle: top half, one row of
        // interior, bottom half (border and shadow intact). No new texture.
        int nativeHeight = imageHeight - RTS$ROW;
        int half = nativeHeight / 2;
        graphics.setColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.blit(RESOURCE_LOCATION, leftPos, topPos, 0, 0, imageWidth, half);
        graphics.blit(RESOURCE_LOCATION, leftPos, topPos + half, 0, 8, imageWidth, RTS$ROW);
        graphics.blit(RESOURCE_LOCATION, leftPos, topPos + half + RTS$ROW, 0, half, imageWidth, nativeHeight - half);
        ci.cancel();
    }

    @Inject(method = "m_88315_(Lnet/minecraft/client/gui/GuiGraphics;IIF)V", at = @At("TAIL"))
    private void rts$renderPicker(GuiGraphics graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (rts$picker != null) rts$picker.renderOnTop(graphics, mouseX, mouseY);
    }

    @Inject(method = "m_6375_(DDI)Z", at = @At("HEAD"), cancellable = true)
    private void rts$pickerFirst(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (rts$picker != null && rts$picker.isOpen()) cir.setReturnValue(rts$picker.mouseClicked(x, y, button));
    }

    @Inject(method = "m_86600_()V", at = @At("TAIL"))
    private void rts$tick(CallbackInfo ci) {
        // The server's state can arrive while the editor is open (e.g. the last soldier left).
        if (rts$button != null && groupToEdit != null) rts$refreshButton();
    }

    @ModifyArg(method = "addGroup", at = @At(value = "INVOKE",
            target = "Lcom/talhanation/recruits/network/MessageUpdateGroup;<init>(Lcom/talhanation/recruits/world/RecruitsGroup;)V"))
    private RecruitsGroup rts$captureCreated(RecruitsGroup group) {
        rts$created = group;
        return group;
    }

    /** Native Add committed the group: commit the chosen subtype with it (Auto needs nothing). */
    @Inject(method = "addGroup", at = @At("TAIL"))
    private void rts$commitCreate(CallbackInfo ci) {
        RecruitsGroup created = rts$created;
        rts$created = null;
        if (created == null || rts$draft == null || RegimentSubtype.AUTO_ID.equals(rts$draft)) return;
        RTSCameraNetwork.CHANNEL.sendToServer(new SetGroupSubtypePacket(created.getUUID(), rts$draft, true));
    }

    /** Native Save: apply a changed subtype at the same confirmation boundary. */
    @Inject(method = "editGroup", at = @At("HEAD"))
    private void rts$commitEdit(CallbackInfo ci) {
        if (groupToEdit == null || rts$draft == null || rts$button == null || !rts$button.active) return;
        // Native Save does nothing with an empty name; neither does the subtype.
        if (groupNameField == null || groupNameField.getValue().isEmpty()) return;
        if (rts$draft.equals(rts$currentId())) {
            ClientGroupSubtypes.View view = ClientGroupSubtypes.get(groupToEdit.getUUID());
            if (view == null || !view.state().legacy()) return;
        }
        RTSCameraNetwork.CHANNEL.sendToServer(new SetGroupSubtypePacket(groupToEdit.getUUID(), rts$draft, false));
    }
}
