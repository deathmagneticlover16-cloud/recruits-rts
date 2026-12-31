package ee.lastpagans.recruitsrtscamera.client;

import ee.lastpagans.recruitsrtscamera.network.GroupSubtypeSyncPacket;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.RegimentSubtype;
import ee.lastpagans.recruitsrtscamera.regiment.subtype.SubtypeRules;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Client mirror of the server's authoritative regiment subtype facts (display only; every
 * restriction is enforced on the server).
 */
public final class ClientGroupSubtypes {
    public record View(SubtypeRules.State state, RegimentSubtype subtype, int fighting, String detail) {
        public boolean changeable() { return fighting == 0; }

        public String label() {
            return switch (state) {
                case AUTO -> "Auto";
                case TYPED -> subtype == null ? "Auto" : subtype.label();
                case LEGACY_UNRESOLVED -> "Unverified";
                case LEGACY_CONFLICT -> "Mixed";
            };
        }
    }

    private static final Map<UUID, View> VIEWS = new HashMap<>();
    private static long revision;

    private ClientGroupSubtypes() { }

    public static void accept(GroupSubtypeSyncPacket packet) {
        VIEWS.clear();
        for (GroupSubtypeSyncPacket.Entry entry : packet.entries()) {
            SubtypeRules.State state = SubtypeRules.State.byId(entry.state());
            if (state == null) state = SubtypeRules.State.LEGACY_UNRESOLVED;
            RegimentSubtype subtype = RegimentSubtype.byId(entry.subtype());
            if (state == SubtypeRules.State.TYPED && subtype == null) state = SubtypeRules.State.LEGACY_UNRESOLVED;
            VIEWS.put(entry.groupId(), new View(state, subtype, entry.fighting(), entry.detail()));
        }
        revision++;
    }

    /** Null when the server has not reported the group (yet). */
    public static View get(UUID groupId) { return groupId == null ? null : VIEWS.get(groupId); }

    /** Concrete subtype of a group, or null. */
    public static RegimentSubtype subtype(UUID groupId) {
        View view = get(groupId);
        return view != null && view.state() == SubtypeRules.State.TYPED ? view.subtype() : null;
    }

    public static long revision() { return revision; }

    public static void reset() {
        VIEWS.clear();
        revision++;
    }
}
