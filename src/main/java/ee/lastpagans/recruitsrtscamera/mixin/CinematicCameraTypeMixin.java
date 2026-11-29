package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.CinematicFieldCamera;
import net.minecraft.client.CameraType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Makes every vanilla/modded perspective check see the established third-person path. */
@Mixin(CameraType.class)
public abstract class CinematicCameraTypeMixin {
    @Inject(method = "isFirstPerson", at = @At("HEAD"), cancellable = true)
    private void recruitsRts$useThirdPersonRendering(CallbackInfoReturnable<Boolean> cir) {
        if (CinematicFieldCamera.usesThirdPersonRendering()) cir.setReturnValue(false);
    }
}
