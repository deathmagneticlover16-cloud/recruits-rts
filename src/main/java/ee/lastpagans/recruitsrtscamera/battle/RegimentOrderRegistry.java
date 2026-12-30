package ee.lastpagans.recruitsrtscamera.battle;

import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders.Command;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders.Order;
import ee.lastpagans.recruitsrtscamera.regiment.RegimentOrders.Verdict;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single owner of each regiment's current order and command state. Every order packet asks
 * {@link #request} before it executes; the answer is decided by {@link RegimentOrders} in one
 * place, with priority involuntary rout &gt; voluntary withdrawal &gt; latest valid player order.
 *
 * <p>Command state is derived from the routing owner (RoutedGroupManager) so it cannot drift:
 * there is no second rout flag here.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class RegimentOrderRegistry {
    private static final Map<UUID, Order> ORDERS = new ConcurrentHashMap<>();

    private RegimentOrderRegistry() { }

    public static Order order(UUID groupId) {
        if (groupId == null) return Order.NONE;
        Command command = command(groupId);
        if (command == Command.WITHDRAWING) return Order.WITHDRAW;
        return ORDERS.getOrDefault(groupId, Order.NONE);
    }

    public static Command command(UUID groupId) {
        if (groupId == null || !RoutedGroupManager.isGroupRouting(groupId)) return Command.NORMAL;
        return RoutedGroupManager.isVoluntary(groupId) ? Command.WITHDRAWING : Command.ROUTED;
    }

    /** The verdict this regiment would give the order now, without recording anything. */
    public static Verdict verdict(UUID groupId, Order order) {
        return RegimentOrders.accept(command(groupId), order,
                order != Order.CHARGE || (ChargeManager.mayCharge(groupId) && !BattleMechanicsManager.isWavering(groupId)));
    }

    /** Short reason for the command log ("Routing", "Withdrawing"). */
    public static String shortReason(Verdict verdict) {
        return switch (verdict) {
            case REJECTED_ROUTED -> "Routing";
            case REJECTED_WITHDRAWING -> "Withdrawing";
            case REJECTED_CHARGE_RECOVERING -> "Recovering from charge";
            case REJECTED_INVALID -> "Invalid order";
            case ACCEPTED -> "";
        };
    }

    /**
     * Validate and record a routine order. Returns true when the caller may execute it; on a
     * rejection the sender gets a reason message (one per call, not per group).
     */
    public static boolean request(ServerPlayer sender, Iterable<UUID> groups, Order order) {
        Verdict worst = Verdict.ACCEPTED;
        for (UUID groupId : groups) {
            Verdict verdict = RegimentOrders.accept(command(groupId), order,
                    // Wavering men will not charge: a behavioural consequence of low morale.
                    order != Order.CHARGE || (ChargeManager.mayCharge(groupId) && !BattleMechanicsManager.isWavering(groupId)));
            if (verdict != Verdict.ACCEPTED) worst = verdict;
        }
        if (worst != Verdict.ACCEPTED) {
            if (sender != null) sender.displayClientMessage(Component.literal(reason(worst)), true);
            return false;
        }
        for (UUID groupId : groups) {
            record(groupId, order);
            // A battle order ends any drill or rest session (it never restarts by itself).
            DrillService.onOrder(groupId);
        }
        return true;
    }

    /** Record an order the server itself decided (rally, charge resolution, automatic halt). */
    public static void record(UUID groupId, Order order) {
        if (groupId == null || order == null) return;
        Order previous = ORDERS.put(groupId, order);
        if (previous == Order.CHARGE && order != Order.CHARGE) ChargeManager.replaced(groupId);
    }

    public static void onRallied(UUID groupId) {
        record(groupId, RegimentOrders.afterRally());
    }

    public static void forget(UUID groupId) {
        if (groupId != null) ORDERS.remove(groupId);
    }

    public static String reason(Verdict verdict) {
        return switch (verdict) {
            case REJECTED_ROUTED -> "That regiment is routing and will not obey until it rallies.";
            case REJECTED_WITHDRAWING -> "That regiment is withdrawing; it obeys again once it has rallied.";
            case REJECTED_CHARGE_RECOVERING -> "That regiment is still recovering from its last charge.";
            case REJECTED_INVALID -> "That order is not valid.";
            case ACCEPTED -> "";
        };
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        ORDERS.clear();
    }
}
