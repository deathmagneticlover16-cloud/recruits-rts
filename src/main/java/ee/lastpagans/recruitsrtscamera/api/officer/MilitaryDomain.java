package ee.lastpagans.recruitsrtscamera.api.officer;

import java.util.Locale;

/**
 * Officer military domains. Part of the versioned officer-origin contract (schema 1): providers
 * may only send values for these keys. Leadership is represented once and is not a fourth
 * troop specialisation; it raises training ceilings slightly for every domain.
 */
public enum MilitaryDomain {
    FOOT("foot"),
    MOUNTED("mounted"),
    MISSILE("missile"),
    LEADERSHIP("leadership");

    private final String key;

    MilitaryDomain(String key) { this.key = key; }

    public String key() { return key; }

    public static MilitaryDomain fromKey(String key) {
        if (key == null) return null;
        String normalized = key.toLowerCase(Locale.ROOT);
        for (MilitaryDomain domain : values()) if (domain.key.equals(normalized)) return domain;
        return null;
    }
}
