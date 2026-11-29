package ee.lastpagans.recruitsrtscamera.mixin;

import com.mojang.blaze3d.shaders.Uniform;
import ee.lastpagans.recruitsrtscamera.client.CinematicFieldCamera;
import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Uploads camera-relative foliage fade values to the two vanilla cutout shaders. */
@Mixin(ShaderInstance.class)
public abstract class CinematicFoliageShaderMixin {
    @Inject(method = "apply", at = @At("HEAD"))
    private void recruitsRts$configureFoliageFade(CallbackInfo ci) {
        ShaderInstance shader = (ShaderInstance) (Object) this;
        String name = shader.getName();
        if (!(name.endsWith("rendertype_cutout") || name.endsWith("rendertype_cutout_mipped"))) return;
        Uniform strength = shader.getUniform("RtsFoliageStrength");
        Uniform clear = shader.getUniform("RtsFoliageClear");
        Uniform fade = shader.getUniform("RtsFoliageFade");
        if (strength == null || clear == null || fade == null) return;
        float clearDistance = RTSClientConfig.FIELD_CAMERA_FOLIAGE_CLEAR_DISTANCE.get().floatValue();
        strength.set((float) CinematicFieldCamera.renderProgress());
        clear.set(clearDistance);
        fade.set(Math.max(clearDistance + 0.01F,
                RTSClientConfig.FIELD_CAMERA_FOLIAGE_FADE_DISTANCE.get().floatValue()));
    }
}
