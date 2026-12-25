package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitRuntimeRegistry;
import ee.lastpagans.recruitsrtscamera.troops.RTSModifierIds;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.UUID;

/**
 * Baseline battlefield mass (ordinary hits stagger rather than launch soldiers out of line) and
 * one-time removal of legacy modifiers. Replaces the former FormationDoctrineManager: named
 * formations no longer grant flat speed, attack or resistance bonuses.
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BattlefieldMassManager {
    private static final double INFANTRY_MASS = 0.45D;
    private static final double CAVALRY_MASS = 0.60D;

    private BattlefieldMassManager() { }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide || !(event.getEntity() instanceof LivingEntity living)) return;
        // Covers recruits and their horses: strip every modifier the overhaul retired.
        stripLegacy(living);
    }

    public static void stripLegacy(LivingEntity living) {
        for (var attribute : new net.minecraft.world.entity.ai.attributes.Attribute[]{
                Attributes.MOVEMENT_SPEED, Attributes.ATTACK_DAMAGE, Attributes.KNOCKBACK_RESISTANCE}) {
            AttributeInstance instance = living.getAttribute(attribute);
            if (instance == null) continue;
            for (UUID id : RTSModifierIds.LEGACY) {
                if (instance.getModifier(id) != null) instance.removeModifier(id);
            }
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        if (server == null || server.getTickCount() % 20 != 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            for (AbstractRecruitEntity recruit : RecruitRuntimeRegistry.loaded(level)) refresh(recruit);
        }
    }

    private static void refresh(AbstractRecruitEntity recruit) {
        AttributeInstance instance = recruit.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        if (instance == null) return;
        if (!recruit.isAlive()) {
            instance.removeModifier(RTSModifierIds.BATTLEFIELD_MASS);
            return;
        }
        double amount = RTSMovementBoostManager.isCavalry(recruit) ? CAVALRY_MASS : INFANTRY_MASS;
        AttributeModifier existing = instance.getModifier(RTSModifierIds.BATTLEFIELD_MASS);
        if (existing != null && Math.abs(existing.getAmount() - amount) < 1.0E-6D) return;
        if (existing != null) instance.removeModifier(RTSModifierIds.BATTLEFIELD_MASS);
        instance.addTransientModifier(new AttributeModifier(RTSModifierIds.BATTLEFIELD_MASS,
                "RTS battlefield mass", amount, AttributeModifier.Operation.ADDITION));
    }
}
