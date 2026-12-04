package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import ee.lastpagans.recruitsrtscamera.mixin.CameraAccess;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Hold-only field view anchored to the live player. This never replaces the
 * camera entity and never writes player, rider, mount or input state.
 */
public final class CinematicFieldCamera {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final CinematicCameraMath.Channel ELEVATION = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel HORIZONTAL = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel ROTATION = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel FOV = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel WIND = new CinematicCameraMath.Channel();
    private static final double CAMERA_RADIUS = 0.28D;
    /**
     * On return, the elevation/back channels end once the camera is this close to the eye. The
     * critically damped tail otherwise spends several frames inside the player's head while
     * third-person rendering (and the player model) is still active.
     */
    private static final double HEAD_CLEARANCE = 0.85D;
    /** How fast the motion lead builds while moving and decays when stopping (1/s). */
    private static final double LEAD_BUILD_RATE = 2.6D;
    private static final double LEAD_RECOVER_RATE = 3.4D;
    /** Yaw rate (deg/s) at which the lead is fully pulled back to centre during a turn. */
    private static final double LEAD_TURN_RECENTRE_RATE = 140.0D;

    private static long lastFrameNanos;
    private static Vec3 smoothedAnchor;
    private static Vec3 smoothedVelocity = Vec3.ZERO;
    private static Vec3 motionLead = Vec3.ZERO;
    private static float lastVanillaYaw;
    private static float smoothedYaw;
    private static double collisionFraction = 1.0D;
    private static boolean elevatedLastFrame;
    private static boolean requestedElevated;
    private static boolean perspectiveTail;
    /** Set for the frame the return completes; never re-enter third person from the tail. */
    private static boolean returnClipped;

    private CinematicFieldCamera() {
    }

    public static void clientTick() {
        if (MC.player == null || MC.level == null || RTSCameraController.isActive()) {
            while (RTSCameraKeyMappings.FIELD_COMMAND_CAMERA.consumeClick()) { }
            reset();
            return;
        }
        while (RTSCameraKeyMappings.FIELD_COMMAND_CAMERA.consumeClick()) {
            if (MC.screen == null) requestedElevated = !requestedElevated;
        }
        if (!requestedElevated && !isTransitioning()) perspectiveTail = false;
    }

