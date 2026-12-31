package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import com.talhanation.recruits.entities.AbstractLeaderEntity;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import com.talhanation.recruits.entities.BowmanEntity;
import com.talhanation.recruits.entities.CrossBowmanEntity;
import com.talhanation.recruits.entities.HorsemanEntity;
import com.talhanation.recruits.entities.ICompanion;
import com.talhanation.recruits.entities.MessengerEntity;
import com.talhanation.recruits.entities.NomadEntity;
import com.talhanation.recruits.entities.RecruitEntity;
import com.talhanation.recruits.entities.RecruitShieldmanEntity;
import com.talhanation.recruits.entities.SiegeEngineerEntity;
import ee.lastpagans.recruitsrtscamera.api.subtype.RegimentSubtypeIntegration;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Server-side classification of one recruit into his assigned battle role. Called only at
 * definitive assignment boundaries (admission to a regiment, migration, first verification of
 * a legacy member) — never per tick, never from client UI code.
 */
public final class RecruitClassifier {
    private static volatile List<? extends String> entitySource;
    private static volatile Map<ResourceLocation, RegimentSubtype> entityOverrides = Map.of();

    private RecruitClassifier() { }

    public static SubtypeRules.Archetype archetype(AbstractRecruitEntity recruit) {
        if (recruit instanceof SiegeEngineerEntity) return SubtypeRules.Archetype.SIEGE_ENGINEER;
        if (recruit instanceof MessengerEntity) return SubtypeRules.Archetype.MESSENGER;
        if (recruit instanceof AbstractLeaderEntity || recruit instanceof ICompanion) return SubtypeRules.Archetype.LEADER;
        if (recruit instanceof NomadEntity) return SubtypeRules.Archetype.NOMAD;
        if (recruit instanceof BowmanEntity) return SubtypeRules.Archetype.BOWMAN;
        if (recruit instanceof CrossBowmanEntity) return SubtypeRules.Archetype.CROSSBOWMAN;
        if (recruit instanceof HorsemanEntity) return SubtypeRules.Archetype.HORSEMAN;
        if (recruit instanceof RecruitShieldmanEntity) return SubtypeRules.Archetype.SHIELDMAN;
        if (recruit instanceof RecruitEntity) return SubtypeRules.Archetype.FOOT;
        return SubtypeRules.Archetype.OTHER;
    }

    public static SubtypeRules.Role classify(AbstractRecruitEntity recruit) {
        if (recruit == null) return SubtypeRules.Role.unresolved("Missing recruit");
        SupportRole support = RegimentSubtypeIntegration.supportRole(recruit.getUUID());
        if (support != null) return SubtypeRules.Role.support(support);
        RegimentSubtype authorized = RegimentSubtypeIntegration.authorizedSubtype(recruit.getUUID());
        if (authorized == null) authorized = entityOverride(recruit);
        SubtypeRules.Archetype archetype = archetype(recruit);
        return SubtypeRules.classify(archetype, roleWeapon(recruit, archetype), mounted(recruit), authorized);
    }

    public static boolean mounted(AbstractRecruitEntity recruit) {
        return recruit.getVehicle() instanceof AbstractHorse
                || (recruit.getVehicle() instanceof LivingEntity mount && mount != recruit);
    }

    /**
     * The weapon that defines the role: missile archetypes use their missile weapon wherever it
     * is carried (a bowman holding his backup sword is still an archer); everyone else uses the
     * first classified weapon in main hand, off hand (the musket-rest offhand gun included),
     * then inventory. A banner or tool in hand does not hide the real weapon.
     */
    public static WeaponClass roleWeapon(AbstractRecruitEntity recruit, SubtypeRules.Archetype archetype) {
        boolean missileFirst = archetype == SubtypeRules.Archetype.BOWMAN || archetype == SubtypeRules.Archetype.CROSSBOWMAN
                || archetype == SubtypeRules.Archetype.NOMAD;
        ItemStack equipped = TroopEquipmentCompat.equippedCombatWeapon(recruit);
        WeaponClass first = WeaponClass.NONE;
        WeaponClass firstMissile = null;
        WeaponClass[] seen = {
                WeaponClassifier.classify(equipped).weapon(),
                WeaponClassifier.classify(recruit.getMainHandItem()).weapon(),
                WeaponClassifier.classify(recruit.getOffhandItem()).weapon()
        };
        for (WeaponClass weapon : seen) {
            if (weapon == WeaponClass.NONE) continue;
            if (first == WeaponClass.NONE) first = weapon;
            if (firstMissile == null && weapon.missile()) firstMissile = weapon;
        }
        if (first == WeaponClass.NONE || (missileFirst && firstMissile == null)) {
            Container inventory = recruit.getInventory();
            if (inventory != null) {
                for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                    WeaponClass weapon = WeaponClassifier.classify(inventory.getItem(slot)).weapon();
                    if (weapon == WeaponClass.NONE) continue;
                    if (first == WeaponClass.NONE) first = weapon;
                    if (firstMissile == null && weapon.missile()) firstMissile = weapon;
                    if (!missileFirst || firstMissile != null) break;
                }
            }
        }
        if (missileFirst && firstMissile != null) return firstMissile;
        return first;
    }

    /** Diagnostic text for inspection commands. */
    public static String explain(AbstractRecruitEntity recruit) {
        SubtypeRules.Archetype archetype = archetype(recruit);
        WeaponClass weapon = roleWeapon(recruit, archetype);
        SubtypeRules.Role role = classify(recruit);
        return archetype.name().toLowerCase() + ", weapon " + weapon.id() + (mounted(recruit) ? ", mounted" : "")
                + " -> " + role.label() + (role.reason().isEmpty() ? "" : " (" + role.reason() + ")");
    }

    private static RegimentSubtype entityOverride(AbstractRecruitEntity recruit) {
        List<? extends String> source;
        try {
            source = RTSServerConfig.SUBTYPE_ENTITY_OVERRIDES.get();
        } catch (IllegalStateException notLoaded) {
            return null;
        }
        if (source != entitySource) {
            Map<ResourceLocation, RegimentSubtype> parsed = new HashMap<>();
            for (String entry : source) {
                int eq = entry.indexOf('=');
                ResourceLocation id = eq > 0 ? ResourceLocation.tryParse(entry.substring(0, eq).trim()) : null;
                RegimentSubtype value = eq > 0 ? RegimentSubtype.byId(entry.substring(eq + 1).trim()) : null;
                if (id != null && value != null) parsed.putIfAbsent(id, value);
            }
            entityOverrides = Map.copyOf(parsed);
            entitySource = source;
        }
        if (entityOverrides.isEmpty()) return null;
        return entityOverrides.get(BuiltInRegistries.ENTITY_TYPE.getKey(recruit.getType()));
    }
}
