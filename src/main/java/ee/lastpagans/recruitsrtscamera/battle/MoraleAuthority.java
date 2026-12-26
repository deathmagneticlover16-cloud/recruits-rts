package ee.lastpagans.recruitsrtscamera.battle;

import com.talhanation.recruits.entities.AbstractRecruitEntity;

/**
 * Marks RTS's own morale writes so the native write gate ({@code RecruitMoraleAuthorityMixin})
 * can tell them apart from native Recruits recovery paths.
 *
 * <p>For an RTS-managed recruit (owned and in a regiment, or routing) the native positive
 * paths are blocked: the satiety tick in {@code updateMorale}, eating, resting, kills, landed
 * hits and level-ups. Native decreases (starvation, unpaid upkeep, the small per-hit strain)
 * remain: they are supply and payment consequences RTS does not model elsewhere. Spawn and
 * NBT initialisation (first tick) and non-RTS recruits are untouched.</p>
 */
public final class MoraleAuthority {
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    private MoraleAuthority() { }

    /** Write native morale as the RTS owner. Server thread. */
    public static void write(AbstractRecruitEntity recruit, float value) {
        int[] depth = DEPTH.get();
        depth[0]++;
        try {
            recruit.setMoral(Math.max(0.0F, Math.min(100.0F, value)));
        } finally {
            depth[0]--;
        }
    }

    public static boolean writing() { return DEPTH.get()[0] > 0; }

    /** True when a native write of {@code value} must be refused for this recruit. */
    public static boolean blocksNative(AbstractRecruitEntity recruit, float value) {
        if (writing() || recruit.level().isClientSide || recruit.tickCount <= 0) return false;
        if (recruit.getOwnerUUID() == null) return false;
        boolean managed = recruit.getGroup() != null || RoutedGroupManager.isRouting(recruit);
        return managed && value > recruit.getMorale();
    }
}
