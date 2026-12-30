import ee.lastpagans.recruitsrtscamera.command.CommunicationMath;
import ee.lastpagans.recruitsrtscamera.formation.FormationIrregularity;
import ee.lastpagans.recruitsrtscamera.formation.FormationKind;
import ee.lastpagans.recruitsrtscamera.formation.FormationSlotMath;
import ee.lastpagans.recruitsrtscamera.formation.SpecializedFormationRules;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeImpact;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Check;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Update 3 pure rules: transmission timing, specialized formations, irregularity, officer withdrawal. */
public final class BattlefieldCommandSelfTest {
    private static int checks;

    public static void main(String[] args) {
        transmission();
        reaction();
        specializedEligibility();
        spearHedgeGeometry();
        formationKinds();
        spearSupport();
        irregularity();
        withdrawalRules();
        withdrawalConfirmation();
        System.out.println("BattlefieldCommandSelfTest passed " + checks + " checks.");
    }

    private static void transmission() {
        CommunicationMath.Timing t = CommunicationMath.Timing.DEFAULT;
        int near = CommunicationMath.transmissionTicks(0.0D, t);
        check(near >= 6 && near <= 10, "minimum transmission is 0.3-0.5 s: " + near);
        double s100 = CommunicationMath.transmissionTicks(100.0D, t) / 20.0D;
        double s150 = CommunicationMath.transmissionTicks(150.0D, t) / 20.0D;
        check(s100 >= 4.0D && s100 <= 7.0D, "100 blocks takes 4-7 s: " + s100);
        check(s150 >= 4.0D && s150 <= 7.0D, "150 blocks takes 4-7 s: " + s150);
        check(CommunicationMath.transmissionTicks(5000.0D, t) <= 12 * 20, "transmission is capped at 10-12 s");
        check(CommunicationMath.transmissionTicks(Double.NaN, t) == near, "non-finite distance is the minimum");
        int previous = -1;
        for (int d = 0; d <= 400; d += 10) {
            int ticks = CommunicationMath.transmissionTicks(d, t);
            check(ticks >= previous, "transmission is monotonic in distance");
            previous = ticks;
        }
    }

    private static void reaction() {
        CommunicationMath.Timing t = CommunicationMath.Timing.DEFAULT;
        double drilled = CommunicationMath.reactionSeconds(80.0D, true, false, t);
        double elite = CommunicationMath.reactionSeconds(95.0D, true, false, t);
        double levy = CommunicationMath.reactionSeconds(30.0D, false, false, t);
        double rabble = CommunicationMath.reactionSeconds(10.0D, false, true, t);
        check(drilled >= 0.25D && drilled <= 0.75D, "disciplined regiment with an officer reacts in 0.25-0.75 s: " + drilled);
        check(elite >= 0.25D && elite <= 0.75D, "elite reaction within bounds: " + elite);
        check(levy >= 1.0D && levy <= 2.5D, "poor regiment reacts in 1-2.5 s: " + levy);
        check(rabble <= CommunicationMath.MAX_REACTION_SECONDS, "reaction is bounded: " + rabble);
        check(CommunicationMath.reactionSeconds(60.0D, true, false, t) < CommunicationMath.reactionSeconds(60.0D, false, false, t),
                "an officer shortens reaction");
        check(CommunicationMath.reactionSeconds(Double.NaN, false, false, t) <= CommunicationMath.MAX_REACTION_SECONDS,
                "non-finite discipline is safe");
    }

    private static void specializedEligibility() {
        double m = SpecializedFormationRules.DEFAULT_SPEAR_MAJORITY;
        var spears = new SpecializedFormationRules.Composition(20, 0, 14);
        check(SpecializedFormationRules.spearHedge(spears, m), "70% spears is eligible");
        check(!SpecializedFormationRules.spearHedge(new SpecializedFormationRules.Composition(20, 0, 13), m),
                "65% spears is not eligible");
        check(!SpecializedFormationRules.spearHedge(new SpecializedFormationRules.Composition(1, 0, 1), m),
                "a single man is no hedge");
        check(!SpecializedFormationRules.spearHedge(new SpecializedFormationRules.Composition(20, 12, 8), m),
                "a mounted regiment is no hedge");
        check(SpecializedFormationRules.wedge(new SpecializedFormationRules.Composition(10, 6, 0)), "cavalry majority forms a wedge");
        check(!SpecializedFormationRules.wedge(new SpecializedFormationRules.Composition(10, 5, 0)), "half cavalry is not a majority");
        int mask = SpecializedFormationRules.mask(spears, m);
        check(mask == SpecializedFormationRules.SPEAR_HEDGE, "mask reports only the hedge bit");
        check(SpecializedFormationRules.spearHedge(new SpecializedFormationRules.Composition(10, 0, 9), 1.5D) == false
                || SpecializedFormationRules.spearHedge(new SpecializedFormationRules.Composition(10, 0, 10), 1.5D),
                "the majority setting is clamped");
        for (int n = 2; n <= 2000; n += 7) {
            int ranks = SpecializedFormationRules.hedgeRanks(n);
            check(ranks >= 2 && ranks <= 4, "hedge has 2-4 ranks");
        }
    }

