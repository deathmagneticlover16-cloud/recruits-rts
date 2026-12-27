import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingAuthority;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingStartResult;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingActivity;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundDecision;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundIntegration;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundLease;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundProvider;
import ee.lastpagans.recruitsrtscamera.api.training.TrainingGroundRequest;
import ee.lastpagans.recruitsrtscamera.regiment.BattleRecord;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.ChargeImpact;
import ee.lastpagans.recruitsrtscamera.regiment.CohesionMath;
import ee.lastpagans.recruitsrtscamera.regiment.CommandMath;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleMath;
import ee.lastpagans.recruitsrtscamera.regiment.MoraleRecovery;
import ee.lastpagans.recruitsrtscamera.regiment.PressureMath;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Update 2 (decisive battles and officer training): pure-math and SPI regression checks. */
public final class DecisiveBattleSelfTest {
    private static int checks;

    public static void main(String[] args) {
        thresholds();
        stateMachine();
        casualties();
        pressure();
        recovery();
        command();
        drill();
        charge();
        cohesion();
        provider();
        modifiers();
        System.out.println("DecisiveBattleSelfTest passed " + checks + " checks");
    }

    private static void thresholds() {
        eq(MoraleMath.WAVER_ENTER, 45.0, "wavering below 45");
        eq(MoraleMath.WAVER_EXIT, 55.0, "wavering exits above 55");
        eq(MoraleMath.ROUT, 20.0, "rout below 20");
        eq(MoraleMath.ROUT_TRAPPED_MISSILE, 30.0, "trapped missile troops rout below 30");
        eq(MoraleMath.RALLY_FLOOR, MoraleMath.ROUT + 5.0, "rally floor is rout + 5 (old 36 floor removed)");
    }

    private static void stateMachine() {
        MoraleMath.StateMachine m = new MoraleMath.StateMachine();
        truth(m.sample(60, false, false) == MoraleMath.State.STEADY, "steady at 60");
        truth(m.sample(44, false, false) == MoraleMath.State.WAVERING, "wavering below 45");
        truth(m.sample(50, false, false) == MoraleMath.State.WAVERING, "hysteresis: still wavering at 50");
        truth(m.sample(56, false, false) == MoraleMath.State.STEADY, "steady again above 55");
        m.reset();
        truth(m.sample(15, false, false) != MoraleMath.State.ROUTED, "a single low sample does not rout (confirmation)");
        truth(m.sample(15, false, false) == MoraleMath.State.ROUTED, "a confirmed low sample routs");
        MoraleMath.StateMachine c = new MoraleMath.StateMachine();
        truth(c.sample(15, false, true) == MoraleMath.State.ROUTED, "a crushing shock routs immediately");
        MoraleMath.StateMachine t = new MoraleMath.StateMachine();
        t.sample(25, true, false);
        truth(t.sample(25, true, false) == MoraleMath.State.ROUTED, "trapped missile troops rout at 25");
        MoraleMath.StateMachine f = new MoraleMath.StateMachine();
        f.sample(25, false, false);
        truth(f.sample(25, false, false) != MoraleMath.State.ROUTED, "free troops do not rout at 25");
        c.rallied();
        truth(c.state() == MoraleMath.State.WAVERING, "a rallied regiment is still wavering");
    }

    private static void casualties() {
        eq(MoraleMath.casualtyCurve(0.5), 50.0 + 40.0, "F(p) = 100p + 160p^2");
        BattleRecord r = new BattleRecord(1L, 40, 0L);
        UUID dead = UUID.randomUUID();
        double first = r.recordLoss(dead, 0L, 1.0);
        eq(r.recordLoss(dead, 1L, 1.0), 0.0, "a death is counted once per soldier");
        truth(first > 0 && first < 5, "one loss in forty is small");
        eq(r.losses(), 1, "ledger counts the verified death");
        BattleRecord slow = new BattleRecord(2L, 40, 0L), fast = new BattleRecord(3L, 40, 0L);
        double slowSum = 0, fastSum = 0;
        for (int i = 0; i < 8; i++) {
            slowSum += slow.recordLoss(UUID.randomUUID(), i * 2000L, 1.0);
            fastSum += fast.recordLoss(UUID.randomUUID(), i * 5L, 1.0);
        }
        truth(fastSum > slowSum, "rapid losses carry a premium over the same losses spread out");
        r.reconcileStrength(60);
        truth(r.committed() >= 61, "reinforcements raise the committed baseline");
        truth(r.markRouted(), "first rout of the battle is reported");
        eq(r.routEpisodes(), 1, "one rout episode recorded");
        truth(r.claimRallyFloor() && !r.claimRallyFloor(), "the rally floor applies once per episode");
        BattleRecord restored = BattleRecord.restore(1L, r.committed(), r.losses(), r.credited(), r.routed(),
                r.routEpisodes(), r.rallyFloors(), r.lastActivity(), r.hostileExchanges(), r.deadList(), r.participants());
        eq(restored.recordLoss(dead, 5L, 1.0), 0.0, "persisted ledger still deduplicates the same death");
    }

