package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.world.RecruitsGroup;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hiring into a group: an incompatible recruit is still hired, but into no group (he is
 * never half-assigned to a regiment that refused him).
 */
@Mixin(value = AbstractRecruitEntity.class, remap = false)
public abstract class RecruitHireSubtypeMixin {
    /** Feedback only; the decision itself is {@link #rts$checkGroup}. */
    @Inject(method = "hire", at = @At("HEAD"))
    private void rts$explain(Player player, RecruitsGroup group, boolean message, CallbackInfoReturnable<Boolean> cir) {
        RegimentSubtypes.Check check = rts$check(group);
        if (check != null && !check.accepted()) RegimentSubtypes.tell(player, check.reason() + " (hired without a regiment)");
    }

    @ModifyVariable(method = "hire", at = @At("HEAD"), argsOnly = true)
    private RecruitsGroup rts$checkGroup(RecruitsGroup group) {
        RegimentSubtypes.Check check = rts$check(group);
        return check == null || check.accepted() ? group : null;
    }

    @Unique
    private RegimentSubtypes.Check rts$check(RecruitsGroup group) {
        AbstractRecruitEntity self = (AbstractRecruitEntity) (Object) this;
        if (group == null || !(self.level() instanceof ServerLevel level)) return null;
        return RegimentSubtypes.checkAdmission(level, group.getUUID(), self);
    }
}
