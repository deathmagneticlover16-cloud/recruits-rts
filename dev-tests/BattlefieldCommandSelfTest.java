import ee.lastpagans.recruitsrtscamera.command.CommunicationMath;
import ee.lastpagans.recruitsrtscamera.formation.FormationIrregularity;
import ee.lastpagans.recruitsrtscamera.formation.FormationKind;
import ee.lastpagans.recruitsrtscamera.formation.FormationSlotMath;
import ee.lastpagans.recruitsrtscamera.formation.SpecializedFormationRules;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeImpact;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules;
import ee.lastpagans.recruitsrtscamera.regiment.OfficerWithdrawalRules.Check;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Update 3 pure rules: transmission timing, specialized formations, irregularity, officer withdrawal. */
public final class BattlefieldCommandSelfTest {
    private static int checks;

    public static void main(String[] args) {
        transmission();
        orderDelay();
        pikeBlock();
        hedgePace();
        collisionSafeIrregularity();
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

    /** Update 4: size-proportional order delays (Update 3 reaction checks replaced). */
    private static void orderDelay() {
        CommunicationMath.OrderTiming t = CommunicationMath.OrderTiming.DEFAULT;
        CommunicationMath.Complexity n = CommunicationMath.Complexity.NORMAL;
        double[][] targets = {{25, 0.2, 0.2}, {75, 1.2, 0.8}, {150, 2.5, 1.5}, {300, 5.0, 3.0}, {500, 8.0, 5.0}};
        for (double[] row : targets) {
            int men = (int) row[0];
            double plain = CommunicationMath.coordinationSeconds(men, false, 50.0D, false, n, t);
            double officer = CommunicationMath.coordinationSeconds(men, true, 50.0D, false, n, t);
            check(Math.abs(plain - row[1]) < 0.16D, men + " men take about " + row[1] + " s: " + plain);
            check(Math.abs(officer - row[2]) < 0.11D, men + " men with an officer take about " + row[2] + " s: " + officer);
            check(officer <= plain + 1.0E-9D, "an officer never slows an order");
        }
        double s74 = CommunicationMath.coordinationSeconds(74, false, 50.0D, false, n, t);
        double s75 = CommunicationMath.coordinationSeconds(75, false, 50.0D, false, n, t);
        double s76 = CommunicationMath.coordinationSeconds(76, false, 50.0D, false, n, t);
        check(s74 < s75 && s75 < s76 && s76 - s74 < 0.1D, "no jump around an anchor: " + s74 + " " + s75 + " " + s76);
        double previous = CommunicationMath.coordinationSeconds(1, false, 50.0D, false, n, t);
        for (int men = 1; men <= 800; men++) {
            double s = CommunicationMath.coordinationSeconds(men, false, 50.0D, false, n, t);
            check(s + 1.0E-12D >= previous, "delay is monotonic in strength");
            check(s - previous < 0.1D, "delay never jumps between adjacent strengths");
            previous = s;
        }
        check(CommunicationMath.coordinationSeconds(150, false, 50.0D, false, CommunicationMath.Complexity.SIMPLE, t)
                < CommunicationMath.coordinationSeconds(150, false, 50.0D, false, n, t), "simple orders are cheaper");
        check(CommunicationMath.coordinationSeconds(150, false, 50.0D, false, CommunicationMath.Complexity.COMPLEX, t)
                > CommunicationMath.coordinationSeconds(150, false, 50.0D, false, n, t), "complex orders cost more");
        check(CommunicationMath.coordinationSeconds(150, false, 90.0D, false, n, t)
                < CommunicationMath.coordinationSeconds(150, false, 20.0D, false, n, t), "discipline shortens the delay");
        check(CommunicationMath.distanceSeconds(20.0D, t) == 0.0D, "no distance delay inside the local radius");
        check(CommunicationMath.distanceSeconds(1.0E6D, t) <= t.maxDistanceSeconds() + 1.0E-9D, "distance delay is bounded");
        check(CommunicationMath.distanceSeconds(Double.NaN, t) == 0.0D, "non-finite distance is safe");
        CommunicationMath.OrderDelay big = CommunicationMath.orderDelay(1.0E6D, 100000, false, 0.0D, true,
                CommunicationMath.Complexity.COMPLEX, t);
        check(big.dueTicks() <= t.maxSeconds() * 20 + 1, "total delay is capped");
        check(big.receivedTicks() <= big.dueTicks(), "an order is received before it executes");
        CommunicationMath.OrderDelay small = CommunicationMath.orderDelay(0.0D, 25, true, 50.0D, false, n, t);
        check(small.dueTicks() == 4, "a small local regiment acts in 0.2 s: " + small.dueTicks());
        CommunicationMath.Curve parsed = CommunicationMath.Curve.parse(List.of("300=5", "1=0.2", "bad", "150=2.5"),
                CommunicationMath.OrderTiming.DEFAULT_CURVE);
        check(Math.abs(parsed.at(150) - 2.5D) < 1.0E-9D && Math.abs(parsed.at(1) - 0.2D) < 1.0E-9D, "anchors parse in any order");
        check(CommunicationMath.Curve.parse(List.of(), CommunicationMath.OrderTiming.DEFAULT_CURVE)
                == CommunicationMath.OrderTiming.DEFAULT_CURVE, "empty config falls back to the defaults");
    }

    private static void specializedEligibility() {
        double m = SpecializedFormationRules.DEFAULT_SPEAR_MAJORITY;
        var spears = new SpecializedFormationRules.Composition(20, 0, 14);
        check(SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, spears, m), "70% spears is eligible");
        check(!SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, new SpecializedFormationRules.Composition(20, 0, 13), m),
                "65% spears is not eligible");
        check(!SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, new SpecializedFormationRules.Composition(1, 0, 1), m),
                "a single man is no hedge");
        check(!SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, new SpecializedFormationRules.Composition(20, 12, 8), m),
                "a mounted regiment is no hedge");
        check(SpecializedFormationRules.wedge(RegimentSubtype.OTHER_MELEE_CAVALRY, new SpecializedFormationRules.Composition(10, 6, 0)), "cavalry majority forms a wedge");
        check(!SpecializedFormationRules.wedge(RegimentSubtype.OTHER_MELEE_CAVALRY, new SpecializedFormationRules.Composition(10, 5, 0)), "half cavalry is not a majority");
        int mask = SpecializedFormationRules.mask(RegimentSubtype.SPEARMEN, spears, m, SpecializedFormationRules.DEFAULT_PIKE_READINESS);
        check(mask == SpecializedFormationRules.SPEAR_HEDGE, "mask reports only the hedge bit");
        check(SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, new SpecializedFormationRules.Composition(10, 0, 9), 1.5D) == false
                || SpecializedFormationRules.spearHedge(RegimentSubtype.SPEARMEN, new SpecializedFormationRules.Composition(10, 0, 10), 1.5D),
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
        check(FormationKind.PIKE_BLOCK.ordinal() == FormationKind.SPEAR_HEDGE.ordinal() + 1, "pike block appended after the hedge");
        check(FormationKind.PIKE_BLOCK.specialized() && FormationKind.PIKE_BLOCK.next() == FormationKind.MARCH, "pike block is specialized");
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

    private static void pikeBlock() {
        double r = SpecializedFormationRules.DEFAULT_PIKE_READINESS;
        var pikes = new SpecializedFormationRules.Composition(30, 0, 0, 22);
        check(SpecializedFormationRules.pikeBlock(RegimentSubtype.PIKEMEN, pikes, r), "ready pikemen form a block");
        check(!SpecializedFormationRules.pikeBlock(RegimentSubtype.SPEARMEN, pikes, r), "only Pikemen regiments form a pike block");
        check(!SpecializedFormationRules.pikeBlock(RegimentSubtype.PIKEMEN, new SpecializedFormationRules.Composition(30, 0, 0, 20), r),
                "too few real pikes: no block");
        check(!SpecializedFormationRules.spearHedge(RegimentSubtype.PIKEMEN, new SpecializedFormationRules.Composition(30, 0, 30, 0),
                SpecializedFormationRules.DEFAULT_SPEAR_MAJORITY), "Pikemen do not get the Spear Hedge");
        check(!SpecializedFormationRules.wedge(RegimentSubtype.HORSE_ARCHERS, new SpecializedFormationRules.Composition(10, 10, 0)),
                "missile cavalry has no wedge");
        check(!SpecializedFormationRules.wedge(null, new SpecializedFormationRules.Composition(10, 10, 0)),
                "Auto/legacy regiments get no specialized formation");
        check(SpecializedFormationRules.wedge(RegimentSubtype.KNIGHTS, new SpecializedFormationRules.Composition(10, 8, 0))
                && SpecializedFormationRules.wedge(RegimentSubtype.LANCERS, new SpecializedFormationRules.Composition(10, 8, 0)),
                "mounted melee subtypes may wedge");
        check(!SpecializedFormationRules.wedge(RegimentSubtype.KNIGHTS, new SpecializedFormationRules.Composition(10, 3, 0)),
                "dismounted knights cannot wedge");
        check(SpecializedFormationRules.mask(RegimentSubtype.PIKEMEN, pikes, 0.7D, r) == SpecializedFormationRules.PIKE_BLOCK,
                "mask reports only the pike bit");
        for (int n : new int[]{6, 24, 80, 200, 600}) {
            List<FormationSlotMath.Offset> slots = FormationSlotMath.create(FormationKind.PIKE_BLOCK, n, 1.0D, 0, 0.0D, false);
            check(slots.size() == n, "pike block has one slot per man");
            Set<Long> rows = new HashSet<>();
            for (FormationSlotMath.Offset o : slots) rows.add(Math.round(o.back() * 100.0D));
            check(rows.size() >= 3 && rows.size() <= 6, "pike block depth is 3-6 ranks for " + n + ": " + rows.size());
        }
    }

    private static void hedgePace() {
        check(SpecializedFormationRules.paceFactor("SPEAR_HEDGE", 0.75D) == 0.75D, "Spear Hedge marches at 0.75x");
        check(SpecializedFormationRules.paceFactor("PIKE_BLOCK", 0.75D) == 1.0D
                && SpecializedFormationRules.paceFactor("LINE", 0.75D) == 1.0D
                && SpecializedFormationRules.paceFactor(null, 0.75D) == 1.0D, "every other shape keeps its pace");
        check(SpecializedFormationRules.paceFactor("SPEAR_HEDGE", Double.NaN) == 0.75D, "non-finite setting is safe");
        check(SpecializedFormationRules.paceFactor("SPEAR_HEDGE", 0.0D) >= 0.3D, "pace is bounded below");
    }

    /** Neighbours keep footprint + clearance on at least one axis for every soldier pair. */
    private static void collisionSafeIrregularity() {
        double[][] cases = {{1.0D, 1.1D, 0.6D}, {0.92D, 0.95D, 0.6D}, {1.6D, 1.8D, 1.4D}, {0.7D, 0.7D, 0.6D}};
        double clearance = 0.12D;
        for (double[] c : cases) {
            double file = c[0], rank = c[1], footprint = c[2];
            int columns = 12, rows = 4;
            FormationSlotMath.Offset[][] placed = new FormationSlotMath.Offset[rows][columns];
            for (int r = 0; r < rows; r++) {
                for (int col = 0; col < columns; col++) {
                    UUID id = new UUID(r * 1_000_003L + col, col * 7_919L - r);
                    placed[r][col] = FormationIrregularity.apply(new FormationSlotMath.Offset(col * file, r * rank), id,
                            0.0D, rank, file, footprint, clearance);
                }
            }
            for (int r = 0; r < rows; r++) {
                for (int col = 0; col < columns; col++) {
                    for (int dr = 0; dr <= 1; dr++) {
                        for (int dc = -1; dc <= 1; dc++) {
                            if (dr == 0 && dc <= 0) continue;
                            int r2 = r + dr, c2 = col + dc;
                            if (r2 >= rows || c2 < 0 || c2 >= columns) continue;
                            double dx = Math.abs(placed[r][col].right() - placed[r2][c2].right());
                            double dz = Math.abs(placed[r][col].back() - placed[r2][c2].back());
                            // Required gap on an axis: footprint + clearance, or the canonical gap if the
                            // formation's own spacing is already tighter (irregularity never makes it worse).
                            double needX = dc == 0 ? Double.POSITIVE_INFINITY : Math.min(footprint + clearance, Math.abs(dc) * file);
                            double needZ = dr == 0 ? Double.POSITIVE_INFINITY : Math.min(footprint + clearance, dr * rank);
                            check(dx >= needX - 1.0E-9D || dz >= needZ - 1.0E-9D,
                                    "neighbour footprints never intersect (spacing " + file + "/" + rank + ")");
                        }
                    }
                }
            }
        }
        check(FormationIrregularity.safeAmplitude(0.6D, 0.6D, 0.12D) == 0.0D, "too-tight spacing stands straight");
        UUID soldier = UUID.fromString("5f2a2b4e-1111-4222-8333-944455556666");
        var ragged = FormationIrregularity.apply(new FormationSlotMath.Offset(0, 0), soldier, 20.0D, 2.0D, 2.0D, 0.6D, 0.12D);
        check(ragged.back() != 0.0D || ragged.right() != 0.0D, "with room to spare, low discipline stays ragged");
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
