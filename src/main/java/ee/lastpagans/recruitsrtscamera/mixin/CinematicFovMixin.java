package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.CinematicFieldCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class CinematicFovMixin {
    @Inject(method = "renderItemInHand", at = @At("HEAD"), cancellable = true, require = 0)
    private void recruitsRts$suppressFirstPersonHands(CallbackInfo ci) {
        if (CinematicFieldCamera.usesThirdPersonRendering()) ci.cancel();
    }

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void recruitsRts$adjustFieldCameraFov(Camera camera, float partialTick, boolean useFovSetting,
                                                   CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(Math.max(1.0D, Math.min(179.0D,
                cir.getReturnValue() + CinematicFieldCamera.fovAdjustment())));
    }
}
