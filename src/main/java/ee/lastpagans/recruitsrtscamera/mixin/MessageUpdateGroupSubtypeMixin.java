package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.network.MessageUpdateGroup;
import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsManager;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Native add/edit/remove of a group from the client. A brand-new group can never arrive with
 * members (the native editor creates it empty; a forged roster would bypass every admission
 * check), and removing a group drops its subtype metadata.
 */
@Mixin(value = MessageUpdateGroup.class, remap = false)
public abstract class MessageUpdateGroupSubtypeMixin {
    @Redirect(method = "executeServerSide", at = @At(value = "INVOKE",
            target = "Lcom/talhanation/recruits/world/RecruitsGroupsManager;addOrUpdateGroup(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/ServerPlayer;Lcom/talhanation/recruits/world/RecruitsGroup;)V"))
    private void rts$sanitize(RecruitsGroupsManager manager, ServerLevel level, ServerPlayer player, RecruitsGroup incoming) {
        if (incoming != null) {
            RecruitsGroup existing = manager.getGroup(incoming.getUUID());
            if (existing == null && incoming.members != null && !incoming.members.isEmpty()) incoming.members.clear();
            if (incoming.removed) RegimentSubtypes.onGroupRemoved(existing != null ? existing.getUUID() : incoming.getUUID());
        }
        manager.addOrUpdateGroup(level, player, incoming);
    }
}
