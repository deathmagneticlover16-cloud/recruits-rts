package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.config.RTSClientConfig;

/** Gain-only bridge used by the optional LivingWind sound-instance mixin. */
public final class CinematicLivingWindAudio {
    private static volatile float multiplier = 1.0F;

    private CinematicLivingWindAudio() {
    }

    static void update(double easedTransition) {
        if (!RTSClientConfig.FIELD_CAMERA_LIVING_WIND_ENABLED.get()) {
            multiplier = 1.0F;
            return;
        }
        double maximum = RTSClientConfig.FIELD_CAMERA_LIVING_WIND_MAX_MULTIPLIER.get();
        multiplier = (float) (1.0D + (maximum - 1.0D) * CinematicCameraMath.clamp01(easedTransition));
    }

    public static float amplify(float originalGain) {
        if (originalGain <= 0.0F || multiplier <= 1.0001F) return originalGain;
        float safetyLimit = RTSClientConfig.FIELD_CAMERA_WIND_SAFETY_LIMIT.get().floatValue();
        return Math.min(Math.max(originalGain, safetyLimit), originalGain * multiplier);
    }

    public static float multiplier() {
        return multiplier;
    }

    public static void reset() {
        multiplier = 1.0F;
    }
}
