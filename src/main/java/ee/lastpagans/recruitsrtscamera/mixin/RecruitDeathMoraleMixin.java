package ee.lastpagans.recruitsrtscamera.mixin;

import com.talhanation.recruits.RecruitEvents;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * Villager Recruits 1.15.2 drains 0.1 morale from <em>every</em> same-owner recruit within 64
 * blocks for each owned recruit death. In an RTS battle that turned the annihilation of one
 * unit into a ten-point army-wide morale loss for every neighbouring formation.
 *
 * <p>Casualty shock is already modelled per group by BattleMechanicsManager (proportional to
 * the group's own losses). This keeps the native per-death drain, but only for the dead
 * soldier's own group. Ungrouped recruits fall back to no drain at all.</p>
 */
@Mixin(value = RecruitEvents.class, remap = false)
public abstract class RecruitDeathMoraleMixin {
    private static final float NATIVE_DEATH_DRAIN = 0.1F;

    @Inject(method = "onRecruitDeath", at = @At("HEAD"), cancellable = true)
    private void rts$ownGroupOnly(LivingDeathEvent event, CallbackInfo ci) {
        if (!(event.getEntity() instanceof AbstractRecruitEntity dead)) return;
        ci.cancel();
        if (!dead.getIsOwned() || !(dead.level() instanceof ServerLevel level)) return;
        UUID groupId = dead.getGroup();
        UUID ownerId = dead.getOwnerUUID();
        if (groupId == null || ownerId == null) return;
        ServerThreadGate.defer(level, () -> {
            for (AbstractRecruitEntity member : RecruitSpatialIndex.group(level, groupId)) {
                if (member == dead || !member.isAlive() || !ownerId.equals(member.getOwnerUUID())
                        || !groupId.equals(member.getGroup())) continue;
                member.setMoral(Math.max(0.0F, member.getMorale() - NATIVE_DEATH_DRAIN));
            }
        });
    }
}
