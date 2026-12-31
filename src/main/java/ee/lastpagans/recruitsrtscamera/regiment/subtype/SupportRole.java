package ee.lastpagans.recruitsrtscamera.regiment.subtype;

/**
 * Attached command/support roles. They are never selectable regiment subtypes and never
 * resolve an Auto regiment. A role is established only from a server-verified recruit
 * archetype or an authorized assignment, never from a held item, a name or a client claim.
 *
 * <ul>
 *   <li>{@link #OFFICER}: the native Recruits leader/companion archetypes (Commander, Captain
 *   and other companions) that the officer system works with.</li>
 *   <li>{@link #SIGNALER}: the native Recruits Messenger, the only relay role the installed
 *   ecosystem provides. A musician provider can register through {@code RegimentSubtypeApi}.</li>
 *   <li>{@link #STANDARD_BEARER}: reserved. The installed morale system recognizes standard
 *   bearers by the item they carry, so they are ordinary fighting members of the regiment
 *   and obey its subtype. An authorized provider may assign this role explicitly.</li>
 * </ul>
 *
 * <p>The field marshal (the commanding player) is not a member of any regiment.</p>
 */
public enum SupportRole {
    NONE("none"),
    OFFICER("officer"),
    SIGNALER("signaler"),
    STANDARD_BEARER("standard_bearer");

    private final String id;

    SupportRole(String id) { this.id = id; }

    public String id() { return id; }

    public static SupportRole byId(String id) {
        for (SupportRole role : values()) if (role.id.equals(id)) return role;
        return null;
    }
}
