package ee.lastpagans.recruitsrtscamera.formation;

import java.util.Collection;
import java.util.UUID;

/**
 * Dependency-free Discipline-driven irregularity of ranks and files. A poorly drilled regiment
 * stands in visibly uneven ranks; a disciplined one dresses its lines almost exactly.
 *
 * <p>The offset is a fixed property of each soldier (hash of his UUID), so it never jitters,
 * and it is applied only to the controller's desired position: the canonical logical slot
 * (used for rank refill and assignment) is unchanged. The amplitude is a monotonic function of
 * Discipline: about a third of a rank's depth at 30, much tighter at 60, negligible at 90+,
 * and always smaller across the line than along its depth.</p>
 *
 * <p>Collision safety (Update 4): each axis amplitude is also clamped to
 * {@code (spacing - footprint - clearance) / 2}. Two neighbours can approach by at most twice
 * the amplitude along an axis, so adjacent men (same rank, same file or diagonal) always keep
 * at least {@code footprint + clearance} on one axis and their footprints never intersect.
 * Constant work per soldier; no neighbour scans. Where the spacing is too tight for any
 * raggedness, the line simply stands straight.</p>
 */
public final class FormationIrregularity {
    /** Fraction of the rank depth a soldier may stand off his slot (front/back) at Discipline 30. */
    public static final double DEPTH_AT_30 = 0.34D;
    /** Lateral deviation relative to the depth deviation. */
    public static final double LATERAL_RATIO = 0.55D;
    public static final double MAX_DEPTH_FRACTION = 0.45D;
    public static final double DEFAULT_FOOTPRINT = 0.6D;
    public static final double DEFAULT_CLEARANCE = 0.12D;

    private FormationIrregularity() { }

    /** Depth deviation as a fraction of rank depth for a Discipline value (0..100). */
    public static double depthFraction(double discipline) {
        double d = Double.isFinite(discipline) ? Math.max(0.0D, Math.min(100.0D, discipline)) : 30.0D;
        double fraction = DEPTH_AT_30 * Math.pow((100.0D - d) / 70.0D, 1.6D);
        return Math.min(MAX_DEPTH_FRACTION, fraction);
    }

    public static double lateralFraction(double discipline) {
        return depthFraction(discipline) * LATERAL_RATIO;
    }

    /** Stable per-soldier value in [-1, 1] for an axis (0 = depth, 1 = lateral). */
    public static double noise(UUID soldier, int axis) {
        if (soldier == null) return 0.0D;
        long bits = axis == 0 ? soldier.getMostSignificantBits() : soldier.getLeastSignificantBits();
        bits ^= (bits >>> 33);
        bits *= 0xff51afd7ed558ccdL;
        bits ^= (bits >>> 33);
        bits *= 0xc4ceb9fe1a85ec53L;
        bits ^= (bits >>> 33);
        // Two uniform halves summed: a softer, centre-weighted spread (most men near the line).
        double a = ((bits & 0xFFFFL) / 65535.0D) * 2.0D - 1.0D;
        double b = (((bits >>> 16) & 0xFFFFL) / 65535.0D) * 2.0D - 1.0D;
        return (a + b) * 0.5D;
    }

    /**
     * Desired offset for one soldier.
     *
     * @param rankDepth distance between ranks of this formation (footprint-aware: mounted
     *                  formations already have larger spacing)
     * @param fileWidth distance between neighbours in a rank
     */
    public static FormationSlotMath.Offset apply(FormationSlotMath.Offset canonical, UUID soldier, double discipline,
                                                 double rankDepth, double fileWidth) {
        return apply(canonical, soldier, discipline, rankDepth, fileWidth, DEFAULT_FOOTPRINT, DEFAULT_CLEARANCE);
    }

    /**
     * Desired offset for one soldier, collision-safe for the given footprint.
     *
     * @param footprint widest body (or mount) in the formation, blocks
     * @param clearance required gap between neighbouring footprints, blocks
     */
    public static FormationSlotMath.Offset apply(FormationSlotMath.Offset canonical, UUID soldier, double discipline,
                                                 double rankDepth, double fileWidth, double footprint, double clearance) {
        if (canonical == null) return null;
        double depth = depthFraction(discipline);
        if (depth < 1.0E-3D) return canonical;
        double depthAmplitude = Math.min(depth * Math.max(0.0D, rankDepth), safeAmplitude(rankDepth, footprint, clearance));
        double lateralAmplitude = Math.min(depth * LATERAL_RATIO * Math.max(0.0D, fileWidth),
                safeAmplitude(fileWidth, footprint, clearance));
        double back = noise(soldier, 0) * depthAmplitude;
        double right = noise(soldier, 1) * lateralAmplitude;
        return new FormationSlotMath.Offset(canonical.right() + right, canonical.back() + back);
    }

    /** Largest per-soldier deviation along an axis that keeps neighbours apart. */
    public static double safeAmplitude(double spacing, double footprint, double clearance) {
        double f = Double.isFinite(footprint) ? Math.max(0.0D, footprint) : DEFAULT_FOOTPRINT;
        double c = Double.isFinite(clearance) ? Math.max(0.0D, clearance) : DEFAULT_CLEARANCE;
        if (!Double.isFinite(spacing)) return 0.0D;
        return Math.max(0.0D, (spacing - f - c) * 0.5D);
    }

    /** Smallest positive gap between distinct values (rank depth or file width), bounded. */
    public static double step(Collection<Double> values, double fallback) {
        if (values == null || values.isEmpty()) return fallback;
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).filter(Double::isFinite).sorted().toArray();
        double best = Double.POSITIVE_INFINITY;
        for (int i = 1; i < sorted.length; i++) {
            double gap = sorted[i] - sorted[i - 1];
            if (gap > 0.3D && gap < best) best = gap;
        }
        return Double.isFinite(best) ? Math.max(0.6D, Math.min(4.0D, best)) : fallback;
    }
}
