package ee.lastpagans.recruitsrtscamera.command;

import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * One immutable, server-resolved instruction for exactly one regiment. Implementations are
 * records of validated, bounded values (positions, ids, enums) planned when the order was
 * issued; they hold no network context, live entity or client selection. {@link #execute}
 * applies the instruction through the existing handler of its packet type, after the
 * dispatcher has revalidated ownership, command state and order constraints.
 *
 * <p>Record equality defines "the same instruction": repeating an identical pending
 * instruction is coalesced and never restarts its timer.</p>
 */
public interface GroupIntent {
    UUID groupId();

    OrderChannel channel();

    /** Short player-facing description, e.g. "Charge" or "Cease fire". */
    String label();

    /** The routine order this instruction becomes, or null for a setting. */
    RegimentOrders.Order order();

    void execute(ServerPlayer sender);

    /** Where the order points, for the provisional route preview. Never a hidden live position. */
    default Preview preview() { return Preview.NONE; }

    record Preview(int kind, Vec3 a, Vec3 b) {
        public static final int NONE_KIND = 0;
        public static final int POINT = 1;
        public static final int LINE = 2;
        public static final int TARGET = 3;
        public static final Preview NONE = new Preview(NONE_KIND, Vec3.ZERO, Vec3.ZERO);

        public static Preview point(Vec3 at) { return at == null ? NONE : new Preview(POINT, at, at); }
        public static Preview line(Vec3 a, Vec3 b) { return a == null || b == null ? NONE : new Preview(LINE, a, b); }
        public static Preview target(Vec3 at) { return at == null ? NONE : new Preview(TARGET, at, at); }
    }
}
