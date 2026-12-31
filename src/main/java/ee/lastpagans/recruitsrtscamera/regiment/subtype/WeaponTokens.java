package ee.lastpagans.recruitsrtscamera.regiment.subtype;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dependency-free fallback weapon recognition from an item id's path, matched by whole tokens
 * (split on {@code _ / . -}) so "spike" is not a pike and "spearmint" is not a spear. Two
 * different weapon tokens in one id are a conflict (UNKNOWN). Unit-tested.
 */
public final class WeaponTokens {
    private static final Map<String, WeaponClass> TOKENS = new HashMap<>();

    static {
        for (String t : List.of("pike", "sarissa")) TOKENS.put(t, WeaponClass.PIKE);
        for (String t : List.of("spear", "partisan")) TOKENS.put(t, WeaponClass.SPEAR);
        TOKENS.put("halberd", WeaponClass.HALBERD);
        TOKENS.put("lance", WeaponClass.LANCE);
        TOKENS.put("javelin", WeaponClass.JAVELIN);
        TOKENS.put("sling", WeaponClass.SLING);
        TOKENS.put("arquebus", WeaponClass.ARQUEBUS);
        for (String t : List.of("handgonne", "handgun", "handcannon")) TOKENS.put(t, WeaponClass.HANDGONNE);
        TOKENS.put("musket", WeaponClass.MUSKET);
        TOKENS.put("rifle", WeaponClass.RIFLE);
        for (String t : List.of("sword", "longsword", "shortsword", "broadsword", "sabre", "saber", "falchion",
                "gladius", "katana", "rapier", "scimitar", "messer", "claymore", "zweihander", "spatha")) {
            TOKENS.put(t, WeaponClass.SWORD);
        }
        for (String t : List.of("axe", "battleaxe")) TOKENS.put(t, WeaponClass.AXE);
    }

    private WeaponTokens() { }

    /** @return the weapon class, UNKNOWN for conflicting tokens, or null when no token matches */
    public static WeaponClass classify(String path) {
        if (path == null) return null;
        WeaponClass found = null;
        for (String token : path.toLowerCase(Locale.ROOT).split("[_/.\\-]")) {
            WeaponClass match = TOKENS.get(token);
            if (match == null) continue;
            if (found != null && found != match) return WeaponClass.UNKNOWN;
            found = match;
        }
        return found;
    }
}
