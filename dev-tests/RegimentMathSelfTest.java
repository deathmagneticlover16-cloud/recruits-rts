import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityMath;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityValue;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeImpact;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeSession;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeContactEpisode;
import ee.lastpagans.recruitsrtscamera.regiment.CohesionMath;
import ee.lastpagans.recruitsrtscamera.regiment.Encumbrance;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleMath;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;

import java.util.Map;
import java.util.UUID;

/** Behavioural checks for the regiment core (capabilities, training, charge, cohesion, morale, orders). */
public final class RegimentMathSelfTest {
    private static int checks;

    public static void main(String[] args) {
        capabilities();
        training();
        charge();
        cohesion();
        morale();
        orders();
        encumbrance();
        System.out.println("RegimentMathSelfTest passed " + checks + " checks.");
    }

    private static CapabilityMath.SoldierInputs soldier(double[] training, double exhaustion, boolean mounted,
                                                        boolean ranged, double armor, boolean shield) {
        return new CapabilityMath.SoldierInputs(mounted, ranged, false, armor, 0.0D, shield, false,
                exhaustion, training, mounted ? 0.30D : 0.30D, 0.0D, 0.0D, 0.30D);
    }

    private static void capabilities() {
        double[] none = new double[Capability.TRAINABLE.length];
        double[] veteran = TrainingMath.legacyTraining(0, false);
        for (int i = 0; i < veteran.length; i++) veteran[i] = 40.0D;
        Map<Capability, CapabilityValue> levy = CapabilityMath.evaluate(soldier(none, 0, false, false, 0, false));
        Map<Capability, CapabilityValue> vet = CapabilityMath.evaluate(soldier(veteran, 0, false, false, 0, false));
        eq(levy.size(), 9, "exactly nine capabilities");
        truth(vet.get(Capability.MELEE_SKILL).value() > levy.get(Capability.MELEE_SKILL).value() + 30,
                "trained troops visibly outperform comparable untrained troops");
        for (CapabilityValue v : vet.values()) {
            if (v.capability() != Capability.MOBILITY) truth(v.value() <= CapabilityMath.SKILL_CEILING + 1e-9, "no perfect skill: " + v.capability());
            near(v.value(), v.capability().clamp(Math.min(v.capability() == Capability.MOBILITY ? 1e9 : CapabilityMath.SKILL_CEILING,
                    v.base() + v.training() + v.equipment() + v.condition())), 1e-9, "contributions sum to value: " + v.capability());
        }
        truth(!levy.get(Capability.MISSILE_SKILL).available(), "melee-only troops have missile skill marked unavailable");
        truth(CapabilityMath.evaluate(soldier(none, 0, false, true, 0, false)).get(Capability.MISSILE_SKILL).available(),
                "ranged troops have missile skill");

        Map<Capability, CapabilityValue> tired = CapabilityMath.evaluate(soldier(none, 100, false, false, 0, false));
        truth(tired.get(Capability.MELEE_SKILL).condition() < 0, "exhaustion lowers melee skill as a condition");
        near(tired.get(Capability.RESOLVE).value(), levy.get(Capability.RESOLVE).value(), 1e-9, "exhaustion does not change Resolve");
        near(tired.get(Capability.PROTECTION).value(), levy.get(Capability.PROTECTION).value(), 1e-9, "exhaustion does not change Protection");
        truth(CapabilityMath.evaluate(soldier(none, 0, false, false, 20, true)).get(Capability.PROTECTION).value()
                > levy.get(Capability.PROTECTION).value(), "protection comes from armour and shield");
        eq(levy.get(Capability.PROTECTION).training(), 0.0D, "protection is never trained");

        near(CapabilityMath.mobility(0.30, 0, 0, 0.30).value(), 100.0, 1e-9, "rested unencumbered infantry mobility = 100");
        truth(CapabilityMath.mobility(0.30, 0.06, 0, 0.30).value() < 100.0, "encumbrance lowers mobility (read-out only)");
        truth(CapabilityMath.mobility(0.45, 0, 0, 0.30).value() > 100.0, "mounted mobility may exceed the foot baseline");

        near(CapabilityMath.meleeHitChance(50, 50), 0.82, 1e-9, "equal skill hit chance");
        truth(CapabilityMath.meleeHitChance(95, 0) <= 0.97, "never guaranteed hit");
        truth(CapabilityMath.meleeHitChance(0, 95) >= 0.40, "never hopeless");
        truth(CapabilityMath.meleeHitChance(70, 50) > CapabilityMath.meleeHitChance(60, 50), "more skill, more hits");
        truth(CapabilityMath.missileDispersion(95) > 0, "missile skill never gives perfect accuracy");
        truth(CapabilityMath.missileDispersion(30) > CapabilityMath.missileDispersion(80), "skill narrows dispersion");
        truth(CapabilityMath.moraleShockFactor(90) < CapabilityMath.moraleShockFactor(30), "resolve reduces shock");
        truth(CapabilityMath.moraleShockFactor(100) > 0.5, "resolve never grants immunity");
        truth(CapabilityMath.exhaustionGainFactor(80) < CapabilityMath.exhaustionGainFactor(35), "endurance slows exhaustion");
    }

