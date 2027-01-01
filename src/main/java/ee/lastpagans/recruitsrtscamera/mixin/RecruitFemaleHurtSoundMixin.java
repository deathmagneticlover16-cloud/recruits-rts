package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.female.FemaleRecruits;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Female recruits use Wildfire's female hurt sound (shield blocks keep the native block sound). */
@Mixin(value = AbstractRecruitEntity.class, remap = false)
public abstract class RecruitFemaleHurtSoundMixin {
    // Recruits ships this vanilla override under its production SRG name.
    @Inject(method = "m_7975_(Lnet/minecraft/world/damagesource/DamageSource;)Lnet/minecraft/sounds/SoundEvent;",
            at = @At("HEAD"), cancellable = true, remap = false)
    private void recruitsRts$femaleHurtSound(DamageSource source, CallbackInfoReturnable<SoundEvent> result) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.isBlocking() || looksLikeVillager()) return;
        SoundEvent female = FemaleRecruits.hurtSound(self);
        if (female != null) result.setReturnValue(female);
    }

    private static boolean looksLikeVillager() {
        try {
            return com.talhanation.recruits.config.RecruitsClientConfig.RecruitsLookLikeVillagers.get();
        } catch (Throwable notAvailable) {
            return false;
        }
    }
}
