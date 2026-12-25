package ee.lastpagans.recruitsrtscamera.regiment;

/**
 * The server-owned regiment order vocabulary and its interruption rules.
 *
 * <p>Five routine orders (Move, Engage, Hold, Follow, Charge) plus the emergency Withdraw.
 * Formation shape, frontage, facing, spacing, pace, mounting and fire discipline are settings
 * that modify an order; they are not orders and never compete with one.</p>
 *
 * <p>Priority, highest first: involuntary rout, voluntary withdrawal, the latest authorised
 * valid player order. A routed or withdrawing regiment rejects routine orders; it regains
 * command only through a successful rally, after which it holds (no stale order revives).</p>
 */
public final class RegimentOrders {
    private RegimentOrders() { }

    public enum Order {
        NONE, MOVE, ENGAGE, HOLD, FOLLOW, CHARGE, WITHDRAW;

        public boolean routine() { return this != NONE && this != WITHDRAW; }
    }

    /** Why the regiment is not under normal command. */
    public enum Command { NORMAL, WITHDRAWING, ROUTED }

    public enum Verdict { ACCEPTED, REJECTED_ROUTED, REJECTED_WITHDRAWING, REJECTED_CHARGE_RECOVERING, REJECTED_INVALID }

    /**
     * @param command current command state of the regiment
     * @param requested the order being issued
     * @param chargeAvailable whether a new charge session may start now
     */
    public static Verdict accept(Command command, Order requested, boolean chargeAvailable) {
        if (requested == null || requested == Order.NONE) return Verdict.REJECTED_INVALID;
        if (command == Command.ROUTED) return Verdict.REJECTED_ROUTED;
        if (command == Command.WITHDRAWING) return Verdict.REJECTED_WITHDRAWING;
        if (requested == Order.CHARGE && !chargeAvailable) return Verdict.REJECTED_CHARGE_RECOVERING;
        return Verdict.ACCEPTED;
    }

    /** The order a regiment holds after it rallies: it stands, it does not resume an attack. */
    public static Order afterRally() { return Order.HOLD; }

    /** The order that follows a completed charge. */
    public static Order afterCharge(boolean targetStillValid) {
        return targetStillValid ? Order.ENGAGE : Order.HOLD;
    }

    /** Whether the soldiers' movement should be released to local combat for this order. */
    public static boolean releasesToMelee(Order order) {
        return order == Order.ENGAGE || order == Order.CHARGE;
    }

    /** Whether soldiers may leave their position to pursue (beyond small local movements). */
    public static boolean permitsPursuit(Order order) {
        return order == Order.ENGAGE || order == Order.CHARGE;
    }
}
