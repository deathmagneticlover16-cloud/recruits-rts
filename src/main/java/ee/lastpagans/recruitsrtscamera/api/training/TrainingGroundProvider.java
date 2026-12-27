package ee.lastpagans.recruitsrtscamera.api.training;

/**
 * Server-only provider SPI for the one system allowed to authorize ordinary training and
 * deliberate rest (intended: Last Pagans Settlements). The provider decides who may train or rest,
 * where and with how many men, reserves its own capacity, and starts the session through the
 * {@link TrainingAuthority} it received at registration. RTS executes the mechanics (training
 * accrual, costs, rest recovery) and keeps the session valid; it never authorizes training on its
 * own and has no fallback when no provider is installed.
 *
 * <p>Every method is called on the server thread, at bounded frequency, and must return quickly
 * without blocking. Throwing is treated as a failure and fails closed (the session ends).</p>
 *
 * <p>Threat model: this boundary protects against untrusted clients and accidental misuse. It
 * cannot contain a malicious server-installed mod sharing the JVM.</p>
 */
public interface TrainingGroundProvider {
    /** Must equal {@link TrainingGroundIntegration#SCHEMA_VERSION}; otherwise RTS refuses it. */
    int schemaVersion();

    /**
     * Revalidate and extend a running session's lease (access, ownership, capture or revocation,
     * capacity, position). Return a Granted with a new expiry, or a Denied to end the session.
     * Called when the lease is within 30 seconds of expiry.
     */
    TrainingGroundDecision renew(TrainingGroundLease lease, TrainingGroundRequest current);

    /**
     * The session holding this lease has ended (for whatever reason, including your own
     * {@link TrainingAuthority#end}): release its capacity. Called exactly once per started
     * session. Must be idempotent.
     */
    void release(String token);
}
