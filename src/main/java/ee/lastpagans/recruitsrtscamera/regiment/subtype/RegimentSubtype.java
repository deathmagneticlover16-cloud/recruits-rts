package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Concrete fighting / operational regiment subtypes (Update 4).
 *
 * <p>The persistent identity of a subtype is {@link #id()} — a stable lowercase string that is
 * independent of display name, localization, enum ordinal, packet layout or the group's
 * chosen icon. Never persist or transmit {@link #ordinal()}. Categories are presentation-only
 * grouping labels for the selector; they are never selectable and never act as wildcards.</p>
 */
public enum RegimentSubtype {
    SWORDSMEN("swordsmen", Category.INFANTRY, "Swordsmen", false, false),
    AXEMEN("axemen", Category.INFANTRY, "Axemen", false, false),
    SPEARMEN("spearmen", Category.INFANTRY, "Spearmen", false, false),
    HALBERDIERS("halberdiers", Category.INFANTRY, "Halberdiers", false, false),
    SHIELDMEN("shieldmen", Category.INFANTRY, "Shieldmen", false, false),
    PIKEMEN("pikemen", Category.PIKEMEN, "Pikemen", false, false),
    ARCHERS("archers", Category.MISSILE_INFANTRY, "Archers", false, true),
    CROSSBOWMEN("crossbowmen", Category.MISSILE_INFANTRY, "Crossbowmen", false, true),
    SLINGERS("slingers", Category.MISSILE_INFANTRY, "Slingers", false, true),
    JAVELINMEN("javelinmen", Category.MISSILE_INFANTRY, "Javelinmen", false, true),
    HANDGONNERS("handgonners", Category.GUN_INFANTRY, "Handgonners", false, true),
    ARQUEBUSIERS("arquebusiers", Category.GUN_INFANTRY, "Arquebusiers", false, true),
    MUSKETEERS("musketeers", Category.GUN_INFANTRY, "Musketeers", false, true),
    RIFLEMEN("riflemen", Category.GUN_INFANTRY, "Riflemen", false, true),
    KNIGHTS("knights", Category.CAVALRY, "Knights", true, false),
    LANCERS("lancers", Category.CAVALRY, "Lancers", true, false),
    MELEE_DRAGOONS("melee_dragoons", Category.CAVALRY, "Melee Dragoons", true, false),
    OTHER_MELEE_CAVALRY("other_melee_cavalry", Category.CAVALRY, "Other Melee Cavalry", true, false),
    HORSE_ARCHERS("horse_archers", Category.MISSILE_CAVALRY, "Horse Archers", true, true),
    MOUNTED_JAVELINEERS("mounted_javelineers", Category.MISSILE_CAVALRY, "Mounted Javelineers", true, true),
    MOUNTED_FIREARM_TROOPS("mounted_firearm_troops", Category.MISSILE_CAVALRY, "Mounted Firearm Troops", true, true),
    ARTILLERY("artillery", Category.ARTILLERY, "Artillery", false, false),
    LOGISTICS("logistics", Category.LOGISTICS, "Logistics", false, false);

    /** Selector grouping labels. Presentation only. */
    public enum Category {
        INFANTRY("Infantry"),
        PIKEMEN("Pikemen"),
        MISSILE_INFANTRY("Missile Infantry"),
        GUN_INFANTRY("Gun Infantry"),
        CAVALRY("Cavalry"),
        MISSILE_CAVALRY("Missile Cavalry"),
        ARTILLERY("Artillery"),
        LOGISTICS("Logistics");

        private final String label;

        Category(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** Schema version of the identifiers above (bump only when an id is renamed, with a mapping). */
    public static final int SCHEMA = 1;
    public static final String AUTO_ID = "auto";

    private static final Map<String, RegimentSubtype> BY_ID;

    static {
        Map<String, RegimentSubtype> map = new LinkedHashMap<>();
        for (RegimentSubtype subtype : values()) {
            if (map.put(subtype.id, subtype) != null) throw new IllegalStateException("duplicate subtype id " + subtype.id);
        }
        BY_ID = Collections.unmodifiableMap(map);
    }

    private final String id;
    private final Category category;
    private final String label;
    private final boolean mounted;
    private final boolean missile;

    RegimentSubtype(String id, Category category, String label, boolean mounted, boolean missile) {
        this.id = id;
        this.category = category;
        this.label = label;
        this.mounted = mounted;
        this.missile = missile;
    }

    public String id() { return id; }

    public Category category() { return category; }

    public String label() { return label; }

    /** Organized to fight mounted. A dismounted lancer is still a Lancer. */
    public boolean mounted() { return mounted; }

    /** Organized for missile combat. */
    public boolean missile() { return missile; }

    public boolean operational() { return category == Category.ARTILLERY || category == Category.LOGISTICS; }

    /** Mounted melee subtypes are the ones the Cavalry Wedge belongs to. */
    public boolean mountedMelee() { return mounted && !missile; }

    /** Null for unknown or malformed ids (including "auto"). */
    public static RegimentSubtype byId(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    public static List<RegimentSubtype> inCategory(Category category) {
        return Arrays.stream(values()).filter(s -> s.category == category).toList();
    }
}
