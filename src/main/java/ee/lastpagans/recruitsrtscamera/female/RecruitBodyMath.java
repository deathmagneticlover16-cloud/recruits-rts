package ee.lastpagans.recruitsrtscamera.female;

/**
 * Pure, deterministic per-recruit body profile. Every client and the server derive the same answer
 * from the recruit's UUID and the synced server config, so nothing is stored or sent.
 *
 * <p>Bust size is drawn from a normal distribution truncated to [min, max] by inverse-CDF sampling:
 * exact truncation with no rejection loop, so most soldiers sit near the mean and both extremes stay
 * rare but possible. The gender roll and the size roll use independent hash streams.
 */
public final class RecruitBodyMath {
    /** Wildfire's own bust-size scale tops out at 0.8. */
    public static final double WILDFIRE_MAX = 0.8D;

    public record Settings(double femaleShare, double mean, double spread, double min, double max) {
        public Settings {
            femaleShare = clamp(femaleShare, 0.0D, 1.0D);
            min = clamp(min, 0.0D, WILDFIRE_MAX);
            max = clamp(max, 0.0D, WILDFIRE_MAX);
            if (max < min) { double t = min; min = max; max = t; }
            mean = clamp(mean, min, max);
            spread = Math.max(1.0E-4D, spread);
        }
    }

    public record Profile(boolean female, float bust) {
        public static final Profile MALE = new Profile(false, 0.0F);
    }

    private RecruitBodyMath() { }

    public static Profile profile(long mostSignificant, long leastSignificant, Settings settings) {
        double genderRoll = unit(mix(mostSignificant ^ 0x5DEECE66DL, leastSignificant, 0x9E3779B97F4A7C15L));
        if (genderRoll >= settings.femaleShare()) return Profile.MALE;
        double sizeRoll = unit(mix(leastSignificant, mostSignificant ^ 0x2545F4914F6CDD1DL, 0xC2B2AE3D27D4EB4FL));
        return new Profile(true, (float) truncatedNormal(sizeRoll, settings));
    }

    /** Maps a uniform value in [0,1) to the truncated normal described by the settings. */
    public static double truncatedNormal(double uniform, Settings s) {
        if (s.max() - s.min() < 1.0E-9D) return s.min();
        double lo = cdf((s.min() - s.mean()) / s.spread());
        double hi = cdf((s.max() - s.mean()) / s.spread());
        double p = lo + clamp(uniform, 0.0D, 1.0D) * (hi - lo);
        p = clamp(p, 1.0E-12D, 1.0D - 1.0E-12D);
        return clamp(s.mean() + s.spread() * inverseCdf(p), s.min(), s.max());
    }

    /** Size bucket used to share meshes between soldiers; 0.025 steps are below what a player can see. */
    public static int bucket(float bust) {
        return (int) Math.round(clamp(bust, 0.0D, WILDFIRE_MAX) / 0.025D);
    }

    public static float bucketSize(int bucket) {
        return (float) (bucket * 0.025D);
    }

    // --- standard normal --------------------------------------------------------------------

    /** Standard normal CDF via the Abramowitz-Stegun 7.1.26 erf approximation (|error| < 1.5e-7). */
    public static double cdf(double z) {
        double x = Math.abs(z) / Math.sqrt(2.0D);
        double t = 1.0D / (1.0D + 0.3275911D * x);
        double erf = 1.0D - (((((1.061405429D * t - 1.453152027D) * t) + 1.421413741D) * t
                - 0.284496736D) * t + 0.254829592D) * t * Math.exp(-x * x);
        return z >= 0 ? 0.5D * (1.0D + erf) : 0.5D * (1.0D - erf);
    }

    /** Inverse standard normal CDF (Acklam's rational approximation, relative error < 1.2e-9). */
    public static double inverseCdf(double p) {
        final double[] a = {-3.969683028665376e+01, 2.209460984245205e+02, -2.759285104469687e+02,
                1.383577518672690e+02, -3.066479806614716e+01, 2.506628277459239e+00};
        final double[] b = {-5.447609879822406e+01, 1.615858368580409e+02, -1.556989798598866e+02,
                6.680131188771972e+01, -1.328068155288572e+01};
        final double[] c = {-7.784894002430293e-03, -3.223964580411365e-01, -2.400758277161838e+00,
                -2.549732539343734e+00, 4.374664141464968e+00, 2.938163982698783e+00};
        final double[] d = {7.784695709041462e-03, 3.224671290700398e-01, 2.445134137142996e+00,
                3.754408661907416e+00};
        double low = 0.02425D;
        if (p < low) {
            double q = Math.sqrt(-2.0D * Math.log(p));
            return (((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0D);
        }
        if (p > 1.0D - low) {
            double q = Math.sqrt(-2.0D * Math.log(1.0D - p));
            return -(((((c[0] * q + c[1]) * q + c[2]) * q + c[3]) * q + c[4]) * q + c[5])
                    / ((((d[0] * q + d[1]) * q + d[2]) * q + d[3]) * q + 1.0D);
        }
        double q = p - 0.5D;
        double r = q * q;
        return (((((a[0] * r + a[1]) * r + a[2]) * r + a[3]) * r + a[4]) * r + a[5]) * q
                / (((((b[0] * r + b[1]) * r + b[2]) * r + b[3]) * r + b[4]) * r + 1.0D);
    }

    // --- hashing ----------------------------------------------------------------------------

    private static long mix(long a, long b, long salt) {
        long z = a * 0xBF58476D1CE4E5B9L + Long.rotateLeft(b, 31) + salt;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double unit(long bits) {
        return (bits >>> 11) * 0x1.0p-53;
    }

    private static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }
}
