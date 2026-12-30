package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * No white "poof" when a soldier's body is removed. Vanilla sends entity event 60 at the end
 * of the death animation and every client turns it into a burst of white smoke; on a
 * battlefield that is a cloud per casualty. Only recruits (every recruit type) are affected.
 */
@Mixin(LivingEntity.class)
public abstract class RecruitDeathPoofMixin {
    private static final byte DEATH_POOF_EVENT = 60;

    @Inject(method = "handleEntityEvent", at = @At("HEAD"), cancellable = true)
    private void rts$noRecruitDeathPoof(byte id, CallbackInfo ci) {
        if (id == DEATH_POOF_EVENT && (Object) this instanceof AbstractRecruitEntity) ci.cancel();
    }
}
