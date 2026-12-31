package ee.lastpagans.recruitsrtscamera.regiment.subtype;

/** What a weapon is, for role classification. Resolved server-side by {@code WeaponClassifier}. */
public enum WeaponClass {
    NONE("none", false),
    SWORD("sword", false),
    AXE("axe", false),
    SPEAR("spear", false),
    PIKE("pike", false),
    HALBERD("halberd", false),
    LANCE("lance", false),
    BOW("bow", true),
    CROSSBOW("crossbow", true),
    SLING("sling", true),
    JAVELIN("javelin", true),
    HANDGONNE("handgonne", true),
    ARQUEBUS("arquebus", true),
    MUSKET("musket", true),
    RIFLE("rifle", true),
    /** A firearm whose generation is not mapped: cannot pick a gun subtype by guessing. */
    FIREARM_UNMAPPED("firearm", true),
    /** A weapon the server cannot classify confidently (or conflicting definitions). */
    UNKNOWN("unknown", false);

    private final String id;
    private final boolean missile;

    WeaponClass(String id, boolean missile) {
        this.id = id;
        this.missile = missile;
    }

    public String id() { return id; }

    public boolean missile() { return missile; }

    public boolean firearm() {
        return this == HANDGONNE || this == ARQUEBUS || this == MUSKET || this == RIFLE || this == FIREARM_UNMAPPED;
    }

    public static WeaponClass byId(String id) {
        for (WeaponClass value : values()) if (value.id.equals(id)) return value;
        return null;
    }
}
