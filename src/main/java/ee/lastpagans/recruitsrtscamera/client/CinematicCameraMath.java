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
     * Motion lead for the elevated field camera: the view travels slightly further than the
     * player while moving and only "catches up" (lead decays to zero) once movement stops or the
     * view turns. {@code leadSeconds} is the visible lead; {@code anchorLagSeconds} compensates
     * for the anchor smoothing so the net lead is not cancelled by damping lag.
     *
     * Returns the next {x, z} lead offset.
     *
     * @param yawRate       absolute view yaw rate, degrees/s
     * @param maxLead       hard horizontal cap in blocks (0 disables lead)
     * @param buildRate     1/s response while the desired lead grows
     * @param recoverRate   1/s response while the desired lead shrinks (stopping/turning)
     * @param turnRecentre  yaw rate at which lead is fully withdrawn
     */
    public static double[] stepMotionLead(double currentX, double currentZ, double velocityX, double velocityZ,
                                          double yawRate, double deltaSeconds, double leadSeconds,
                                          double anchorLagSeconds, double maxLead, double buildRate,
                                          double recoverRate, double turnRecentre) {
        if (maxLead <= 0.0D) return new double[] {0.0D, 0.0D};
        double turnFactor = 1.0D - clamp01(Math.abs(yawRate) / Math.max(1.0D, turnRecentre));
        double seconds = Math.max(0.0D, leadSeconds) + Math.max(0.0D, anchorLagSeconds);
        double desiredX = velocityX * seconds * turnFactor;
        double desiredZ = velocityZ * seconds * turnFactor;
        double desiredLength = Math.hypot(desiredX, desiredZ);
        if (desiredLength > maxLead) {
            desiredX *= maxLead / desiredLength;
            desiredZ *= maxLead / desiredLength;
            desiredLength = maxLead;
        }
        double currentLength = Math.hypot(currentX, currentZ);
        double rate = desiredLength >= currentLength ? buildRate : recoverRate;
        double alpha = exponentialAlpha(rate, Math.min(0.10D, deltaSeconds));
        double nextX = currentX + (desiredX - currentX) * alpha;
        double nextZ = currentZ + (desiredZ - currentZ) * alpha;
        if (Math.hypot(nextX, nextZ) < 1.0E-3D && desiredLength < 1.0E-3D) return new double[] {0.0D, 0.0D};
        return new double[] {nextX, nextZ};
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
