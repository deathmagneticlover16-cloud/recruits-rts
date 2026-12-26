package ee.lastpagans.recruitsrtscamera.regiment;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * One bounded charge contact episode per (charge session, defending regiment). It replaces the
 * former first-contact shock claim: the episode aggregates the distinct attackers who actually
 * struck and the distinct defenders they reached (frontage), and publishes shock increments
 * toward a single regiment-scale budget. A lone rider therefore produces only a small share of
 * the shock a full impact would; the whole regiment hitting the line produces all of it, once.
 *
 * <p>Pure, deterministic and not thread-safe (ChargeManager serialises access).</p>
 */
public final class ChargeContactEpisode {
    /** Contacts after this many ticks from the first one no longer add to the episode. */
    public static final long WINDOW_TICKS = 60L;
    private static final int MAX_TRACKED = 512;

    private final long opened;
    private final int attackers;
    private final int defenders;
    private final Set<UUID> strikers = new HashSet<>();
    private final Set<UUID> struck = new HashSet<>();
    private double budget;
    private double published;
    private int increments;

    /**
     * @param attackers present strength of the charging regiment
     * @param defenders present strength of the defending regiment
     */
    public ChargeContactEpisode(long opened, int attackers, int defenders) {
        this.opened = opened;
        this.attackers = Math.max(1, attackers);
        this.defenders = Math.max(1, defenders);
    }

    /** Share of a full regimental impact this episode represents (0..1). */
    public double participation() {
        double strikerShare = Math.min(1.0D, strikers.size() / Math.max(4.0D, 0.35D * attackers));
        double frontageShare = Math.min(1.0D, struck.size() / Math.max(3.0D, 0.25D * defenders));
        return CapabilityMath.clamp01(0.7D * strikerShare + 0.3D * frontageShare);
    }

    /**
     * Record one charge contact.
     *
     * @param contactShock the full regiment-scale shock this impact quality would produce
     * @return the shock increment to publish now (0 when nothing new is owed)
     */
    public double contact(UUID striker, UUID victim, double contactShock, long now) {
        if (now - opened > WINDOW_TICKS || now < opened) return 0.0D;
        if (striker != null && strikers.size() < MAX_TRACKED) strikers.add(striker);
        if (victim != null && struck.size() < MAX_TRACKED) struck.add(victim);
        if (Double.isFinite(contactShock) && contactShock > budget) budget = contactShock;
        double owed = budget * participation() - published;
        if (owed <= 0.05D) return 0.0D;
        published += owed;
        increments++;
        return owed;
    }

    public boolean open(long now) { return now - opened <= WINDOW_TICKS; }
    public double published() { return published; }
    public double budget() { return budget; }
    public int strikers() { return strikers.size(); }
    public int increments() { return increments; }
}