    private static void training() {
        TrainingMath.Expertise ordinary = TrainingMath.Expertise.ordinary();
        TrainingMath.Expertise cavalryExpert = ordinary.with(MilitaryDomain.MOUNTED, 90).with(MilitaryDomain.LEADERSHIP, 60);
        double ordinaryCeiling = TrainingMath.ceiling(ordinary, TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS);
        double expertCeiling = TrainingMath.ceiling(cavalryExpert, TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS);
        truth(expertCeiling > ordinaryCeiling * 2, "specialist trains to a higher ceiling");
        truth(TrainingMath.ratePerMinute(cavalryExpert, TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS, 1)
                > TrainingMath.ratePerMinute(ordinary, TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS, 1), "specialist trains faster");
        truth(TrainingMath.ceiling(cavalryExpert, TrainingMath.Role.FOOT, Capability.MISSILE_SKILL) == 0,
                "foot role never trains missile skill");
        eq(TrainingMath.ratePerMinute(null, TrainingMath.Role.FOOT, Capability.MELEE_SKILL, 1), 0.0, "no officer, no training");
        eq(TrainingMath.train(10, 0, 0, 30), 10.0, "no officer leaves training unchanged");

        double value = 0;
        double rate = TrainingMath.ratePerMinute(cavalryExpert, TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS, 1);
        for (int i = 0; i < 2000; i++) value = TrainingMath.train(value, expertCeiling, rate, 10);
        truth(value <= expertCeiling + 1e-9 && value > expertCeiling * 0.95, "training converges to the officer's ceiling");
        double underWeak = TrainingMath.train(value, ordinaryCeiling, TrainingMath.ratePerMinute(ordinary,
                TrainingMath.Role.MOUNTED, Capability.CHARGE_BONUS, 1), 60);
        near(underWeak, value, 1e-12, "a weaker officer never erases or raises skill above their ceiling");
        double batched = TrainingMath.train(0, expertCeiling, rate, 60_000);
        truth(batched < expertCeiling * 0.9, "a huge single batch is clamped, not compounded (reload exploit)");

        truth(TrainingMath.serviceGain(20, 2, 1, 10) == 0, "commanding two men earns no expertise");
        truth(TrainingMath.serviceGain(20, 30, 1, 10) > 0, "real service earns expertise");
        truth(TrainingMath.serviceGain(20, 30, 1, 1e9) <= 0.5, "service gain is bounded per batch");
        truth(TrainingMath.serviceGain(99.9, 30, 1, 60) < TrainingMath.serviceGain(20, 30, 1, 60), "diminishing returns");
        eq(TrainingMath.battleAward(20, 40, false), 0.0, "a fallen officer gains nothing from the battle");

        double[] legacy = TrainingMath.legacyTraining(10, false);
        for (double v : legacy) truth(v >= 0 && v <= CapabilityMath.MAX_TRAINING, "legacy conversion bounded");
        eq(legacy[3], 0.0, "legacy melee-only soldier gets no missile training");
    }

