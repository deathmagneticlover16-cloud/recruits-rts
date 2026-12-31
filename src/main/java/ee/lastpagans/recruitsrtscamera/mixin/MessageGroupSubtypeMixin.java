package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.network.MessageGroup;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Individual group change of one recruit: validated before the native code removes him from
 * his current group, so a refusal leaves his membership, orders and ownership untouched.
 */
@Mixin(value = MessageGroup.class, remap = false)
public abstract class MessageGroupSubtypeMixin {
    @Inject(method = "setGroup", at = @At("HEAD"), cancellable = true)
    private void rts$validate(AbstractRecruitEntity recruit, ServerPlayer player, UUID groupUUID, CallbackInfo ci) {
        if (recruit == null || player == null || groupUUID == null) return;
        if (RegimentSubtypes.nativeGroup(groupUUID) == null) return;
        RegimentSubtypes.Check check = RegimentSubtypes.checkAdmission(player.serverLevel(), groupUUID, recruit);
        if (!check.accepted()) {
            RegimentSubtypes.tell(player, check.reason());
            ci.cancel();
        }
    }
}
