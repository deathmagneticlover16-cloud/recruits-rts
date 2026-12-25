import ee.lastpagans.recruitsrtscamera.client.InspectionLabels;
import ee.lastpagans.recruitsrtscamera.client.InspectionSessionCore;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CohesionMath;
import ee.lastpagans.recruitsrtscamera.regiment.ExhaustionStages;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy.Field;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy.Status;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Individual regiment inspection: diagnostic classification (pure policy), per-member cohesion
 * geometry from the same sampling pass, label text, and the client hover/generation/assembly
 * state machine. No Minecraft runtime needed.
 */
public final class RegimentInspectionSelfTest {
    private static int checks;
    private static final double CAPACITY = 40.0D;   // illustrative foot carrying capacity
    private static final double BREAD = 0.845D;     // stackWeight of one bread in the load sampler

    public static void main(String[] args) {
        food();
        experience();
        encumbrance();
        ammunition();
        exhaustion();
        morale();
        protection();
        cohesion();
        memberGeometry();
        labels();
        fieldIds();
        hoverLifecycle();
        staleReportsRejected();
        chunkAssemblyNoFlicker();
        refreshAndExpiry();
        officerMode();
        largeRegiment();
        System.out.println("RegimentInspectionSelfTest passed " + checks + " checks.");
    }

    private static void food() {
        int min = InspectionPolicy.DEFAULT_MINIMUM_FOOD;
        double cap = 0.48D;
        // A: 8 bread, normal load -> green "8".
        InspectionPolicy.Result a = InspectionPolicy.food(8, 8 * BREAD, 14.0D, CAPACITY, min, true, cap);
        check(a.status() == Status.GOOD && a.value() == 8.0F, "A: adequate food with a light load is green");
        // B: 38 food that itself pushes the load into a heavier category -> yellow "38".
        InspectionPolicy.Result b = InspectionPolicy.food(38, 38 * BREAD, 18.0D + 38 * BREAD, CAPACITY, min, true, cap);
        check(b.status() == Status.WARNING && b.value() == 38.0F, "B: food that causes the burden is yellow");
        check((b.flags() & InspectionPolicy.FLAG_FOOD_BURDEN) != 0, "B: food burden reason flag is set");
        // C: 2 food -> red "2".
        InspectionPolicy.Result c = InspectionPolicy.food(2, 2 * BREAD, 12.0D, CAPACITY, min, true, cap);
        check(c.status() == Status.CRITICAL && c.value() == 2.0F, "C: short of food is red");
        // D: no food but heavy armour -> red because food is absent.
        InspectionPolicy.Result d = InspectionPolicy.food(0, 0.0D, 70.0D, CAPACITY, min, true, cap);
        check(d.status() == Status.CRITICAL && d.value() == 0.0F, "D: no food is red even when armour is the burden");
        // E: 8 food, heavily burdened purely by equipment -> food is not blamed.
        InspectionPolicy.Result e = InspectionPolicy.food(8, 8 * BREAD, 58.0D, CAPACITY, min, true, cap);
        check(e.status() == Status.GOOD, "E: equipment burden is not blamed on adequate food");
        // Shortage outranks burden.
        InspectionPolicy.Result shortHeavy = InspectionPolicy.food(3, 30.0D, 70.0D, CAPACITY, min, true, cap);
        check(shortHeavy.status() == Status.CRITICAL, "red shortage takes precedence over a food burden");
        // Disabled encumbrance: food can never be a gameplay burden.
        InspectionPolicy.Result disabled = InspectionPolicy.food(38, 38 * BREAD, 18.0D + 38 * BREAD, CAPACITY, min, false, cap);
        check(disabled.status() == Status.GOOD, "food is not a burden when encumbrance is disabled");
        // The configured threshold is honoured exactly.
        check(InspectionPolicy.food(7, 7 * BREAD, 10.0D, CAPACITY, 8, true, cap).status() == Status.CRITICAL,
                "7 items is below the default 8-item minimum");
        check(InspectionPolicy.food(8, 8 * BREAD, 10.0D, CAPACITY, 8, true, cap).status() == Status.GOOD,
                "8 items meets the default minimum");
        check(InspectionPolicy.food(8, 8 * BREAD, 10.0D, CAPACITY, 12, true, cap).status() == Status.CRITICAL,
                "a higher configured minimum is used");
        // A sub-material contribution inside one category stays green.
        InspectionPolicy.Result small = InspectionPolicy.food(10, 10 * BREAD, 20.0D, CAPACITY, min, true, cap);
        check(small.status() == Status.GOOD, "food below the material penalty threshold is not blamed");
        // Surplus food that crosses an encumbrance category is blamed even when small.
        InspectionPolicy.Result crossing = InspectionPolicy.food(10, 10 * BREAD, 27.5D, CAPACITY, min, true, cap);
        check(crossing.status() == Status.WARNING, "surplus food that crosses a category boundary is yellow");
        check(InspectionPolicy.food(-4, Double.NaN, Double.NaN, 0.0D, min, true, cap).status() == Status.CRITICAL,
                "negative counts and non-finite weights are sanitised");
    }

