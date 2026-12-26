package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.HashMap;
import java.util.Map;

/**
 * Regiment cohesion: how effectively a regiment is operating as an organised body.
 *
 * <p>Sampled from bounded geometry: how far members are from their intended positions,
 * relative to a tolerance that depends on what the regiment is doing (an engaged line is not a
 * parade), and how many members are isolated from every comrade. Isolation uses a uniform grid,
 * so a sample is O(n) and never compares all pairs.</p>
 *
 * <p>Cohesion is a measurement. It never feeds back into tighter slot correction, which avoids
 * the "low cohesion forces harder correction, which lowers cohesion further" loop.</p>
 */
public final class CohesionMath {
    /** Reason bits reported to the UI for important changes. */
    public static final int REASON_MISALIGNED = 1;
    public static final int REASON_FRAGMENTED = 1 << 1;
    public static final int REASON_SHOCKED = 1 << 2;
    public static final int REASON_RECOVERING = 1 << 3;

    private CohesionMath() { }

    public enum Activity {
        HOLDING(1.0D), MARCHING(1.6D), ENGAGED(2.6D), CHARGING(2.0D);
        final double tolerance;
        Activity(double tolerance) { this.tolerance = tolerance; }
    }

    public record Sample(double raw, double alignment, double isolatedFraction) { }

    /**
     * Optional per-member output of one {@link #sample} pass, for the read-only inspection
     * overlay. Filled from the same measurements the regiment value uses; never a second
     * geometry pass. {@code deviation[i]} is NaN when the regiment is not slot-controlled.
     */
    public static final class MemberGeometry {
        public double[] deviation = new double[0];
        public boolean[] isolated = new boolean[0];
        public double tolerance;

        void reset(int n, double tolerance) {
            if (deviation.length != n) { deviation = new double[n]; isolated = new boolean[n]; }
            java.util.Arrays.fill(deviation, Double.NaN);
            java.util.Arrays.fill(isolated, false);
            this.tolerance = tolerance;
        }
    }

    /**
     * @param x member positions (x)
     * @param z member positions (z)
     * @param slotX intended positions, or null if the regiment has no slots (alignment then
     *              uses spread around the centre against the expected footprint)
     * @param spacing intended spacing between neighbours
     */
    public static Sample sample(double[] x, double[] z, double[] slotX, double[] slotZ,
                                double spacing, Activity activity) {
        return sample(x, z, slotX, slotZ, spacing, activity, null);
    }

    /** As {@link #sample(double[], double[], double[], double[], double, Activity)}, also filling {@code members}. */
    public static Sample sample(double[] x, double[] z, double[] slotX, double[] slotZ,
                                double spacing, Activity activity, MemberGeometry members) {
        int n = x == null ? 0 : Math.min(x.length, z.length);
        double space = Math.max(0.6D, Double.isFinite(spacing) ? spacing : 1.2D);
        double tolerance = space * (activity == null ? Activity.MARCHING : activity).tolerance;
        if (members != null) members.reset(n, tolerance);
        if (n == 0) return new Sample(0.0D, 0.0D, 1.0D);
        if (n == 1) {
            if (members != null && slotX != null && slotZ != null && slotX.length >= 1 && slotZ.length >= 1) {
                members.deviation[0] = Math.hypot(x[0] - slotX[0], z[0] - slotZ[0]);
            }
            return new Sample(1.0D, 1.0D, 0.0D);
        }

        // Slot error where a member has a slot reference (NaN = none), body spread for the rest:
        // partial references are kept instead of discarding every slot when one is missing.
        double slotError = 0.0D;
        int slotted = 0;
        boolean haveSlots = slotX != null && slotZ != null && slotX.length >= n && slotZ.length >= n;
        if (haveSlots) {
            for (int i = 0; i < n; i++) {
                if (!Double.isFinite(slotX[i]) || !Double.isFinite(slotZ[i])) continue;
                double d = Math.hypot(x[i] - slotX[i], z[i] - slotZ[i]);
                if (members != null) members.deviation[i] = d;
                // Linear inside tolerance, saturating at 1 well outside it: one man stuck on a
                // fence costs that one man, never the regiment.
                slotError += Math.min(1.0D, Math.max(0.0D, (d - 0.5D * tolerance) / (2.5D * tolerance)));
                slotted++;
            }
        }
        double errorTerm;
        if (slotted == n) {
            errorTerm = slotError / n;
        } else {
            double cx = 0.0D, cz = 0.0D;
            for (int i = 0; i < n; i++) { cx += x[i]; cz += z[i]; }
            cx /= n; cz /= n;
            double expected = space * Math.sqrt(n) * 0.6D + tolerance;
            double spread = 0.0D;
            for (int i = 0; i < n; i++) spread += Math.hypot(x[i] - cx, z[i] - cz);
            spread /= n;
            double spreadError = CapabilityMath.clamp01((spread - expected) / (expected * 1.5D));
            errorTerm = slotted == 0 ? spreadError
                    : (slotError + spreadError * (n - slotted)) / n;
        }

        double isolated = isolatedFraction(x, z, n, Math.max(3.0D * space, tolerance * 1.5D),
                members == null ? null : members.isolated);
        double alignment = 1.0D - errorTerm;
        double raw = CapabilityMath.clamp01(1.0D - 0.65D * errorTerm - 0.85D * isolated);
        return new Sample(raw, alignment, isolated);
    }

