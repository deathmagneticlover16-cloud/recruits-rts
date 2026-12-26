package ee.lastpagans.recruitsrtscamera.api.training;

import java.util.Set;

/**
 * An authorized, capacity-reserved use of a training facility. Immutable; validated by
 * {@link TrainingGroundIntegration} before RTS accepts it.
 *
 * @param facilityId stable facility identity
 * @param settlementId owning settlement (may be null for a standalone administrator ground)
 * @param dimension dimension id the region belongs to
 * @param region the bounded area in which participants must stay
 * @param capacity participants this facility admits in total
 * @param reserved participants reserved by this lease
 * @param token opaque lease token used for renewal and release
 * @param revision provider revision of the facility record
 * @param expiresAt game time at which the lease lapses unless renewed
 * @param activities activities this lease authorizes
 * @param efficiency optional facility training efficiency (1 = none). Prefer 1.
 */
public record TrainingGroundLease(String facilityId, String settlementId, String dimension, Region region,
                                  int capacity, int reserved, String token, long revision, long expiresAt,
                                  Set<TrainingActivity> activities, double efficiency) {
    public TrainingGroundLease {
        activities = activities == null ? Set.of() : Set.copyOf(activities);
    }

    /** Axis-aligned block region, inclusive. */
    public record Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public boolean contains(double x, double y, double z) {
            return x >= minX && x < maxX + 1 && y >= minY - 1 && y < maxY + 2 && z >= minZ && z < maxZ + 1;
        }
        public int width() { return maxX - minX + 1; }
        public int height() { return maxY - minY + 1; }
        public int depth() { return maxZ - minZ + 1; }
    }
}