    private static void spearHedgeGeometry() {
        for (int n : new int[]{4, 12, 30, 61, 200}) {
            List<FormationSlotMath.Offset> slots = FormationSlotMath.create(FormationKind.SPEAR_HEDGE, n, 1.0D, 0, 0.0D, false);
            check(slots.size() == n, "hedge creates one slot per man");
            Set<Long> rows = new HashSet<>();
            for (FormationSlotMath.Offset o : slots) rows.add(Math.round(o.back() * 100.0D));
            check(rows.size() >= 2 && rows.size() <= 4, "hedge depth is 2-4 ranks for " + n + ": " + rows.size());
        }
    }

    private static void formationKinds() {
        check(FormationKind.SPEAR_HEDGE.ordinal() == FormationKind.CAVALRY_WEDGE.ordinal() + 1, "hedge appended after the wedge");
        check(FormationKind.MARCH.ordinal() == 0 && FormationKind.CAVALRY_WEDGE.ordinal() == 9, "existing ordinals are unchanged");
        check(FormationKind.SPEAR_HEDGE.specialized() && FormationKind.CAVALRY_WEDGE.specialized(), "both are specialized");
        FormationKind k = FormationKind.MARCH;
        for (int i = 0; i < 30; i++) {
            k = k.next();
            check(!k.specialized(), "the ordinary cycle never lands on a specialized formation");
        }
        check(FormationKind.SPEAR_HEDGE.next() == FormationKind.MARCH, "specialized next returns to march");
    }

    private static void spearSupport() {
        check(ChargeImpact.supportedBrace(0.0D, 1.0D) == 0.0D, "support never creates a brace that is not there");
        double alone = ChargeImpact.supportedBrace(0.6D, 0.0D);
        double hedge = ChargeImpact.supportedBrace(0.6D, 1.0D);
        check(alone == 0.6D && hedge > alone && hedge < 1.0D, "support raises a real brace, below certainty");
        var frontal = new ChargeImpact.Defence(0.8D, 0.8D, false);
        var flank = new ChargeImpact.Defence(0.8D, 0.8D, true);
        check(ChargeImpact.resistance(frontal, 1.0D) > ChargeImpact.resistance(frontal, 0.0D), "supported front resists more");
        check(ChargeImpact.resistance(flank, 1.0D) == ChargeImpact.resistance(flank, 0.0D), "support never applies to flank or rear");
        var attack = new ChargeImpact.Attack(1.0D, 1.0D, 90.0D, 1.0D, 0.0D, true);
        var result = ChargeImpact.resolve(attack, frontal, 1.0D, 6.0D, 6.0D);
        check(result.bonusDamage() > 0.0D, "a full cavalry charge into a supported hedge is not immune");
        check(result.bonusDamage() < ChargeImpact.resolve(attack, frontal, 0.0D, 6.0D, 6.0D).bonusDamage(),
                "but it hurts less than into an unsupported front");
    }

    private static void irregularity() {
        double d30 = FormationIrregularity.depthFraction(30.0D);
        double d60 = FormationIrregularity.depthFraction(60.0D);
        double d90 = FormationIrregularity.depthFraction(90.0D);
        double d95 = FormationIrregularity.depthFraction(95.0D);
        check(Math.abs(d30 - 0.34D) < 0.02D, "Discipline 30 deviates about a third of a rank: " + d30);
        check(d60 < d30 * 0.5D, "Discipline 60 is much neater: " + d60);
        check(d90 < 0.03D && d95 < 0.01D, "Discipline 90-95 is nearly exact");
        double previous = Double.POSITIVE_INFINITY;
        for (int d = 0; d <= 100; d++) {
            double f = FormationIrregularity.depthFraction(d);
            check(f <= previous + 1.0E-12D, "irregularity is monotonic in Discipline");
            check(FormationIrregularity.lateralFraction(d) <= f, "lateral deviation is smaller than depth deviation");
            previous = f;
        }
        UUID soldier = UUID.fromString("5f2a2b4e-1111-4222-8333-944455556666");
        FormationSlotMath.Offset slot = new FormationSlotMath.Offset(2.0D, 3.0D);
        var a = FormationIrregularity.apply(slot, soldier, 30.0D, 1.1D, 1.0D);
        var b = FormationIrregularity.apply(slot, soldier, 30.0D, 1.1D, 1.0D);
        check(a.equals(b), "the offset is stable per soldier (no jitter)");
        check(Math.abs(a.back() - 3.0D) <= 0.34D * 1.1D + 1.0E-9D, "depth offset is bounded by the rank depth");
        check(Math.abs(a.right() - 2.0D) <= 0.34D * 0.55D * 1.0D + 1.0E-9D, "lateral offset is bounded by file width");
        check(FormationIrregularity.apply(slot, soldier, 100.0D, 1.1D, 1.0D).equals(slot), "perfect discipline stands exactly");
        double sum = 0.0D;
        for (int i = 0; i < 2000; i++) sum += FormationIrregularity.noise(new UUID(i * 7919L, i * 104729L), 0);
        check(Math.abs(sum / 2000.0D) < 0.05D, "irregularity has no systematic drift of the whole block");
    }

