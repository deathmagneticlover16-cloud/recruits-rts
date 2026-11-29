package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.CinematicFieldCamera;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public abstract class CinematicFovMixin {
    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void recruitsRts$adjustFieldCameraFov(Camera camera, float partialTick, boolean useFovSetting,
                                                   CallbackInfoReturnable<Double> cir) {
        cir.setReturnValue(Math.max(1.0D, Math.min(179.0D,
                cir.getReturnValue() + CinematicFieldCamera.fovAdjustment())));
    }
}