    private static ChargeSession runCharge(double cohesion, double closingSpeed, double alignment, double exhaustion, int ticks) {
        ChargeSession session = new ChargeSession(1, UUID.randomUUID(), UUID.randomUUID(), 0);
        double gap = 40;
        long now = 0;
        for (int t = 0; t < ticks && session.phase() != ChargeSession.Phase.CONTACT && session.active(); t += 5) {
            now += 5;
            if (session.phase() == ChargeSession.Phase.ACCELERATING) gap -= closingSpeed * 5;
            session.tick(new ChargeSession.Sample(true, cohesion, gap, closingSpeed, alignment, exhaustion, 0.35), 5, now);
        }
        return session;
    }

    private static void charge() {
        ChargeSession good = runCharge(0.9, 0.35, 0.98, 10, 2000);
        eq(good.phase(), ChargeSession.Phase.CONTACT, "aligned full-pace charge reaches contact");
        truth(good.momentum() > 0.6, "measured full-pace approach builds momentum");

        ChargeSession still = new ChargeSession(2, UUID.randomUUID(), UUID.randomUUID(), 0);
        for (long now = 5; now < 400; now += 5) still.tick(new ChargeSession.Sample(true, 1, 30, 0, 1, 0, 0.35), 5, now);
        eq(still.momentum(), 0.0, "standing still earns no momentum");
        ChargeSession away = new ChargeSession(3, UUID.randomUUID(), UUID.randomUUID(), 0);
        for (long now = 5; now < 400; now += 5) away.tick(new ChargeSession.Sample(true, 1, 30, -0.35, -1, 0, 0.35), 5, now);
        eq(away.momentum(), 0.0, "moving away earns no momentum");
        ChargeSession circling = new ChargeSession(4, UUID.randomUUID(), UUID.randomUUID(), 0);
        for (long now = 5; now < 400; now += 5) circling.tick(new ChargeSession.Sample(true, 1, 30, 0.05, 0.1, 0, 0.35), 5, now);
        eq(circling.momentum(), 0.0, "circling earns no momentum");
        ChargeSession teleport = new ChargeSession(5, UUID.randomUUID(), UUID.randomUUID(), 0);
        for (long now = 5; now < 400; now += 5) teleport.tick(new ChargeSession.Sample(true, 1, 30, 12.0, 1, 0, 0.35), 5, now);
        eq(teleport.momentum(), 0.0, "impossible speed (teleport/rubberband) earns no momentum");
        ChargeSession tired = runCharge(0.9, 0.35, 0.98, 95, 2000);
        truth(tired.momentum() <= 0.4 + 1e-9, "severely exhausted charge is ineffective");

        ChargeSession ragged = new ChargeSession(6, UUID.randomUUID(), UUID.randomUUID(), 0);
        long now = 0;
        while (ragged.phase() == ChargeSession.Phase.PREPARING && now < 1000) {
            now += 5;
            ragged.tick(new ChargeSession.Sample(true, 0.0, 30, 0, 1, 0, 0.35), 5, now);
        }
        truth(now <= ChargeSession.MAX_PREPARATION_TICKS + 5, "never trapped in endless preparation");

        UUID victim = UUID.randomUUID();
        ChargeContactEpisode lone = new ChargeContactEpisode(0, 40, 40);
        double loneShock = lone.contact(UUID.randomUUID(), victim, 20.0, 1);
        truth(loneShock < 20.0 * 0.15, "a lone rider cannot produce a regiment-scale shock");
        ChargeContactEpisode full = new ChargeContactEpisode(0, 40, 40);
        double sum = 0;
        for (int i = 0; i < 40; i++) sum += full.contact(UUID.randomUUID(), UUID.randomUUID(), 20.0, 5);
        truth(sum > 19.0 && sum <= 20.0001, "a full regimental impact reaches, but never exceeds, one budget");
        UUID same = UUID.randomUUID();
        ChargeContactEpisode farm = new ChargeContactEpisode(0, 40, 40);
        double farmed = 0;
        for (int i = 0; i < 100; i++) farmed += farm.contact(same, victim, 20.0, i % 50);
        truth(farmed < 20.0 * 0.15, "one striker repeating blows cannot farm shock");
        eq(full.contact(UUID.randomUUID(), victim, 20.0, ChargeContactEpisode.WINDOW_TICKS + 10), 0.0, "the episode closes");
        double first = good.consumeImpact();
        double second = good.consumeImpact();
        truth(second < first, "every impact spends part of the finite budget");
        double total = first + second;
        for (int i = 0; i < 50; i++) total += good.consumeImpact();
        truth(total < first * 6, "a charge bonus does not apply to every later swing");

        good.end(ChargeSession.EndReason.RECOVERED, 1000);
        truth(!ChargeSession.mayStart(good, 1001), "immediate re-charge is refused (no reissue farming)");
        truth(ChargeSession.mayStart(good, 1000 + ChargeSession.RECHARGE_COOLDOWN_TICKS), "charge available after recovery");
        ChargeSession active = new ChargeSession(7, UUID.randomUUID(), UUID.randomUUID(), 0);
        truth(!ChargeSession.mayStart(active, 10), "an active session is never reset by a repeated order");

        ChargeImpact.Attack fresh = new ChargeImpact.Attack(1.0, 1.0, 60, 0.9, 10, true);
        ChargeImpact.Attack worn = new ChargeImpact.Attack(0.4, 0.6, 60, 0.4, 85, true);
        double braceSteady = ChargeImpact.brace(1, 1, 1, 0.95);
        ChargeImpact.Result intoBraced = ChargeImpact.resolve(fresh, new ChargeImpact.Defence(braceSteady, 0.95, false), 6, 7);
        ChargeImpact.Result intoRabble = ChargeImpact.resolve(fresh, new ChargeImpact.Defence(0.05, 0.2, false), 6, 7);
        ChargeImpact.Result wornIntoBraced = ChargeImpact.resolve(worn, new ChargeImpact.Defence(braceSteady, 0.95, false), 6, 7);
        truth(intoRabble.shock() > intoBraced.shock() * 1.5, "a disorganised target suffers far more shock than a braced line");
        truth(intoRabble.bonusDamage() > intoBraced.bonusDamage(), "braced defence blunts impact");
        truth(wornIntoBraced.attackerCohesionLoss() > 0 && wornIntoBraced.attackerExhaustion() > intoRabble.attackerExhaustion(),
                "a failed charge disrupts and exhausts the attackers");
        truth(wornIntoBraced.shock() < intoBraced.shock(), "poorly prepared attack achieves less");
        ChargeImpact.Attack veteran = new ChargeImpact.Attack(1.0, 1.0, 95, 1.0, 0, true);
        ChargeImpact.Result veteranIntoBraced = ChargeImpact.resolve(veteran, new ChargeImpact.Defence(1.0, 1.0, false), 6, 7);
        truth(veteranIntoBraced.shock() < 12, "good training never guarantees a decisive charge into a braced line");
        truth(ChargeImpact.resolve(fresh, new ChargeImpact.Defence(braceSteady, 0.95, true), 6, 7).shock() > intoBraced.shock(),
                "flank/rear contact defeats bracing");
        ChargeImpact.Attack foot = new ChargeImpact.Attack(1.0, 1.0, 60, 0.9, 10, false);
        truth(ChargeImpact.power(foot) < ChargeImpact.power(fresh), "infantry charges are meaningful but lighter than mounted impact");
        truth(ChargeImpact.power(foot) > 0, "infantry charge has impact");
        truth(intoRabble.bonusDamage() <= 7 * 1.5 + 6 + 1e-9, "impact damage is capped");
        eq(ChargeImpact.brace(0, 1, 1, 1), 0.0, "a moving formation cannot brace");
        eq(ChargeImpact.brace(1, -1, 1, 1), 0.0, "a formation facing away cannot brace");
    }

