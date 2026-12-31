package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.RecruitEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.network.MessageAssignNearbyRecruitsInGroup;
import com.talhanation.recruits.world.RecruitsGroup;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Assign Nearby Recruits keeps its native semantics (each eligible nearby recruit joins
 * individually) but runs in a deterministic order (nearest first, then UUID) through the
 * shared admission policy: for an Auto group the first eligible fighter fixes the subtype,
 * incompatible recruits are never moved, and the owner gets one compact report.
 */
@Mixin(value = MessageAssignNearbyRecruitsInGroup.class, remap = false)
public abstract class MessageAssignNearbySubtypeMixin {
    @Shadow private UUID groupUUID;

    @Shadow public abstract void setGroup(AbstractRecruitEntity recruit, RecruitsGroup group);

    @Inject(method = "executeServerSide", at = @At("HEAD"), cancellable = true)
    private void rts$assignNearby(NetworkEvent.Context context, CallbackInfo ci) {
        ServerPlayer player = context.getSender();
        if (player == null || RecruitEvents.recruitsGroupsManager == null) return;
        ci.cancel();
        RecruitsGroup group = RecruitEvents.recruitsGroupsManager.getGroup(groupUUID);
        if (group == null) return;
        List<AbstractRecruitEntity> nearby = new ArrayList<>(player.level().getEntitiesOfClass(AbstractRecruitEntity.class,
                player.getBoundingBox().inflate(100.0D), recruit -> recruit.isEffectedByCommand(player.getUUID())));
        nearby.removeIf(recruit -> group.members != null && group.members.contains(recruit.getUUID()));
        nearby.sort(RegimentSubtypes.bulkOrder(player));
        List<RegimentSubtypes.Check> checks = new ArrayList<>(nearby.size());
        List<SubtypeRules.Role> roles = new ArrayList<>(nearby.size());
        for (AbstractRecruitEntity recruit : nearby) {
            RegimentSubtypes.Check check = RegimentSubtypes.checkAdmission(player.serverLevel(), group.getUUID(), recruit);
            checks.add(check);
            roles.add(check.role());
        }
        SubtypeRules.BulkPlan plan = SubtypeRules.planBulk(RegimentSubtypes.type(player.serverLevel(), group.getUUID()), roles);
        int assigned = 0;
        SubtypeRules.GroupType current = RegimentSubtypes.type(player.serverLevel(), group.getUUID());
        for (int i = 0; i < nearby.size(); i++) {
            if (!plan.accepted()[i]) continue;
            SubtypeRules.Verdict step = SubtypeRules.admit(current, roles.get(i));
            current = step.after();
            setGroup(nearby.get(i), group);
            RegimentSubtypes.commitAdmission(player.serverLevel(), nearby.get(i).getUUID(),
                    new RegimentSubtypes.Check(step, roles.get(i), group.getUUID()));
            assigned++;
        }
        RecruitEvents.recruitsGroupsManager.addOrUpdateGroup(player.serverLevel(), player, group);
        RecruitEvents.recruitsGroupsManager.broadCastGroupsToPlayer(player);
        if (plan.rejected() > 0) {
            RegimentSubtypes.tell(player, assigned + " assigned, " + plan.rejected() + " refused: " + plan.firstReason());
        }
    }
}
