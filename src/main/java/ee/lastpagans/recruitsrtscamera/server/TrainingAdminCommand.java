package ee.lastpagans.recruitsrtscamera.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundIntegration;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundLease;
import ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager;
import ee.lastpagans.recruitsrtscamera.battle.DrillService;
import ee.lastpagans.recruitsrtscamera.battle.OfficerService;
import ee.lastpagans.recruitsrtscamera.persistence.RTSTrainingGroundSavedData;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityMath;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleShockService;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerRecord;
import ee.lastpagans.recruitsrtscamera.regiment.PressureMath;
import ee.lastpagans.recruitsrtscamera.runtime.RecruitSpatialIndex;
import ee.lastpagans.recruitsrtscamera.troops.SoldierTrainingStore;
import ee.lastpagans.recruitsrtscamera.troops.TroopStatService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * {@code /rts training ...}: administrator and test tools (permission level 3, every use
 * logged). Regiment commands act on the regiment of the recruit the executing player is looking
 * at (within 32 blocks). Administrator expertise overrides are marked and never offered to the
 * officer-origin provider, so debug edits cannot become dynastic knowledge.
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class TrainingAdminCommand {
    private TrainingAdminCommand() { }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        LiteralArgumentBuilder<CommandSourceStack> training = Commands.literal("training")
                .then(Commands.literal("status").executes(c -> status(c.getSource())))
                .then(Commands.literal("start")
                        .then(Commands.literal("drill").executes(c -> start(c.getSource(), TrainingActivity.DRILL)))
                        .then(Commands.literal("rest").executes(c -> start(c.getSource(), TrainingActivity.REST))))
                .then(Commands.literal("stop").executes(c -> stop(c.getSource())))
                .then(Commands.literal("advance").then(Commands.argument("minutes", IntegerArgumentType.integer(1, 1440))
                        .executes(c -> advance(c.getSource(), IntegerArgumentType.getInteger(c, "minutes")))))
                .then(Commands.literal("set").then(capability().then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, CapabilityMath.MAX_TRAINING))
                        .executes(c -> editTraining(c, false)))))
                .then(Commands.literal("add").then(capability().then(Commands.argument("value", DoubleArgumentType.doubleArg(-CapabilityMath.MAX_TRAINING, CapabilityMath.MAX_TRAINING))
                        .executes(c -> editTraining(c, true)))))
                .then(Commands.literal("reset").executes(c -> resetTraining(c.getSource())))
                .then(Commands.literal("officer")
                        .then(Commands.literal("inspect").executes(c -> officerInspect(c.getSource())))
                        .then(Commands.literal("set").then(domain().then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                                .executes(c -> officerSet(c)))))
                        .then(Commands.literal("reset").executes(c -> officerReset(c.getSource()))))
                .then(Commands.literal("ground")
                        .then(Commands.literal("define").then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("from", BlockPosArgument.blockPos()).then(Commands.argument("to", BlockPosArgument.blockPos())
                                        .then(Commands.argument("capacity", IntegerArgumentType.integer(1, TrainingGroundIntegration.MAX_CAPACITY))
                                                .executes(c -> defineGround(c, "both"))
                                                .then(Commands.argument("activities", StringArgumentType.word())
                                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("drill", "rest", "both"), b))
                                                        .executes(c -> defineGround(c, StringArgumentType.getString(c, "activities")))))))))
                        .then(Commands.literal("remove").then(Commands.argument("id", StringArgumentType.word())
                                .executes(c -> removeGround(c.getSource(), StringArgumentType.getString(c, "id")))))
                        .then(Commands.literal("list").executes(c -> listGrounds(c.getSource())))
                        .then(Commands.literal("provider").executes(c -> provider(c.getSource()))))
                .then(Commands.literal("diagnostics").executes(c -> diagnostics(c.getSource())))
                .then(Commands.literal("test")
                        .then(Commands.literal("morale").then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D)).executes(c -> testSet(c, true)))))
                        .then(Commands.literal("exhaustion").then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("value", DoubleArgumentType.doubleArg(0.0D, 100.0D)).executes(c -> testSet(c, false)))))
                        .then(Commands.literal("shock").then(Commands.argument("raw", DoubleArgumentType.doubleArg(0.0D, 100.0D))
                                .executes(c -> testShock(c.getSource(), DoubleArgumentType.getDouble(c, "raw"))))));
        dispatcher.register(Commands.literal("rts").requires(source -> source.hasPermission(3)).then(training));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> capability() {
        return Commands.argument("capability", StringArgumentType.word()).suggests((c, b) -> SharedSuggestionProvider.suggest(
                Arrays.stream(Capability.TRAINABLE).map(cap -> cap.name().toLowerCase(Locale.ROOT)).toList(), b));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> domain() {
        return Commands.argument("domain", StringArgumentType.word()).suggests((c, b) -> SharedSuggestionProvider.suggest(
                Arrays.stream(MilitaryDomain.values()).map(d -> d.name().toLowerCase(Locale.ROOT)).toList(), b));
    }

    // --- target resolution -----------------------------------------------------------------

    private record Regiment(ServerLevel level, UUID groupId, UUID ownerId, List<AbstractRecruitEntity> members) { }

    private static Regiment regiment(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("Run this as a player looking at a recruit."));
            return null;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getViewVector(1.0F).scale(32.0D);
        AABB box = player.getBoundingBox().expandTowards(look).inflate(1.0D);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, eye.add(look), box,
                e -> e instanceof AbstractRecruitEntity r && r.isAlive() && r.getGroup() != null, 32.0D * 32.0D);
        if (hit == null || !(hit.getEntity() instanceof AbstractRecruitEntity recruit)) {
            source.sendFailure(Component.literal("Look at a recruit serving in a regiment (within 32 blocks)."));
            return null;
        }
        UUID group = recruit.getGroup();
        List<AbstractRecruitEntity> members = new ArrayList<>();
        for (AbstractRecruitEntity m : RecruitSpatialIndex.group(player.serverLevel(), group)) {
            if (m.isAlive() && group.equals(m.getGroup())) members.add(m);
        }
        return new Regiment(player.serverLevel(), group, recruit.getOwnerUUID(), members);
    }

    private static void log(CommandSourceStack source, String action) {
        RecruitsRTSCameraMod.LOGGER.info("[rts admin] {}: {}", source.getTextName(), action);
    }

    private static void reply(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    private static String f(double v) { return String.format(Locale.ROOT, "%.1f", v); }

    // --- training ----------------------------------------------------------------------------

    private static int status(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        double[] totals = new double[Capability.TRAINABLE.length];
        for (AbstractRecruitEntity m : r.members()) {
            double[] t = SoldierTrainingStore.read(m);
            for (int i = 0; i < totals.length; i++) totals[i] += t[i];
        }
        StringBuilder line = new StringBuilder("Drill: ").append(DrillService.describe(r.groupId()))
                .append(" | officer present: ").append(OfficerService.commandPresent(r.groupId())).append(" | avg training");
        for (int i = 0; i < totals.length; i++) {
            line.append(' ').append(Capability.TRAINABLE[i].name().toLowerCase(Locale.ROOT)).append('=')
                    .append(f(totals[i] / Math.max(1, r.members().size())));
        }
        reply(source, line.toString());
        return 1;
    }

    private static int start(CommandSourceStack source, TrainingActivity activity) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        ServerPlayer owner = r.ownerId() == null ? null : r.level().getServer().getPlayerList().getPlayer(r.ownerId());
        if (owner == null) {
            source.sendFailure(Component.literal("The regiment's owner must be online."));
            return 0;
        }
        log(source, "start " + activity + " for " + r.groupId());
        reply(source, DrillService.start(owner, r.groupId(), activity));
        return 1;
    }

    private static int stop(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        log(source, "stop drill for " + r.groupId());
        DrillService.stopForAdmin(r.groupId());
        reply(source, "Stopped.");
        return 1;
    }

    private static int advance(CommandSourceStack source, int minutes) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        log(source, "advance " + minutes + " minutes for " + r.groupId());
        reply(source, DrillService.advance(r.level(), r.groupId(), minutes));
        return 1;
    }

    private static int editTraining(CommandContext<CommandSourceStack> c, boolean add) {
        Regiment r = regiment(c.getSource());
        if (r == null) return 0;
        String name = StringArgumentType.getString(c, "capability").toUpperCase(Locale.ROOT);
        int index = -1;
        for (int i = 0; i < Capability.TRAINABLE.length; i++) if (Capability.TRAINABLE[i].name().equals(name)) index = i;
        if (index < 0) {
            c.getSource().sendFailure(Component.literal("Unknown trainable capability: " + name));
            return 0;
        }
        double value = DoubleArgumentType.getDouble(c, "value");
        for (AbstractRecruitEntity m : r.members()) {
            double[] t = SoldierTrainingStore.read(m);
            t[index] = Math.max(0.0D, Math.min(CapabilityMath.MAX_TRAINING, add ? t[index] + value : value));
            SoldierTrainingStore.write(m, t);
            TroopStatService.trainingChanged(m, t);
        }
        log(c.getSource(), (add ? "add " : "set ") + name + " " + value + " for " + r.groupId());
        reply(c.getSource(), (add ? "Added " : "Set ") + name.toLowerCase(Locale.ROOT) + " for " + r.members().size() + " men.");
        return 1;
    }

    private static int resetTraining(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        for (AbstractRecruitEntity m : r.members()) {
            double[] t = new double[Capability.TRAINABLE.length];
            SoldierTrainingStore.write(m, t);
            TroopStatService.trainingChanged(m, t);
        }
        log(source, "reset training for " + r.groupId());
        reply(source, "Training reset for " + r.members().size() + " men.");
        return 1;
    }

    // --- officer -----------------------------------------------------------------------------

    private static CommanderEntity officer(CommandSourceStack source, Regiment r) {
        CommanderEntity officer = r.ownerId() == null ? null : OfficerService.officer(r.level(), r.groupId(), r.ownerId());
        if (officer == null) source.sendFailure(Component.literal("That regiment has no present assigned officer."));
        return officer;
    }

    private static int officerInspect(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        CommanderEntity officer = officer(source, r);
        if (officer == null) return 0;
        OfficerRecord record = OfficerService.read(officer);
        StringBuilder line = new StringBuilder(officer.getName().getString()).append(':');
        record.expertise().values().forEach((d, v) -> line.append(' ').append(d.name().toLowerCase(Locale.ROOT)).append('=').append(f(v)));
        line.append(record.adminOverride() ? " [ADMIN OVERRIDE: never offered to provider]" : "");
        line.append(" origin=").append(record.originReceipt() == null ? "none" : record.originReceipt());
        reply(source, line.toString());
        return 1;
    }

    private static int officerSet(CommandContext<CommandSourceStack> c) {
        Regiment r = regiment(c.getSource());
        if (r == null) return 0;
        CommanderEntity officer = officer(c.getSource(), r);
        if (officer == null) return 0;
        MilitaryDomain domain;
        try {
            domain = MilitaryDomain.valueOf(StringArgumentType.getString(c, "domain").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            c.getSource().sendFailure(Component.literal("Unknown domain."));
            return 0;
        }
        double value = DoubleArgumentType.getDouble(c, "value");
        OfficerRecord record = OfficerService.read(officer);
        record.override(domain, value);
        OfficerService.write(officer, record);
        OfficerService.invalidatePresence(r.groupId());
        log(c.getSource(), "officer override " + domain + "=" + value + " on " + officer.getUUID());
        reply(c.getSource(), "Set " + domain.name().toLowerCase(Locale.ROOT) + " to " + f(value) + " (marked administrator override).");
        return 1;
    }

    private static int officerReset(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        CommanderEntity officer = officer(source, r);
        if (officer == null) return 0;
        OfficerRecord record = OfficerService.read(officer);
        record.resetExpertise();
        OfficerService.write(officer, record);
        OfficerService.invalidatePresence(r.groupId());
        log(source, "officer reset on " + officer.getUUID());
        reply(source, "Officer expertise reset to ordinary.");
        return 1;
    }

    // --- grounds -----------------------------------------------------------------------------

    private static int defineGround(CommandContext<CommandSourceStack> c, String activities) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        String id = StringArgumentType.getString(c, "id");
        if (!id.matches("[A-Za-z0-9_\\-]{1,48}")) {
            source.sendFailure(Component.literal("Ground ids use letters, digits, '_' and '-' (max 48)."));
            return 0;
        }
        BlockPos a = BlockPosArgument.getLoadedBlockPos(c, "from");
        BlockPos b = BlockPosArgument.getLoadedBlockPos(c, "to");
        TrainingGroundLease.Region region = new TrainingGroundLease.Region(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
        if (region.width() > TrainingGroundIntegration.MAX_REGION_EXTENT || region.depth() > TrainingGroundIntegration.MAX_REGION_EXTENT
                || region.height() > TrainingGroundIntegration.MAX_REGION_HEIGHT) {
            source.sendFailure(Component.literal("Ground too large (max " + TrainingGroundIntegration.MAX_REGION_EXTENT
                    + " wide, " + TrainingGroundIntegration.MAX_REGION_HEIGHT + " high)."));
            return 0;
        }
        Set<TrainingActivity> set = switch (activities.toLowerCase(Locale.ROOT)) {
            case "drill" -> EnumSet.of(TrainingActivity.DRILL);
            case "rest" -> EnumSet.of(TrainingActivity.REST);
            default -> EnumSet.of(TrainingActivity.DRILL, TrainingActivity.REST);
        };
        int capacity = IntegerArgumentType.getInteger(c, "capacity");
        String dimension = source.getLevel().dimension().location().toString();
        boolean ok = RTSTrainingGroundSavedData.get(source.getLevel()).define(
                new RTSTrainingGroundSavedData.Ground(id, dimension, region, capacity, set));
        if (!ok) {
            source.sendFailure(Component.literal("Too many grounds defined."));
            return 0;
        }
        log(source, "define ground " + id + " " + region + " cap " + capacity + " " + set + " in " + dimension);
        reply(source, "Training ground '" + id + "' defined (" + region.width() + "x" + region.depth() + ", capacity " + capacity + ", " + set + ").");
        return 1;
    }

    private static int removeGround(CommandSourceStack source, String id) {
        boolean removed = RTSTrainingGroundSavedData.get(source.getLevel()).remove(id);
        log(source, "remove ground " + id + " -> " + removed);
        if (!removed) {
            source.sendFailure(Component.literal("No ground '" + id + "'."));
            return 0;
        }
        reply(source, "Removed '" + id + "'. Sessions on it end at their next lease renewal.");
        return 1;
    }

    private static int listGrounds(CommandSourceStack source) {
        List<RTSTrainingGroundSavedData.Ground> grounds = RTSTrainingGroundSavedData.get(source.getLevel()).grounds();
        if (grounds.isEmpty()) reply(source, "No administrator training grounds.");
        for (RTSTrainingGroundSavedData.Ground g : grounds) {
            TrainingGroundLease.Region r = g.region();
            reply(source, g.id() + " " + g.dimension() + " [" + r.minX() + " " + r.minY() + " " + r.minZ() + " -> "
                    + r.maxX() + " " + r.maxY() + " " + r.maxZ() + "] capacity " + g.capacity() + " " + g.activities());
        }
        return 1;
    }

    private static int provider(CommandSourceStack source) {
        String id = TrainingGroundIntegration.providerModId();
        reply(source, "Training-ground provider: " + (id == null ? "none (standalone administrator grounds"
                + (ee.lastpagans.recruitsrtscamera.config.RTSServerConfig.ALLOW_FIELD_DRILL.get() ? ", field drill allowed)" : " only)")
                : id + " (API " + TrainingGroundIntegration.API_VERSION + ")")
                + ", failures " + TrainingGroundIntegration.failures()
                + (TrainingGroundIntegration.lastError() == null ? "" : " (last " + TrainingGroundIntegration.lastError() + ")")
                + ", sessions " + DrillService.sessions() + ", local leases " + DrillService.localLeases());
        return 1;
    }

    // --- diagnostics and test setters -------------------------------------------------------

    private static int diagnostics(CommandSourceStack source) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        BattleMechanicsManager.Diagnostics d = BattleMechanicsManager.diagnostics(r.level(), r.groupId());
        reply(source, "State " + d.state() + ", morale " + f(d.morale()) + ", cohesion " + f(d.cohesion() * 100.0D)
                + "%, safe " + f(d.safeSeconds()) + "s" + (d.threatened() ? " (threatened)" : ""));
        reply(source, "Pressure " + f(d.pressureRate()) + "/s, odds " + f(d.odds()) + ", reasons " + pressureReasons(d.pressureReasons()));
        reply(source, "Battle: committed " + d.committed() + ", losses " + d.losses() + ", casualty shock " + f(d.casualtyCredited())
                + ", rout episodes " + d.routEpisodes());
        reply(source, "Rout reason: " + (d.routReason() == null ? "-" : d.routReason())
                + "; rally: " + (d.rallyReason() == null ? "-" : d.rallyReason()));
        for (MoraleShockService.ShockRecord shock : d.shocks()) {
            reply(source, "  shock " + shock.key() + " raw " + f(shock.raw()) + " admitted " + f(shock.admitted())
                    + " avg " + f(shock.averageDelta()) + " @" + shock.tick());
        }
        return 1;
    }

    private static String pressureReasons(int bits) {
        List<String> out = new ArrayList<>();
        if ((bits & PressureMath.REASON_OUTNUMBERED) != 0) out.add("outnumbered");
        if ((bits & PressureMath.REASON_FLANK) != 0) out.add("flank");
        if ((bits & PressureMath.REASON_REAR) != 0) out.add("rear");
        if ((bits & PressureMath.REASON_ISOLATED) != 0) out.add("isolated");
        if ((bits & PressureMath.REASON_DISORDER) != 0) out.add("disorder");
        if ((bits & PressureMath.REASON_EXHAUSTED) != 0) out.add("exhausted");
        if ((bits & PressureMath.REASON_UNDER_FIRE) != 0) out.add("fire");
        if ((bits & PressureMath.REASON_CAVALRY) != 0) out.add("cavalry");
        return out.isEmpty() ? "none" : String.join(",", out);
    }

    private static int testSet(CommandContext<CommandSourceStack> c, boolean morale) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        double value = DoubleArgumentType.getDouble(c, "value");
        int changed = 0;
        for (Entity entity : EntityArgument.getEntities(c, "targets")) {
            if (!(entity instanceof AbstractRecruitEntity recruit)) continue;
            if (morale) BattleMechanicsManager.setMorale(recruit, value);
            else BattleMechanicsManager.setExhaustion(recruit, value);
            changed++;
        }
        log(c.getSource(), "test " + (morale ? "morale" : "exhaustion") + "=" + value + " on " + changed + " recruits");
        int count = changed;
        reply(c.getSource(), "Set " + (morale ? "morale" : "exhaustion") + " to " + f(value) + " on " + count + " recruits.");
        return changed;
    }

    private static int testShock(CommandSourceStack source, double raw) {
        Regiment r = regiment(source);
        if (r == null) return 0;
        log(source, "test shock " + raw + " on " + r.groupId());
        BattleMechanicsManager.applyShock(r.level(), r.groupId(), "admin:" + r.level().getGameTime(), raw);
        reply(source, "Applied raw shock " + f(raw) + " (Resolve applies per soldier).");
        return 1;
    }
}
