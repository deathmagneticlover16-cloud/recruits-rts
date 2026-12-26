package ee.lastpagans.recruitsrtscamera.api.officer;

import java.util.Map;
import java.util.UUID;

/**
 * An RTS-owned fact about an officer's service, offered to the provider. It describes what
 * happened (domain, acquired personal expertise, eligible service); it is not a request to
 * change family knowledge. The provider decides what, if anything, becomes dynastic knowledge.
 *
 * @param summaryId stable, unique id; delivering the same id twice must have no extra effect
 * @param externalOfficerId the provider's officer id this summary concerns
 * @param recruitUuid the bound Commander Recruit
 * @param sequence per-officer sequence number, increasing
 * @param serviceMinutes eligible service minutes covered by this summary (bounded)
 * @param expertise the officer's personal expertise per domain at the end of the period (0..100)
 * @param expertiseGained personal expertise gained during the period per domain (bounded deltas)
 * @param kind {@link #KIND_DRILL} (drill instruction) or {@link #KIND_BATTLE} (one credible battle)
 */
public record OfficerServiceSummary(
        UUID summaryId,
        String externalOfficerId,
        UUID recruitUuid,
        long sequence,
        double serviceMinutes,
        Map<MilitaryDomain, Double> expertise,
        Map<MilitaryDomain, Double> expertiseGained,
        String kind
) {
    public static final String KIND_DRILL = "drill";
    public static final String KIND_BATTLE = "battle";

    /** API 1 shape: a drill summary. */
    public OfficerServiceSummary(UUID summaryId, String externalOfficerId, UUID recruitUuid, long sequence,
                                 double serviceMinutes, Map<MilitaryDomain, Double> expertise,
                                 Map<MilitaryDomain, Double> expertiseGained) {
        this(summaryId, externalOfficerId, recruitUuid, sequence, serviceMinutes, expertise, expertiseGained, KIND_DRILL);
    }

    public OfficerServiceSummary {
        kind = KIND_BATTLE.equals(kind) ? KIND_BATTLE : KIND_DRILL;
        expertise = expertise == null ? Map.of() : Map.copyOf(expertise);
        expertiseGained = expertiseGained == null ? Map.of() : Map.copyOf(expertiseGained);
    }
}
