package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.CinematicLivingWindAudio;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Optional, non-cumulative hook into LivingWind's own freshly calculated gain. */
@Pseudo
@Mixin(targets = "com.macatmovie.livingwind.client.WindSoundInstance", remap = false)
public abstract class LivingWindGainMixin {
    @ModifyVariable(method = "setGain(F)V", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private float recruitsRts$amplifyFieldCameraWind(float originalGain) {
        return CinematicLivingWindAudio.amplify(originalGain);
    }
}