    private static void experience() {
        double[] none = new double[Capability.TRAINABLE.length];
        check(InspectionPolicy.experienceIndex(none, TrainingMath.Role.FOOT, null) == 0.0D, "fresh recruit has index 0");
        double[] full = new double[Capability.TRAINABLE.length];
        java.util.Arrays.fill(full, 45.0D);
        check(Math.abs(InspectionPolicy.experienceIndex(full, TrainingMath.Role.FOOT, null) - 100.0D) < 1e-9,
                "fully trained recruit has index 100");
        // An infantryman is not penalised for lacking missile training.
        double[] footOnly = new double[Capability.TRAINABLE.length];
        for (int i = 0; i < footOnly.length; i++) {
            footOnly[i] = Capability.TRAINABLE[i] == Capability.MISSILE_SKILL ? 0.0D : 45.0D;
        }
        boolean[] noMissile = new boolean[Capability.TRAINABLE.length];
        for (int i = 0; i < noMissile.length; i++) noMissile[i] = Capability.TRAINABLE[i] != Capability.MISSILE_SKILL;
        check(Math.abs(InspectionPolicy.experienceIndex(footOnly, TrainingMath.Role.FOOT, noMissile) - 100.0D) < 1e-9,
                "unavailable missile training is omitted, not counted as zero");
        check(Double.isNaN(InspectionPolicy.experienceIndex(null, TrainingMath.Role.FOOT, null)), "missing sample is NaN");
        check(InspectionPolicy.experience(Double.NaN).status() == Status.UNAVAILABLE, "missing sample is unavailable");
        check(InspectionPolicy.experience(10.0D).status() == Status.CRITICAL, "below 15 is red");
        check(InspectionPolicy.experience(15.0D).status() == Status.WARNING, "15 is developing");
        check(InspectionPolicy.experience(49.9D).status() == Status.WARNING, "below 50 is developing");
        check(InspectionPolicy.experience(50.0D).status() == Status.GOOD, "50 is experienced");
    }

    private static void encumbrance() {
        check(InspectionPolicy.encumbrance(20.0D, 40.0D, true).status() == Status.GOOD, "light load is green");
        check(InspectionPolicy.encumbrance(30.0D, 40.0D, true).status() == Status.WARNING, "moderate load is yellow");
        InspectionPolicy.Result over = InspectionPolicy.encumbrance(44.8D, 40.0D, true);
        check(over.status() == Status.WARNING && Math.round(over.value()) == 112, "112% is shown unclamped and yellow");
        check((over.flags() & InspectionPolicy.FLAG_OVER_CAPACITY) != 0, "over-capacity flag set above 100%");
        check(InspectionPolicy.encumbrance(70.0D, 40.0D, true).status() == Status.CRITICAL, "overburdened is red");
        check(InspectionPolicy.encumbrance(70.0D, 40.0D, false).status() == Status.GOOD, "no penalty when disabled");
        check(InspectionPolicy.encumbrance(10.0D, 0.0D, true).status() == Status.UNAVAILABLE, "no capacity is unavailable");
    }

    private static void ammunition() {
        check(InspectionPolicy.ammunition(false, 0, false).status() == Status.NONE, "melee-only men are not red");
        check(InspectionPolicy.ammunition(true, 0, false).status() == Status.CRITICAL, "no rounds is red");
        check(InspectionPolicy.ammunition(true, 7, false).status() == Status.WARNING, "fewer than 8 is low");
        check(InspectionPolicy.ammunition(true, 8, false).status() == Status.GOOD, "8 rounds is sufficient");
        InspectionPolicy.Result loaded = InspectionPolicy.ammunition(true, 0, true);
        check(loaded.value() == 0.0F && (loaded.flags() & InspectionPolicy.FLAG_LOADED) != 0,
                "a loaded weapon with zero reserve shows 0 and the loaded flag");
    }

