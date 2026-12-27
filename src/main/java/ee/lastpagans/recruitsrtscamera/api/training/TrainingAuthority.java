package ee.lastpagans.recruitsrtscamera.api.training;

import java.util.UUID;

/**
 * The capability handed to the one registered provider. Only code holding this object can start
 * or end ordinary training and rest; nothing else in RTS (no UI, packet or player command) can.
 * Server thread only.
 */
public final class TrainingAuthority {
    private final Object registration;

    TrainingAuthority(Object registration) { this.registration = registration; }

    /**
     * Start a drill or rest session for a regiment on a lease the provider has already reserved.
     * RTS validates the lease against the regiment's real state (dimension, position, strength,
     * activity, expiry) and checks the mechanics' own preconditions (not routed or threatened;
     * for drill, the assigned officer present within command range and at least two men).
     * A running session of the regiment is ended (and its lease released) first.
     */
    public TrainingStartResult begin(UUID groupId, TrainingActivity activity, TrainingGroundLease lease) {
        if (!TrainingGroundIntegration.current(registration)) return TrainingStartResult.refused("not_authorized", null);
        return TrainingGroundIntegration.executor().begin(groupId, activity, lease);
    }

    /** End the regiment's session (RTS then releases its lease once). */
    public boolean end(UUID groupId) {
        if (!TrainingGroundIntegration.current(registration)) return false;
        return TrainingGroundIntegration.executor().end(groupId);
    }

    /** Whether the regiment currently has a session (drilling, resting or paused). */
    public boolean active(UUID groupId) {
        if (!TrainingGroundIntegration.current(registration)) return false;
        return TrainingGroundIntegration.executor().active(groupId);
    }
}
