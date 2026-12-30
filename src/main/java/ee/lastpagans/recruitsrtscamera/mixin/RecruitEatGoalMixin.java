package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.ai.RecruitEatGoal;
import ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No eating in battle. Native Recruits eats to heal whenever a soldier has no target, so men
 * under archer fire (or in a rear rank) swapped their shield for food and died. A meal is not
 * started while the soldier is in danger, and a meal in progress is interrupted when danger
 * arrives: the native stop() returns the remaining food to its slot and the shield to the off
 * hand. canUse still runs first, so native hunger and morale bookkeeping is unchanged.
 */
@Mixin(value = RecruitEatGoal.class, remap = false)
public abstract class RecruitEatGoalMixin {
    @Shadow(remap = false) public AbstractRecruitEntity recruit;

    @Inject(method = "m_8036_()Z", at = @At("RETURN"), cancellable = true, remap = false)
    private void rts$noMealInBattle(CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && BattleMechanicsManager.inDanger(recruit)) result.setReturnValue(false);
    }

    @Inject(method = "m_8045_()Z", at = @At("HEAD"), cancellable = true, remap = false)
    private void rts$interruptMealInBattle(CallbackInfoReturnable<Boolean> result) {
        if (BattleMechanicsManager.inDanger(recruit)) result.setReturnValue(false);
    }
}
