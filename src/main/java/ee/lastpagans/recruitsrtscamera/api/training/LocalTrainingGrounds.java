package ee.lastpagans.recruitsrtscamera.api.training;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Capacity accounting for standalone administrator grounds (and the mock provider in tests):
 * atomic reservation (a ground never admits more than its capacity in total), renewal and a
 * single idempotent release. Pure Java, server thread only.
 */
public final class LocalTrainingGrounds {
    public static final long LEASE_TICKS = 20L * 60L * 2L;

    /** One administrator-defined area. */
    public record Ground(String id, String dimension, TrainingGroundLease.Region region, int capacity,
                         Set<TrainingActivity> activities) { }

    private record Held(String groundId, UUID groupId, int reserved) { }

    private final Map<String, Held> leases = new HashMap<>();
    private long sequence;

    /** Reserve on the first ground that contains the request position and has room. */
    public TrainingGroundDecision reserve(Collection<Ground> grounds, TrainingGroundRequest request) {
        if (request == null || request.participants() < 1) return new TrainingGroundDecision.Denied("invalid", "Invalid request.");
        boolean located = false;
        for (Ground ground : grounds) {
            if (!ground.dimension().equals(request.dimension()) || !ground.activities().contains(request.activity())) continue;
            if (!ground.region().contains(request.x() + 0.5D, request.y(), request.z() + 0.5D)) continue;
            located = true;
            releaseGroup(request.groupId());
            int used = used(ground.id());
            if (used + request.participants() > ground.capacity()) continue;
            String token = "local-" + ground.id().replace(':', '_') + "-" + (++sequence);
            leases.put(token, new Held(ground.id(), request.groupId(), request.participants()));
            return new TrainingGroundDecision.Granted(new TrainingGroundLease(ground.id(), null, ground.dimension(),
                    ground.region(), ground.capacity(), request.participants(), token, 0L,
                    request.gameTime() + LEASE_TICKS, ground.activities(), 1.0D));
        }
        return located ? new TrainingGroundDecision.Denied("capacity", "The training ground is full.")
                : new TrainingGroundDecision.Denied("no_facility", "No training ground here.");
    }

    /** Renew: the ground must still exist, contain the regiment and admit the current size. */
    public TrainingGroundDecision renew(Collection<Ground> grounds, TrainingGroundLease lease, TrainingGroundRequest current) {
        Held held = lease == null ? null : leases.get(lease.token());
        if (held == null) return new TrainingGroundDecision.Denied("revoked", "Lease no longer valid.");
        Ground ground = null;
        for (Ground g : grounds) if (g.id().equals(held.groundId())) ground = g;
        if (ground == null) {
            leases.remove(lease.token());
            return new TrainingGroundDecision.Denied("revoked", "The training ground was removed.");
        }
        if (!ground.region().contains(current.x() + 0.5D, current.y(), current.z() + 0.5D)
                || !ground.dimension().equals(current.dimension())) {
            return new TrainingGroundDecision.Denied("outside", "Left the training ground.");
        }
        int othersUsed = used(ground.id()) - held.reserved();
        int wanted = Math.min(held.reserved(), Math.max(1, current.participants()));
        if (othersUsed + wanted > ground.capacity()) return new TrainingGroundDecision.Denied("capacity", "The training ground is full.");
        leases.put(lease.token(), new Held(held.groundId(), held.groupId(), wanted));
        return new TrainingGroundDecision.Granted(new TrainingGroundLease(ground.id(), null, ground.dimension(),
                ground.region(), ground.capacity(), wanted, lease.token(), lease.revision(),
                current.gameTime() + LEASE_TICKS, ground.activities(), 1.0D));
    }

    public void release(String token) { if (token != null) leases.remove(token); }

    public boolean owns(String token) { return token != null && leases.containsKey(token); }

    public int used(String groundId) {
        int used = 0;
        for (Held held : leases.values()) if (held.groundId().equals(groundId)) used += held.reserved();
        return used;
    }

    public int active() { return leases.size(); }

    public void clear() { leases.clear(); }

    private void releaseGroup(UUID group) {
        if (group == null) return;
        leases.values().removeIf(held -> group.equals(held.groupId()));
    }
}