    private static void pressure() {
        PressureMath.Result calm = PressureMath.evaluate(new PressureMath.Inputs(0, 1, 0, 0, 0, 1, 0, 0, 0));
        eq(calm.rate(), 0.0, "no contact, no pressure");
        PressureMath.Result front = PressureMath.evaluate(new PressureMath.Inputs(1, 1, 0, 0, 0, 1, 0, 0, 0));
        PressureMath.Result flank = PressureMath.evaluate(new PressureMath.Inputs(1, 1, 0.6, 0, 0, 1, 0, 0, 0));
        PressureMath.Result rear = PressureMath.evaluate(new PressureMath.Inputs(1, 1, 0, 0.6, 0, 1, 0, 0, 0));
        truth(flank.rate() > front.rate() && rear.rate() > flank.rate(), "flank presses more than front, rear more than flank");
        truth((rear.reasons() & PressureMath.REASON_REAR) != 0, "rear pressure carries its reason code");
        PressureMath.Result everything = PressureMath.evaluate(new PressureMath.Inputs(1, 5, 1, 1, 1, 0, 100, 1, 1));
        truth(everything.rate() <= PressureMath.MAX_RATE + 1e-9, "noisy-or pressure is bounded");
        PressureMath.Result cav = PressureMath.evaluate(new PressureMath.Inputs(1, 1, 0, 0, 0, 1, 0, 0, 1));
        truth(cav.rate() > front.rate() && (cav.reasons() & PressureMath.REASON_CAVALRY) != 0, "cavalry pressure is folded into the sampler");
    }

    private static void recovery() {
        MoraleRecovery.Settings s = MoraleRecovery.Settings.DEFAULT;
        eq(MoraleRecovery.recovery(30, 30, false, 1, s), 0.0, "no field recovery before 60 s of safety");
        double r = MoraleRecovery.recovery(30, 61, false, 1, s);
        truth(r >= 0.10 && r <= 0.20, "field recovery at 0.10-0.20/s");
        eq(MoraleRecovery.recovery(s.fieldCeiling(), 600, false, 1, s), 0.0, "field recovery stops at its ceiling");
        truth(s.fieldCeiling() >= 60 && s.fieldCeiling() <= 65, "field ceiling 60-65");
        truth(MoraleRecovery.recovery(70, 600, true, 1, s) > 0, "rest at a camp recovers past the field ceiling");
        MoraleRecovery.SafeWindow w = new MoraleRecovery.SafeWindow();
        w.advance(true, 50);
        w.advance(false, 1);
        eq(w.seconds(), 0.0, "danger resets the safety window");
    }

    private static void command() {
        eq(CommandMath.normalised(20), 0.0, "ordinary officer gives no command term");
        eq(CommandMath.normalised(100), 1.0, "master officer gives the full term");
        Map<MilitaryDomain, Double> master = Map.of(MilitaryDomain.FOOT, 100.0, MilitaryDomain.MOUNTED, 100.0,
                MilitaryDomain.MISSILE, 100.0, MilitaryDomain.LEADERSHIP, 100.0);
        TrainingMath.Expertise e = new TrainingMath.Expertise(master);
        Map<Capability, Double> foot = CommandMath.contribution(e, new CommandMath.Role(false, false, false), 1.0);
        eq(foot.get(Capability.MELEE_SKILL), 12.0, "foot +12 melee skill");
        eq(foot.get(Capability.MELEE_DEFENCE), 12.0, "foot +12 melee defence");
        eq(foot.get(Capability.DISCIPLINE), 12.0, "discipline takes the max (12), not a sum");
        eq(foot.get(Capability.RESOLVE), 15.0, "leadership +15 resolve");
        truth(!foot.containsKey(Capability.CHARGE_BONUS) || foot.get(Capability.CHARGE_BONUS) == 0.0, "foot gets no mounted charge bonus");
        Map<Capability, Double> horse = CommandMath.contribution(e, new CommandMath.Role(true, false, true), 1.0);
        eq(horse.get(Capability.CHARGE_BONUS), 20.0, "mounted +20 charge bonus");
        Map<Capability, Double> archers = CommandMath.contribution(e, new CommandMath.Role(false, true, false), 1.0);
        eq(archers.get(Capability.MISSILE_SKILL), 18.0, "missile +18 missile skill");
    }

