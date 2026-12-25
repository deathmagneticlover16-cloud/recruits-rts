package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.RecruitEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Villager Recruits 1.15.2 drains 0.1 morale from every same-owner recruit within 64 blocks for
 * each owned recruit death. RTS already turns a regiment's own casualties into one grouped,
 * Resolve-scaled casualty shock (BattleMechanicsManager), so keeping the native drain as well
 * would count every death twice. The native handler is skipped for recruits; native morale
 * remains the per-soldier value RTS writes to.
 */
@Mixin(value = RecruitEvents.class, remap = false)
public abstract class RecruitDeathMoraleMixin {
    @Inject(method = "onRecruitDeath", at = @At("HEAD"), cancellable = true)
    private void rts$noDuplicateDrain(LivingDeathEvent event, CallbackInfo ci) {
        if (event.getEntity() instanceof AbstractRecruitEntity) ci.cancel();
    }
}
