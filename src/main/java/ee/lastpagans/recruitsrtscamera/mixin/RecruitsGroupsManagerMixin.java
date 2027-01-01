package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.world.RecruitsGroup;
import com.talhanation.recruits.world.RecruitsGroupsManager;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The central native membership mutators: single-subtype admission, all-or-nothing merge,
 * split type inheritance, and the subtype sync that follows every native group broadcast.
 */
@Mixin(value = RecruitsGroupsManager.class, remap = false)
public abstract class RecruitsGroupsManagerMixin {
    @Shadow @Final private List<RecruitsGroup> groups;

    @Unique private SubtypeRules.GroupType rts$splitParentType;
    @Unique private Set<UUID> rts$splitBefore;

    @Inject(method = "addMember", at = @At("HEAD"), cancellable = true)
    private void rts$admit(UUID groupUUID, UUID member, ServerLevel level, CallbackInfo ci) {
        RecruitsGroup group = ((RecruitsGroupsManager) (Object) this).getGroup(groupUUID);
        if (group == null || member == null || level == null) return;
        // Recruits' spawn egg (and other spawn paths) add the member before the entity is in the
        // world, so it cannot be inspected yet. Park it and admit it one tick after it joins.
        if (RegimentSubtypes.deferUntilJoined(level, group.getUUID(), member)) {
            ci.cancel();
            return;
        }
        RegimentSubtypes.Check check = RegimentSubtypes.checkAdmission(level, group.getUUID(), member);
        if (!check.accepted()) {
            RegimentSubtypes.tellOwner(group.getPlayerUUID(), check.reason());
            ci.cancel();
            return;
        }
        RegimentSubtypes.commitAdmission(level, member, check);
    }

    @Inject(method = "mergeGroups", at = @At("HEAD"), cancellable = true)
    private void rts$merge(RecruitsGroup groupToMerge, RecruitsGroup baseGroup, ServerLevel level, CallbackInfo ci) {
        if (groupToMerge == null || baseGroup == null || level == null) return;
        if (groupToMerge.getUUID().equals(baseGroup.getUUID())) {
            ci.cancel();
            return;
        }
        if (groupToMerge.getPlayerUUID() == null || !groupToMerge.getPlayerUUID().equals(baseGroup.getPlayerUUID())) {
            RegimentSubtypes.tellOwner(groupToMerge.getPlayerUUID(), "Merge refused: both regiments must have the same owner");
            ci.cancel();
            return;
        }
        SubtypeRules.Verdict verdict = RegimentSubtypes.checkMerge(level, groupToMerge, baseGroup);
        if (!verdict.accepted()) {
            RegimentSubtypes.tellOwner(baseGroup.getPlayerUUID(), "Merge refused: " + verdict.reason());
            ci.cancel();
            return;
        }
        RegimentSubtypes.commitMerge(level, groupToMerge.getUUID(), baseGroup.getUUID(), verdict);
    }

    @Inject(method = "splitGroup", at = @At("HEAD"))
    private void rts$splitHead(RecruitsGroup original, ServerLevel level, CallbackInfo ci) {
        rts$splitParentType = original == null || level == null ? null : RegimentSubtypes.type(level, original.getUUID());
        rts$splitBefore = new HashSet<>();
        for (RecruitsGroup group : groups) rts$splitBefore.add(group.getUUID());
    }

    @Inject(method = "splitGroup", at = @At("TAIL"))
    private void rts$splitTail(RecruitsGroup original, ServerLevel level, CallbackInfo ci) {
        if (original == null || level == null || rts$splitBefore == null) return;
        List<UUID> children = new ArrayList<>();
        children.add(original.getUUID());
        for (RecruitsGroup group : groups) if (!rts$splitBefore.contains(group.getUUID())) children.add(group.getUUID());
        if (children.size() > 1) RegimentSubtypes.afterSplit(level, original.getUUID(), rts$splitParentType, children);
        rts$splitBefore = null;
        rts$splitParentType = null;
    }

    @Inject(method = "broadCastGroupsToPlayer(Lnet/minecraft/world/entity/player/Player;)V", at = @At("TAIL"))
    private void rts$syncSubtypes(Player player, CallbackInfo ci) {
        RegimentSubtypes.afterNativeBroadcast(player);
    }
}
