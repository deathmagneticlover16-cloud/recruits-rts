package ee.lastpagans.recruitsrtscamera.formation;

import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;

/**
 * Dependency-free eligibility rules of specialized formations. One decision serves the
 * Commander menu (as a synchronized bitmask), the request, delivery and continuing readiness.
 *
 * <p>Update 4: eligibility is the regiment's server-assigned subtype <em>plus</em> real
 * equipment readiness of its primary fighters (attached officers and other support roles are
 * not counted). Cavalry Wedge belongs to mounted melee subtypes, Spear Hedge to Spearmen,
 * Pike Block to Pikemen. Auto, legacy and other subtypes get none.</p>
 */
public final class SpecializedFormationRules {
    public static final int WEDGE = 1;
    public static final int SPEAR_HEDGE = 1 << 1;
    public static final int PIKE_BLOCK = 1 << 2;
    public static final double DEFAULT_SPEAR_MAJORITY = 0.70D;
    public static final double DEFAULT_PIKE_READINESS = 0.70D;
    public static final int MIN_HEDGE_RANKS = 2;
    public static final int MAX_HEDGE_RANKS = 4;
    public static final int MIN_PIKE_RANKS = 3;
    public static final int MAX_PIKE_RANKS = 6;

    private SpecializedFormationRules() { }

    /**
     * Counts of the regiment's present primary fighters.
     *
     * @param members    living primary fighters that would take part (support roles excluded)
     * @param mounted    of them, on a mount
     * @param footSpears of them, on foot with a real spear (not a pike)
     * @param footPikes  of them, on foot with a real long pike
     */
    public record Composition(int members, int mounted, int footSpears, int footPikes) {
        public Composition {
            members = Math.max(0, members);
            mounted = Math.max(0, Math.min(members, mounted));
            footSpears = Math.max(0, Math.min(members - mounted, footSpears));
            footPikes = Math.max(0, Math.min(members - mounted - footSpears, footPikes));
        }

        public Composition(int members, int mounted, int footSpears) {
            this(members, mounted, footSpears, 0);
        }
    }

    public static int mask(RegimentSubtype subtype, Composition c, double spearMajority, double pikeReadiness) {
        int mask = 0;
        if (wedge(subtype, c)) mask |= WEDGE;
        if (spearHedge(subtype, c, spearMajority)) mask |= SPEAR_HEDGE;
        if (pikeBlock(subtype, c, pikeReadiness)) mask |= PIKE_BLOCK;
        return mask;
    }

    /** A mounted melee regiment that is actually mostly mounted now. */
    public static boolean wedge(RegimentSubtype subtype, Composition c) {
        return subtype != null && subtype.mountedMelee() && c.members() > 0 && c.mounted() * 2 > c.members();
    }

    /**
     * A Spearmen regiment with a clear majority of real spears, enough to fill the whole front
     * rank of the compact hedge (spearmen are placed in front first).
     */
    public static boolean spearHedge(RegimentSubtype subtype, Composition c, double spearMajority) {
        if (subtype != RegimentSubtype.SPEARMEN || c.members() < 2) return false;
        double majority = Double.isFinite(spearMajority) ? Math.max(0.5D, Math.min(1.0D, spearMajority)) : DEFAULT_SPEAR_MAJORITY;
        if (c.footSpears() < Math.ceil(c.members() * majority - 1.0E-9D)) return false;
        return c.footSpears() >= hedgeFrontWidth(c.members());
    }

    /** A Pikemen regiment whose long pikes are ready in the required share and fill the front. */
    public static boolean pikeBlock(RegimentSubtype subtype, Composition c, double readiness) {
        if (subtype != RegimentSubtype.PIKEMEN || c.members() < 2) return false;
        double share = Double.isFinite(readiness) ? Math.max(0.3D, Math.min(1.0D, readiness)) : DEFAULT_PIKE_READINESS;
        if (c.footPikes() < Math.ceil(c.members() * share - 1.0E-9D)) return false;
        return c.footPikes() >= pikeFrontWidth(c.members());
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

    /** Deeper ordered ranks than the hedge: 3 to 6. */
    public static int pikeRanks(int count) {
        if (count <= 24) return MIN_PIKE_RANKS;
        if (count <= 80) return 4;
        if (count <= 200) return 5;
        return MAX_PIKE_RANKS;
    }

    public static int pikeFrontWidth(int count) {
        return Math.max(1, (int) Math.ceil(count / (double) pikeRanks(count)));
    }

    /**
     * The single authoritative pace factor of a formation shape (by FormationKind name): Spear
     * Hedge marches at {@code hedgePace} (0.75 by default), every other shape at 1. Applied
     * once to the regiment's formation-centre step and reported, from this same function, as
     * the Spear Hedge modifier; never stacked anywhere else.
     */
    public static double paceFactor(String shapeName, double hedgePace) {
        if (!"SPEAR_HEDGE".equals(shapeName)) return 1.0D;
        return Double.isFinite(hedgePace) ? Math.max(0.3D, Math.min(1.0D, hedgePace)) : 0.75D;
    }

    public static String refusalReason(int bit) {
        return switch (bit) {
            case WEDGE -> "Cavalry Wedge needs a mounted melee regiment, mostly mounted.";
            case SPEAR_HEDGE -> "Spear Hedge needs a Spearmen regiment, mostly armed with spears.";
            case PIKE_BLOCK -> "Pike Block needs a Pikemen regiment, mostly armed with long pikes.";
            default -> "That formation is not available to this regiment.";
        };
    }
}