    private static void exhaustion() {
        check(InspectionPolicy.exhaustion(ExhaustionStages.WINDED - 0.1D, false).status() == Status.GOOD, "fresh is green");
        check(InspectionPolicy.exhaustion(ExhaustionStages.WINDED, false).status() == Status.WARNING, "winded is yellow");
        check(InspectionPolicy.exhaustion(ExhaustionStages.TIRED, false).status() == Status.WARNING, "tired is yellow");
        check(InspectionPolicy.exhaustion(ExhaustionStages.EXHAUSTED, true).status() == Status.CRITICAL, "exhausted is red");
        check((InspectionPolicy.exhaustion(10.0D, true).flags() & InspectionPolicy.FLAG_MOUNTED) != 0, "mounted flag kept");
        check(ExhaustionStages.stage(31.9D) == 0 && ExhaustionStages.stage(82.0D) == 3, "stage thresholds 32/58/82");
    }

    private static void morale() {
        check(InspectionPolicy.morale(80.0D, false).status() == Status.GOOD, "steady morale is green");
        check(InspectionPolicy.morale(20.0D, false).status() == Status.WARNING, "below the wavering line is yellow");
        check(InspectionPolicy.morale(2.0D, false).status() == Status.CRITICAL, "below the rout line is red");
        InspectionPolicy.Result routing = InspectionPolicy.morale(90.0D, true);
        check(routing.status() == Status.CRITICAL && (routing.flags() & InspectionPolicy.FLAG_ROUTING) != 0,
                "an authoritative rout outranks a stale good number");
    }

    private static void protection() {
        check(InspectionPolicy.protection(5.0D).status() == Status.CRITICAL, "low protection is red");
        check(InspectionPolicy.protection(35.0D).status() == Status.WARNING, "moderate protection is yellow");
        check(InspectionPolicy.protection(60.0D).status() == Status.GOOD, "high protection is green");
    }

    private static void cohesion() {
        check(InspectionPolicy.cohesion(0.5D, 1.4D, false, true).status() == Status.GOOD, "in place is green");
        check(InspectionPolicy.cohesion(2.0D, 1.4D, false, true).status() == Status.WARNING, "out of position is yellow");
        check(InspectionPolicy.cohesion(5.0D, 1.4D, false, true).status() == Status.CRITICAL, "far out of position is red");
        InspectionPolicy.Result isolated = InspectionPolicy.cohesion(Double.NaN, 1.4D, true, true);
        check(isolated.status() == Status.CRITICAL && Float.isNaN(isolated.value()), "isolated without slot: red, no fake number");
        InspectionPolicy.Result noSlot = InspectionPolicy.cohesion(Double.NaN, 1.4D, false, true);
        check(noSlot.status() == Status.GOOD && (noSlot.flags() & InspectionPolicy.FLAG_NO_SLOT) != 0,
                "no slot and not isolated is green with the no-slot flag");
        check(InspectionPolicy.cohesion(0.0D, 1.4D, false, false).status() == Status.UNAVAILABLE, "unsampled is unavailable");
    }

    private static void memberGeometry() {
        double[] x = {0, 1.4, 2.8, 4.2, 40.0};
        double[] z = {0, 0, 0, 0, 40.0};
        double[] sx = {0, 1.4, 2.8, 7.2, 4.2};
        double[] sz = {0, 0, 0, 0, 0};
        CohesionMath.MemberGeometry members = new CohesionMath.MemberGeometry();
        CohesionMath.Sample withOut = CohesionMath.sample(x, z, sx, sz, 1.4D, CohesionMath.Activity.HOLDING, members);
        CohesionMath.Sample plain = CohesionMath.sample(x, z, sx, sz, 1.4D, CohesionMath.Activity.HOLDING);
        check(withOut.equals(plain), "collecting member geometry does not change the regiment sample");
        check(Math.abs(members.deviation[3] - 3.0D) < 1e-9, "member deviation is the real slot distance");
        check(members.isolated[4] && !members.isolated[0], "isolation per member matches the sampler's grid");
        CohesionMath.sample(x, z, null, null, 1.4D, CohesionMath.Activity.HOLDING, members);
        check(Double.isNaN(members.deviation[0]), "without slots no individual deviation is fabricated");
    }

