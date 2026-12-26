package ee.lastpagans.recruitsrtscamera.api.training;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The single, versioned, server-only training-location authorization boundary.
 *
 * <ul>
 *   <li>One provider, registered only by the configured trusted mod id, only if that mod is
 *       really loaded, and only before the registration window closes (server start).</li>
 *   <li>Every lease is validated (schema, ids, dimension, bounded region and capacity, expiry,
 *       activity). Invalid answers are refused, never clamped into validity.</li>
 *   <li>Calls are rate-limited per regiment; provider exceptions become denials, so a broken
 *       provider can neither crash nor stall the server tick, and never falls back to
 *       unrestricted standalone drilling.</li>
 * </ul>
 *
 * Pure Java: no Minecraft classes, unit-testable, server thread only.
 */
public final class TrainingGroundIntegration {
    public static final int API_VERSION = 1;
    public static final int SCHEMA_VERSION = 1;
    public static final int MAX_REGION_EXTENT = 256;
    public static final int MAX_REGION_HEIGHT = 96;
    public static final int MAX_CAPACITY = 2048;
    public static final long MAX_LEASE_TICKS = 20L * 60L * 10L;
    public static final long MIN_CALL_INTERVAL_TICKS = 20L;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9:_./\\-]{1,64}");

    private static String trustedModId = "settlements";
    private static Predicate<String> modVerifier = id -> false;
    private static boolean windowOpen = true;
    private static Registration active;
    private static final Map<UUID, Long> LAST_CALL = new HashMap<>();
    private static long failures;
    private static String lastError;

    private record Registration(String modId, TrainingGroundProvider provider) { }

    private TrainingGroundIntegration() { }

    public static void configure(String trustedId, Predicate<String> verifier) {
        trustedModId = trustedId == null ? "" : trustedId.trim();
        modVerifier = verifier == null ? id -> false : verifier;
    }

    /** Close registration (RTS calls this when the server starts). */
    public static void closeRegistration() { windowOpen = false; }
    public static void openRegistrationForTests() { windowOpen = true; }

    /**
     * Register the provider. Refused unless {@code modId} is the configured trusted provider,
     * that mod is loaded, the provider speaks this schema and the window is still open.
     */
    public static boolean register(String modId, TrainingGroundProvider provider) {
        if (!windowOpen || modId == null || provider == null || !ID.matcher(modId).matches()) return false;
        if (!modId.equals(trustedModId) || !modVerifier.test(modId)) return false;
        int schema;
        try { schema = provider.schemaVersion(); } catch (Throwable t) { return false; }
        if (schema != SCHEMA_VERSION) return false;
        // First registration wins: a later call (even claiming the same mod id) cannot replace it.
        if (active != null) return false;
        active = new Registration(modId, provider);
        return true;
    }

    public static boolean available() { return active != null; }
    public static String providerModId() { return active == null ? null : active.modId(); }
    public static long failures() { return failures; }
    public static String lastError() { return lastError; }

    public static TrainingGroundDecision reserve(TrainingGroundRequest request) {
        Registration registration = active;
        if (registration == null) return new TrainingGroundDecision.Denied("no_provider", "No training-ground provider.");
        if (request == null) return new TrainingGroundDecision.Denied("invalid", "Invalid request.");
        if (throttled(request.groupId(), request.gameTime())) return new TrainingGroundDecision.Denied("busy", "Try again in a moment.");
        TrainingGroundDecision decision;
        try {
            decision = registration.provider().reserve(request);
        } catch (Throwable failure) {
            return fail(failure);
        }
        return check(decision, request);
    }

    public static TrainingGroundDecision renew(TrainingGroundLease lease, TrainingGroundRequest current) {
        Registration registration = active;
        if (registration == null) return new TrainingGroundDecision.Denied("no_provider", "Training-ground provider is gone.");
        if (lease == null || current == null) return new TrainingGroundDecision.Denied("invalid", "Invalid lease.");
        TrainingGroundDecision decision;
        try {
            decision = registration.provider().renew(lease, current);
        } catch (Throwable failure) {
            return fail(failure);
        }
        TrainingGroundDecision checked = check(decision, current);
        if (checked instanceof TrainingGroundDecision.Granted granted
                && !granted.lease().facilityId().equals(lease.facilityId())) {
            return new TrainingGroundDecision.Denied("incompatible", "Lease changed facility.");
        }
        return checked;
    }

    /** Release exactly once; never throws. */
    public static void release(String token) {
        Registration registration = active;
        if (registration == null || token == null) return;
        try {
            registration.provider().release(token);
        } catch (Throwable failure) {
            fail(failure);
        }
    }

    public static java.util.Collection<String> activeTokens() {
        Registration registration = active;
        if (registration == null) return java.util.List.of();
        try {
            java.util.Collection<String> tokens = registration.provider().activeTokens();
            return tokens == null ? java.util.List.of() : java.util.List.copyOf(tokens);
        } catch (Throwable failure) {
            fail(failure);
            return java.util.List.of();
        }
    }

    private static TrainingGroundDecision fail(Throwable failure) {
        failures++;
        lastError = failure.getClass().getSimpleName();
        return new TrainingGroundDecision.Denied("provider_error", "Training-ground provider failed.");
    }

    private static boolean throttled(UUID group, long now) {
        if (group == null) return true;
        Long last = LAST_CALL.get(group);
        if (last != null && now - last < MIN_CALL_INTERVAL_TICKS && now >= last) return true;
        if (LAST_CALL.size() > 4096) LAST_CALL.clear();
        LAST_CALL.put(group, now);
        return false;
    }

    static TrainingGroundDecision check(TrainingGroundDecision decision, TrainingGroundRequest request) {
        if (decision == null) return new TrainingGroundDecision.Denied("provider_error", "Provider returned nothing.");
        if (decision instanceof TrainingGroundDecision.Denied denied) {
            String code = denied.code() != null && ID.matcher(denied.code()).matches() ? denied.code() : "denied";
            String message = safeText(denied.message()) ? denied.message() : "Training is not permitted here.";
            return new TrainingGroundDecision.Denied(code, message);
        }
        TrainingGroundLease lease = ((TrainingGroundDecision.Granted) decision).lease();
        String problem = validate(lease, request);
        return problem == null ? decision : new TrainingGroundDecision.Denied("incompatible", "Invalid lease: " + problem);
    }

    /** @return null when acceptable, otherwise the first problem. */
    public static String validate(TrainingGroundLease lease, TrainingGroundRequest request) {
        if (lease == null) return "null lease";
        if (lease.facilityId() == null || !ID.matcher(lease.facilityId()).matches()) return "facility id";
        if (lease.settlementId() != null && !ID.matcher(lease.settlementId()).matches()) return "settlement id";
        if (lease.token() == null || !ID.matcher(lease.token()).matches()) return "token";
        if (lease.dimension() == null || !lease.dimension().equals(request.dimension())) return "dimension";
        TrainingGroundLease.Region r = lease.region();
        if (r == null || r.width() < 1 || r.depth() < 1 || r.height() < 1) return "region";
        if (r.width() > MAX_REGION_EXTENT || r.depth() > MAX_REGION_EXTENT || r.height() > MAX_REGION_HEIGHT) return "region too large";
        if (!r.contains(request.x() + 0.5D, request.y(), request.z() + 0.5D)) return "regiment outside region";
        if (lease.capacity() < 1 || lease.capacity() > MAX_CAPACITY) return "capacity";
        if (lease.reserved() < request.participants() || lease.reserved() > lease.capacity()) return "reservation";
        if (lease.revision() < 0L) return "revision";
        if (lease.expiresAt() <= request.gameTime() || lease.expiresAt() - request.gameTime() > MAX_LEASE_TICKS) return "expiry";
        if (!lease.activities().contains(request.activity())) return "activity";
        if (!Double.isFinite(lease.efficiency()) || lease.efficiency() < 0.5D || lease.efficiency() > 1.5D) return "efficiency";
        return null;
    }

    private static boolean safeText(String text) {
        if (text == null || text.isEmpty() || text.length() > 96) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isISOControl(c) || c == '\u00A7') return false;
        }
        return true;
    }

    public static void resetForTests() {
        active = null;
        windowOpen = true;
        LAST_CALL.clear();
        failures = 0;
        lastError = null;
        trustedModId = "settlements";
        modVerifier = id -> false;
    }
}
