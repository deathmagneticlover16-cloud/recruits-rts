import ee.lastpagans.recruitsrtscamera.client.CinematicCameraMath;

public final class CinematicCameraMathSelfTest {
    public static void main(String[] args) {
        near(CinematicCameraMath.easeInOutSine(0.0D), 0.0D, "sine start");
        near(CinematicCameraMath.easeInOutSine(0.5D), 0.5D, "sine midpoint");
        near(CinematicCameraMath.easeInOutSine(1.0D), 1.0D, "sine end");
        near(CinematicCameraMath.easeInOutSine(-2.0D), 0.0D, "lower clamp");
        near(CinematicCameraMath.easeInOutSine(2.0D), 1.0D, "upper clamp");
        near(CinematicCameraMath.trajectoryArc(0.0D, 0.0D), 0.0D, "arc start");
        near(CinematicCameraMath.trajectoryArc(0.5D, 0.5D), 1.0D, "arc apex");
        near(CinematicCameraMath.trajectoryArc(1.0D, 1.0D), 0.0D, "arc end");
        near(CinematicCameraMath.predictionEnvelope(1.0D, 1.0D, 0.28D),
                0.28D, "settled predictive lead");
        require(CinematicCameraMath.predictionEnvelope(0.5D, 0.5D, 0.28D) <= 1.0D,
                "mid-transition predictive overshoot must remain bounded");

        CinematicCameraMath.Channel channel = new CinematicCameraMath.Channel();
        for (int i = 0; i < 51; i++) channel.step(true, 0.85D, 1.0D / 60.0D);
        require(channel.value() >= 0.94D && channel.value() <= 1.0D,
                "ascent must be approximately settled at its configured duration");
        for (int i = 0; i < 69; i++) channel.step(true, 0.85D, 1.0D / 60.0D);
        double beforeReverse = channel.value();
        channel.step(false, 0.65D, 1.0D / 60.0D);
        require(Math.abs(channel.value() - beforeReverse) <= 0.02D,
                "an interrupted hold must not snap");
        for (int i = 0; i < 39; i++) channel.step(false, 0.65D, 1.0D / 60.0D);
        require(channel.value() <= 0.06D, "descent must converge smoothly");

        CinematicCameraMath.Channel interrupted = new CinematicCameraMath.Channel();
        for (int i = 0; i < 20; i++) interrupted.step(true, 0.85D, 1.0D / 60.0D);
        double midway = interrupted.value();
        interrupted.step(false, 0.65D, 1.0D / 60.0D);
        require(Math.abs(interrupted.value() - midway) <= 0.04D,
                "a midway reversal must remain continuous");
        System.out.println("CinematicCameraMathSelfTest: all checks passed");
    }

    private static void near(double actual, double expected, String description) {
        require(Math.abs(actual - expected) <= 1.0E-12D,
                description + ": expected " + expected + ", got " + actual);
    }

    private static void require(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }
}
