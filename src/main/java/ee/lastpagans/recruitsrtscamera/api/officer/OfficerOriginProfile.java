package ee.lastpagans.recruitsrtscamera.api.officer;

import java.util.Map;
import java.util.UUID;

/**
 * Immutable officer-origin profile supplied by an external provider (intended: Settlements).
 * Contains only what RTS needs. RTS validates every field and translates it through its own
 * bounded calculation; a provider can never set raw stats, training, morale or orders.
 *
 * @param schemaVersion must equal {@link OfficerIntegration#SCHEMA_VERSION}
 * @param externalOfficerId the provider's stable id for this individual (1-64 chars, [A-Za-z0-9:_./-])
 * @param recruitUuid the Commander Recruit entity this profile is bound to
 * @param dynastyId optional provider dynasty id (same character rules) or null
 * @param displayName optional safe display name (<= 48 printable chars) or null; shown to the owner only
 * @param revision monotonically increasing provider revision (>= 0)
 * @param startingKnowledge one-time starting expertise per domain (0..60), applied once per individual
 * @param learningPotential ongoing multiplier on expertise growth per domain (0.5..2.0)
 */
public record OfficerOriginProfile(
        int schemaVersion,
        String externalOfficerId,
        UUID recruitUuid,
        String dynastyId,
        String displayName,
        long revision,
        Map<MilitaryDomain, Double> startingKnowledge,
        Map<MilitaryDomain, Double> learningPotential
) {
    public OfficerOriginProfile {
        startingKnowledge = startingKnowledge == null ? Map.of() : Map.copyOf(startingKnowledge);
        learningPotential = learningPotential == null ? Map.of() : Map.copyOf(learningPotential);
    }
}
