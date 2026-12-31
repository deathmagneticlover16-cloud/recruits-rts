package ee.lastpagans.recruitsrtscamera.api.subtype;

import java.util.UUID;

/**
 * Authorized role assignment for recruits (for example Settlements recruitment: a knight, a
 * melee dragoon, a musician or a standard bearer). Server thread only; pure Java.
 * Return null when the provider has no assignment for that recruit.
 */
public interface RoleAssignmentProvider {
    /** A stable subtype id (e.g. "knights", "melee_dragoons") or null. */
    String authorizedSubtype(UUID recruitUuid);

    /** "officer", "signaler" (musician/signaler) or "standard_bearer", or null. */
    String supportRole(UUID recruitUuid);
}