    public static void apply(Camera camera, float partialTick) {
        Player player = MC.player;
        if (player == null || MC.level == null || camera.getEntity() != player
                || RTSCameraController.isActive()) {
            reset();
            return;
        }

        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? 0.0D : Math.min(0.10D, (now - lastFrameNanos) * 1.0E-9D);
        lastFrameNanos = now;

        double transitionSeconds = requestedElevated
                ? RTSClientConfig.FIELD_CAMERA_ASCENT_SECONDS.get()
                : RTSClientConfig.FIELD_CAMERA_DESCENT_SECONDS.get();
        double elevationSmooth = transitionSeconds * RTSClientConfig.FIELD_CAMERA_ELEVATION_TIMING.get()
                * 10.0D
                / RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get();
        double horizontalSmooth = transitionSeconds * RTSClientConfig.FIELD_CAMERA_HORIZONTAL_TIMING.get()
                * 10.0D / RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get();
        double rotationSmooth = transitionSeconds * 12.0D
                / RTSClientConfig.FIELD_CAMERA_ROTATION_DAMPING.get()
                * RTSClientConfig.FIELD_CAMERA_ROTATION_TIMING.get();
        double fovSmooth = transitionSeconds * RTSClientConfig.FIELD_CAMERA_FOV_TIMING.get();

        ELEVATION.step(requestedElevated, elevationSmooth, dt);
        HORIZONTAL.step(requestedElevated, horizontalSmooth, dt);
        ROTATION.step(requestedElevated, rotationSmooth, dt);
        FOV.step(requestedElevated, fovSmooth, dt);
        WIND.step(requestedElevated, RTSClientConfig.FIELD_CAMERA_WIND_TRANSITION_SECONDS.get(), dt);
        CinematicLivingWindAudio.update(WIND.eased());

        if (!requestedElevated && ELEVATION.value() == 0.0D && HORIZONTAL.value() == 0.0D
                && ROTATION.value() == 0.0D && FOV.value() == 0.0D) {
            if (perspectiveTail && MC.options.getCameraType() == CameraType.FIRST_PERSON) {
                Vec3 liveEye = interpolatedAnchor(player, partialTick);
                ((CameraAccess) camera).recruitsRts$setPosition(liveEye.x, liveEye.y, liveEye.z);
            }
            clearTracking();
            return;
        }
        if (returnClipped && !requestedElevated) {
            // Positional return is finished. Only rotation/FOV remain: stay at the live eye.
            Vec3 eye = interpolatedAnchor(player, partialTick);
            float yaw = camera.getYRot();
            float pitch = Mth.lerp((float) ROTATION.eased(), camera.getXRot(),
                    RTSClientConfig.FIELD_CAMERA_DOWN_ANGLE.get().floatValue());
            ((CameraAccess) camera).recruitsRts$setPosition(eye.x, eye.y, eye.z);
            ((CameraAccess) camera).recruitsRts$setRotation(yaw, pitch);
            return;
        }
        returnClipped = false;
        perspectiveTail = true;

        Vec3 renderedVanillaPosition = camera.getPosition();
        float vanillaYaw = camera.getYRot();
        float vanillaPitch = camera.getXRot();
        Vec3 anchor = interpolatedAnchor(player, partialTick);
        Vec3 vanillaPosition = MC.options.getCameraType() == CameraType.FIRST_PERSON
                ? anchor : renderedVanillaPosition;
        Vec3 velocity = horizontalVelocity(player);

        double yawRate = 0.0D;
        if (smoothedAnchor == null || !elevatedLastFrame) {
            smoothedAnchor = anchor;
            smoothedVelocity = velocity;
            motionLead = Vec3.ZERO;
            smoothedYaw = vanillaYaw;
            lastVanillaYaw = vanillaYaw;
            collisionFraction = 1.0D;
        } else if (dt > 0.0D) {
            yawRate = Math.abs(Mth.wrapDegrees(vanillaYaw - lastVanillaYaw)) / dt;
            lastVanillaYaw = vanillaYaw;
            double positionAlpha = CinematicCameraMath.exponentialAlpha(
                    RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get(), dt);
            smoothedAnchor = smoothedAnchor.lerp(anchor, positionAlpha);
            smoothedVelocity = smoothedVelocity.lerp(velocity, positionAlpha);
            double rotationAlpha = CinematicCameraMath.exponentialAlpha(
                    RTSClientConfig.FIELD_CAMERA_ROTATION_DAMPING.get(), dt);
            smoothedYaw += (float) (Mth.wrapDegrees(vanillaYaw - smoothedYaw) * rotationAlpha);
        }
        elevatedLastFrame = true;

        double elevationBlend = ELEVATION.eased();
        double horizontalBlend = HORIZONTAL.eased();
        double arc = CinematicCameraMath.trajectoryArc(elevationBlend, horizontalBlend);
        double originBlend = Math.max(elevationBlend, horizontalBlend);
        double[] lead = CinematicCameraMath.stepMotionLead(motionLead.x, motionLead.z, velocity.x, velocity.z,
                yawRate, dt,
                RTSClientConfig.FIELD_CAMERA_PREDICTIVE_LEAD_SECONDS.get()
                        * RTSClientConfig.FIELD_CAMERA_PREDICTION_BOOST.get(),
                1.0D / RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get(),
                RTSClientConfig.FIELD_CAMERA_MAX_PREDICTION.get(),
                LEAD_BUILD_RATE, LEAD_RECOVER_RATE, LEAD_TURN_RECENTRE_RATE);
        motionLead = new Vec3(lead[0], 0.0D, lead[1]);
        // Full lead while elevated plus a transient overshoot mid-flight; it fades out with the
        // descent so the return never pushes the camera ahead into the player's head.
        Vec3 prediction = motionLead.scale(originBlend * (1.0D + 0.35D * arc));

        double yawRadians = Math.toRadians(smoothedYaw);
        Vec3 forward = new Vec3(-Math.sin(yawRadians), 0.0D, Math.cos(yawRadians));
        double displacement = RTSClientConfig.FIELD_CAMERA_DISPLACEMENT_SCALE.get();
        Vec3 target = vanillaPosition.lerp(smoothedAnchor, originBlend)
                .add(prediction)
                .add(0.0D, RTSClientConfig.FIELD_CAMERA_ELEVATION.get() * displacement * elevationBlend
                        + RTSClientConfig.FIELD_CAMERA_CURVE_LIFT.get() * arc, 0.0D)
                .subtract(forward.scale(RTSClientConfig.FIELD_CAMERA_BACK_DISTANCE.get()
                        * displacement * horizontalBlend
                        + RTSClientConfig.FIELD_CAMERA_CURVE_BACK.get() * arc));
        target = collide(smoothedAnchor, target, player, dt);

        if (!requestedElevated && MC.options.getCameraType() == CameraType.FIRST_PERSON
                && target.distanceToSqr(anchor) < HEAD_CLEARANCE * HEAD_CLEARANCE) {
            // The detached/third-person decision for this frame was already made before
            // Camera.setup, so hold the camera just outside the head for this one frame and end
            // the positional return. Next frame renders true first person; rotation/FOV finish
            // their own (sub-second) ease from the eye without any player model in view.
            Vec3 outward = target.subtract(anchor);
            if (outward.lengthSqr() < 1.0E-6D) outward = forward.scale(-1.0D).add(0.0D, 0.35D, 0.0D);
            target = anchor.add(outward.normalize().scale(HEAD_CLEARANCE));
            ELEVATION.reset();
            HORIZONTAL.reset();
            motionLead = Vec3.ZERO;
            perspectiveTail = false;
            returnClipped = true;
        }

        float finalYaw = Mth.rotLerp((float) ROTATION.eased(), vanillaYaw, smoothedYaw);
        float finalPitch = Mth.lerp((float) ROTATION.eased(), vanillaPitch,
                RTSClientConfig.FIELD_CAMERA_DOWN_ANGLE.get().floatValue());
        CameraAccess access = (CameraAccess) camera;
        access.recruitsRts$setPosition(target.x, target.y, target.z);
        access.recruitsRts$setRotation(finalYaw, finalPitch);
    }

