package ee.lastpagans.recruitsrtscamera.mixin;

import ee.lastpagans.recruitsrtscamera.client.CinematicLivingWindAudio;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Optional, non-cumulative hook into LivingWind's own freshly calculated gain. */
@Pseudo
@Mixin(targets = "com.macatmovie.livingwind.client.WindSoundInstance", remap = false)
public abstract class LivingWindGainMixin {
    @Shadow private float requestedGain;
    @Shadow private float smoothedGain;
    @Shadow private int ageTicks;

    @Inject(method = "setGain(F)V", at = @At("RETURN"), require = 0)
    private void recruitsRts$amplifyFieldCameraWind(float originalGain, CallbackInfo ci) {
        requestedGain = CinematicLivingWindAudio.amplify(requestedGain);
        // LivingWind primes a brand-new clip before its first tick. Update that prime as
        // well so sounds introduced by a weather/biome crossfade inherit the live gain.
        if (ageTicks == 0) smoothedGain = requestedGain;
    }
}
