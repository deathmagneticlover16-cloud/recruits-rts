package ee.lastpagans.recruitsrtscamera.command;

/**
 * Independent semantic channels of pending battlefield instructions. A newer instruction
 * supersedes only an unexecuted instruction of the same channel, so Cease Fire survives a
 * following Move while a new Move replaces an older pending attack. Ordinals are wire values:
 * append only.
 */
public enum OrderChannel {
    /** The routine order: move, frontage, route, hold, engage, charge, withdraw, army preset. */
    MOVEMENT,
    FORMATION,
    FACING,
    SPACING,
    FIRE,
    PACE,
    MOUNT,
    SKIRMISH,
    STANCE;

    private static final OrderChannel[] VALUES = values();

    public static OrderChannel fromWire(int ordinal) {
        return ordinal >= 0 && ordinal < VALUES.length ? VALUES[ordinal] : null;
    }
}
