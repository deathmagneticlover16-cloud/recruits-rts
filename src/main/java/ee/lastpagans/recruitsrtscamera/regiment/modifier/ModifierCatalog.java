package ee.lastpagans.recruitsrtscamera.regiment.modifier;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every modifier source RTS knows, in display order. Shared by server (which decides activation
 * and values) and client (which draws the icon and name). Adding an environmental source such as
 * rain is one definition here plus one server-side {@code ModifierSource} that reads the real
 * mechanic it describes.
 */
public final class ModifierCatalog {
    public static final ModifierDefinition OFFICER_PRESENCE =
            new ModifierDefinition("officer_presence", "Officer Presence", "minecraft:golden_helmet");
    public static final ModifierDefinition STANDARD_BEARER =
            new ModifierDefinition("standard_bearer", "Standard Bearer", "minecraft:white_banner");
    /** Defined for the UI; inactive until the field marshal has a real gameplay effect. */
    public static final ModifierDefinition FIELD_MARSHAL_PRESENCE =
            new ModifierDefinition("field_marshal_presence", "Field Marshal Presence", "minecraft:golden_sword");

    /** Reports the authoritative Spear Hedge pace factor (vanilla shield icon). */
    public static final ModifierDefinition SPEAR_HEDGE_PACE =
            new ModifierDefinition("spear_hedge_pace", "Spear Hedge", "minecraft:shield");

    public static final int MAX_ACTIVE = 8;

    private static final Map<String, ModifierDefinition> BY_ID = new LinkedHashMap<>();

    static {
        for (ModifierDefinition definition : List.of(OFFICER_PRESENCE, STANDARD_BEARER, FIELD_MARSHAL_PRESENCE, SPEAR_HEDGE_PACE)) {
            BY_ID.put(definition.id(), definition);
        }
    }

    private ModifierCatalog() { }

    /** @return the definition, or null for an id this build does not know (skipped, never drawn blank). */
    public static ModifierDefinition get(String id) { return id == null ? null : BY_ID.get(id); }

    public static List<ModifierDefinition> all() { return List.copyOf(BY_ID.values()); }
}
