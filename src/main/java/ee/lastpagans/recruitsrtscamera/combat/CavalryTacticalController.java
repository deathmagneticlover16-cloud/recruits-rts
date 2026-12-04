package ee.lastpagans.recruitsrtscamera.combat;

import ee.lastpagans.recruitsrtscamera.runtime.ServerThreadGate;
import java.util.concurrent.ConcurrentHashMap;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.util.AttackUtil;
import com.talhanation.recruits.util.FormationUtils;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.battle.RoutedGroupManager;
import ee.lastpagans.recruitsrtscamera.animation.CommanderAnimationHints;
import ee.lastpagans.recruitsrtscamera.compat.EpicKnightsLanceCompat;
import ee.lastpagans.recruitsrtscamera.mixin.MobGoalAccess;
import ee.lastpagans.recruitsrtscamera.network.LancePoseSyncPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.navigation.TacticalPathfinder;
import ee.lastpagans.recruitsrtscamera.movement.RTSMountControlRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;
import java.util.*;

/** Committed cavalry manoeuvres above vanilla terrain navigation; no teleport or velocity steering. */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID)
public final class CavalryTacticalController {
    private static final Map<UUID, State> STATES = new ConcurrentHashMap<>();
    private static final double MELEE_REPOSITION_SPEED = 0.68D;
    private static final double MELEE_CATCHUP_SPEED = 0.82D;
    private CavalryTacticalController() {}
    public static boolean eligible(AbstractRecruitEntity rider) {
        return rider != null && rider.level() instanceof ServerLevel && rider.isAlive() && !rider.isRemoved()
                && rider.getVehicle() instanceof AbstractHorse horse && horse.isAlive() && !horse.isRemoved()
                && !TacticalCombatManager.ranged(rider) && !RoutedGroupManager.isRouting(rider)
                && !rider.getShouldMount();
    }
    public static boolean isActive(AbstractRecruitEntity rider) {
        State s = rider == null ? null : STATES.get(rider.getUUID());
        return s != null && s.active;
    }
    public static void activate(AbstractRecruitEntity rider, LivingEntity target, UUID group) {
        if (!eligible(rider) || !valid(rider, target)) { deactivate(rider); return; }
        State s = STATES.get(rider.getUUID());
        if (s != null && s.mount != rider.getVehicle()) { deactivate(rider); s = null; }
        if (s == null) {
            s = new State(rider, (AbstractHorse) rider.getVehicle());
            STATES.put(rider.getUUID(), s);
            ((MobGoalAccess) rider).rts$getGoals().addGoal(-5, s.goal);
            ((MobGoalAccess) s.mount).rts$getGoals().addGoal(-5, s.mountGoal);
        }
        s.target = target; s.group = group; s.refreshed = rider.level().getGameTime();
        // Replacement defender changes the combat lock, never an already committed lane.
        if (!s.active) { s.active = true; preparePass(s); }
        rider.setFollowState(3); rider.setShouldFollow(false); rider.setIsFollowing(false);
        rider.reachedMovePos = false; rider.setShouldMovePos(false); rider.setShouldHoldPos(false);
        rider.setTarget(target);
    }
    public static void deactivate(AbstractRecruitEntity rider) {
        if (rider == null) return;
        State s = STATES.remove(rider.getUUID());
        if (s == null) return;
        s.active = false;
        ((MobGoalAccess) rider).rts$getGoals().removeGoal(s.goal);
        ((MobGoalAccess) s.mount).rts$getGoals().removeGoal(s.mountGoal);
        RTSMountControlRegistry.release(s.mount);
        s.mount.getNavigation().stop();
        setLanceRaised(s, false);
        CommanderAnimationHints.clearMovement(rider);
        if (!rider.isRemoved() && !RoutedGroupManager.isRouting(rider)) {
            rider.setFollowState(0); rider.setTarget(null);
        }
    }
    public static void cancelGroup(UUID group) {
        for (State s : List.copyOf(STATES.values())) if (group.equals(s.group)) deactivate(s.rider);
    }
    public static void cancelAll() { for (State s : List.copyOf(STATES.values())) deactivate(s.rider); }
    @SubscribeEvent public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (State s : List.copyOf(STATES.values()))
            if (!eligible(s.rider) || s.mount != s.rider.getVehicle() || s.rider.level().getGameTime() - s.refreshed > 30)
                deactivate(s.rider);
    }
    @SubscribeEvent public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof AbstractRecruitEntity rider)
            ServerThreadGate.defer(event.getLevel(), () -> deactivate(rider));
    }
    @SubscribeEvent public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                || !(event.getTarget() instanceof AbstractRecruitEntity rider)) return;
        State state = STATES.get(rider.getUUID());
        if (state == null || !state.lancePoseKnown) return;
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new LancePoseSyncPacket(rider.getId(), state.lanceRaised));
    }
    @SubscribeEvent public static void onStop(ServerStoppedEvent event) { cancelAll(); }
    private static boolean valid(AbstractRecruitEntity rider, LivingEntity target) {
        return target != null && target.isAlive() && !target.isRemoved() && target.level() == rider.level()
                && target.isAttackable() && !rider.isAlliedTo(target);
    }
    private static Vec3 flat(Vec3 v) { return v.multiply(1, 0, 1); }
    private static CavalryManeuver.Point point(Vec3 v) { return new CavalryManeuver.Point(v.x, v.z); }
    private static Vec3 targetPosition(State s) {
        return s.target.getVehicle() != null ? s.target.getVehicle().position() : s.target.position();
    }
    private static void preparePass(State s) {
        s.maneuver = new CavalryManeuver(point(s.mount.position()), point(targetPosition(s)),
                (s.group.getLeastSignificantBits() & 1) == 0 ? 1 : -1);
        s.lastNavigationGoal = null;
        s.navigationAccepted = false;
        s.lastNavigationAt = Long.MIN_VALUE;
        s.lastPosition = s.mount.position();
        s.directPassGoal = null;
        s.directPassSafe = false;
        s.directPassControl = false;
        s.meleeGoal = null;
        s.nextMeleeReposition = 0L;
        s.appliedHeading = s.mount.getYRot();
        s.hasAppliedHeading = true;
    }
    private static void tick(State s) {
        if (!eligible(s.rider)) return;
        s.rider.setFollowState(3); s.rider.reachedMovePos = false; s.mount.setTarget(null);
        Vec3 liveTarget = valid(s.rider, s.target) ? targetPosition(s) : null;
        if (s.committedMelee) {
            if (liveTarget == null) return;
            CommanderAnimationHints.updateMovement(s.rider, true, false);
            long now = s.rider.level().getGameTime();
            double distanceSq = flat(liveTarget.subtract(s.mount.position())).lengthSqr();
            if (s.meleeGoal == null || now >= s.nextMeleeReposition
                    || distanceSq > 4.5D * 4.5D) {
                s.meleeGoal = distanceSq > 4.5D * 4.5D
                        ? liveTarget : meleeRepositionGoal(s, liveTarget);
                BlockPos ground = FormationUtils.getPositionOrSurface((ServerLevel) s.rider.level(),
                        BlockPos.containing(s.meleeGoal.x, s.mount.getY(), s.meleeGoal.z));
                s.mount.getNavigation().moveTo(s.meleeGoal.x, ground.getY(), s.meleeGoal.z,
                        distanceSq > 4.5D * 4.5D ? MELEE_CATCHUP_SPEED : MELEE_REPOSITION_SPEED);
                s.nextMeleeReposition = now + 16L + Math.floorMod(s.rider.getId(), 7);
            }
            matchRiderAndMountFacing(s, point(liveTarget));
            attack(s);
            return;
        }
        if (liveTarget == null && s.maneuver.phase() == CavalryManeuver.Phase.REFORM) {
            s.mount.getNavigation().stop();
            return;
        }
        CavalryManeuver.Point destination = s.maneuver.tick(point(s.mount.position()),
                liveTarget == null ? null : point(liveTarget));
        // Only the committed strike is a gallop. Approach, hairpin and reform use an
        // ordinary controlled cavalry pace instead of sprinting around every attack loop.
        boolean galloping = s.maneuver.phase() == CavalryManeuver.Phase.CHARGE
                || s.maneuver.phase() == CavalryManeuver.Phase.PASS;
        CommanderAnimationHints.updateMovement(s.rider, true, galloping);
        updateLancePose(s, liveTarget);
        if (s.maneuver.phase() == CavalryManeuver.Phase.CHARGE
                || s.maneuver.phase() == CavalryManeuver.Phase.PASS) attack(s);
        if (++s.samples % 20 == 0) {
            if (flat(s.mount.position().subtract(s.lastPosition)).lengthSqr() < 0.25) s.stallTicks += 20;
            else s.stallTicks = 0;
            s.lastPosition = s.mount.position();
            if (s.stallTicks >= 80) {
                // Change the maneuver lane without issuing a zero-speed stop. Keeping
                // the current horizontal motion avoids a visible animation reset.
                s.maneuver.blocked(point(s.mount.position()));
                s.stallTicks = 0;
                s.lastNavigationGoal = null;
                s.navigationAccepted = false;
                s.lastNavigationAt = Long.MIN_VALUE;
            }
        }
        // Surface resolution uses local altitude so bridges/hills remain navigation's responsibility.
        BlockPos ground = FormationUtils.getPositionOrSurface((ServerLevel) s.rider.level(),
                BlockPos.containing(destination.x(), s.mount.getY(), destination.z()));
        Vec3 navigationGoal = new Vec3(destination.x(), ground.getY(), destination.z());
        long now = s.rider.level().getGameTime();
        boolean committedPass = s.maneuver.phase() == CavalryManeuver.Phase.CHARGE
                || s.maneuver.phase() == CavalryManeuver.Phase.PASS;
        boolean directPass = committedPass && directPassSafe(s, navigationGoal);
        if (directPass) {
            if (!s.directPassControl) {
                // Navigation can declare an occupied enemy frontage to be the end of its
                // path. Hand a terrain-checked pass to MoveControl and preserve the current
                // impulse so entering direct control cannot create a stopped animation tick.
                Vec3 momentum = s.mount.getDeltaMovement();
                s.mount.getNavigation().stop();
                s.mount.setDeltaMovement(momentum);
                s.directPassControl = true;
            }
            s.mount.getMoveControl().setWantedPosition(
                    navigationGoal.x, navigationGoal.y, navigationGoal.z, maneuverSpeed(s.maneuver.phase()));
            s.lastNavigationGoal = navigationGoal;
            s.navigationAccepted = false;
            s.lastNavigationAt = now;
        } else {
            s.directPassControl = false;
        }
        if (!directPass && (s.lastNavigationGoal == null
                || s.lastNavigationGoal.distanceToSqr(navigationGoal) > 2.5D * 2.5D
                || s.navigationAccepted && s.mount.getNavigation().isDone()
                || !s.navigationAccepted && now - s.lastNavigationAt >= 5L)) {
            boolean accepted = s.mount.getNavigation().moveTo(destination.x(), ground.getY(), destination.z(),
                    maneuverSpeed(s.maneuver.phase()));
            s.lastNavigationGoal = navigationGoal;
            s.navigationAccepted = accepted;
            s.lastNavigationAt = now;
        }
        matchRiderAndMountFacing(s, destination);
    }

    /** A restrained local sidestep so engaged horsemen keep fighting without standing still or orbiting at speed. */
    private static Vec3 meleeRepositionGoal(State state, Vec3 target) {
        Vec3 away = flat(state.mount.position().subtract(target));
        if (away.lengthSqr() < 1.0E-5D) {
            double yaw = Math.toRadians(state.mount.getYRot());
            away = new Vec3(Math.sin(yaw), 0.0D, -Math.cos(yaw));
        } else away = away.normalize();
        double sideSign = (state.rider.getUUID().getLeastSignificantBits() & 1L) == 0L ? 1.0D : -1.0D;
        Vec3 tangent = new Vec3(-away.z * sideSign, 0.0D, away.x * sideSign);
        return target.add(away.scale(2.15D)).add(tangent.scale(1.35D));
    }

    private static double maneuverSpeed(CavalryManeuver.Phase phase) {
        return switch (phase) {
            case CHARGE -> 1.05D;
            case PASS -> 0.95D;
            case APPROACH -> 0.90D;
            case TURN -> 0.78D;
            case REFORM -> 0.82D;
        };
    }

    private static boolean directPassSafe(State state, Vec3 destination) {
        if (state.directPassGoal == null
                || state.directPassGoal.distanceToSqr(destination) > 1.0D) {
            state.directPassGoal = destination;
            state.directPassSafe = TacticalPathfinder.canSteerDirect(
                    (ServerLevel) state.rider.level(), state.mount, destination);
        }
        return state.directPassSafe;
    }

    private static void matchRiderAndMountFacing(State state, CavalryManeuver.Point destination) {
        double dx = destination.x() - state.mount.getX();
        double dz = destination.z() - state.mount.getZ();
        if (dx * dx + dz * dz < 1.0E-5D) return;
        float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        if (!state.hasAppliedHeading) {
            state.appliedHeading = state.mount.getYRot();
            state.hasAppliedHeading = true;
        }
        float yaw = approachHeading(state.appliedHeading, desiredYaw, 4.5F);
        state.appliedHeading = yaw;
        state.rider.ownerRot = yaw;
        state.rider.setYRot(yaw);
        state.rider.setYBodyRot(yaw);
        state.rider.setYHeadRot(yaw);
        state.mount.setYRot(yaw);
        state.mount.setYBodyRot(yaw);
        state.mount.setYHeadRot(yaw);
    }
    private static void updateLancePose(State state, Vec3 liveTarget) {
        if (!EpicKnightsLanceCompat.isLance(state.rider)) {
            state.lancePoseKnown = false;
            return;
        }
        CavalryManeuver.Phase phase = state.maneuver.phase();
        double distanceSq = liveTarget == null ? Double.POSITIVE_INFINITY
                : flat(liveTarget.subtract(state.mount.position())).lengthSqr();
        // Carry the lance upright through the run-up and broad recovery turn. Lower it
        // only for the last six blocks of the committed lane, before the existing impact
        // attack range can deal damage, and keep it down through the pass/melee contact.
        boolean raised = !state.committedMelee && phase != CavalryManeuver.Phase.PASS
                && !(phase == CavalryManeuver.Phase.CHARGE && distanceSq <= 6.0D * 6.0D);
        setLanceRaised(state, raised);
    }

    private static void setLanceRaised(State state, boolean raised) {
        if (!state.lancePoseKnown && !EpicKnightsLanceCompat.isLance(state.rider)) return;
        if (state.lancePoseKnown && state.lanceRaised == raised) return;
        if (!EpicKnightsLanceCompat.setRaised(state.rider, raised)) return;
        state.lancePoseKnown = true;
        state.lanceRaised = raised;
        RTSCameraNetwork.CHANNEL.send(PacketDistributor.TRACKING_ENTITY_AND_SELF.with(() -> state.rider),
                new LancePoseSyncPacket(state.rider.getId(), raised));
    }
    private static float approachHeading(float current, float target, float maximumStep) {
        float difference = (target - current) % 360.0F;
        if (difference >= 180.0F) difference -= 360.0F;
        if (difference < -180.0F) difference += 360.0F;
        if (difference > maximumStep) difference = maximumStep;
        else if (difference < -maximumStep) difference = -maximumStep;
        return current + difference;
    }
    private static void attack(State s) {
        if (valid(s.rider, s.target)) {
            double reach = AttackUtil.getAttackReachSqr(s.rider), distance = s.rider.distanceToSqr(s.target);
            if (distance <= Math.max(reach, 12.25)) {
                AttackUtil.checkAndPerformAttack(distance, reach, s.rider, s.target);
                if (distance <= Math.max(reach, 6.25D)) s.committedMelee = true;
            }
        }
    }
    private static final class State {
        final AbstractRecruitEntity rider;
        final AbstractHorse mount;
        final CavalryGoal goal;
        final MountControlGoal mountGoal;
        LivingEntity target;
        UUID group;
        CavalryManeuver maneuver;
        Vec3 lastPosition;
        Vec3 lastNavigationGoal;
        Vec3 directPassGoal;
        Vec3 meleeGoal;
        int samples, stallTicks;
        long lastNavigationAt = Long.MIN_VALUE;
        long nextMeleeReposition;
        boolean navigationAccepted;
        boolean directPassSafe;
        boolean directPassControl;
        float appliedHeading;
        boolean hasAppliedHeading;
        long refreshed;
        boolean active;
        boolean committedMelee;
        boolean lancePoseKnown;
        boolean lanceRaised;
        State(AbstractRecruitEntity rider, AbstractHorse mount) {
            this.rider = rider; this.mount = mount; this.goal = new CavalryGoal(this);
            this.mountGoal = new MountControlGoal(this);
            RTSMountControlRegistry.claim(mount);
        }
    }
    private static final class MountControlGoal extends Goal {
        final State state;
        MountControlGoal(State state) {
            this.state = state;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP, Flag.TARGET));
        }
        @Override public boolean canUse() { return state.active && eligible(state.rider) && state.rider.getVehicle() == state.mount; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { state.mount.setTarget(null); }
        @Override public void stop() { state.mount.getNavigation().stop(); }
    }
    private static final class CavalryGoal extends Goal {
        final State state;
        CavalryGoal(State state) { this.state = state; setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
        @Override public boolean canUse() { return state.active && eligible(state.rider) && state.rider.getVehicle() == state.mount; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { CavalryTacticalController.tick(state); }
        @Override public void stop() { state.mount.getNavigation().stop(); }
    }
}
