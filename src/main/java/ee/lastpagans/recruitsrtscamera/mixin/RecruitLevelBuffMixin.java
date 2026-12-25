package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Villager Recruits grants permanent attribute buffs on every level-up (health, attack,
 * knockback, speed). RTS replaces automatic XP-to-stat progression with officer-led training,
 * so the native buffs are no longer applied. Experience and levels themselves are untouched;
 * existing level buffs are removed once when a soldier's legacy XP is migrated to training
 * (see SoldierTrainingStore).
 */
@Mixin(value = AbstractRecruitEntity.class, remap = false)
public abstract class RecruitLevelBuffMixin {
    @Inject(method = "addLevelBuffs", at = @At("HEAD"), cancellable = true)
    private void rts$noLevelBuffs(CallbackInfo ci) {
        ci.cancel();
    }

    @Inject(method = "addLevelBuffsForLevel", at = @At("HEAD"), cancellable = true)
    private void rts$noLevelBuffsForLevel(int level, CallbackInfo ci) {
        ci.cancel();
    }
}
