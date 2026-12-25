package ee.lastpagans.recruitsrtscamera.client;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The single client-side owner of RTS entity outlines.
 *
 * <p>RTS never applies the Glowing effect, writes glowing entity metadata, calls
 * {@code setGlowingTag} or touches scoreboard teams. Two client-only mixins ask this registry
 * one question per entity: {@link #outlineColor(UUID)}. {@code MinecraftSelectionGlowMixin}
 * forces Minecraft's real entity-outline pass (the spectral-arrow silhouette) when the answer is
 * a colour, and {@code EntityTeamColorMixin} returns that same colour for the outline. When the
 * answer is {@link #NONE} both mixins leave vanilla completely alone, so vanilla Glowing,
 * spectral arrows and other mods' glow keep working.</p>
 *
 * <p>Priority, highest first: active regiment inspection (diagnostic colour, or gold for the
 * officer), then ordinary RTS selection (yellow, only while the ENTITY_GLOW or BOTH selection
 * mode is enabled), then nothing.</p>
 *
 * <p>Both state sets are replaced as immutable snapshots, so the render thread always reads one
 * consistent style.</p>
 */
public final class RTSOutlineRegistry {
    public static final int NONE = -1;
    public static final int RTS_YELLOW = 0xFFFF00;
    public static final int GOOD = 0x55FF55;
    public static final int WARNING = 0xFFFF55;
    public static final int CRITICAL = 0xFF5555;
    public static final int OFFICER = 0xFFAA00;
    public static final int UNAVAILABLE = 0xAAAAAA;

    private static volatile Set<UUID> selection = Set.of();
    private static volatile Map<UUID, Integer> inspection = Map.of();

    private RTSOutlineRegistry() { }

    /** The effective RTS outline colour (RGB) for an entity, or {@link #NONE} for vanilla behaviour. */
    public static int outlineColor(UUID entityId) {
        if (entityId == null) return NONE;
        Integer inspected = inspection.get(entityId);
        if (inspected != null) return inspected;
        return selection.contains(entityId) ? RTS_YELLOW : NONE;
    }

    public static boolean overrides(UUID entityId) {
        return outlineColor(entityId) != NONE;
    }

    /** Ordinary selection outline (yellow); callers pass an empty set when the mode is off. */
    public static void replaceSelection(Collection<UUID> entityIds) {
        selection = entityIds == null || entityIds.isEmpty() ? Set.of() : Set.copyOf(new HashSet<>(entityIds));
    }

    public static void clearSelection() {
        selection = Set.of();
    }

    /** Temporary inspection outlines, entity UUID to RGB colour. Replaces the previous mode entirely. */
    public static void replaceInspection(Map<UUID, Integer> colours) {
        inspection = colours == null || colours.isEmpty() ? Map.of() : Map.copyOf(new HashMap<>(colours));
    }

    public static void clearInspection() {
        inspection = Map.of();
    }

    public static boolean inspecting() {
        return !inspection.isEmpty();
    }

    public static void clearAll() {
        clearSelection();
        clearInspection();
    }
}
