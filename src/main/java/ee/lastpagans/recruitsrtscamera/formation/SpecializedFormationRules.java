package ee.lastpagans.recruitsrtscamera.formation;

/**
 * Dependency-free eligibility rules of specialized formations. One decision serves the
 * Commander menu (as a synchronized bitmask), the request, delivery and continuing readiness.
 * New subtypes (Update 4) add a bit and a rule here; nothing else decides eligibility.
 */
public final class SpecializedFormationRules {
    public static final int WEDGE = 1;
    public static final int SPEAR_HEDGE = 1 << 1;
    public static final double DEFAULT_SPEAR_MAJORITY = 0.70D;
    public static final int MIN_HEDGE_RANKS = 2;
    public static final int MAX_HEDGE_RANKS = 4;

    private SpecializedFormationRules() { }

    /**
     * Counts of the regiment's present, eligible members.
     *
     * @param members living members that would take part
     * @param mounted members on a mount
     * @param footSpears members on foot carrying a real spear or thrusting polearm
     */
    public record Composition(int members, int mounted, int footSpears) {
        public Composition {
            members = Math.max(0, members);
            mounted = Math.max(0, Math.min(members, mounted));
            footSpears = Math.max(0, Math.min(members - mounted, footSpears));
        }
    }

    public static int mask(Composition c, double spearMajority) {
        int mask = 0;
        if (wedge(c)) mask |= WEDGE;
        if (spearHedge(c, spearMajority)) mask |= SPEAR_HEDGE;
        return mask;
    }

    /** The established wedge rule: a clear cavalry majority. */
    public static boolean wedge(Composition c) {
        return c.members() > 0 && c.mounted() * 2 > c.members();
    }

    /**
     * A clear majority of real spears, and enough of them to fill the whole front rank of
     * the compact hedge (spearmen are placed in front first).
     */
    public static boolean spearHedge(Composition c, double spearMajority) {
        if (c.members() < 2) return false;
        double majority = Double.isFinite(spearMajority) ? Math.max(0.5D, Math.min(1.0D, spearMajority)) : DEFAULT_SPEAR_MAJORITY;
        if (c.footSpears() < Math.ceil(c.members() * majority - 1.0E-9D)) return false;
        return c.footSpears() >= hedgeFrontWidth(c.members());
    }

    /** 2 ranks for small bodies, 3 for companies, 4 for large regiments. */
    public static int hedgeRanks(int count) {
        if (count <= 12) return MIN_HEDGE_RANKS;
        if (count <= 60) return 3;
        return MAX_HEDGE_RANKS;
    }

    public static int hedgeFrontWidth(int count) {
        return Math.max(1, (int) Math.ceil(count / (double) hedgeRanks(count)));
    }

    public static String refusalReason(int bit) {
        return switch (bit) {
            case WEDGE -> "Cavalry Wedge needs a clear majority of mounted men.";
            case SPEAR_HEDGE -> "Spear Hedge needs most of the regiment armed with spears or pikes.";
            default -> "That formation is not available to this regiment.";
        };
    }
}