    private static Vec3 interpolatedAnchor(Player player, float partialTick) {
        Entity root = player.getRootVehicle();
        if (root == player) {
            return new Vec3(
                    Mth.lerp(partialTick, player.xo, player.getX()),
                    Mth.lerp(partialTick, player.yo, player.getY()) + player.getEyeHeight(),
                    Mth.lerp(partialTick, player.zo, player.getZ())
            );
        }
        double passengerEyeOffset = player.getEyeY() - root.getY();
        return new Vec3(
                Mth.lerp(partialTick, root.xo, root.getX()),
                Mth.lerp(partialTick, root.yo, root.getY()) + passengerEyeOffset,
                Mth.lerp(partialTick, root.zo, root.getZ())
        );
    }

    private static Vec3 horizontalVelocity(Player player) {
        Entity root = player.getRootVehicle();
        return new Vec3((root.getX() - root.xo) * 20.0D, 0.0D, (root.getZ() - root.zo) * 20.0D);
    }

    private static Vec3 collide(Vec3 start, Vec3 desired, Player player, double dt) {
        Vec3 travel = desired.subtract(start);
        double distance = travel.length();
        if (distance < 1.0E-4D) return desired;

        Vec3 side = new Vec3(-travel.z, 0.0D, travel.x);
        side = side.lengthSqr() < 1.0E-6D ? new Vec3(1.0D, 0.0D, 0.0D) : side.normalize();
        Vec3[] offsets = {
                Vec3.ZERO,
                side.scale(CAMERA_RADIUS),
                side.scale(-CAMERA_RADIUS),
                new Vec3(0.0D, CAMERA_RADIUS, 0.0D),
                new Vec3(0.0D, -CAMERA_RADIUS, 0.0D)
        };
        double allowed = 1.0D;
        for (Vec3 offset : offsets) {
            HitResult hit = clipIgnoringFoliage(start.add(offset), desired.add(offset), player);
            if (hit.getType() != HitResult.Type.MISS) {
                double hitDistance = start.add(offset).distanceTo(hit.getLocation());
                allowed = Math.min(allowed, Math.max(0.0D, (hitDistance - 0.18D) / distance));
            }
        }

        if (allowed < collisionFraction) {
            collisionFraction = allowed;
        } else if (dt > 0.0D) {
            double alpha = CinematicCameraMath.exponentialAlpha(
                    RTSClientConfig.FIELD_CAMERA_COLLISION_SMOOTHING.get(), dt);
            collisionFraction += (allowed - collisionFraction) * alpha;
        }
        return start.add(travel.scale(CinematicCameraMath.clamp01(collisionFraction)));
    }

