package ee.lastpagans.recruitsrtscamera.regiment;

import ee.lastpagans.recruitsrtscamera.api.officer.MilitaryDomain;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginProfile;
import ee.lastpagans.recruitsrtscamera.api.officer.OfficerOriginResult;

import java.util.EnumMap;
import java.util.Map;

/**
 * Personal military expertise of one Commander Recruit (persisted on the entity by
 * {@code OfficerService}). This is RTS-owned personal experience, not dynasty data: RTS stores
 * only a one-time application receipt for any external starting knowledge.
 */
public final class OfficerRecord {
    public static final int SCHEMA = 1;

    private TrainingMath.Expertise expertise = TrainingMath.Expertise.ordinary();
    /** External id whose starting knowledge was applied; null when none ever was. */
    private String originReceipt;
    private long originRevision = -1L;
    private final EnumMap<MilitaryDomain, Double> pendingGain = new EnumMap<>(MilitaryDomain.class);
    private double pendingMinutes;
    private long summarySequence;
    private long lastAwardedBattle = Long.MIN_VALUE;
    /** Set by an administrator expertise override: such an officer never offers service summaries. */
    private boolean adminOverride;

    public TrainingMath.Expertise expertise() { return expertise; }
    public String originReceipt() { return originReceipt; }
    public long originRevision() { return originRevision; }
    public double pendingMinutes() { return pendingMinutes; }
    public long summarySequence() { return summarySequence; }
    public long lastAwardedBattle() { return lastAwardedBattle; }
    public Map<MilitaryDomain, Double> pendingGain() { return Map.copyOf(pendingGain); }
    public boolean adminOverride() { return adminOverride; }

    /**
     * Administrator override of one domain. Marked, never counted as earned service and never
     * offered to the provider: debug edits can not become dynastic knowledge.
     */
    public void override(MilitaryDomain domain, double value) {
        if (domain == null || !Double.isFinite(value)) return;
        expertise = expertise.with(domain, value);
        adminOverride = true;
        pendingGain.clear();
        pendingMinutes = 0.0D;
    }

    /** Administrator reset to ordinary expertise. The override mark stays (nothing is laundered). */
    public void resetExpertise() {
        boolean marked = adminOverride || !pendingGain.isEmpty();
        expertise = TrainingMath.Expertise.ordinary();
        pendingGain.clear();
        pendingMinutes = 0.0D;
        adminOverride = marked || adminOverride;
    }

    public void restoreOverride(boolean marked) { adminOverride = marked; }

    public void restore(TrainingMath.Expertise expertise, String receipt, long revision,
                        double pendingMinutes, long sequence, long lastBattle, Map<MilitaryDomain, Double> gain) {
        this.expertise = expertise == null ? TrainingMath.Expertise.ordinary() : expertise;
        this.originReceipt = receipt;
        this.originRevision = revision;
        this.pendingMinutes = Math.max(0.0D, Double.isFinite(pendingMinutes) ? pendingMinutes : 0.0D);
        this.summarySequence = Math.max(0L, sequence);
        this.lastAwardedBattle = lastBattle;
        pendingGain.clear();
        if (gain != null) gain.forEach((d, v) -> { if (d != null && v != null && Double.isFinite(v) && v > 0) pendingGain.put(d, v); });
    }

    /**
     * Apply a lookup result. Starting knowledge is applied at most once per individual and only
     * raises domains (a floor), never lowers earned expertise. Returns true when it changed.
     */
    public boolean applyOrigin(OfficerOriginResult result) {
        if (!(result instanceof OfficerOriginResult.Valid valid) || originReceipt != null) return false;
        OfficerOriginProfile profile = valid.profile();
        TrainingMath.Expertise next = expertise;
        for (Map.Entry<MilitaryDomain, Double> e : profile.startingKnowledge().entrySet()) {
            next = next.with(e.getKey(), Math.max(next.get(e.getKey()), e.getValue()));
        }
        expertise = next;
        originReceipt = profile.externalOfficerId();
        originRevision = profile.revision();
        return true;
    }

    /** Ongoing learning potential: only from a currently valid provider answer, else 1. */
    public static double potential(OfficerOriginResult current, MilitaryDomain domain) {
        if (current instanceof OfficerOriginResult.Valid valid) {
            Double v = valid.profile().learningPotential().get(domain);
            if (v != null) return v;
        }
        return 1.0D;
    }

    /** Add service-earned expertise in one domain (already bounded by TrainingMath). */
    public void grow(MilitaryDomain domain, double gain, double minutes) {
        if (domain == null || !(gain > 0.0D)) {
            if (minutes > 0.0D) pendingMinutes = Math.min(1.0E6D, pendingMinutes + minutes);
            return;
        }
        double before = expertise.get(domain);
        expertise = expertise.with(domain, before + gain);
        double actual = expertise.get(domain) - before;
        if (actual > 0.0D) pendingGain.merge(domain, actual, Double::sum);
        if (minutes > 0.0D) pendingMinutes = Math.min(1.0E6D, pendingMinutes + minutes);
    }

    /** At most one battle award per combat session id. */
    public boolean claimBattle(long battleId) {
        if (battleId == lastAwardedBattle) return false;
        lastAwardedBattle = battleId;
        return true;
    }

    /** Take the accumulated period for a service summary; resets the period. */
    public long takeSummaryPeriod() {
        pendingGain.clear();
        pendingMinutes = 0.0D;
        return ++summarySequence;
    }
}