    private static void cohesion() {
        int n = 100;
        double[] x = new double[n], z = new double[n], sx = new double[n], sz = new double[n];
        for (int i = 0; i < n; i++) { sx[i] = x[i] = (i % 20) * 1.2; sz[i] = z[i] = (i / 20) * 1.2; }
        CohesionMath.Sample perfect = CohesionMath.sample(x, z, sx, sz, 1.2, CohesionMath.Activity.HOLDING);
        truth(perfect.raw() > 0.98, "an ordered line is fully cohesive");
        x[0] = 500; // one soldier stuck far away
        CohesionMath.Sample stuck = CohesionMath.sample(x, z, sx, sz, 1.2, CohesionMath.Activity.HOLDING);
        truth(stuck.raw() > 0.95, "one stuck soldier does not wreck a hundred-man regiment");
        for (int i = 0; i < n; i++) { x[i] = sx[i] + (i * 37 % 11) * 2.5; z[i] = sz[i] + (i * 13 % 7) * 4; }
        CohesionMath.Sample scattered = CohesionMath.sample(x, z, sx, sz, 1.2, CohesionMath.Activity.HOLDING);
        CohesionMath.Sample scatteredEngaged = CohesionMath.sample(x, z, sx, sz, 1.2, CohesionMath.Activity.ENGAGED);
        truth(scattered.raw() < 0.7, "a scattered regiment loses cohesion");
        truth(scatteredEngaged.raw() > scattered.raw(), "an engaged line is judged with wider tolerance");
        for (int i = 0; i < n; i++) { x[i] = i * 10.0; z[i] = 0; }
        truth(CohesionMath.sample(x, z, null, null, 1.2, CohesionMath.Activity.MARCHING).isolatedFraction() > 0.9,
                "fragmented members are detected without all-pairs comparison");

        double disciplined = CohesionMath.smooth(0.9, 0.7, 1, 90);
        double levy = CohesionMath.smooth(0.9, 0.7, 1, 10);
        truth(disciplined > levy, "discipline resists ordinary disruption");
        truth(CohesionMath.smooth(0.9, 0.2, 1, 90) < 0.55, "severe disruption lands quickly");
        truth(CohesionMath.smooth(0.5, 1.0, 1, 90) > CohesionMath.smooth(0.5, 1.0, 1, 10), "discipline speeds recovery");
        truth(CohesionMath.smooth(0.5, 1.0, 1, 90) < 0.6, "recovery is gradual, not instant");
    }

