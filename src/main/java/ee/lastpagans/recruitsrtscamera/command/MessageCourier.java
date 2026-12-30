package ee.lastpagans.recruitsrtscamera.command;

import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.config.RTSServerConfig;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Carries reports and critical battlefield news from a regiment back to its commander's
 * physical body, using the same distance-to-time rule as outgoing orders. The delay is fixed
 * when the message is composed; nothing announces a message on its way. Bounded per player,
 * server-thread only, discarded on logout and shutdown (in-flight news is not persisted).
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class MessageCourier {
    private static final int MAX_PER_PLAYER = 32;
    private static final List<Delivery> QUEUE = new ArrayList<>();

    private record Delivery(UUID recipient, long dueTick, int priority, long sequence, Object packet) { }

    private static long sequence;

    private MessageCourier() { }

    public static CommunicationMath.Timing timing() {
        return new CommunicationMath.Timing(RTSServerConfig.COMMUNICATION_MIN_SECONDS.get(),
                RTSServerConfig.COMMUNICATION_BLOCKS_PER_SECOND.get(),
                RTSServerConfig.COMMUNICATION_MAX_SECONDS.get(),
                RTSServerConfig.REACTION_SCALE.get());
    }

    /**
     * Queue a packet composed now at {@code origin}. Recipients in another dimension or offline
     * receive nothing; a message without a known origin travels the minimum time.
     */
    public static void send(ServerLevel level, UUID recipient, Vec3 origin, int priority, Object packet) {
        if (level == null || recipient == null || packet == null) return;
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(recipient);
        if (player == null || player.serverLevel() != level) return;
        int delay = 0;
        if (RTSServerConfig.COMMUNICATION_ENABLED.get()) {
            double distance = origin == null ? 0.0D : origin.distanceTo(player.position());
            delay = CommunicationMath.transmissionTicks(distance, timing());
        }
        if (delay <= 0) {
            RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
            return;
        }
        synchronized (QUEUE) {
            int count = 0;
            Delivery weakest = null;
            for (Delivery d : QUEUE) {
                if (!d.recipient.equals(recipient)) continue;
                count++;
                if (weakest == null || d.priority < weakest.priority
                        || d.priority == weakest.priority && d.sequence < weakest.sequence) weakest = d;
            }
            if (count >= MAX_PER_PLAYER && weakest != null) {
                if (weakest.priority > priority) return;
                QUEUE.remove(weakest);
            }
            QUEUE.add(new Delivery(recipient, level.getGameTime() + delay, priority, ++sequence, packet));
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        MinecraftServer server = event.getServer();
        long now = server.overworld().getGameTime();
        List<Delivery> due = new ArrayList<>();
        synchronized (QUEUE) {
            if (QUEUE.isEmpty()) return;
            for (Iterator<Delivery> it = QUEUE.iterator(); it.hasNext(); ) {
                Delivery d = it.next();
                if (d.dueTick <= now) {
                    due.add(d);
                    it.remove();
                }
            }
        }
        due.sort((a, b) -> Long.compare(a.sequence, b.sequence));
        for (Delivery d : due) {
            ServerPlayer player = server.getPlayerList().getPlayer(d.recipient);
            if (player != null) RTSCameraNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), d.packet);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        synchronized (QUEUE) { QUEUE.removeIf(d -> d.recipient.equals(id)); }
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        synchronized (QUEUE) { QUEUE.clear(); }
    }
}