    private static void drill() {
        double minutes = TrainingMath.minutesToHalfCeiling(TrainingMath.Expertise.ordinary(), TrainingMath.Role.FOOT,
                Capability.MELEE_SKILL, 1.0);
        truth(minutes >= 60 && minutes <= 120, "an ordinary officer reaches half the ceiling in 60-120 minutes (" + minutes + ")");
        eq(TrainingMath.battleService(20, 3, 1.0), 0.0, "a skirmish of three earns no battle service");
        truth(TrainingMath.battleService(20, 30, 1.0) > 0, "a real battle earns battle service");
        truth(TrainingMath.battleService(95, 30, 1.0) < TrainingMath.battleService(20, 30, 1.0), "service diminishes with expertise");
    }

    private static void charge() {
        ChargeImpact.Attack fresh = new ChargeImpact.Attack(1, 1, 60, 1, 0, true);
        ChargeImpact.Attack tired = new ChargeImpact.Attack(1, 1, 60, 1, 90, true);
        eq(ChargeImpact.power(fresh), ChargeImpact.power(tired), "exhaustion is not double-counted in charge power");
        truth(ChargeImpact.power(new ChargeImpact.Attack(1, 1, 80, 1, 0, true)) > ChargeImpact.power(fresh), "charge bonus matters");
        ChargeImpact.Result braced = ChargeImpact.resolve(fresh, new ChargeImpact.Defence(1, 1, false), 6, 6);
        ChargeImpact.Result open = ChargeImpact.resolve(fresh, new ChargeImpact.Defence(0, 1, false), 6, 6);
        truth(braced.shock() < open.shock() && braced.attackerMomentumLoss() > open.attackerMomentumLoss(),
                "a braced front counters the charge");
    }

    private static void cohesion() {
        double[] x = {0, 1, 2, 30}, z = {0, 0, 0, 30};
        double[] sx = {0, 1, 2, Double.NaN}, sz = {0, 0, 0, Double.NaN};
        CohesionMath.Sample partial = CohesionMath.sample(x, z, sx, sz, 1.0, CohesionMath.Activity.HOLDING);
        truth(Double.isFinite(partial.raw()), "partial slots give a finite cohesion");
        double[] good = {0, 1, 2, 3}, goodZ = {0, 0, 0, 0};
        double[] gs = {0, 1, 2, Double.NaN}, gz = {0, 0, 0, Double.NaN};
        CohesionMath.Sample ok = CohesionMath.sample(good, goodZ, gs, gz, 1.0, CohesionMath.Activity.HOLDING);
        truth(ok.raw() > partial.raw(), "a straggler without a slot still lowers cohesion");
    }

