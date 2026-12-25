package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One regiment charge, from preparation to recovery. Momentum is built only from measured
 * movement that closes on the target while aligned with it; standing still, moving away,
 * circling or teleporting never earn momentum. Each victim regiment can receive the grouped
 * morale shock at most once per session. Pure state machine: the server feeds it samples.
 */
public final class ChargeSession {
    public enum Phase { PREPARING, ACCELERATING, CONTACT, RECOVERY, ENDED }

    public enum EndReason { NONE, RECOVERED, TARGET_LOST, NO_APPROACH, TIMEOUT, REPLACED, ROUTED }

    public static final int MIN_PREPARATION_TICKS = 10;
    public static final int MAX_PREPARATION_TICKS = 60;
    public static final int MAX_ACCELERATION_TICKS = 20 * 30;
    public static final int CONTACT_WINDOW_TICKS = 30;
    public static final int RECOVERY_TICKS = 60;
    /** Minimum time between the end of one charge and the start of the next. */
    public static final int RECHARGE_COOLDOWN_TICKS = 20 * 8;
    public static final double CONTACT_GAP = 1.75D;

    /** One tactical observation of the attacking regiment. */
    public record Sample(boolean targetValid, double cohesion, double gapToTarget,
                         double closingSpeed, double alignment, double exhaustion, double fullSpeed) { }

    private final long id;
    private final UUID attacker;
    private final UUID target;
    private final long startedAt;
    private Phase phase = Phase.PREPARING;
    private EndReason endReason = EndReason.NONE;
    private int phaseTicks;
    private double momentum;
    private double peakMomentum;
    private double impactBudget = 1.0D;
    private int impacts;
    private long endedAt = Long.MIN_VALUE;
    private final Set<UUID> shockedGroups = new HashSet<>();

    public ChargeSession(long id, UUID attacker, UUID target, long now) {
        this.id = id;
        this.attacker = attacker;
        this.target = target;
        this.startedAt = now;
    }

    public long id() { return id; }
    public UUID attacker() { return attacker; }
    public UUID target() { return target; }
    public long startedAt() { return startedAt; }
    public Phase phase() { return phase; }
    public EndReason endReason() { return endReason; }
    public double momentum() { return momentum; }
    public double peakMomentum() { return peakMomentum; }
    public int impacts() { return impacts; }
    public long endedAt() { return endedAt; }
    public boolean active() { return phase != Phase.ENDED; }
    /** Movement layers may run while preparing/accelerating; charge speed never applies after contact. */
    public boolean advancing() { return phase == Phase.PREPARING || phase == Phase.ACCELERATING; }

    public void tick(Sample s, int ticks, long now) {
        if (phase == Phase.ENDED || ticks <= 0) return;
        if (s == null || !s.targetValid()) {
            if (phase == Phase.PREPARING || phase == Phase.ACCELERATING) { end(EndReason.TARGET_LOST, now); return; }
        }
        phaseTicks += ticks;
        switch (phase) {
            case PREPARING -> {
                double cohesion = s == null ? 0.0D : CapabilityMath.clamp01(s.cohesion());
                // A well-ordered regiment steps off quickly; a ragged one takes longer, but is
                // never trapped: after the maximum it commits with whatever order it has.
                int needed = (int) Math.round(MIN_PREPARATION_TICKS
                        + (MAX_PREPARATION_TICKS - MIN_PREPARATION_TICKS) * (1.0D - cohesion));
                if (phaseTicks >= needed) enter(Phase.ACCELERATING);
            }
            case ACCELERATING -> {
                accumulate(s, ticks);
                if (s.gapToTarget() <= CONTACT_GAP) enter(Phase.CONTACT);
                else if (phaseTicks >= MAX_ACCELERATION_TICKS) end(EndReason.TIMEOUT, now);
            }
            case CONTACT -> {
                if (phaseTicks >= CONTACT_WINDOW_TICKS || impactBudget <= 0.05D) enter(Phase.RECOVERY);
            }
            case RECOVERY -> {
                momentum *= Math.exp(-ticks / 12.0D);
                if (phaseTicks >= RECOVERY_TICKS) end(EndReason.RECOVERED, now);
            }
            default -> { }
        }
    }

    private void accumulate(Sample s, int ticks) {
        double full = s.fullSpeed() > 1.0E-4D ? s.fullSpeed() : 0.25D;
        double closing = Double.isFinite(s.closingSpeed()) ? s.closingSpeed() : 0.0D;
        double alignment = Double.isFinite(s.alignment()) ? s.alignment() : 0.0D;
        boolean genuineAdvance = closing >= 0.25D * full && closing <= 3.0D * full && alignment >= 0.70D;
        if (genuineAdvance) {
            double pace = CapabilityMath.clamp01(closing / full);
            double order = 0.4D + 0.6D * CapabilityMath.clamp01(s.cohesion());
            double rate = ticks / 60.0D * pace * pace * order; // ~3 s of full-pace closing for full momentum
            momentum = Math.min(1.0D, momentum + rate * (1.0D - momentum) * 2.2D);
        } else {
            // Halting, wheeling or retreating bleeds momentum quickly; moving away bleeds it faster.
            momentum *= Math.exp(-ticks / (closing < 0.0D ? 4.0D : 10.0D));
        }
        if (s.exhaustion() >= 80.0D) momentum = Math.min(momentum, 0.4D);
        peakMomentum = Math.max(peakMomentum, momentum);
    }

    /**
     * Spend part of the impact budget for one physical contact. Returns the momentum available
     * to this impact (0 outside the contact window). Each impact consumes budget, so a regiment
     * cannot apply its full charge to every later swing or every nearby body.
     */
    public double consumeImpact() {
        if (phase != Phase.CONTACT && !(phase == Phase.ACCELERATING && momentum > 0.0D)) return 0.0D;
        if (phase == Phase.ACCELERATING) enter(Phase.CONTACT);
        if (impactBudget <= 0.05D) return 0.0D;
        double available = momentum * impactBudget;
        impactBudget *= 0.82D;
        impacts++;
        return available;
    }

    /** The grouped morale shock for this victim regiment, at most once per session. */
    public boolean claimShock(UUID victimGroup) {
        return victimGroup != null && (phase == Phase.CONTACT || phase == Phase.ACCELERATING)
                && shockedGroups.add(victimGroup);
    }

    /** A braced defence or failed impact strips momentum. */
    public void loseMomentum(double fraction) {
        momentum *= 1.0D - CapabilityMath.clamp01(fraction);
    }

    public void end(EndReason reason, long now) {
        if (phase == Phase.ENDED) return;
        phase = Phase.ENDED;
        endReason = reason == null ? EndReason.NONE : reason;
        endedAt = now;
        momentum = 0.0D;
    }

    private void enter(Phase next) {
        phase = next;
        phaseTicks = 0;
    }

    /** Whether a new charge may begin, given the previous session for this regiment. */
    public static boolean mayStart(ChargeSession previous, long now) {
        if (previous == null) return true;
        if (previous.active()) return false;
        return now - previous.endedAt() >= RECHARGE_COOLDOWN_TICKS;
    }
}
