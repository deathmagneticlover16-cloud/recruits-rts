package ee.lastpagans.recruitsrtscamera.formation;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtypes;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClass;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.WeaponClassifier;
import net.minecraft.server.level.ServerLevel;
import java.util.UUID;
import ee.lastpagans.recruitsrtscamera.movement.RTSMovementBoostManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * Server-side eligibility of specialized formations from the regiment's subtype and the real
 * equipment of its primary fighters. The menu shows only what {@link #mask} reported in the
 * battle snapshot.
 */
public final class SpecializedFormations {
    /** Legacy (0.30) spear tag, still honoured; prefer recruits_rts_camera:subtype/spear. */
    public static final TagKey<Item> SPEARS = TagKey.create(Registries.ITEM,
            new ResourceLocation("recruits_rts_camera", "spears"));

    private SpecializedFormations() { }

    /** A real spear (not a long pike, halberd, lance or javelin), by the subtype weapon classifier. */
    public static boolean isSpear(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        WeaponClass weapon = WeaponClassifier.classify(stack).weapon();
        return weapon == WeaponClass.SPEAR || (stack.is(SPEARS) && weapon != WeaponClass.PIKE);
    }

    /** A real long pike, by the subtype weapon classifier. */
    public static boolean isPike(ItemStack stack) {
        return stack != null && !stack.isEmpty() && WeaponClassifier.classify(stack).weapon() == WeaponClass.PIKE;
    }

    public static boolean carriesSpear(AbstractRecruitEntity recruit) {
        return recruit != null && recruit.getVehicle() == null && isSpear(TroopEquipmentCompat.equippedCombatWeapon(recruit));
    }

    public static boolean carriesPike(AbstractRecruitEntity recruit) {
        return recruit != null && recruit.getVehicle() == null && isPike(TroopEquipmentCompat.equippedCombatWeapon(recruit));
    }

    /** Composition of primary fighters: verified support roles (officers etc.) are not counted. */
    public static SpecializedFormationRules.Composition composition(ServerLevel level, List<AbstractRecruitEntity> members) {
        int count = 0, mounted = 0, spears = 0, pikes = 0;
        if (members != null) {
            for (AbstractRecruitEntity recruit : members) {
                if (recruit == null || !recruit.isAlive() || recruit.isRemoved()) continue;
                SubtypeRules.Role role = level == null ? null : RegimentSubtypes.role(level, recruit.getUUID());
                if (role != null && role.isSupport()) continue;
                count++;
                if (RTSMovementBoostManager.isCavalry(recruit)) mounted++;
                else if (carriesPike(recruit)) pikes++;
                else if (carriesSpear(recruit)) spears++;
            }
        }
        return new SpecializedFormationRules.Composition(count, mounted, spears, pikes);
    }

    public static int mask(ServerLevel level, UUID groupId, List<AbstractRecruitEntity> members) {
        if (level == null || groupId == null) return 0;
        return SpecializedFormationRules.mask(RegimentSubtypes.subtype(level, groupId), composition(level, members),
                RTSServerConfig.SPEAR_HEDGE_MAJORITY.get(), RTSServerConfig.PIKE_BLOCK_READINESS.get());
    }

    public static int bit(FormationKind kind) {
        return switch (kind == null ? FormationKind.MARCH : kind) {
            case CAVALRY_WEDGE -> SpecializedFormationRules.WEDGE;
            case SPEAR_HEDGE -> SpecializedFormationRules.SPEAR_HEDGE;
            case PIKE_BLOCK -> SpecializedFormationRules.PIKE_BLOCK;
            default -> 0;
        };
    }

    /** Null when the regiment may adopt the formation now, otherwise a short refusal. */
    public static String refusal(FormationKind kind, ServerLevel level, UUID groupId, List<AbstractRecruitEntity> members) {
        int bit = bit(kind);
        if (bit == 0) return null;
        return (mask(level, groupId, members) & bit) != 0 ? null : SpecializedFormationRules.refusalReason(bit);
    }
}
