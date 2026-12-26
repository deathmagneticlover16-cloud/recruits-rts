package ee.lastpagans.recruitsrtscamera.api.officer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The single, versioned, server-only officer-origin integration boundary.
 *
 * <ul>
 *   <li>Exactly one provider. Registration requires the caller's mod id to be a really loaded
 *       mod; the first verified registration wins and later ones from other mods are refused,
 *       so no third party can silently replace the active association.</li>
 *   <li>Every profile is validated (schema, identity, characters, sizes, finite ranges). Invalid
 *       data is rejected, never clamped into validity.</li>
 *   <li>Lookups are cached (bounded LRU, time-to-live), rate-limited per tick, and stale
 *       (lower revision) answers never replace a newer accepted profile.</li>
 *   <li>Provider exceptions become {@link OfficerOriginResult.Unavailable}; gameplay continues.</li>
 * </ul>
 *
 * <p>Pure Java (no Minecraft classes) so dedicated servers never resolve optional mod classes
 * and the contract is unit-testable. Not thread-safe: server thread only.</p>
 */
public final class OfficerIntegration {
    /** 2: service summaries carry a kind (drill or battle). */
    public static final int API_VERSION = 2;
    public static final int SCHEMA_VERSION = 1;
    public static final double MAX_STARTING_KNOWLEDGE = 60.0D;
    public static final double MIN_POTENTIAL = 0.5D;
    public static final double MAX_POTENTIAL = 2.0D;
    public static final int CACHE_LIMIT = 512;
    public static final long CACHE_TTL_TICKS = 20L * 60L * 5L;
    public static final int LOOKUPS_PER_TICK = 8;

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9:_./\\-]{1,64}");

    private static Registration active;
    private static Predicate<String> modVerifier = id -> false;
    private static final Map<UUID, Entry> CACHE = new LinkedHashMap<>(64, 0.75F, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<UUID, OfficerIntegration.Entry> eldest) { return size() > CACHE_LIMIT; }
    };
    private static long budgetTick = Long.MIN_VALUE;
    private static int budgetUsed;
    private static long providerCalls;
    private static long rejectedProfiles;

    private OfficerIntegration() { }

    private record Registration(String modId, OfficerOriginProvider provider) { }
    private record Entry(OfficerOriginResult result, long fetchedAt, long revision) { }

    /** Installed by RTS at startup (Forge ModList); tests may install their own. */
    public static void installModVerifier(Predicate<String> verifier) {
        modVerifier = verifier == null ? id -> false : verifier;
    }

    /**
     * Register the provider. Returns false when refused: unverified mod id, null provider, or a
     * different mod already registered. The same mod may re-register (for example on reload).
     */
    public static boolean register(String modId, OfficerOriginProvider provider) {
        if (modId == null || provider == null || !ID.matcher(modId).matches() || !modVerifier.test(modId)) return false;
        if (active != null && !active.modId().equals(modId)) return false;
        active = new Registration(modId, provider);
        CACHE.clear();
        return true;
    }

    public static void unregister(String modId) {
        if (active != null && active.modId().equals(modId)) {
            active = null;
            CACHE.clear();
        }
    }

    public static boolean available() { return active != null; }
    public static String providerModId() { return active == null ? null : active.modId(); }
    public static long providerCalls() { return providerCalls; }
    public static long rejectedProfiles() { return rejectedProfiles; }

    /** Provider signals a legitimate identity or entitlement change for one officer. */
    public static void invalidate(UUID recruitUuid) {
        if (recruitUuid != null) CACHE.remove(recruitUuid);
    }

    /** Called on server stop. Keeps the registration, drops every cached answer. */
    public static void clearCache() {
        CACHE.clear();
        budgetUsed = 0;
    }

    /**
     * Look up the origin of an RTS-verified officer. Never throws.
     *
     * @param now server game time, used for cache age and the per-tick lookup budget
     */
    public static OfficerOriginResult lookup(String dimensionId, UUID recruitUuid, long now) {
        if (recruitUuid == null) return new OfficerOriginResult.Incompatible("missing officer identity");
        Registration registration = active;
        if (registration == null) return new OfficerOriginResult.Unavailable("no provider registered");
        Entry cached = CACHE.get(recruitUuid);
        if (cached != null && now - cached.fetchedAt() < CACHE_TTL_TICKS) return cached.result();
        if (budgetTick != now) { budgetTick = now; budgetUsed = 0; }
        if (budgetUsed >= LOOKUPS_PER_TICK) {
            return cached != null ? cached.result() : new OfficerOriginResult.Unavailable("lookup budget exhausted");
        }
        budgetUsed++;
        providerCalls++;
        OfficerOriginResult answer;
        try {
            answer = registration.provider().query(dimensionId, recruitUuid);
        } catch (Throwable failure) {
            answer = new OfficerOriginResult.Unavailable("provider failed: " + failure.getClass().getSimpleName());
        }
        OfficerOriginResult checked = check(answer, recruitUuid);
        if (checked instanceof OfficerOriginResult.Incompatible) rejectedProfiles++;
        if (checked instanceof OfficerOriginResult.Valid valid && cached != null
                && cached.result() instanceof OfficerOriginResult.Valid previous
                && valid.profile().revision() < previous.profile().revision()) {
            // Out-of-order/stale answer: keep the newer accepted profile, refresh its age.
            CACHE.put(recruitUuid, new Entry(previous, now, previous.profile().revision()));
            return previous;
        }
        long revision = checked instanceof OfficerOriginResult.Valid valid ? valid.profile().revision() : -1L;
        CACHE.put(recruitUuid, new Entry(checked, now, revision));
        return checked;
    }

    static OfficerOriginResult check(OfficerOriginResult answer, UUID expected) {
        if (answer == null) return new OfficerOriginResult.Unavailable("provider returned nothing");
        if (answer instanceof OfficerOriginResult.Valid valid) {
            String problem = validate(valid.profile(), expected);
            return problem == null ? valid : new OfficerOriginResult.Incompatible(problem);
        }
        return answer;
    }

    /** @return null when the profile is acceptable, otherwise the first problem found. */
    public static String validate(OfficerOriginProfile profile, UUID expectedRecruit) {
        if (profile == null) return "null profile";
        if (profile.schemaVersion() != SCHEMA_VERSION) return "unsupported schema " + profile.schemaVersion();
        if (profile.externalOfficerId() == null || !ID.matcher(profile.externalOfficerId()).matches()) return "malformed officer id";
        if (profile.recruitUuid() == null || !profile.recruitUuid().equals(expectedRecruit)) return "identity mismatch";
        if (profile.dynastyId() != null && !ID.matcher(profile.dynastyId()).matches()) return "malformed dynasty id";
        if (profile.displayName() != null && !safeName(profile.displayName())) return "unsafe display name";
        if (profile.revision() < 0L) return "negative revision";
        for (Map.Entry<MilitaryDomain, Double> e : profile.startingKnowledge().entrySet()) {
            if (e.getKey() == null || !inRange(e.getValue(), 0.0D, MAX_STARTING_KNOWLEDGE)) return "starting knowledge out of range";
        }
        for (Map.Entry<MilitaryDomain, Double> e : profile.learningPotential().entrySet()) {
            if (e.getKey() == null || !inRange(e.getValue(), MIN_POTENTIAL, MAX_POTENTIAL)) return "learning potential out of range";
        }
        return null;
    }

    private static boolean inRange(Double value, double min, double max) {
        return value != null && Double.isFinite(value) && value >= min && value <= max;
    }

    private static boolean safeName(String name) {
        if (name.isEmpty() || name.length() > 48) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isISOControl(c) || c == '\u00A7') return false; // no control or formatting codes
        }
        return true;
    }

    /**
     * Offer pending summaries to the provider in order. Acknowledged summaries are returned for
     * removal; delivery stops at the first refusal or failure so ordering is kept.
     */
    public static List<UUID> deliver(List<OfficerServiceSummary> pending, int maxPerCall) {
        List<UUID> acknowledged = new ArrayList<>();
        Registration registration = active;
        if (registration == null || pending == null) return acknowledged;
        int attempts = 0;
        for (OfficerServiceSummary summary : pending) {
            if (attempts++ >= Math.max(1, maxPerCall)) break;
            boolean accepted;
            try {
                accepted = registration.provider().acceptServiceSummary(summary);
            } catch (Throwable failure) {
                accepted = false;
            }
            if (!accepted) break;
            acknowledged.add(summary.summaryId());
        }
        return acknowledged;
    }

    /** Test hook: forget the registration as well. */
    public static void resetForTests() {
        active = null;
        CACHE.clear();
        budgetTick = Long.MIN_VALUE;
        budgetUsed = 0;
        providerCalls = 0;
        rejectedProfiles = 0;
        modVerifier = id -> false;
    }
}