    private static TrainingGroundRequest request(int participants, TrainingActivity activity, int x) {
        return new TrainingGroundRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "minecraft:overworld",
                x, 64, 0, participants, activity, 100L);
    }

    /** A mock Settlements provider: it owns capacity and starts sessions through its authority. */
    private static final class MockProvider implements TrainingGroundProvider {
        int reserved, releases;
        final List<String> tokens = new ArrayList<>();
        boolean explode;
        @Override public int schemaVersion() { return TrainingGroundIntegration.SCHEMA_VERSION; }

        /** Provider-side reservation (Settlements' own business, not an RTS call). */
        TrainingGroundLease reserve(TrainingGroundRequest r) {
            if (reserved + r.participants() > 40) return null;
            reserved += r.participants();
            String token = "mock-" + tokens.size();
            tokens.add(token);
            return lease(token, r);
        }
        @Override public TrainingGroundDecision renew(TrainingGroundLease lease, TrainingGroundRequest r) {
            if (explode) throw new IllegalStateException("boom");
            return new TrainingGroundDecision.Granted(lease(lease.token(), r));
        }
        @Override public void release(String token) { if (tokens.remove(token)) releases++; }
        TrainingGroundLease lease(String token, TrainingGroundRequest r) {
            return new TrainingGroundLease("field-1", "town-1", r.dimension(), new TrainingGroundLease.Region(-16, 60, -16, 16, 80, 16),
                    40, r.participants(), token, 1L, r.gameTime() + 2400L, EnumSet.of(TrainingActivity.DRILL, TrainingActivity.REST), 1.0);
        }
    }

    /** Records what RTS was asked to run, standing in for DrillService. */
    private static final class RecordingExecutor implements TrainingGroundIntegration.SessionExecutor {
        final List<UUID> begun = new ArrayList<>();
        @Override public TrainingStartResult begin(UUID g, TrainingActivity a, TrainingGroundLease l) {
            begun.add(g);
            return TrainingStartResult.ok();
        }
        @Override public boolean end(UUID g) { return begun.remove(g); }
        @Override public boolean active(UUID g) { return begun.contains(g); }
    }

    private static void provider() {
        TrainingGroundIntegration.resetForTests();
        RecordingExecutor executor = new RecordingExecutor();
        TrainingGroundIntegration.installExecutor(executor);
        TrainingGroundIntegration.configure("settlements", id -> id.equals("settlements"));
        MockProvider mock = new MockProvider();
        TrainingGroundIntegration.openRegistrationForTests();
        truth(TrainingGroundIntegration.register("impostor", mock) == null, "only the trusted provider may register");
        TrainingGroundIntegration.closeRegistration();
        truth(TrainingGroundIntegration.register("settlements", mock) == null, "registration after the window is refused");
        TrainingGroundIntegration.openRegistrationForTests();
        TrainingAuthority authority = TrainingGroundIntegration.register("settlements", mock);
        truth(authority != null, "trusted provider registers in the window and receives the authority");
        truth(TrainingGroundIntegration.register("settlements", new MockProvider()) == null, "a second provider is refused");

        TrainingGroundRequest req = request(30, TrainingActivity.DRILL, 0);
        TrainingGroundLease lease = mock.reserve(req);
        truth(TrainingGroundIntegration.validateForStart(lease, req) == null, "a well-formed provider lease validates");
        truth(mock.reserve(request(30, TrainingActivity.DRILL, 0)) == null, "the provider never over-commits its capacity");
        truth("regiment outside region".equals(TrainingGroundIntegration.validateForStart(lease, request(30, TrainingActivity.DRILL, 500))),
                "a lease that does not contain the regiment is rejected");
        truth("activity".equals(TrainingGroundIntegration.validateForStart(
                new TrainingGroundLease("f", null, "minecraft:overworld", lease.region(), 40, 30, "t", 1L, 2000L,
                        EnumSet.of(TrainingActivity.DRILL), 1.0), request(30, TrainingActivity.REST, 0))),
                "a drill-only lease cannot start rest");
        UUID group = UUID.randomUUID();
        truth(authority.begin(group, TrainingActivity.DRILL, lease).started() && authority.active(group),
                "only the provider's authority starts a session");
        truth(authority.end(group) && !authority.active(group), "the provider can end its session");

        TrainingGroundIntegration.release(lease.token());
        TrainingGroundIntegration.release(lease.token());
        eq(mock.releases, 1, "a lease is released once");
        mock.explode = true;
        truth(TrainingGroundIntegration.renew(lease, req) instanceof TrainingGroundDecision.Denied,
                "a throwing provider fails closed");

        TrainingGroundIntegration.resetForTests();
        truth(!TrainingGroundIntegration.available(), "no live provider after reset: ordinary training unavailable");
        truth(!authority.begin(UUID.randomUUID(), TrainingActivity.DRILL, lease).started(),
                "a stale authority cannot start sessions after its registration is gone");
        TrainingGroundIntegration.installExecutor(null);
    }

    private static void modifiers() {
        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect plus =
                ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(
                        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.MELEE_SKILL, 12.0);
        truth(plus.describe().equals("+12 Melee Skill") && plus.beneficial(), "flat additions show as rating points");
        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect shock =
                ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.percent(
                        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.INCOMING_MORALE_SHOCK, -15.0, true);
        truth(shock.describe().equals("-15% Incoming Morale Shock") && shock.beneficial(),
                "percentages are marked and benefit is explicit, not inferred from the sign");
        var empty = ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.whole("officer_presence",
                List.of(ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(
                        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.RESOLVE, 0.0)));
        truth(!empty.active(), "an ordinary officer with no command term shows no icon");
        var mixed = ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.whole("x", List.of(plus,
                ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierEffect.flat(
                        ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierStat.MOBILITY, -5.0)));
        truth(mixed.polarity() == ee.lastpagans.recruitsrtscamera.regiment.modifier.ActiveModifier.Polarity.MIXED, "mixed classification");
        for (var definition : ee.lastpagans.recruitsrtscamera.regiment.modifier.ModifierCatalog.all()) {
            truth(definition.icon().startsWith("minecraft:"), "modifier icons are vanilla items");
        }
        eq(ee.lastpagans.recruitsrtscamera.battle.BattleMechanicsManager.STANDARD_RESISTANCE, 0.85,
                "standard bearer shows the existing 15% resistance");
    }

    private static void truth(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static void eq(double actual, double expected, String message) {
        checks++;
        if (Math.abs(actual - expected) > 1e-6) throw new AssertionError(message + ": expected " + expected + " got " + actual);
    }
}