    private static void morale() {
        eq(MoraleMath.next(MoraleMath.State.STEADY, 44, false), MoraleMath.State.WAVERING, "wavers below threshold");
        eq(MoraleMath.next(MoraleMath.State.WAVERING, 50, false), MoraleMath.State.WAVERING, "hysteresis keeps wavering");
        eq(MoraleMath.next(MoraleMath.State.WAVERING, 56, false), MoraleMath.State.STEADY, "recovers above exit threshold");
        eq(MoraleMath.next(MoraleMath.State.STEADY, 25, true), MoraleMath.State.ROUTED, "archers caught in melee break sooner");
        eq(MoraleMath.next(MoraleMath.State.STEADY, 25, false), MoraleMath.State.WAVERING, "free troops at 25 waver, not rout");

        truth(MoraleMath.resolvedShock(10, 20) < MoraleMath.resolvedShock(10, 80), "high resolve feels less (shock is negative)");
        truth(MoraleMath.contagion(100, true, false, 0.3) == 0, "a distant rout causes no panic");
        double pressured = MoraleMath.contagion(10, true, false, 0.4);
        double reserve = MoraleMath.contagion(10, false, true, 0.9);
        truth(pressured > reserve * 3, "pressured neighbours catch a rout; supported reserves hold");
        truth(reserve > 0, "even reserves notice a nearby rout");

        MoraleMath.ShockLedger ledger = new MoraleMath.ShockLedger();
        double a = ledger.admit("death:1", 5, 0);
        double dup = ledger.admit("death:1", 5, 1);
        eq(dup, 0.0, "a repeated event callback cannot double-apply the same shock");
        double total = a;
        for (int i = 0; i < 100; i++) total += ledger.admit("loss:" + i, 5, 2);
        truth(total < 200, "accumulated shocks are damped inside a window");
        truth(ledger.admit("death:1", 5, MoraleMath.ShockLedger.DEDUPE_TICKS + 10) > 0, "the dedupe window expires");
        eq(MoraleMath.casualtyCurve(0), 0.0, "no losses, no shock");
        truth(MoraleMath.casualtyIncrement(0, 1, 100) < 1.5, "one dead soldier does not collapse a regiment");
    }