    private static HitResult clipIgnoringFoliage(Vec3 start, Vec3 desired, Player player) {
        Vec3 direction = desired.subtract(start);
        if (direction.lengthSqr() < 1.0E-8D) {
            return MC.level.clip(new ClipContext(start, desired,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        }
        direction = direction.normalize();
        Vec3 cursor = start;
        HitResult last = null;
        for (int skipped = 0; skipped < 24; skipped++) {
            HitResult hit = MC.level.clip(new ClipContext(cursor, desired,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
            last = hit;
            if (hit.getType() != HitResult.Type.BLOCK) return hit;
            BlockPos blockPos = ((BlockHitResult) hit).getBlockPos();
            if (!MC.level.getBlockState(blockPos).is(BlockTags.LEAVES)) return hit;
            Vec3 next = hit.getLocation().add(direction.scale(0.06D));
            for (int step = 0; step < 12 && BlockPos.containing(next).equals(blockPos); step++) {
                next = next.add(direction.scale(0.18D));
            }
            if (next.distanceToSqr(desired) < 1.0E-6D
                    || next.distanceToSqr(start) >= desired.distanceToSqr(start)) {
                return BlockHitResult.miss(desired, ((BlockHitResult) hit).getDirection(),
                        BlockPos.containing(desired));
            }
            cursor = next;
        }
        return last == null || (last.getType() == HitResult.Type.BLOCK
                && MC.level.getBlockState(((BlockHitResult) last).getBlockPos()).is(BlockTags.LEAVES))
                ? BlockHitResult.miss(desired, net.minecraft.core.Direction.UP, BlockPos.containing(desired))
                : last;
    }

    public static double fovAdjustment() {
        return RTSClientConfig.FIELD_CAMERA_FOV_ADJUSTMENT.get() * FOV.eased();
    }

    public static boolean isTransitioning() {
        return ELEVATION.value() > 0.0D || HORIZONTAL.value() > 0.0D;
    }

    public static boolean usesThirdPersonRendering() {
        if (requestedElevated) return true;
        if (returnClipped) return false;
        return isTransitioning() || perspectiveTail;
    }

    public static double renderProgress() {
        return Math.max(ELEVATION.eased(), HORIZONTAL.eased());
    }

    public static void reset() {
        requestedElevated = false;
        perspectiveTail = false;
        returnClipped = false;
        ELEVATION.reset();
        HORIZONTAL.reset();
        ROTATION.reset();
        FOV.reset();
        WIND.reset();
        CinematicLivingWindAudio.reset();
        lastFrameNanos = 0L;
        clearTracking();
    }

    private static void clearTracking() {
        smoothedAnchor = null;
        smoothedVelocity = Vec3.ZERO;
        motionLead = Vec3.ZERO;
        collisionFraction = 1.0D;
        elevatedLastFrame = false;
        returnClipped = false;
    }
}