    private static void labels() {
        check(InspectionLabels.text(Field.FOOD, Status.GOOD, 8.0F, 0).equals("8"), "food label is the item count");
        check(InspectionLabels.text(Field.ENCUMBRANCE, Status.WARNING, 112.0F, 0).equals("112%"), "burden label is percent");
        check(InspectionLabels.text(Field.COHESION, Status.CRITICAL, Float.NaN, InspectionPolicy.FLAG_ISOLATED).equals("Isolated"),
                "isolation is a word, not a number");
        check(InspectionLabels.text(Field.COHESION, Status.WARNING, 2.44F, 0).equals("2.4 bl"), "deviation in blocks");
        check(InspectionLabels.text(Field.MORALE, Status.CRITICAL, 90.0F, InspectionPolicy.FLAG_ROUTING).equals("Routing"),
                "routing label");
        check(InspectionLabels.text(Field.FOOD, Status.UNAVAILABLE, Float.NaN, 0).equals("n/a"), "unavailable label");
        check(InspectionLabels.text(Field.AMMUNITION, Status.CRITICAL, 0.0F, InspectionPolicy.FLAG_LOADED).startsWith("0"),
                "loaded weapon still shows a 0 reserve");
    }

    private static void fieldIds() {
        check(Field.fromUiId("stat.food_supply") == Field.FOOD, "food row id");
        check(Field.fromUiId("stat.experience") == Field.EXPERIENCE, "experience row id");
        check(Field.fromUiId("hover.officer") == Field.OFFICER, "officer row id");
        check(Field.fromUiId("stat.melee_skill") == null, "ordinary capability rows do not inspect");
        check(Field.fromUiId("stat.discipline") == null && Field.fromUiId("stat.mobility") == null,
                "no blanket overlay for other capabilities");
        check(Field.fromWire(99) == null && Field.fromWire(-1) == null, "forged field ordinals are rejected");
        check(Status.fromWire(77) == Status.UNAVAILABLE, "forged status ordinals become unavailable");
    }

    private static List<Map.Entry<UUID, InspectionSessionCore.Entry>> entries(UUID... ids) {
        List<Map.Entry<UUID, InspectionSessionCore.Entry>> list = new ArrayList<>();
        for (UUID id : ids) list.add(new AbstractMap.SimpleImmutableEntry<>(id, new InspectionSessionCore.Entry(Status.GOOD, 8.0F, 0)));
        return list;
    }

