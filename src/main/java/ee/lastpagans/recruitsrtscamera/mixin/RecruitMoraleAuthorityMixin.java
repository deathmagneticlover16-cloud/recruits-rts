package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.battle.MoraleAuthority;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Single morale authority for RTS-managed recruits. Villager Recruits 1.15.2 raises morale from
 * several native paths (satiety in updateMorale +2, RecruitEatGoal, RestGoal +0.0025/tick,
 * killedEntity +1, doHurtTarget +0.25, checkLevel +5). Those would act as a perpetual morale
 * battery during and after battle. Every native increase is refused here for owned recruits in
 * a regiment (or routing); RTS's own writes go through {@link MoraleAuthority#write}.
 */
@Mixin(value = AbstractRecruitEntity.class, remap = false)
public abstract class RecruitMoraleAuthorityMixin {
    @Inject(method = "setMoral", at = @At("HEAD"), cancellable = true)
    private void rts$singleMoraleAuthority(float value, CallbackInfo ci) {
        if (MoraleAuthority.blocksNative((AbstractRecruitEntity) (Object) this, value)) ci.cancel();
    }
}
