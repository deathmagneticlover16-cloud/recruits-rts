package ee.lastpagans.recruitsrtscamera.formation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Dependency-free formation geometry and stable minimum-distance slot assignment. */
public final class FormationSlotMath {
    private FormationSlotMath() {
    }

    public static List<Offset> create(
            FormationKind kind,
            int count,
            double spacing,
            int requestedRanks,
            double frontageWidth,
            boolean mounted
    ) {
        if (count <= 0) return List.of();
        // Ordinary mounted formations need substantially more room for their collision
        // bodies. Loose spacing is already explicit and must not receive this again.
        double mountedScale = mounted ? 1.7D * (spacing <= 1.10D ? 1.30D : 1.0D) : 1.0D;
        double side = Math.max(1.0D, 1.02D * spacing) * mountedScale;
        double depth = Math.max(1.1D, 1.12D * spacing) * mountedScale;
        List<Offset> result = new ArrayList<>(count);
        switch (kind == null ? FormationKind.MARCH : kind) {
            // A march is a road column. Keep two files for normal groups and a single
            // file for tiny groups instead of allowing it to widen into a square grid.
            case MARCH -> addGrid(result, count, count < 4 ? 1 : 2, side, depth);
            case LINE -> {
                int ranks = requestedRanks > 0 ? requestedRanks
                        : frontageWidth > 0.0D ? Math.max(1,
                        (int) Math.ceil(count / Math.max(1.0D, frontageWidth / side))) : 2;
                int columns = Math.max(1, (int) Math.ceil(count / (double) ranks));
                addGrid(result, count, columns, side, depth);
            }
            case SQUARE -> addGrid(result, count, (int) Math.ceil(Math.sqrt(count)), side, depth);
            case TRIANGLE -> {
                for (int row = 0; result.size() < count; row++) {
                    int width = row * 2 + 1;
                    for (int column = 0; column < width && result.size() < count; column++) {
                        result.add(new Offset((column - (width - 1) / 2.0D) * side, row * depth));
                    }
                }
            }
            case RING -> {
                double radius = Math.max(side, count * side / (Math.PI * 2.0D));
                for (int i = 0; i < count; i++) {
                    double angle = Math.PI * 2.0D * i / count;
                    result.add(new Offset(Math.cos(angle) * radius, Math.sin(angle) * radius));
                }
            }
            case CIRCLE, BUBBLE -> addDisk(result, count, side, depth);
            case HOLLOW_SQUARE -> addHollowSquare(result, count, side, depth);
            case VEE -> {
                result.add(new Offset(0.0D, 0.0D));
                for (int i = 1; i < count; i++) {
                    int rank = (i + 1) / 2;
                    result.add(new Offset((i % 2 == 1 ? -rank : rank) * side, rank * depth));
                }
            }
            case CAVALRY_WEDGE -> addCavalryWedge(result, count, side, depth);
            case SPEAR_HEDGE -> {
                // Compact block, 2–4 ranks, shoulder to shoulder so rear spears reach past the
                // front rank. Row 0 is the front; spearmen are assigned to it first.
                int ranks = requestedRanks >= SpecializedFormationRules.MIN_HEDGE_RANKS
                        ? Math.min(SpecializedFormationRules.MAX_HEDGE_RANKS, requestedRanks)
                        : SpecializedFormationRules.hedgeRanks(count);
                int columns = Math.max(1, (int) Math.ceil(count / (double) ranks));
                addGrid(result, count, columns, Math.max(0.92D, side * 0.9D), Math.max(0.95D, depth * 0.85D));
            }
            case PIKE_BLOCK -> {
                // Ordered close ranks, deeper than the hedge; pikemen take the front first.
                int ranks = requestedRanks >= SpecializedFormationRules.MIN_PIKE_RANKS
                        ? Math.min(SpecializedFormationRules.MAX_PIKE_RANKS, requestedRanks)
                        : SpecializedFormationRules.pikeRanks(count);
                int columns = Math.max(1, (int) Math.ceil(count / (double) ranks));
                addGrid(result, count, columns, Math.max(0.88D, side * 0.85D), Math.max(0.92D, depth * 0.8D));
            }
        }
        center(result);
        return List.copyOf(result);
    }

    private static void addCavalryWedge(
            List<Offset> result, int count, double side, double depth
    ) {
        for (int row = 0; result.size() < count; row++) {
            int width = row + 1;
            for (int column = 0; column < width && result.size() < count; column++) {
                result.add(new Offset((column - (width - 1) / 2.0D) * side, row * depth));
            }
        }
    }

    /** Deep enough that a thousand-man block still fits its allotted frontage. */
    public static final int MAX_RANKS = 64;

    /** Exact Hungarian matching up to this size; larger groups use spatial bisection. */
    static final int EXACT_ASSIGNMENT_LIMIT = 120;
    private static final int BISECTION_LEAF = 48;

