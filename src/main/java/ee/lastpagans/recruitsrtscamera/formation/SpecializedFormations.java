package ee.lastpagans.recruitsrtscamera.formation;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server-side eligibility of specialized formations from the regiment's real members and
 * equipment. The menu shows only what {@link #mask} reported in the battle snapshot.
 */
public final class SpecializedFormations {
    /** Optional item tag for modded spears whose ids do not say "spear" or "pike". */
    public static final TagKey<Item> SPEARS = TagKey.create(Registries.ITEM,
            new ResourceLocation("recruits_rts_camera", "spears"));

    private SpecializedFormations() { }

    /**
     * A real spear or thrusting polearm. Halberds, glaives, axes, swords, lances (a cavalry
     * weapon) and throwing javelins do not count.
     */
    public static boolean isSpear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        if (stack.is(SPEARS)) return true;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (path.contains("halberd") || path.contains("javelin") || path.contains("lance") || path.contains("glaive")) return false;
        return path.contains("spear") || path.contains("pike") || path.contains("partisan") || path.contains("sarissa");
    }

    public static boolean carriesSpear(AbstractRecruitEntity recruit) {
        return recruit != null && recruit.getVehicle() == null && isSpear(TroopEquipmentCompat.equippedCombatWeapon(recruit));
    }

    public static SpecializedFormationRules.Composition composition(List<AbstractRecruitEntity> members) {
        int count = 0, mounted = 0, spears = 0;
        if (members != null) {
            for (AbstractRecruitEntity recruit : members) {
                if (recruit == null || !recruit.isAlive() || recruit.isRemoved()) continue;
                count++;
                if (RTSMovementBoostManager.isCavalry(recruit)) mounted++;
                else if (carriesSpear(recruit)) spears++;
            }
        }
        return new SpecializedFormationRules.Composition(count, mounted, spears);
    }

    public static int mask(List<AbstractRecruitEntity> members) {
        return SpecializedFormationRules.mask(composition(members), RTSServerConfig.SPEAR_HEDGE_MAJORITY.get());
    }

    public static int bit(FormationKind kind) {
        return switch (kind == null ? FormationKind.MARCH : kind) {
            case CAVALRY_WEDGE -> SpecializedFormationRules.WEDGE;
            case SPEAR_HEDGE -> SpecializedFormationRules.SPEAR_HEDGE;
            default -> 0;
        };
    }

    /** Null when the regiment may adopt the formation now, otherwise a short refusal. */
    public static String refusal(FormationKind kind, List<AbstractRecruitEntity> members) {
        int bit = bit(kind);
        if (bit == 0) return null;
        return (mask(members) & bit) != 0 ? null : SpecializedFormationRules.refusalReason(bit);
    }
}
