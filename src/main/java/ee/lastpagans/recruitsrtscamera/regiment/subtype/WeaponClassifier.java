package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.combat.ThrowableWeaponManager;
import ee.lastpagans.recruitsrtscamera.compat.EpicKnightsLanceCompat;
import ee.lastpagans.recruitsrtscamera.compat.TroopEquipmentCompat;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The single authoritative weapon classification for regiment roles (server side).
 *
 * <p>Precedence, first match wins:</p>
 * <ol>
 *   <li>server config {@code regimentSubtypes.itemOverrides} ("namespace:item=class");</li>
 *   <li>item tags {@code recruits_rts_camera:subtype/<class>} (datapack / content-pack driven);
 *       an item in two class tags is a conflict: UNKNOWN, logged once;</li>
 *   <li>verified integrations: Musket Mod and Ye Olde Boomstick firearms, the supported steel
 *       javelin, Epic Knights' real lance class;</li>
 *   <li>a whole-token match of the registry path (e.g. {@code iron_pike} → pike); never a loose
 *       substring, and two different weapon tokens in one id are a conflict;</li>
 *   <li>vanilla item classes (crossbow, bow, sword, axe).</li>
 * </ol>
 * Anything else that is a weapon is UNKNOWN; an empty hand is NONE.
 */
public final class WeaponClassifier {
    private static final Logger LOGGER = LoggerFactory.getLogger("RecruitsRTS/Subtypes");
    private static final Map<WeaponClass, TagKey<Item>> TAGS = new EnumMap<>(WeaponClass.class);
    private static final Set<String> MUSKET_MOD_MUSKETS = Set.of("musket", "musket_with_bayonet", "musket_with_scope", "blunderbuss");
    private static final Set<ResourceLocation> WARNED = ConcurrentHashMap.newKeySet();
    private static volatile List<? extends String> overrideSource;
    private static volatile Map<ResourceLocation, WeaponClass> overrides = Map.of();

    static {
        for (WeaponClass value : WeaponClass.values()) {
            if (value == WeaponClass.NONE || value == WeaponClass.UNKNOWN || value == WeaponClass.FIREARM_UNMAPPED) continue;
            TAGS.put(value, TagKey.create(Registries.ITEM, new ResourceLocation(RecruitsRTSCameraMod.MOD_ID, "subtype/" + value.id())));
        }
    }

    private WeaponClassifier() { }

    public record Result(WeaponClass weapon, String source) { }

    public static Result classify(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return new Result(WeaponClass.NONE, "empty");
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        WeaponClass override = overrides().get(id);
        if (override != null) return new Result(override, "config override");

        WeaponClass tagged = null;
        for (Map.Entry<WeaponClass, TagKey<Item>> tag : TAGS.entrySet()) {
            if (!stack.is(tag.getValue())) continue;
            if (tagged != null && tagged != tag.getKey()) {
                warn(id, "is in two subtype tags (" + tagged.id() + ", " + tag.getKey().id() + ")");
                return new Result(WeaponClass.UNKNOWN, "conflicting tags");
            }
            tagged = tag.getKey();
        }
        if (tagged != null) return new Result(tagged, "tag");

        if (TroopEquipmentCompat.isMusketGun(stack)) {
            return new Result(MUSKET_MOD_MUSKETS.contains(id.getPath()) ? WeaponClass.MUSKET : WeaponClass.FIREARM_UNMAPPED,
                    "Musket Mod");
        }
        if (TroopEquipmentCompat.isBoomstickGun(stack)) {
            return new Result("rifle".equals(id.getPath()) ? WeaponClass.RIFLE : WeaponClass.MUSKET, "Ye Olde Boomstick");
        }
        if (ThrowableWeaponManager.isSupportedThrowable(stack)) return new Result(WeaponClass.JAVELIN, "supported javelin");
        if (EpicKnightsLanceCompat.isLanceItem(stack.getItem())) return new Result(WeaponClass.LANCE, "Epic Knights lance");
        WeaponClass epic = EpicKnightsWeapons.classify(id.getNamespace(), id.getPath());
        if (epic != null) return new Result(epic, "Epic Knights");

        WeaponClass token = tokenClass(id.getPath());
        if (token == WeaponClass.UNKNOWN) {
            warn(id, "names two different weapon kinds; map it in regimentSubtypes.itemOverrides");
            return new Result(WeaponClass.UNKNOWN, "ambiguous id");
        }
        if (token != null) return new Result(token, "registry id");

        Item item = stack.getItem();
        if (item instanceof CrossbowItem) return new Result(WeaponClass.CROSSBOW, "crossbow");
        if (item instanceof BowItem) return new Result(WeaponClass.BOW, "bow");
        if (item instanceof SwordItem) return new Result(WeaponClass.SWORD, "sword");
        if (item instanceof AxeItem) return new Result(WeaponClass.AXE, "axe");
        if (TroopEquipmentCompat.isRangedWeapon(stack)) return new Result(WeaponClass.UNKNOWN, "unmapped ranged weapon");
        return new Result(WeaponClass.NONE, "not a weapon");
    }

    /** Whole-token class of a registry path; null for none, UNKNOWN for two different kinds. Pure. */
    public static WeaponClass tokenClass(String path) {
        return WeaponTokens.classify(path);
    }

    private static Map<ResourceLocation, WeaponClass> overrides() {
        List<? extends String> source;
        try {
            source = RTSServerConfig.SUBTYPE_ITEM_OVERRIDES.get();
        } catch (IllegalStateException notLoaded) {
            return Map.of();
        }
        if (source != overrideSource) {
            Map<ResourceLocation, WeaponClass> parsed = new HashMap<>();
            for (String entry : source) {
                int eq = entry.indexOf('=');
                ResourceLocation id = eq > 0 ? ResourceLocation.tryParse(entry.substring(0, eq).trim()) : null;
                WeaponClass value = eq > 0 ? WeaponClass.byId(entry.substring(eq + 1).trim()) : null;
                if (id == null || value == null || value == WeaponClass.UNKNOWN) {
                    LOGGER.warn("Ignoring invalid regimentSubtypes.itemOverrides entry '{}'", entry);
                    continue;
                }
                if (parsed.containsKey(id) && parsed.get(id) != value) {
                    LOGGER.warn("Conflicting regimentSubtypes.itemOverrides for {}: keeping {}", id, parsed.get(id).id());
                    continue;
                }
                parsed.put(id, value);
            }
            overrides = Map.copyOf(parsed);
            overrideSource = source;
        }
        return overrides;
    }

    private static void warn(ResourceLocation id, String message) {
        if (id != null && WARNED.add(id)) LOGGER.warn("Weapon {} {}", id, message);
    }
}
