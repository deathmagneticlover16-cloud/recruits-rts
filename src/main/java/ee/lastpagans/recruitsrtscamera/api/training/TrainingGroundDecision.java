package ee.lastpagans.recruitsrtscamera.api.training;

/** A provider's answer. Denials carry a short machine code and a player-facing message. */
public sealed interface TrainingGroundDecision {
    record Granted(TrainingGroundLease lease) implements TrainingGroundDecision { }

    /**
     * @param code short code such as "no_facility", "no_access", "capacity", "revoked", "busy"
     * @param message brief player-facing explanation (validated length, no formatting codes)
     */
    record Denied(String code, String message) implements TrainingGroundDecision { }
}