    /**
     * Optimal assignment for normal groups. Large groups (hundreds to thousands of recruits)
     * use a locality-preserving recursive bisection: both sets are centred on their own
     * centroid (shape matching, so a distant army keeps its internal order), split at the
     * median along the slot set's principal axis, and matched exactly at small leaves.
     *
     * <p>The previous large-group fallback was order-dependent greedy nearest-slot. Early
     * soldiers took the good slots and the tail inherited leftovers across the formation, so
     * big blocks crossed through themselves, lost cohesion and left "slow" stragglers.</p>
     */
    public static int[] assign(List<Point> units, List<Point> slots) {
        int count = Math.min(units.size(), slots.size());
        if (count <= 0) return new int[0];
        if (count <= EXACT_ASSIGNMENT_LIMIT) return exact(units, slots, identity(count), identity(count));
        double[] unitCentroid = centroid(units, count);
        double[] slotCentroid = centroid(slots, count);
        double[] ux = new double[count];
        double[] uz = new double[count];
        double[] sx = new double[count];
        double[] sz = new double[count];
        for (int i = 0; i < count; i++) {
            ux[i] = units.get(i).x - unitCentroid[0];
            uz[i] = units.get(i).z - unitCentroid[1];
            sx[i] = slots.get(i).x - slotCentroid[0];
            sz[i] = slots.get(i).z - slotCentroid[1];
        }
        int[] result = new int[count];
        bisect(units, slots, ux, uz, sx, sz, identity(count), identity(count), result);
        return result;
    }

    private static void bisect(List<Point> units, List<Point> slots, double[] ux, double[] uz,
                               double[] sx, double[] sz, int[] unitIds, int[] slotIds, int[] result) {
        int n = unitIds.length;
        if (n <= BISECTION_LEAF) {
            int[] local = exact(units, slots, unitIds, slotIds);
            for (int i = 0; i < n; i++) result[unitIds[i]] = slotIds[local[i]];
            return;
        }
        // Principal axis of this slot subset (2x2 covariance), so a long line splits along its
        // frontage and a deep column along its depth.
        double mx = 0.0D, mz = 0.0D;
        for (int id : slotIds) { mx += sx[id]; mz += sz[id]; }
        mx /= n;
        mz /= n;
        double cxx = 0.0D, czz = 0.0D, cxz = 0.0D;
        for (int id : slotIds) {
            double dx = sx[id] - mx, dz = sz[id] - mz;
            cxx += dx * dx;
            czz += dz * dz;
            cxz += dx * dz;
        }
        double angle = 0.5D * Math.atan2(2.0D * cxz, cxx - czz);
        double ax = Math.cos(angle), az = Math.sin(angle);
        Integer[] sortedUnits = sortedBy(unitIds, id -> ux[id] * ax + uz[id] * az);
        Integer[] sortedSlots = sortedBy(slotIds, id -> sx[id] * ax + sz[id] * az);
        int half = n / 2;
        int[] lowUnits = new int[half], highUnits = new int[n - half];
        int[] lowSlots = new int[half], highSlots = new int[n - half];
        for (int i = 0; i < n; i++) {
            if (i < half) {
                lowUnits[i] = sortedUnits[i];
                lowSlots[i] = sortedSlots[i];
            } else {
                highUnits[i - half] = sortedUnits[i];
                highSlots[i - half] = sortedSlots[i];
            }
        }
        bisect(units, slots, ux, uz, sx, sz, lowUnits, lowSlots, result);
        bisect(units, slots, ux, uz, sx, sz, highUnits, highSlots, result);
    }

    private static Integer[] sortedBy(int[] ids, java.util.function.IntToDoubleFunction key) {
        Integer[] boxed = new Integer[ids.length];
        for (int i = 0; i < ids.length; i++) boxed[i] = ids[i];
        // Tie-break by id so the result is deterministic across ticks and servers.
        java.util.Arrays.sort(boxed, (a, b) -> {
            int compared = Double.compare(key.applyAsDouble(a), key.applyAsDouble(b));
            return compared != 0 ? compared : Integer.compare(a, b);
        });
        return boxed;
    }

    /** Exact matching of a subset; returns, per unit position i, the index into slotIds. */
    private static int[] exact(List<Point> units, List<Point> slots, int[] unitIds, int[] slotIds) {
        int n = unitIds.length;
        double[][] costs = new double[n][n];
        for (int i = 0; i < n; i++) {
            Point unit = units.get(unitIds[i]);
            for (int j = 0; j < n; j++) {
                Point slot = slots.get(slotIds[j]);
                double dx = unit.x - slot.x;
                double dz = unit.z - slot.z;
                costs[i][j] = dx * dx + dz * dz;
            }
        }
        return hungarian(costs);
    }

    private static int[] identity(int count) {
        int[] ids = new int[count];
        for (int i = 0; i < count; i++) ids[i] = i;
        return ids;
    }

