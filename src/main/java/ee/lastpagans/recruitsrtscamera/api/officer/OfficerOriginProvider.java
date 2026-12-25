package ee.lastpagans.recruitsrtscamera.api.officer;

import java.util.UUID;

/**
 * Server-side provider SPI. Register exactly one implementation through
 * {@link OfficerIntegration#register(String, OfficerOriginProvider)} during server-side mod
 * setup. Every method is called on the server thread, with bounded frequency, and must return
 * quickly without blocking (answer {@link OfficerOriginResult.Unavailable} if not ready).
 *
 * <p>Threat model: this boundary protects against untrusted clients and accidental integration
 * misuse. It cannot contain a malicious server-installed mod sharing the JVM.</p>
 */
public interface OfficerOriginProvider {
    /**
     * Look up the origin profile of an actual, server-resolved Commander Recruit.
     *
     * @param dimensionId the dimension the officer is in (for example "minecraft:overworld")
     * @param recruitUuid the officer entity's UUID, already verified by RTS
     */
    OfficerOriginResult query(String dimensionId, UUID recruitUuid);

    /**
     * Offer one service summary. Return true only when the provider has durably accepted it
     * (acknowledgement); RTS retries unacknowledged summaries later and never assumes success.
     * Default: summaries are not consumed.
     */
    default boolean acceptServiceSummary(OfficerServiceSummary summary) { return false; }
}
