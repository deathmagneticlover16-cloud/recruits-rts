package ee.lastpagans.recruitsrtscamera.api.subtype;

import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SupportRole;

import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The versioned server-only boundary through which one verified mod (normally Settlements)
 * assigns authorized battle roles. Membership checks for external muster code are in
 * {@code ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes#checkAdmission}.
 *
 * <p>Exactly one provider; registration requires a really loaded mod id and the first verified
 * registration wins. Invalid answers are ignored (the recruit is classified from his native
 * archetype and equipment instead). Provider exceptions never escape.</p>
 */
public final class RegimentSubtypeIntegration {
    public static final int API_VERSION = 1;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9:_./\\-]{1,64}");
    private static String activeMod;
    private static RoleAssignmentProvider active;
    private static Predicate<String> modVerifier = id -> false;

    private RegimentSubtypeIntegration() { }

    public static void installModVerifier(Predicate<String> verifier) {
        modVerifier = verifier == null ? id -> false : verifier;
    }

    public static boolean register(String modId, RoleAssignmentProvider provider) {
        if (modId == null || provider == null || !ID.matcher(modId).matches() || !modVerifier.test(modId)) return false;
        if (activeMod != null && !activeMod.equals(modId)) return false;
        activeMod = modId;
        active = provider;
        return true;
    }

    public static void unregister(String modId) {
        if (activeMod != null && activeMod.equals(modId)) {
            activeMod = null;
            active = null;
        }
    }

    public static boolean available() { return active != null; }

    public static String providerModId() { return activeMod; }

    /** Authorized subtype, or null (no provider, no assignment, unknown id, provider failure). */
    public static RegimentSubtype authorizedSubtype(UUID recruit) {
        RoleAssignmentProvider provider = active;
        if (provider == null || recruit == null) return null;
        try {
            return RegimentSubtype.byId(provider.authorizedSubtype(recruit));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Authorized support role, or null. */
    public static SupportRole supportRole(UUID recruit) {
        RoleAssignmentProvider provider = active;
        if (provider == null || recruit == null) return null;
        try {
            SupportRole role = SupportRole.byId(provider.supportRole(recruit));
            return role == SupportRole.NONE ? null : role;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
