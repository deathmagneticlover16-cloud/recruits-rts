package ee.lastpagans.recruitsrtscamera.server;

import com.mojang.brigadier.CommandDispatcher;
import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerIntegration;
import ee.lastpagans.recruitsrtscamera.battle.OfficerService;
import ee.lastpagans.recruitsrtscamera.persistence.RTSOfficerSavedData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * {@code /rtsofficer assign}: make the Commander Recruit you are looking at (within 8 blocks)
 * the training officer of the regiment it serves in. {@code /rtsofficer clear} removes it.
 * {@code /rtsofficer status} reports the integration provider (operators).
 * All checks are server-side: ownership, life, regiment membership, one regiment per officer.
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class OfficerCommand {
    private OfficerCommand() { }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("rtsofficer")
                .then(Commands.literal("assign").executes(context -> assign(context.getSource(), true)))
                .then(Commands.literal("clear").executes(context -> assign(context.getSource(), false)))
                .then(Commands.literal("status").requires(source -> source.hasPermission(2))
                        .executes(context -> status(context.getSource())))
                .then(Commands.literal("withdrawal").requires(source -> source.hasPermission(2))
                        .executes(context -> withdrawal(context.getSource()))));
    }

    /** Operators: why the looked-at regiment's officer would or would not withdraw now. */
    private static int withdrawal(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 0;
        Entity target = lookedAt(player);
        if (!(target instanceof com.talhanation.recruits.entities.AbstractRecruitEntity recruit) || recruit.getGroup() == null) {
            source.sendFailure(Component.literal("Look at a recruit serving in a regiment."));
            return 0;
        }
        String line = ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager.withdrawalDiagnostics(recruit.getGroup());
        var origin = ee.lastpagans.recruitsrtscamera.battle.RoutedGroupManager.origin(recruit.getGroup());
        source.sendSuccess(() -> Component.literal(line + (origin == null ? "" : " · escaping: " + origin.name())), false);
        return 1;
    }

    private static int assign(CommandSourceStack source, boolean assign) {
        if (!(source.getEntity() instanceof ServerPlayer player)) return 0;
        Entity target = lookedAt(player);
        if (!(target instanceof CommanderEntity commander) || commander.getGroup() == null) {
            source.sendFailure(Component.literal("Look at one of your Commander Recruits serving in a regiment."));
            return 0;
        }
        if (!assign) {
            if (!player.getUUID().equals(commander.getOwnerUUID())) {
                source.sendFailure(Component.literal("That commander is not yours."));
                return 0;
            }
            RTSOfficerSavedData.get(player.serverLevel()).clearOfficer(commander.getUUID());
            source.sendSuccess(() -> Component.literal(commander.getName().getString() + " no longer trains a regiment."), false);
            return 1;
        }
        String result = OfficerService.assign(player, commander.getGroup(), commander);
        source.sendSuccess(() -> Component.literal(result), false);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        String provider = OfficerIntegration.providerModId();
        source.sendSuccess(() -> Component.literal("Officer origin provider: " + (provider == null ? "none" : provider)
                + " (API " + OfficerIntegration.API_VERSION + "), calls " + OfficerIntegration.providerCalls()
                + ", rejected profiles " + OfficerIntegration.rejectedProfiles()), false);
        return 1;
    }

    private static Entity lookedAt(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F).scale(8.0D);
        AABB box = player.getBoundingBox().expandTowards(look).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, eye.add(look), box,
                entity -> entity instanceof CommanderEntity && entity.isAlive(), 64.0D);
        return hit == null ? null : hit.getEntity();
    }
}