    private static void orders() {
        eq(RegimentOrders.accept(RegimentOrders.Command.NORMAL, RegimentOrders.Order.MOVE, true), RegimentOrders.Verdict.ACCEPTED, "move accepted");
        eq(RegimentOrders.accept(RegimentOrders.Command.ROUTED, RegimentOrders.Order.ENGAGE, true), RegimentOrders.Verdict.REJECTED_ROUTED, "routed rejects orders");
        eq(RegimentOrders.accept(RegimentOrders.Command.WITHDRAWING, RegimentOrders.Order.HOLD, true), RegimentOrders.Verdict.REJECTED_WITHDRAWING, "withdrawing rejects orders");
        eq(RegimentOrders.accept(RegimentOrders.Command.NORMAL, RegimentOrders.Order.CHARGE, false), RegimentOrders.Verdict.REJECTED_CHARGE_RECOVERING, "charge refused while recovering");
        eq(RegimentOrders.afterRally(), RegimentOrders.Order.HOLD, "rally does not revive a stale attack");
        truth(!RegimentOrders.permitsPursuit(RegimentOrders.Order.HOLD) && !RegimentOrders.permitsPursuit(RegimentOrders.Order.MOVE),
                "hold and move never pursue");
        truth(!RegimentOrders.Order.WITHDRAW.routine(), "withdraw is not a routine order");
    }

    private static void encumbrance() {
        eq(Encumbrance.of(0.30D), Encumbrance.LIGHT, "light load");
        eq(Encumbrance.of(0.65D), Encumbrance.LIGHT, "0.65 is the last light ratio");
        eq(Encumbrance.of(0.80D), Encumbrance.MODERATE, "moderate load");
        eq(Encumbrance.of(1.20D), Encumbrance.HEAVY, "heavy load");
        eq(Encumbrance.of(2.00D), Encumbrance.OVERBURDENED, "overburdened load");
        eq(Encumbrance.of(Double.NaN), Encumbrance.LIGHT, "non-finite load treated as light");
        // The label must change exactly where the real movement effect changes.
        near(Encumbrance.movementPenalty(0.65D), 0.0D, 1e-9, "no slowdown while light");
        truth(Encumbrance.movementPenalty(0.66D) > 0.0D, "slowdown starts with Moderate");
        near(Encumbrance.movementPenalty(1.0D), 0.08D, 1e-9, "Moderate ends at 8%");
        near(Encumbrance.movementPenalty(1.5D), 0.28D, 1e-9, "Heavy ends at 28%");
        near(Encumbrance.movementPenalty(9.0D), 0.48D, 1e-9, "Overburdened caps at 48%");
        for (Encumbrance e : Encumbrance.values()) eq(Encumbrance.fromWire(e.ordinal()), e, "wire round trip " + e);
        eq(Encumbrance.fromWire(99), Encumbrance.LIGHT, "bad wire value is safe");
    }

    private static void truth(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(Object actual, Object expected, String message) {
        checks++;
        if (!java.util.Objects.equals(actual, expected)) throw new AssertionError(message + ": expected " + expected + " got " + actual);
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        checks++;
        if (Math.abs(actual - expected) > tolerance) throw new AssertionError(message + ": expected " + expected + " got " + actual);
    }
}
