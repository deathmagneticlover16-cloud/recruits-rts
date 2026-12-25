package ee.lastpagans.recruitsrtscamera.troops;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.combat.RangedWeaponEligibility;
import ee.lastpagans.recruitsrtscamera.regiment.Capability;
import ee.lastpagans.recruitsrtscamera.regiment.CapabilityMath;
import ee.lastpagans.recruitsrtscamera.regiment.TrainingMath;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/**
 * The one authoritative store of a soldier's acquired training: a versioned compound in the
 * recruit's persistent data. It travels with the entity through transfer, split, merge, unload
 * and reload; nothing about it is attached to a group UUID.
 *
 * <pre>
 * RecruitsRTSTraining {
 *   v: 1,                       schema
 *   melee_skill: 12.5, ...      one double per trainable capability (0..45)
 *   legacyMigrated: 1b          receipt: legacy XP was converted exactly once
 * }
 * </pre>
 */
public final class SoldierTrainingStore {
    public static final String KEY = "RecruitsRTSTraining";
    public static final int SCHEMA = 1;

    private SoldierTrainingStore() { }

    /** Current training, migrating legacy XP once on first read. Server thread only. */
    public static double[] read(AbstractRecruitEntity recruit) {
        CompoundTag root = recruit.getPersistentData();
        if (!root.contains(KEY, Tag.TAG_COMPOUND)) return migrateLegacy(recruit);
        CompoundTag tag = root.getCompound(KEY);
        int version = tag.getInt("v");
        if (version != SCHEMA) {
            // Unknown future/past schema: never guess. Keep the data untouched, train nothing.
            if (version > SCHEMA) return decode(tag);
            RecruitsRTSCameraMod.LOGGER.warn("Recruit {} has training schema {}; resetting to legacy migration",
                    recruit.getUUID(), version);
            root.remove(KEY);
            return migrateLegacy(recruit);
        }
        return decode(tag);
    }

    private static double[] decode(CompoundTag tag) {
        double[] values = new double[Capability.TRAINABLE.length];
        for (int i = 0; i < values.length; i++) {
            double v = tag.getDouble(Capability.TRAINABLE[i].id());
            values[i] = Double.isFinite(v) ? Math.max(0.0D, Math.min(CapabilityMath.MAX_TRAINING, v)) : 0.0D;
        }
        return values;
    }

    public static void write(AbstractRecruitEntity recruit, double[] values) {
        CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
        if (tag.getInt("v") > SCHEMA) return; // written by a newer build: never downgrade it
        tag.putInt("v", SCHEMA);
        for (int i = 0; i < Capability.TRAINABLE.length && i < values.length; i++) {
            double v = Double.isFinite(values[i]) ? Math.max(0.0D, Math.min(CapabilityMath.MAX_TRAINING, values[i])) : 0.0D;
            tag.putDouble(Capability.TRAINABLE[i].id(), Math.round(v * 1000.0D) / 1000.0D);
        }
        recruit.getPersistentData().put(KEY, tag);
    }

    /** Native level-up modifier names (Villager Recruits 1.15.2, addLevelBuffsForLevel). */
    private static final java.util.Set<String> NATIVE_LEVEL_BUFFS = java.util.Set.of(
            "heath_bonus_level", "attack_bonus_level", "knockback_bonus_level", "speed_bonus_level");

    /**
     * One-time conversion of legacy XP into training. The same step removes the native
     * per-level attribute buffs, so earlier progression is represented once (as training) and
     * never twice (training plus hidden attribute bonuses). Health is clamped to the new maximum.
     */
    private static double[] migrateLegacy(AbstractRecruitEntity recruit) {
        double[] values = TrainingMath.legacyTraining(recruit.getXpLevel(), RangedWeaponEligibility.hasRangedWeapon(recruit));
        write(recruit, values);
        CompoundTag tag = recruit.getPersistentData().getCompound(KEY);
        tag.putBoolean("legacyMigrated", true);
        tag.putInt("legacyLevel", Math.max(0, recruit.getXpLevel()));
        recruit.getPersistentData().put(KEY, tag);
        int removed = 0;
        for (var attribute : new net.minecraft.world.entity.ai.attributes.Attribute[]{
                net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH,
                net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE,
                net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE,
                net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED}) {
            var instance = recruit.getAttribute(attribute);
            if (instance == null) continue;
            for (var modifier : java.util.List.copyOf(instance.getModifiers())) {
                if (NATIVE_LEVEL_BUFFS.contains(modifier.getName())) {
                    instance.removeModifier(modifier.getId());
                    removed++;
                }
            }
        }
        if (removed > 0 && recruit.getHealth() > recruit.getMaxHealth()) recruit.setHealth(recruit.getMaxHealth());
        return values;
    }
}
