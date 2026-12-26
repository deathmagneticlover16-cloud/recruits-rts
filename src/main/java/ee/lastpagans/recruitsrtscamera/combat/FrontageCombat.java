package ee.lastpagans.recruitsrtscamera.combat;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.battle.RegimentOrderRegistry;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Combat frontage for formation-owned infantry. Contact no longer releases the whole formation:
 * the formation keeps owning every man; front-rank men fight targets inside a short leash of
 * their own slot (the native melee goal steps them out and back), rear ranks provide depth and
 * replacements (vacancies are refilled by the man behind in the same file), and the line makes
 * bounded local advances. Hold defends locally against enemies reaching its slots. Engage is
 * not a chase and a routed target is never pursued automatically.
 *
 * <p>Pure bookkeeping plus two predicates read by {@code NativeFormationController}. Server
 * thread for writes; reads from any thread.</p>
 */
public final class FrontageCombat {
    /** A man may fight an enemy whose position is within this distance of his own slot. */
    public static final double LEASH = 4.0D;
    private static final Set<UUID> ENGAGED = ConcurrentHashMap.newKeySet();

    private FrontageCombat() { }

    public static void engage(UUID groupId) { if (groupId != null) ENGAGED.add(groupId); }
    public static void release(UUID groupId) { if (groupId != null) ENGAGED.remove(groupId); }
    public static boolean engaged(UUID groupId) { return groupId != null && ENGAGED.contains(groupId); }
    public static void clear() { ENGAGED.clear(); }

    /** Frontage applies while engaged by an order, or while holding (local defence). */
    public static boolean active(UUID groupId) {
        return engaged(groupId) || RegimentOrderRegistry.order(groupId) == RegimentOrders.Order.HOLD;
    }

    /** True when the target is within the leash of this man's slot (pure geometry). */
    public static boolean withinLeash(Vec3 slot, LivingEntity target) {
        if (slot == null || target == null || !target.isAlive() || target.isRemoved()) return false;
        double dx = target.getX() - slot.x, dz = target.getZ() - slot.z;
        return dx * dx + dz * dz <= LEASH * LEASH && Math.abs(target.getY() - slot.y) <= 3.0D;
    }

    /**
     * May this formation member keep and fight its current target from its slot? Engaged: the
     * RTS lease target within the leash. Holding: any hostile target within the leash (native
     * retaliation), so a held line defends itself without leaving its ground.
     */
    public static boolean mayFightLocally(AbstractRecruitEntity recruit, UUID groupId, Vec3 slot) {
        LivingEntity target = recruit.getTarget();
        if (target == null || !withinLeash(slot, target) || recruit.isAlliedTo(target)) return false;
        if (target instanceof AbstractRecruitEntity other && recruit.getOwnerUUID() != null
                && recruit.getOwnerUUID().equals(other.getOwnerUUID())) return false;
        return engaged(groupId) || RegimentOrderRegistry.order(groupId) == RegimentOrders.Order.HOLD;
    }
}
