package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.RTSOutlineRegistry;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Colour of the vanilla outline for entities RTS currently outlines (selection or inspection),
 * resolved from the same {@link RTSOutlineRegistry} answer that forces the outline pass. Only a
 * client-side return value changes: scoreboard teams, allied status, banners and faction colours
 * are never modified, and every other entity keeps its normal team colour.
 */
@Mixin(Entity.class)
public abstract class EntityTeamColorMixin {
    @Inject(method = "getTeamColor", at = @At("HEAD"), cancellable = true)
    private void recruitsRtsCamera$selectedOutlineColor(CallbackInfoReturnable<Integer> cir) {
        Entity self = (Entity) (Object) this;
        if (!self.level().isClientSide) return;
        int colour = RTSOutlineRegistry.outlineColor(self.getUUID());
        if (colour != RTSOutlineRegistry.NONE) cir.setReturnValue(colour);
    }
}