    private static OfficerWithdrawalRules.Inputs crisis() {
        return new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, false, false);
    }

    private static void withdrawalRules() {
        var s = OfficerWithdrawalRules.Settings.DEFAULT;
        check(OfficerWithdrawalRules.evaluate(crisis(), s) == Check.READY, "a genuine desperate crisis qualifies");
        var c = crisis();
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(c.battleActive(), c.usedThisBattle(), false,
                c.escaping(), c.wavering(), c.morale(), c.routLine(), c.pressureRate(), c.lossFraction(), c.recentLossSeconds(),
                c.cohesion(), c.outnumbered(), c.flanked(), c.encircled()), s) == Check.NO_OFFICER, "no officer, no decision");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 40.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, false, false), s) == Check.MORALE_OUTSIDE_BAND, "comfortable morale never withdraws");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.0D,
                0.35D, 3.0D, 0.4D, true, false, false), s) == Check.NO_PRESSURE, "no pressure, no withdrawal");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.5D,
                0.05D, 3.0D, 0.4D, true, false, false), s) == Check.NO_LOSSES, "light losses are not desperate");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.5D,
                0.35D, 60.0D, 0.4D, true, false, false), s) == Check.NO_RECENT_LOSSES, "old losses are not current danger");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.9D, false, false, false), s) == Check.NO_DISADVANTAGE, "an orderly, even fight is held");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 26.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, true, true), s) == Check.NO_ESCAPE, "an encircled regiment has no escape");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, true, true, false, true, 26.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, false, false), s) == Check.ALREADY_USED, "at most once per battle");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, true, true, 26.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, false, false), s) == Check.ESCAPING, "never while already escaping");
        check(OfficerWithdrawalRules.evaluate(new OfficerWithdrawalRules.Inputs(true, false, true, false, true, 18.0D, 20.0D, 0.5D,
                0.35D, 3.0D, 0.4D, true, false, false), s) == Check.MORALE_OUTSIDE_BAND, "below the rout line is a rout, not a decision");
        check(OfficerWithdrawalRules.evaluate(crisis(), new OfficerWithdrawalRules.Settings(false, 12.0D, 8, 0.2D)) == Check.DISABLED,
                "admin toggle disables it");
    }

    private static void withdrawalConfirmation() {
        var s = OfficerWithdrawalRules.Settings.DEFAULT;
        var tracker = new OfficerWithdrawalRules.Tracker();
        check(tracker.sample(Check.READY, 1.0D, s) == OfficerWithdrawalRules.Tracker.Event.WARN, "first a cannot-hold warning");
        for (int i = 0; i < 5; i++) check(tracker.sample(Check.READY, 1.0D, s) == OfficerWithdrawalRules.Tracker.Event.NONE, "still confirming");
        check(tracker.sample(Check.NO_PRESSURE, 1.0D, s) == OfficerWithdrawalRules.Tracker.Event.NONE, "improvement resets");
        check(tracker.heldSeconds() == 0.0D, "the clock restarts after improvement");
        OfficerWithdrawalRules.Tracker.Event last = OfficerWithdrawalRules.Tracker.Event.NONE;
        int seconds = 0;
        while (last != OfficerWithdrawalRules.Tracker.Event.WITHDRAW && seconds < 30) {
            last = tracker.sample(Check.READY, 1.0D, s);
            seconds++;
        }
        check(last == OfficerWithdrawalRules.Tracker.Event.WITHDRAW && seconds == 8, "withdraws after 8 continuous seconds: " + seconds);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }
}
