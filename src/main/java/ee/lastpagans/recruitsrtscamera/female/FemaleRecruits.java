package ee.lastpagans.recruitsrtscamera.female;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Optional Wildfire's Female Gender Mod support for recruits. Wildfire only handles players, so RTS
 * draws recruit figures itself (see {@code female.client}) and reaches Wildfire by reflection for
 * its armor rules and its female hurt sound. Without Wildfire nothing here is active.
 */
public final class FemaleRecruits {
    public static final String WILDFIRE_ID = "wildfire_gender";
    private static final ResourceLocation HURT_SOUND = new ResourceLocation(WILDFIRE_ID, "female_hurt");

    private static Boolean wildfireLoaded;
    private static boolean armorLookupFailed;
    private static MethodHandle getArmorConfig;
    private static MethodHandle coversBreasts;
    private static MethodHandle alwaysHidesBreasts;

    /** What the chest slot allows. */
    public enum Chest { BARE, ARMORED, HIDDEN }

    private FemaleRecruits() { }

    public static boolean wildfireLoaded() {
        if (wildfireLoaded == null) {
            wildfireLoaded = ModList.get() != null && ModList.get().isLoaded(WILDFIRE_ID);
        }
        return wildfireLoaded;
    }

    /** True when Wildfire is installed, the server config has loaded and the feature is on. */
    public static boolean active() {
        if (!wildfireLoaded()) return false;
        try {
            return RTSServerConfig.FEMALE_RECRUITS_ENABLED.get();
        } catch (IllegalStateException notLoadedYet) {
            return false; // server config arrives when a world is joined
        }
    }

    public static RecruitBodyMath.Profile profile(Entity entity) {
        if (!(entity instanceof AbstractRecruitEntity) || !active()) return RecruitBodyMath.Profile.MALE;
        RecruitBodyMath.Settings settings;
        try {
            settings = new RecruitBodyMath.Settings(RTSServerConfig.FEMALE_RECRUITS_SHARE.get(),
                    RTSServerConfig.FEMALE_BUST_MEAN.get(), RTSServerConfig.FEMALE_BUST_SPREAD.get(),
                    RTSServerConfig.FEMALE_BUST_MIN.get(), RTSServerConfig.FEMALE_BUST_MAX.get());
        } catch (IllegalStateException notLoadedYet) {
            return RecruitBodyMath.Profile.MALE;
        }
        var id = entity.getUUID();
        return RecruitBodyMath.profile(id.getMostSignificantBits(), id.getLeastSignificantBits(), settings);
    }

    public static boolean showInArmor() {
        try {
            return RTSServerConfig.FEMALE_SHOW_IN_ARMOR.get();
        } catch (IllegalStateException notLoadedYet) {
            return true;
        }
    }

    /**
     * Applies Wildfire's armor rules (its IGenderArmor capability, including per-item configs other
     * mods register) to the chest slot. Falls back to "any chestplate covers" if the API moved.
     */
    public static Chest chest(ItemStack stack) {
        if (stack.isEmpty()) return Chest.BARE;
        boolean covers;
        boolean hides;
        Object config = armorConfig(stack);
        if (config != null) {
            try {
                covers = (boolean) coversBreasts.invoke(config);
                hides = (boolean) alwaysHidesBreasts.invoke(config);
            } catch (Throwable failure) {
                armorLookupFailed = true;
                covers = stack.getItem() instanceof ArmorItem;
                hides = false;
            }
        } else {
            covers = stack.getItem() instanceof ArmorItem;
            hides = false;
        }
        if (hides) return Chest.HIDDEN;
        if (!covers) return Chest.BARE;
        return showInArmor() ? Chest.ARMORED : Chest.HIDDEN;
    }

    /** Wildfire's female hurt sound, or null (Wildfire absent here, sounds disabled, or not female). */
    public static SoundEvent hurtSound(Entity entity) {
        try {
            if (!RTSServerConfig.FEMALE_HURT_SOUNDS.get()) return null;
        } catch (IllegalStateException notLoadedYet) {
            return null;
        }
        if (!profile(entity).female()) return null;
        return ForgeRegistries.SOUND_EVENTS.getValue(HURT_SOUND);
    }

    private static Object armorConfig(ItemStack stack) {
        if (armorLookupFailed || !wildfireLoaded()) return null;
        try {
            if (getArmorConfig == null) {
                MethodHandles.Lookup lookup = MethodHandles.publicLookup();
                Class<?> helper = Class.forName("com.wildfire.main.WildfireHelper");
                Class<?> api = Class.forName("com.wildfire.api.IGenderArmor");
                getArmorConfig = lookup.findStatic(helper, "getArmorConfig", MethodType.methodType(api, ItemStack.class));
                coversBreasts = lookup.findVirtual(api, "coversBreasts", MethodType.methodType(boolean.class));
                alwaysHidesBreasts = lookup.findVirtual(api, "alwaysHidesBreasts", MethodType.methodType(boolean.class));
            }
            return getArmorConfig.invoke(stack);
        } catch (Throwable failure) {
            armorLookupFailed = true;
            return null;
        }
    }
}
