package ee.lastpagans.recruitsrtscamera.client;

/** Pure transition math shared by the cinematic camera and its wind gain envelope. */
public final class CinematicCameraMath {
    private CinematicCameraMath() {
    }

    /** Exact ease-in-out sine requested by the field-camera design. */
    public static double easeInOutSine(double value) {
        double clamped = clamp01(value);
        return -(Math.cos(Math.PI * clamped) - 1.0D) * 0.5D;
    }

    public static double exponentialAlpha(double damping, double deltaSeconds) {
        return 1.0D - Math.exp(-Math.max(0.0D, damping) * Math.max(0.0D, deltaSeconds));
    }

    public static double clamp01(double value) {
        return Math.max(0.0D, Math.min(1.0D, value));
    }

    /** Symmetric mid-transition bulge used to turn a diagonal into a real camera arc. */
    public static double trajectoryArc(double elevationBlend, double horizontalBlend) {
        double progress = clamp01((elevationBlend + horizontalBlend) * 0.5D);
        return Math.sin(Math.PI * progress);
    }

    /** Lead overshoots during travel, then settles to a small steady tracking fraction. */
    public static double predictionEnvelope(double elevationBlend, double horizontalBlend,
                                            double settledFraction) {
        return Math.min(1.0D, clamp01(settledFraction) * clamp01(elevationBlend)
                + trajectoryArc(elevationBlend, horizontalBlend));
    }

    /**
     * A critically damped, velocity-preserving scalar channel. Its velocity is not
     * reset when the target reverses, so interrupted holds remain position- and
     * velocity-continuous rather than starting a second canned animation.
     */
    public static final class Channel {
        private double value;
        private double velocity;

        public double value() {
            return value;
        }

        public double eased() {
            return easeInOutSine(value);
        }

        public void step(boolean active, double smoothSeconds, double deltaSeconds) {
            double target = active ? 1.0D : 0.0D;
            double dt = Math.max(0.0D, Math.min(0.10D, deltaSeconds));
            if (dt <= 0.0D) return;

            double smooth = Math.max(0.025D, smoothSeconds);
            // A critically damped response has 95% settled at omega*t ~= 4.75,
            // making the exposed duration match what players perceive as the move time.
            double omega = 4.75D / smooth;
            double x = omega * dt;
            double decay = 1.0D / (1.0D + x + 0.48D * x * x + 0.235D * x * x * x);
            double change = value - target;
            double temporary = (velocity + omega * change) * dt;
            velocity = (velocity - omega * temporary) * decay;
            value = target + (change + temporary) * decay;
            value = clamp01(value);

            if (Math.abs(value - target) < 1.0E-4D && Math.abs(velocity) < 1.0E-3D) {
                value = target;
                velocity = 0.0D;
            }
        }

        public void reset() {
            value = 0.0D;
            velocity = 0.0D;
        }
    }
}
