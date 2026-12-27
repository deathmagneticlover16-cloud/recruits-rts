package ee.lastpagans.recruitsrtscamera.regiment.modifier;

/**
 * Static description of one modifier source, shared by server and client.
 *
 * @param id          stable identifier sent on the wire
 * @param displayName name shown in the shared tooltip
 * @param icon        vanilla item id drawn as the source's icon (only {@code minecraft:} items)
 */
public record ModifierDefinition(String id, String displayName, String icon) {
    public ModifierDefinition {
        if (id == null || !id.matches("[a-z0-9_]{1,32}")) throw new IllegalArgumentException("id");
        if (icon == null || !icon.startsWith("minecraft:")) throw new IllegalArgumentException("vanilla icons only");
    }
}
