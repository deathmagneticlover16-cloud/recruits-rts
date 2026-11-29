package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/** Small, low-opacity and long-lived ground haze produced by shared volley regions. */
public final class BattlefieldHazeParticle extends TextureSheetParticle {
    private static int active;
    private final float peakAlpha;
    private boolean counted = true;

    private BattlefieldHazeParticle(ClientLevel level, double x, double y, double z,
                                    double xSpeed, double ySpeed, double zSpeed, SpriteSet sprites) {
        super(level, x, y, z, xSpeed, ySpeed, zSpeed);
        active++;
        this.xd = xSpeed;
        this.yd = ySpeed + random.nextDouble() * 0.00035D;
        this.zd = zSpeed;
        this.lifetime = Math.max(40, (int) Math.round(
                RTSClientConfig.BATTLEFIELD_SMOKE_LIFETIME_SECONDS.get() * 20.0D
                        * (0.82D + random.nextDouble() * 0.36D)));
        this.quadSize = 0.65F + random.nextFloat() * 0.75F;
        this.peakAlpha = RTSClientConfig.BATTLEFIELD_SMOKE_OPACITY.get().floatValue()
                * (0.78F + random.nextFloat() * 0.35F);
        this.alpha = 0.0F;
        float shade = 0.78F + random.nextFloat() * 0.13F;
        setColor(shade, shade, shade);
        this.friction = 0.998F;
        this.hasPhysics = false;
        int tier = Mth.clamp(RTSClientConfig.BLACK_POWDER_SMOKE_RESOLUTION.get().spriteTier(), 0, 3);
        setSprite(sprites.get(tier, 3));
    }

    @Override
    public void tick() {
        super.tick();
        float progress = age / (float) lifetime;
        alpha = peakAlpha * Mth.clamp(Math.min(progress / 0.12F,
                (1.0F - progress) / 0.32F), 0.0F, 1.0F);
        quadSize *= 1.00045F;
        yd *= 0.996D;
    }

    @Override
    public void remove() {
        if (counted) {
            counted = false;
            active = Math.max(0, active - 1);
        }
        super.remove();
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    static int activeCount() { return active; }
    static void resetCounter() { active = 0; }

    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z,
                                       double xSpeed, double ySpeed, double zSpeed) {
            if (active >= RTSClientConfig.BATTLEFIELD_SMOKE_PARTICLE_LIMIT.get()) return null;
            return new BattlefieldHazeParticle(level, x, y, z, xSpeed, ySpeed, zSpeed, sprites);
        }
    }
}
