package ee.lastpagans.recruitsrtscamera.mixin;

import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Ye Olde Boomstick's own muzzle smoke is switched off while this mod is installed: the RTS
 * black-powder system already puts a merged, wind-driven cloud on every musket ball, and two
 * smoke systems on one volley double the particle load. Only the smoke particle is dropped;
 * the muzzle sparks still fire. Applies only when Boomstick is present.
 */
@Pseudo
@Mixin(targets = "com.deathmagneticlover16.boomstick.SmokeEffects", remap = false)
public abstract class BoomstickSmokeMixin {
    private static final ResourceLocation BOOMSTICK_SMOKE =
            new ResourceLocation("ye_olde_boomstick", "musket_smoke");

    @Redirect(method = "spawn", require = 0, remap = false, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;m_8767_(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I",
            remap = false))
    private static int rts$dropBoomstickSmoke(ServerLevel level, ParticleOptions particle, double x, double y,
                                              double z, int count, double dx, double dy, double dz, double speed) {
        if (BOOMSTICK_SMOKE.equals(BuiltInRegistries.PARTICLE_TYPE.getKey(particle.getType()))) return 0;
        return level.sendParticles(particle, x, y, z, count, dx, dy, dz, speed);
    }
}
