import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerIntegration;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginProfile;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginProvider;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginResult;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerServiceSummary;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerRecord;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Contract tests for the server-only officer-origin boundary, using a mock provider. The mock
 * stands in for a future Settlements provider; nothing here simulates a dynasty inside RTS.
 */
public final class OfficerIntegrationSelfTest {
    private static int checks;

    /** Mock provider: answers from a table, counts calls, records offered summaries. */
    static final class MockProvider implements OfficerOriginProvider {
        final Map<UUID, OfficerOriginResult> answers = new HashMap<>();
        final List<OfficerServiceSummary> accepted = new ArrayList<>();
        final java.util.Set<UUID> seenSummaries = new java.util.HashSet<>();
        int calls;
        boolean fail;
        boolean refuseSummaries;

        @Override public OfficerOriginResult query(String dimension, UUID recruit) {
            calls++;
            if (fail) throw new IllegalStateException("boom");
            return answers.getOrDefault(recruit, new OfficerOriginResult.NoAssociation());
        }

        @Override public boolean acceptServiceSummary(OfficerServiceSummary summary) {
            if (refuseSummaries) return false;
            if (seenSummaries.add(summary.summaryId())) accepted.add(summary); // idempotent receipt
            return true;
        }
    }

    public static void main(String[] args) {
        OfficerIntegration.resetForTests();
        UUID albert = UUID.randomUUID();

        // Absent provider: ordinary gameplay.
        truth(OfficerIntegration.lookup("minecraft:overworld", albert, 0) instanceof OfficerOriginResult.Unavailable,
                "no Settlements installed -> unavailable, never an error");
        OfficerRecord standalone = new OfficerRecord();
        truth(!standalone.applyOrigin(OfficerIntegration.lookup("minecraft:overworld", albert, 0)),
                "standalone officer keeps ordinary expertise");

        MockProvider settlements = new MockProvider();
        truth(!OfficerIntegration.register("settlements", settlements), "unverified mod id cannot register");
        OfficerIntegration.installModVerifier(id -> id.equals("settlements") || id.equals("othermod"));
        truth(OfficerIntegration.register("settlements", settlements), "verified provider registers");
        truth(!OfficerIntegration.register("othermod", new MockProvider()), "a second provider cannot replace the active one");
        eq(OfficerIntegration.providerModId(), "settlements", "deterministic single provider");

        OfficerOriginProfile profile = new OfficerOriginProfile(OfficerIntegration.SCHEMA_VERSION,
                "settlements:officer/albert_1", albert, "dynasty.rug", "Albert I", 3,
                Map.of(MilitaryDomain.MOUNTED, 35.0), Map.of(MilitaryDomain.MOUNTED, 1.4));
        settlements.answers.put(albert, new OfficerOriginResult.Valid(profile));
        OfficerOriginResult result = OfficerIntegration.lookup("minecraft:overworld", albert, 100);
        truth(result instanceof OfficerOriginResult.Valid, "valid profile accepted");

        OfficerRecord officer = new OfficerRecord();
        officer.grow(MilitaryDomain.FOOT, 10, 30);
        double earnedFoot = officer.expertise().get(MilitaryDomain.FOOT);
        truth(officer.applyOrigin(result), "starting knowledge applied once");
        eq(officer.expertise().get(MilitaryDomain.MOUNTED), 35.0, "starting knowledge raises the domain");
        eq(officer.expertise().get(MilitaryDomain.FOOT), earnedFoot, "earned personal expertise is preserved");
        truth(!officer.applyOrigin(result), "starting knowledge is never applied twice (reload/reassignment)");
        OfficerOriginProfile richer = new OfficerOriginProfile(1, "settlements:officer/albert_1", albert, null, null, 9,
                Map.of(MilitaryDomain.MOUNTED, 60.0), Map.of());
        truth(!officer.applyOrigin(new OfficerOriginResult.Valid(richer)), "later revisions cannot re-award starting knowledge");
        eq(OfficerRecord.potential(result, MilitaryDomain.MOUNTED), 1.4, "ongoing potential comes from the valid answer");
        eq(OfficerRecord.potential(new OfficerOriginResult.Unavailable("x"), MilitaryDomain.MOUNTED), 1.0,
                "unverified ongoing bonuses stop when the provider is unavailable");

        int before = settlements.calls;
        OfficerIntegration.lookup("minecraft:overworld", albert, 101);
        eq(settlements.calls, before, "cached answer, provider not polled every tick");

        // Stale revision ignored.
        OfficerIntegration.invalidate(albert);
        settlements.answers.put(albert, new OfficerOriginResult.Valid(new OfficerOriginProfile(1,
                "settlements:officer/albert_1", albert, null, null, 3, Map.of(), Map.of())));
        OfficerIntegration.lookup("minecraft:overworld", albert, 200);
        settlements.answers.put(albert, new OfficerOriginResult.Valid(new OfficerOriginProfile(1,
                "settlements:officer/albert_1", albert, null, null, 1, Map.of(), Map.of())));
        OfficerOriginResult afterStale = OfficerIntegration.lookup("minecraft:overworld", albert, 200 + OfficerIntegration.CACHE_TTL_TICKS);
        truth(afterStale instanceof OfficerOriginResult.Valid v && v.profile().revision() == 3, "out-of-order stale revision ignored");

        // Validation: rejected, never clamped.
        UUID mallory = UUID.randomUUID();
        rejects(new OfficerOriginProfile(2, "x", mallory, null, null, 0, Map.of(), Map.of()), mallory, "wrong schema version");
        rejects(new OfficerOriginProfile(1, "x", albert, null, null, 0, Map.of(), Map.of()), mallory, "identity mismatch");
        rejects(new OfficerOriginProfile(1, "bad id with spaces", mallory, null, null, 0, Map.of(), Map.of()), mallory, "malformed id");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, null, 0, Map.of(MilitaryDomain.FOOT, Double.NaN), Map.of()), mallory, "NaN");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, null, 0, Map.of(MilitaryDomain.FOOT, Double.POSITIVE_INFINITY), Map.of()), mallory, "infinity");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, null, 0, Map.of(MilitaryDomain.FOOT, 500.0), Map.of()), mallory, "out of range");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, null, 0, Map.of(), Map.of(MilitaryDomain.FOOT, 9.0)), mallory, "potential range");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, "\u00a7cEvil", 0, Map.of(), Map.of()), mallory, "formatting codes");
        rejects(new OfficerOriginProfile(1, "x", mallory, null, null, -1, Map.of(), Map.of()), mallory, "negative revision");
        settlements.answers.put(mallory, new OfficerOriginResult.Valid(new OfficerOriginProfile(1, "x", albert, null, null, 0,
                Map.of(MilitaryDomain.FOOT, 50.0), Map.of())));
        OfficerOriginResult forged = OfficerIntegration.lookup("minecraft:overworld", mallory, 10_000);
        truth(forged instanceof OfficerOriginResult.Incompatible, "provider answer bound to another entity is rejected");
        OfficerRecord victim = new OfficerRecord();
        truth(!victim.applyOrigin(forged), "an incompatible profile grants nothing");

        // Provider failure is contained.
        UUID other = UUID.randomUUID();
        settlements.fail = true;
        truth(OfficerIntegration.lookup("minecraft:overworld", other, 20_000) instanceof OfficerOriginResult.Unavailable,
                "provider exception becomes unavailable");
        settlements.fail = false;

        // Lookup budget.
        int budgetCalls = settlements.calls;
        for (int i = 0; i < 50; i++) OfficerIntegration.lookup("minecraft:overworld", UUID.randomUUID(), 30_000);
        truth(settlements.calls - budgetCalls <= OfficerIntegration.LOOKUPS_PER_TICK, "provider calls are rate limited per tick");

        // Service summaries: acknowledged, idempotent, retried.
        OfficerServiceSummary summary = new OfficerServiceSummary(UUID.randomUUID(), "settlements:officer/albert_1", albert, 1, 30,
                Map.of(MilitaryDomain.MOUNTED, 36.0), Map.of(MilitaryDomain.MOUNTED, 1.0));
        settlements.refuseSummaries = true;
        truth(OfficerIntegration.deliver(List.of(summary), 4).isEmpty(), "unacknowledged summary stays pending");
        settlements.refuseSummaries = false;
        eq(OfficerIntegration.deliver(List.of(summary), 4).size(), 1, "acknowledged summary is removable");
        OfficerIntegration.deliver(List.of(summary), 4);
        eq(settlements.accepted.size(), 1, "redelivery of the same summary id has no extra effect");
        eq(officer.expertise().get(MilitaryDomain.MOUNTED), 35.0, "delivering a report never mutates anything inside RTS");

        OfficerRecord battle = new OfficerRecord();
        truth(battle.claimBattle(7), "first award for a battle");
        truth(!battle.claimBattle(7), "no second award for the same battle");

        OfficerIntegration.resetForTests();
        System.out.println("OfficerIntegrationSelfTest passed " + checks + " checks.");
    }

    private static void rejects(OfficerOriginProfile profile, UUID expected, String message) {
        truth(OfficerIntegration.validate(profile, expected) != null, "rejects " + message);
    }

    private static void truth(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(Object actual, Object expected, String message) {
        checks++;
        if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(message + ": expected " + expected + " got " + actual);
    }
}