    static double isolatedFraction(double[] x, double[] z, int n, double radius) {
        return isolatedFraction(x, z, n, radius, null);
    }

    static double isolatedFraction(double[] x, double[] z, int n, double radius, boolean[] isolatedOut) {
        Map<Long, int[]> cells = new HashMap<>();
        for (int i = 0; i < n; i++) {
            long key = key((int) Math.floor(x[i] / radius), (int) Math.floor(z[i] / radius));
            int[] bucket = cells.get(key);
            if (bucket == null) cells.put(key, new int[]{i});
            else {
                int[] grown = java.util.Arrays.copyOf(bucket, bucket.length + 1);
                grown[bucket.length] = i;
                cells.put(key, grown);
            }
        }
        double r2 = radius * radius;
        int isolated = 0;
        for (int i = 0; i < n; i++) {
            int cx = (int) Math.floor(x[i] / radius), cz = (int) Math.floor(z[i] / radius);
            boolean neighbour = false;
            for (int dx = -1; dx <= 1 && !neighbour; dx++) {
                for (int dz = -1; dz <= 1 && !neighbour; dz++) {
                    int[] bucket = cells.get(key(cx + dx, cz + dz));
                    if (bucket == null) continue;
                    for (int j : bucket) {
                        if (j == i) continue;
                        double ex = x[i] - x[j], ez = z[i] - z[j];
                        if (ex * ex + ez * ez <= r2) { neighbour = true; break; }
                    }
                }
            }
            if (!neighbour) {
                isolated++;
                if (isolatedOut != null && i < isolatedOut.length) isolatedOut[i] = true;
            }
        }
        return (double) isolated / n;
    }

    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xffffffffL); }

    /**
     * Smooth cohesion toward a raw sample. Ordinary losses are damped and partly absorbed by
     * Discipline; a severe drop (raw far below current) lands quickly. Recovery is paced by
     * Discipline.
     */
    public static double smooth(double current, double raw, double seconds, double discipline) {
        double c = CapabilityMath.clamp01(Double.isFinite(current) ? current : 1.0D);
        double r = CapabilityMath.clamp01(raw);
        double dt = Math.max(0.0D, Math.min(5.0D, seconds));
        if (r < c) {
            double gap = c - r;
            double resisted = gap * (1.0D - CapabilityMath.disruptionResistance(discipline));
            double rate = gap > 0.30D ? 1.6D : 0.35D; // per second
            return Math.max(r, c - resisted * Math.min(1.0D, rate * dt));
        }
        return Math.min(r, c + CapabilityMath.cohesionRecoveryPerSecond(discipline) * dt);
    }

    /** Immediate disruption (a charge, a volley into a dense body), partly resisted by Discipline. */
    public static double disrupt(double current, double amount, double discipline) {
        double loss = Math.max(0.0D, amount) * (1.0D - CapabilityMath.disruptionResistance(discipline));
        return CapabilityMath.clamp01(current - loss);
    }

    public static int reasons(double previous, double current, Sample sample, boolean shocked) {
        int bits = 0;
        if (sample != null && sample.alignment() < 0.6D) bits |= REASON_MISALIGNED;
        if (sample != null && sample.isolatedFraction() > 0.2D) bits |= REASON_FRAGMENTED;
        if (shocked) bits |= REASON_SHOCKED;
        if (current > previous + 1.0E-3D && current < 0.95D) bits |= REASON_RECOVERING;
        return bits;
    }
}
