package ee.lastpagans.recruitsrtscamera.formation;

import java.util.Locale;

/**
 * Loader-agnostic formation vocabulary used by RTS Camera.
 *
 * Shared vocabulary for preset, dragged-frontage, and custom formation planners.
 */
public enum FormationKind {
    MARCH,
    LINE,
    SQUARE,
    TRIANGLE,
    RING,
    CIRCLE,
    HOLLOW_SQUARE,
    VEE,
    BUBBLE,
    /** Mounted shock formation exposed as its own Commander command. */
    CAVALRY_WEDGE,
    /**
     * Compact 2–4 rank block of spearmen. Appended after the wedge so no saved ordinal shifts.
     * Bracing is not granted by the name: it comes from the real geometry it produces.
     */
    SPEAR_HEDGE,
    /**
     * Pikemen's ordered close block: controlled frontage, 3–6 ranks, pikes forward. Appended
     * (no ordinal shift). Bracing comes from geometry and real pikes, never from the name.
     */
    PIKE_BLOCK;

    private static final FormationKind[] VALUES = values();

    public FormationKind next() {
        // Cavalry wedge has its own eligibility-gated command. Keep the ordinary cycle
        // on the original general-purpose formations so infantry cannot become stuck on it.
        int generalPurposeCount = CAVALRY_WEDGE.ordinal();
        return specialized() ? MARCH : VALUES[(ordinal() + 1) % generalPurposeCount];
    }

    /**
     * Specialized formations have server-decided eligibility (see SpecializedFormations), their
     * own Commander buttons, and keep their shape when moved by a frontage drag.
     */
    public boolean specialized() {
        return this == CAVALRY_WEDGE || this == SPEAR_HEDGE || this == PIKE_BLOCK;
    }

    /** Ordinary shape whose icon a specialized formation borrows. */
    public FormationKind iconShape() {
        return switch (this) {
            case CAVALRY_WEDGE -> TRIANGLE;
            case SPEAR_HEDGE -> LINE;
            case PIKE_BLOCK -> SQUARE;
            default -> this;
        };
    }

    public String displayName() {
        String[] parts = name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder result = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!result.isEmpty()) {
                result.append(' ');
            }
            result.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return result.toString();
    }

    public static FormationKind fromExternalName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        try {
            return valueOf(name.trim().toUpperCase(Locale.ROOT).replace(' ', '_'));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
