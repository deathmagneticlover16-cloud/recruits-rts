package ee.lastpagans.recruitsrtscamera.mixin;

import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/** The screen's input listener list, so the subtype picker can take input priority while open. */
@Mixin(Screen.class)
public interface ScreenChildrenAccess {
    @Accessor("children")
    List<GuiEventListener> recruitsRts$children();
}
