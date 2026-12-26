package ee.lastpagans.recruitsrtscamera.api.training;

/**
 * Server-only provider SPI for authorized training locations (for example Settlements training
 * grounds and camps). The provider owns facilities, access rights and capacity; RTS owns drill
 * and rest progression. Every method is called on the server thread, at bounded frequency, and
 * must return quickly without blocking. Throwing is treated as a failure and fails closed.
 *
 * <p>Threat model: this boundary protects against untrusted clients and accidental misuse. It
 * cannot contain a malicious server-installed mod sharing the JVM.</p>
 */
public interface TrainingGroundProvider {
    /** Must equal {@link TrainingGroundIntegration#SCHEMA_VERSION}; otherwise RTS refuses it. */
    int schemaVersion();

    /**
     * Find the facility at the request position the requester may use for this activity and
     * atomically reserve {@code request.participants()} places. Two 50-person regiments must not
     * both be granted a 50-person ground.
     */
    TrainingGroundDecision reserve(TrainingGroundRequest request);

    /**
     * Revalidate and extend an existing lease (access, ownership, capture/revocation, capacity,
     * position). Return a Granted with a new expiry, or a Denied to end the session.
     */
    TrainingGroundDecision renew(TrainingGroundLease lease, TrainingGroundRequest current);

    /** Release a lease. RTS calls this exactly once per granted lease. Must be idempotent. */
    void release(String token);

    /** Optional: the provider's current lease tokens, used to reconcile stale leases on restart. */
    default java.util.Collection<String> activeTokens() { return java.util.List.of(); }
}
