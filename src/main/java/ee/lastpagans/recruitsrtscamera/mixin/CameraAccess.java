package ee.lastpagans.recruitsrtscamera.mixin;

import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Client-only camera transform bridge; it never mutates the observed entity. */
@Mixin(Camera.class)
public interface CameraAccess {
    @Invoker("setPosition")
    void recruitsRts$setPosition(double x, double y, double z);

    @Invoker("setRotation")
    void recruitsRts$setRotation(float yaw, float pitch);
}