    private static void hoverLifecycle() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID(), h = UUID.randomUUID(), r = UUID.randomUUID();
        InspectionSessionCore.Outcome start = core.hover(g, Field.FOOD, 0L);
        check(start.request() == InspectionSessionCore.Request.START && start.generation() == core.generation(),
                "hovering a row starts one subscription");
        check(core.hover(g, Field.FOOD, 16L).request() == InspectionSessionCore.Request.NONE,
                "hovering the same row again sends nothing");
        core.accept(g, Field.FOOD.ordinal(), core.generation(), 1, 0, 1, entries(r), 20L);
        check(core.entries().containsKey(r), "a matching report is published");
        int before = core.generation();
        InspectionSessionCore.Outcome swap = core.hover(g, Field.MORALE, 32L);
        check(swap.request() == InspectionSessionCore.Request.START && core.generation() != before,
                "changing field bumps the generation and restarts");
        check(core.entries().isEmpty(), "changing field drops the previous colours at once");
        core.hover(h, Field.MORALE, 48L);
        check(core.group().equals(h) && core.entries().isEmpty(), "changing regiment invalidates the old overlay");
        InspectionSessionCore.Outcome leave = core.hover(null, null, 64L);
        check(leave.request() == InspectionSessionCore.Request.STOP && !core.active() && core.entries().isEmpty(),
                "leaving the row clears immediately and stops the subscription");
        check(core.hover(null, null, 80L).request() == InspectionSessionCore.Request.NONE, "an empty row sends nothing more");
    }

    private static void staleReportsRejected() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID(), r = UUID.randomUUID();
        core.hover(g, Field.FOOD, 0L);
        int old = core.generation();
        core.hover(g, Field.EXHAUSTION, 10L);
        check(!core.accept(g, Field.FOOD.ordinal(), old, 1, 0, 1, entries(r), 20L), "late report for the old field is ignored");
        check(!core.accept(g, Field.EXHAUSTION.ordinal(), old, 1, 0, 1, entries(r), 20L), "old generation is ignored");
        check(!core.accept(UUID.randomUUID(), Field.EXHAUSTION.ordinal(), core.generation(), 1, 0, 1, entries(r), 20L),
                "another regiment's report is ignored");
        check(!core.accept(g, Field.EXHAUSTION.ordinal(), core.generation(), 1, 3, 2, entries(r), 20L),
                "malformed chunk index is ignored");
        check(core.entries().isEmpty(), "no stale data was published");
        core.end();
        check(!core.accept(g, Field.EXHAUSTION.ordinal(), core.generation(), 1, 0, 1, entries(r), 30L),
                "reports after hover ended are ignored");
    }

    private static void chunkAssemblyNoFlicker() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID(), a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        core.hover(g, Field.FOOD, 0L);
        int gen = core.generation();
        check(!core.accept(g, 0, gen, 5, 0, 2, entries(a), 10L), "first of two chunks does not publish");
        check(core.entries().isEmpty(), "partial snapshot is not shown");
        check(core.accept(g, 0, gen, 5, 1, 2, entries(b), 12L), "second chunk completes the snapshot");
        check(core.entries().size() == 2, "both chunks are published together");
        check(!core.accept(g, 0, gen, 6, 0, 2, entries(c), 300L), "next refresh starts assembling");
        check(core.entries().size() == 2 && core.entries().containsKey(a), "previous snapshot stays visible meanwhile");
        check(!core.accept(g, 0, gen, 6, 0, 2, entries(c), 301L), "a duplicated chunk is ignored");
        core.accept(g, 0, gen, 6, 1, 2, entries(a), 302L);
        check(core.entries().containsKey(c) && !core.entries().containsKey(b), "the new snapshot replaces the old one");
    }

    private static void refreshAndExpiry() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID(), r = UUID.randomUUID();
        core.hover(g, Field.FOOD, 0L);
        core.accept(g, 0, core.generation(), 1, 0, 1, entries(r), 5L);
        int refreshes = 0;
        for (long t = 0; t <= 3000; t += 16) {
            core.hover(g, Field.FOOD, t);
            if (core.tick(t).request() == InspectionSessionCore.Request.REFRESH) refreshes++;
        }
        check(refreshes >= 2 && refreshes <= 4, "refreshes are sent about once per second, not every frame");
        check(core.entries().isEmpty(), "a snapshot older than two seconds is dropped, not shown forever");
        core.accept(g, 0, core.generation(), 2, 0, 1, entries(r), 3000L);
        check(!core.entries().isEmpty(), "fresh data is shown again");
        InspectionSessionCore.Outcome expired = core.tick(3000L + InspectionSessionCore.HOVER_GRACE_MILLIS + 1);
        check(expired.request() == InspectionSessionCore.Request.STOP && !core.active(),
                "when the panel stops reporting a hover (hidden, RTS exit), inspection ends");
    }

    private static void officerMode() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID();
        core.hover(g, Field.FOOD, 0L);
        int foodGen = core.generation();
        InspectionSessionCore.Outcome officer = core.hover(g, Field.OFFICER, 10L);
        check(officer.request() == InspectionSessionCore.Request.STOP && officer.generation() == foodGen,
                "officer mode stops the previous member subscription");
        check(core.tick(2000L).request() != InspectionSessionCore.Request.REFRESH, "officer mode never requests member data");
        check(!core.accept(g, Field.OFFICER.ordinal(), core.generation(), 1, 0, 1, entries(g), 20L),
                "officer mode accepts no member reports");
        check(core.end().request() == InspectionSessionCore.Request.NONE, "ending officer mode needs no stop");
    }

    private static void largeRegiment() {
        InspectionSessionCore core = new InspectionSessionCore();
        UUID g = UUID.randomUUID();
        core.hover(g, Field.MORALE, 0L);
        int members = 1200, perChunk = 256, chunks = (members + perChunk - 1) / perChunk;
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < members; i++) ids.add(UUID.randomUUID());
        boolean done = false;
        for (int c = 0; c < chunks; c++) {
            List<UUID> slice = ids.subList(c * perChunk, Math.min(members, (c + 1) * perChunk));
            done = core.accept(g, Field.MORALE.ordinal(), core.generation(), 9, c, chunks,
                    entries(slice.toArray(new UUID[0])), 10L);
        }
        check(done && core.entries().size() == members, "a 1200-man regiment is fully diagnosed across chunks");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
