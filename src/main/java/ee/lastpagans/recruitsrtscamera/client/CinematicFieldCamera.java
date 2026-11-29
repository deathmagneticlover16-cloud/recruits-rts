package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;
import ee.lastpagans.recruitsrtscamera.mixin.CameraAccess;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Hold-only field view anchored to the live player. This never replaces the
 * camera entity and never writes player, rider, mount or input state.
 */
public final class CinematicFieldCamera {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final CinematicCameraMath.Channel POSITION = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel ROTATION = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel FOV = new CinematicCameraMath.Channel();
    private static final CinematicCameraMath.Channel WIND = new CinematicCameraMath.Channel();
    private static final double CAMERA_RADIUS = 0.28D;

    private static long lastFrameNanos;
    private static Vec3 smoothedAnchor;
    private static Vec3 smoothedVelocity = Vec3.ZERO;
    private static float smoothedYaw;
    private static double collisionFraction = 1.0D;
    private static boolean elevatedLastFrame;

    private CinematicFieldCamera() {
    }

    public static void clientTick() {
        if (MC.player == null || MC.level == null) reset();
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

        boolean held = MC.screen == null && RTSCameraKeyMappings.FIELD_COMMAND_CAMERA.isDown();
        double transitionSeconds = held
                ? RTSClientConfig.FIELD_CAMERA_ASCENT_SECONDS.get()
                : RTSClientConfig.FIELD_CAMERA_DESCENT_SECONDS.get();
        double positionSmooth = transitionSeconds * 10.0D
                / RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get();
        double rotationSmooth = transitionSeconds * 12.0D
                / RTSClientConfig.FIELD_CAMERA_ROTATION_DAMPING.get();

        POSITION.step(held, positionSmooth, dt);
        ROTATION.step(held, rotationSmooth, dt);
        FOV.step(held, transitionSeconds, dt);
        WIND.step(held, RTSClientConfig.FIELD_CAMERA_WIND_TRANSITION_SECONDS.get(), dt);
        CinematicLivingWindAudio.update(WIND.eased());

        if (!held && POSITION.value() == 0.0D && ROTATION.value() == 0.0D && FOV.value() == 0.0D) {
            clearTracking();
            return;
        }

        Vec3 vanillaPosition = camera.getPosition();
        float vanillaYaw = camera.getYRot();
        float vanillaPitch = camera.getXRot();
        Vec3 anchor = interpolatedAnchor(player, partialTick);
        Vec3 velocity = horizontalVelocity(player);

        if (smoothedAnchor == null || !elevatedLastFrame) {
            smoothedAnchor = anchor;
            smoothedVelocity = velocity;
            smoothedYaw = vanillaYaw;
            collisionFraction = 1.0D;
        } else if (dt > 0.0D) {
            double positionAlpha = CinematicCameraMath.exponentialAlpha(
                    RTSClientConfig.FIELD_CAMERA_POSITION_DAMPING.get(), dt);
            smoothedAnchor = smoothedAnchor.lerp(anchor, positionAlpha);
            smoothedVelocity = smoothedVelocity.lerp(velocity, positionAlpha);
            double rotationAlpha = CinematicCameraMath.exponentialAlpha(
                    RTSClientConfig.FIELD_CAMERA_ROTATION_DAMPING.get(), dt);
            smoothedYaw += (float) (Mth.wrapDegrees(vanillaYaw - smoothedYaw) * rotationAlpha);
        }
        elevatedLastFrame = true;

        Vec3 prediction = smoothedVelocity.scale(RTSClientConfig.FIELD_CAMERA_PREDICTIVE_LEAD_SECONDS.get());
        double maxPrediction = RTSClientConfig.FIELD_CAMERA_MAX_PREDICTION.get();
        if (prediction.horizontalDistanceSqr() > maxPrediction * maxPrediction && maxPrediction > 0.0D) {
            prediction = prediction.normalize().scale(maxPrediction);
        } else if (maxPrediction <= 0.0D) {
            prediction = Vec3.ZERO;
        }

        double yawRadians = Math.toRadians(smoothedYaw);
        Vec3 forward = new Vec3(-Math.sin(yawRadians), 0.0D, Math.cos(yawRadians));
        Vec3 target = smoothedAnchor
                .add(prediction)
                .add(0.0D, RTSClientConfig.FIELD_CAMERA_ELEVATION.get(), 0.0D)
                .subtract(forward.scale(RTSClientConfig.FIELD_CAMERA_BACK_DISTANCE.get()));
        target = collide(smoothedAnchor, target, player, dt);

        double positionBlend = POSITION.eased();
        Vec3 finalPosition = vanillaPosition.lerp(target, positionBlend);
        float finalYaw = Mth.rotLerp((float) ROTATION.eased(), vanillaYaw, smoothedYaw);
        float finalPitch = Mth.lerp((float) ROTATION.eased(), vanillaPitch,
                RTSClientConfig.FIELD_CAMERA_DOWN_ANGLE.get().floatValue());
        CameraAccess access = (CameraAccess) camera;
        access.recruitsRts$setPosition(finalPosition.x, finalPosition.y, finalPosition.z);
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
            HitResult hit = MC.level.clip(new ClipContext(
                    start.add(offset), desired.add(offset),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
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

    public static double fovAdjustment() {
        return RTSClientConfig.FIELD_CAMERA_FOV_ADJUSTMENT.get() * FOV.eased();
    }

    public static boolean isTransitioning() {
        return POSITION.value() > 0.0D;
    }

    public static void reset() {
        POSITION.reset();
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
        collisionFraction = 1.0D;
        elevatedLastFrame = false;
    }
}
