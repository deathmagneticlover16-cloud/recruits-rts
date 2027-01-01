import ee.lastpagans.recruitsrtscamera.female.RecruitBodyMath;

import java.util.SplittableRandom;

/** Pure checks for the female recruit profile: share, bell curve, rare extremes, determinism. */
public final class RecruitBodyMathSelfTest {
    private static int checks;

    public static void main(String[] args) {
        normalMath();
        defaults();
        edgeSettings();
        System.out.println("RecruitBodyMathSelfTest passed (" + checks + " checks)");
    }

    private static void normalMath() {
        check(Math.abs(RecruitBodyMath.cdf(0.0D) - 0.5D) < 1e-6, "cdf(0) = 0.5");
        check(Math.abs(RecruitBodyMath.cdf(1.959964D) - 0.975D) < 1e-5, "cdf(1.96) = 0.975");
        check(Math.abs(RecruitBodyMath.cdf(-1.0D) - 0.158655D) < 1e-5, "cdf(-1)");
        for (double p = 0.001D; p < 1.0D; p += 0.0137D) {
            check(Math.abs(RecruitBodyMath.cdf(RecruitBodyMath.inverseCdf(p)) - p) < 2e-6, "inverse round trip at " + p);
        }
    }

    private static void defaults() {
        var s = new RecruitBodyMath.Settings(0.5D, 0.55D, 0.09D, 0.33D, 0.80D);
        SplittableRandom random = new SplittableRandom(20270101L);
        int n = 200_000;
        int female = 0;
        int lowTail = 0;
        int highTail = 0;
        int nearMean = 0;
        double sum = 0.0D;
        double min = 1.0D;
        double max = 0.0D;
        for (int i = 0; i < n; i++) {
            long msb = random.nextLong();
            long lsb = random.nextLong();
            var profile = RecruitBodyMath.profile(msb, lsb, s);
            check(profile.equals(RecruitBodyMath.profile(msb, lsb, s)), "profile is deterministic");
            if (!profile.female()) continue;
            female++;
            double b = profile.bust();
            sum += b;
            min = Math.min(min, b);
            max = Math.max(max, b);
            if (b < 0.36D) lowTail++;
            if (b > 0.77D) highTail++;
            if (Math.abs(b - 0.55D) <= 0.09D) nearMean++;
        }
        double share = female / (double) n;
        double mean = sum / female;
        check(Math.abs(share - 0.5D) < 0.01D, "female share follows config: " + share);
        check(min >= 0.33D - 1e-6 && max <= 0.80D + 1e-6, "sizes stay inside [min,max]: " + min + ".." + max);
        check(Math.abs(mean - 0.55D) < 0.01D, "average size near configured mean: " + mean);
        double central = nearMean / (double) female;
        check(central > 0.62D && central < 0.75D, "about two thirds within one spread of average: " + central);
        double low = lowTail / (double) female;
        double high = highTail / (double) female;
        check(low > 0.002D && low < 0.03D, "very small sizes are rare but do occur: " + low);
        check(high > 0.0005D && high < 0.03D, "very large sizes are rare but do occur: " + high);
        System.out.printf("  defaults: share=%.3f mean=%.3f range=%.3f..%.3f within1sd=%.3f low=%.4f high=%.4f%n",
                share, mean, min, max, central, low, high);

        int buckets = 0;
        for (int b = RecruitBodyMath.bucket(0.33F); b <= RecruitBodyMath.bucket(0.80F); b++) buckets++;
        check(buckets <= 20, "mesh buckets stay few: " + buckets);
        check(RecruitBodyMath.bucket(0.551F) == RecruitBodyMath.bucket(0.549F), "nearby sizes share a mesh");
    }

    private static void edgeSettings() {
        var none = new RecruitBodyMath.Settings(0.0D, 0.55D, 0.09D, 0.33D, 0.8D);
        var all = new RecruitBodyMath.Settings(1.0D, 0.55D, 0.09D, 0.33D, 0.8D);
        SplittableRandom random = new SplittableRandom(7L);
        for (int i = 0; i < 2000; i++) {
            long a = random.nextLong();
            long b = random.nextLong();
            check(!RecruitBodyMath.profile(a, b, none).female(), "share 0 gives no women");
            check(RecruitBodyMath.profile(a, b, all).female(), "share 1 gives only women");
        }
        var swapped = new RecruitBodyMath.Settings(1.0D, 0.9D, 0.09D, 0.7D, 0.4D);
        check(swapped.min() == 0.4D && swapped.max() == 0.7D && swapped.mean() == 0.7D, "bad ranges are repaired");
        var fixed = new RecruitBodyMath.Settings(1.0D, 0.5D, 0.09D, 0.5D, 0.5D);
        check(RecruitBodyMath.truncatedNormal(0.3D, fixed) == 0.5D, "zero-width range returns that size");
        check(RecruitBodyMath.truncatedNormal(0.0D, all) >= 0.33D, "uniform 0 maps to the floor");
        check(RecruitBodyMath.truncatedNormal(1.0D, all) <= 0.8D, "uniform 1 maps to the ceiling");
        double previous = -1;
        for (double u = 0.0D; u <= 1.0D; u += 0.01D) {
            double v = RecruitBodyMath.truncatedNormal(u, all);
            check(v >= previous - 1e-9, "size mapping is monotonic");
            previous = v;
        }
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
