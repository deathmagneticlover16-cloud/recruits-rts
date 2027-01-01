package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixed weapon classes for Epic Knights and its official add-ons (Addon, Antique Legacy, Dark Ages,
 * Slavic Armory, Thirty Years War), taken from their item lists. Pure and unit-tested.
 *
 * <p>Ids are matched after stripping material prefixes ({@code iron_}, {@code baroque_steel_}, ...),
 * so every material tier of a weapon shares its class. Config overrides and the
 * {@code recruits_rts_camera:subtype/*} item tags still win over this table.
 *
 * <p>Polearm rule: thrusting polearms are spears, only true pikes (pike, sarissa) are pikes, and
 * cutting or hooked polearms (halberds, poleaxes, bills, glaives, guisarmes, voulges, bardiches,
 * Lochaber axes, Lucerne hammers) are halberds. Maces, hammers and clubs fight with swordsmen, as
 * they already did (there is no blunt-weapon subtype).
 */
public final class EpicKnightsWeapons {
    public static final Set<String> NAMESPACES = Set.of("magistuarmory", "magistuarmoryaddon", "antiquelegacy",
            "darkagesarmory", "slavicarmory", "thirtyyearswar");
    private static final List<String> MATERIALS = List.of("wood", "stone", "iron", "gold", "golden", "diamond",
            "netherite", "steel", "bronze", "copper", "tin", "silver", "rusted", "baroque", "gilded");
    private static final Map<String, WeaponClass> TABLE = new HashMap<>();

    static {
        put(WeaponClass.PIKE, "pike", "sarissa");
        put(WeaponClass.SPEAR, "ahlspiess", "ranseur", "boar_spear", "partisan", "short_spear", "military_fork",
                "pitchfork", "goedendag", "antique_spear", "doru", "triarii_spear", "retiarius", "rogatina",
                "winged_rogatina", "decorated_spear", "harnham_spear", "kingston_spear");
        put(WeaponClass.HALBERD, "halberd", "concavehalberd", "french_halberd", "swiss_halberd", "pollax",
                "english_poleaxe", "italian_poleaxe", "billhook", "glaive", "guisarme", "welsh_guisarme", "voulge",
                "fauchard", "bardiche", "lochaberaxe", "lucernhammer", "hammer_spear", "scythe",
                "two_handed_evening_star", "rhomphaia");
        put(WeaponClass.LANCE, "lance", "chivalrylance");
        put(WeaponClass.JAVELIN, "javelin");
        put(WeaponClass.BOW, "longbow");
        put(WeaponClass.CROSSBOW, "heavy_crossbow");
        put(WeaponClass.MUSKET, "matchlock_musket");
        // A pistol: mounted men with it are mounted firearm troops; on foot it maps to no gun subtype.
        put(WeaponClass.FIREARM_UNMAPPED, "wheellock_pistol");
        put(WeaponClass.AXE, "battleaxe", "broadaxe", "daneaxe", "francisca_axe", "gallowglass_axe", "war_axe",
                "rus_axe", "byzantine_axe", "crayke_axe", "falkoping_axe", "migration_era_axe", "small_broadaxe",
                "sutton_hoo_axe");
        put(WeaponClass.SWORD, "bastardsword", "claymore", "estoc", "flamebladedsword", "katzbalger", "shortsword",
                "stylet", "zweihander", "messer_sword", "noble_sword", "arming_sword_type_xiii",
                "arming_sword_type_xiv", "arming_sword_type_xv", "king_sword", "executioners_sword",
                "german_greatsword", "longsword", "saxon_sword", "rich_saxon_sword", "rapier", "cuphilt_rapier",
                "swepthilt_rapier", "sidesword", "walloon_sword", "cutlass", "scimitar", "falchion", "grand_falchion",
                "sabre", "cavalry_sabre", "maciejowski_messer", "two_handed_messer", "long_seax", "short_seax",
                "swordbreaker", "training_sword", "feder", "dagger", "bollock_dagger", "parrying_dagger",
                "rondel_dagger", "sickle", "rus_sword", "jarls_sword", "migration_era_sword", "rich_nordic_sword",
                "runic_sword", "sutton_hoo_sword", "viking_sword", "magyar_sabre", "langseax", "scramasax",
                "sittingbourne_seax", "small_seax", "antique_dagger", "antique_sword", "celtic_sword", "early_spatha",
                "gladiator_sword", "gladius", "kopis", "republic_gladius", "sica", "single_edged_sword", "spatha",
                "xiphos",
                // blunt weapons
                "heavymace", "morgenstern", "chainmorgenstern", "club", "barbedclub", "bar_mace", "round_mace",
                "war_hammer", "heavywarhammer", "crow_beak");
    }

    private EpicKnightsWeapons() { }

    private static void put(WeaponClass value, String... names) {
        for (String name : names) {
            WeaponClass previous = TABLE.put(name, value);
            if (previous != null) throw new IllegalStateException("Epic Knights weapon mapped twice: " + name);
        }
    }

    /** @return the class, or null when the item is not an Epic Knights weapon this table knows */
    public static WeaponClass classify(String namespace, String path) {
        if (namespace == null || path == null || !NAMESPACES.contains(namespace)) return null;
        return TABLE.get(strip(path));
    }

    /** Removes leading material words: {@code baroque_steel_pike} -> {@code pike}. */
    public static String strip(String path) {
        String rest = path;
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String material : MATERIALS) {
                String prefix = material + "_";
                if (rest.startsWith(prefix) && rest.length() > prefix.length() && !TABLE.containsKey(rest)) {
                    rest = rest.substring(prefix.length());
                    changed = true;
                }
            }
        }
        return rest;
    }
}