    private static double[] centroid(List<Point> points, int count) {
        double x = 0.0D, z = 0.0D;
        for (int i = 0; i < count; i++) {
            x += points.get(i).x;
            z += points.get(i).z;
        }
        return new double[] {x / count, z / count};
    }

    /** Selects the rank count whose production grid most closely matches an authored width. */
    public static int bestRanksForWidth(
            int count, double targetWidth, double spacing, boolean mounted
    ) {
        int safeCount = Math.max(1, count);
        double mountedScale = mounted ? 1.7D * (spacing <= 1.10D ? 1.30D : 1.0D) : 1.0D;
        double side = Math.max(1.0D, 1.02D * spacing) * mountedScale;
        int bestRanks = 1;
        double bestError = Double.POSITIVE_INFINITY;
        for (int ranks = 1; ranks <= Math.min(MAX_RANKS, safeCount); ranks++) {
            int columns = (int) Math.ceil(safeCount / (double) ranks);
            double width = Math.max(0.0D, (columns - 1) * side);
            double error = Math.abs(width - Math.max(0.0D, targetWidth));
            if (error < bestError) {
                bestError = error;
                bestRanks = ranks;
            }
        }
        return bestRanks;
    }

    private static int[] hungarian(double[][] costs) {
        int n = costs.length;
        double[] u = new double[n + 1];
        double[] v = new double[n + 1];
        int[] p = new int[n + 1];
        int[] way = new int[n + 1];
        for (int i = 1; i <= n; i++) {
            p[0] = i;
            int j0 = 0;
            double[] min = new double[n + 1];
            boolean[] used = new boolean[n + 1];
            Arrays.fill(min, Double.POSITIVE_INFINITY);
            do {
                used[j0] = true;
                int i0 = p[j0];
                double delta = Double.POSITIVE_INFINITY;
                int j1 = 0;
                for (int j = 1; j <= n; j++) {
                    if (used[j]) continue;
                    double current = costs[i0 - 1][j - 1] - u[i0] - v[j];
                    if (current < min[j]) {
                        min[j] = current;
                        way[j] = j0;
                    }
                    if (min[j] < delta) {
                        delta = min[j];
                        j1 = j;
                    }
                }
                for (int j = 0; j <= n; j++) {
                    if (used[j]) {
                        u[p[j]] += delta;
                        v[j] -= delta;
                    } else {
                        min[j] -= delta;
                    }
                }
                j0 = j1;
            } while (p[j0] != 0);
            do {
                int j1 = way[j0];
                p[j0] = p[j1];
                j0 = j1;
            } while (j0 != 0);
        }
        int[] result = new int[n];
        for (int j = 1; j <= n; j++) result[p[j] - 1] = j - 1;
        return result;
    }

    private static void addGrid(List<Offset> result, int count, int columns, double side, double depth) {
        for (int i = 0; i < count; i++) {
            int row = i / columns;
            int rowCount = Math.min(columns, count - row * columns);
            int column = i % columns;
            result.add(new Offset((column - (rowCount - 1) / 2.0D) * side, row * depth));
        }
    }

    private static void addDisk(List<Offset> result, int count, double side, double depth) {
        result.add(new Offset(0.0D, 0.0D));
        for (int ring = 1; result.size() < count; ring++) {
            int capacity = ring * 6;
            for (int i = 0; i < capacity && result.size() < count; i++) {
                double angle = Math.PI * 2.0D * i / capacity;
                result.add(new Offset(Math.cos(angle) * ring * side, Math.sin(angle) * ring * depth));
            }
        }
    }

    private static void addHollowSquare(List<Offset> result, int count, double side, double depth) {
        int width = Math.max(2, (int) Math.ceil((count + 4) / 4.0D));
        int edge = Math.max(1, width - 1);
        int perimeter = Math.max(1, width * 4 - 4);
        double half = edge / 2.0D;
        for (int i = 0; i < count; i++) {
            int position = i * perimeter / count;
            int sideIndex = Math.min(3, position / edge);
            int along = position % edge;
            result.add(switch (sideIndex) {
                case 0 -> new Offset((along - half) * side, -half * depth);
                case 1 -> new Offset(half * side, (along - half) * depth);
                case 2 -> new Offset((half - along) * side, half * depth);
                default -> new Offset(-half * side, (half - along) * depth);
            });
        }
    }

    private static void center(List<Offset> offsets) {
        double right = offsets.stream().mapToDouble(Offset::right).average().orElse(0.0D);
        double back = offsets.stream().mapToDouble(Offset::back).average().orElse(0.0D);
        for (int i = 0; i < offsets.size(); i++) {
            Offset offset = offsets.get(i);
            offsets.set(i, new Offset(offset.right - right, offset.back - back));
        }
    }

    public record Offset(double right, double back) {}
    public record Point(double x, double z) {}
}
