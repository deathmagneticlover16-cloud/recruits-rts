package ee.lastpagans.recruitsrtscamera.api.officer;

/**
 * Outcome of an origin lookup. Only {@link Valid} can ever influence gameplay; every other case
 * falls back to ordinary expertise without touching earned personal expertise.
 */
public sealed interface OfficerOriginResult {
    record Valid(OfficerOriginProfile profile) implements OfficerOriginResult { }

    /** The provider knows the entity and confirms it has no dynastic association. */
    record NoAssociation() implements OfficerOriginResult { }

    /** No provider, provider failure, timeout or provider refused to answer. */
    record Unavailable(String reason) implements OfficerOriginResult { }

    /** The provider answered with data RTS cannot accept (version, identity, ranges...). */
    record Incompatible(String reason) implements OfficerOriginResult { }
}
