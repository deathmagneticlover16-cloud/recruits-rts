package ee.lastpagans.recruitsrtscamera.command;

import com.talhanation.recruits.entities.CommanderEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.battle.OfficerService;
import ee.lastpagans.recruitsrtscamera.network.CommandFeedPacket;
import ee.lastpagans.recruitsrtscamera.network.OfficerReportPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Officer reports and critical battlefield events, carried back to the commander's body by
 * {@link MessageCourier} with the same distance delay as outgoing orders.
 *
 * <p>Reports come only from the regiment's real assigned officer, alive and serving with it
 * ({@link OfficerService#officer}), under his own name; a regiment without one sends no report
 * (its critical events still reach the log). Each report kind has a per-regiment cooldown;
 * critical events are deduplicated per episode key by the caller.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public final class BattlefieldReports {
    public enum Report {
        WAVERING(4, 40, "The men are wavering. We need support."),
        OUTFLANKED(5, 45, "We are being outflanked!"),
        CANNOT_HOLD(7, 60, "We cannot hold much longer!"),
        AMMO_LOW(3, 90, "We are running low on ammunition."),
        EXHAUSTED(3, 90, "The men are exhausted."),
        ENGINES_ATTACKED(5, 30, "Our engines are under attack!"),
        BROKE_LINES(4, 45, "We have broken their line!"),
        RALLIED(5, 20, "The men have rallied. We hold here."),
        WITHDRAWING(8, 30, "We cannot hold. I am pulling the regiment back!");

        public final int priority;
        final int cooldownSeconds;
        public final String text;

        Report(int priority, int cooldownSeconds, String text) {
            this.priority = priority;
            this.cooldownSeconds = cooldownSeconds;
            this.text = text;
        }
    }

    public enum Critical {
        BROKEN(CommandFeedPacket.CRITICAL, "[Broken] %s is routing"),
        RALLIED(CommandFeedPacket.GOOD, "[Rallied] %s has rallied"),
        OFFICER_FALLEN(CommandFeedPacket.CRITICAL, "[Commander fallen] %s"),
        DESTROYED(CommandFeedPacket.CRITICAL, "[Destroyed] %s"),
        WITHDRAWING(CommandFeedPacket.CRITICAL, "[Withdrawing] %s, on its officer's initiative");

        final int style;
        final String format;

        Critical(int style, String format) {
            this.style = style;
            this.format = format;
        }
    }

    private static final Map<String, Long> COOLDOWNS = new HashMap<>();

    private BattlefieldReports() { }

    /** Report from the assigned officer, if he is alive and serving with the regiment. */
    public static boolean report(ServerLevel level, UUID groupId, UUID ownerId, Report report) {
        if (level == null || groupId == null || ownerId == null || report == null) return false;
        CommanderEntity officer = OfficerService.officer(level, groupId, ownerId);
        if (officer == null) return false;
        long now = level.getGameTime();
        String key = groupId + ":" + report.name();
        Long last = COOLDOWNS.get(key);
        if (last != null && now - last < report.cooldownSeconds * 20L) return false;
        COOLDOWNS.put(key, now);
        if (COOLDOWNS.size() > 8192) COOLDOWNS.clear();
        OfficerReportPacket packet = new OfficerReportPacket(groupId, officer.getId(), officer.getName().getString(),
                GroupLookup.name(level, groupId), report.text, report.priority);
        MessageCourier.send(level, ownerId, officer.position(), report.priority, packet);
        return true;
    }

    /**
     * One critical log line, composed at {@code origin} (the regiment, or where it fell).
     *
     * @param subject regiment name, or "Officer of Regiment" for a fallen commander
     */
    public static void critical(ServerLevel level, UUID ownerId, Vec3 origin, Critical kind, String subject) {
        if (level == null || ownerId == null || kind == null) return;
        String text = String.format(java.util.Locale.ROOT, kind.format, subject == null ? "Regiment" : subject);
        MessageCourier.send(level, ownerId, origin, 9,
                new CommandFeedPacket(OrderTransmission.nextFeedId(), kind.style, text, true));
    }

    public static void critical(ServerLevel level, UUID groupId, UUID ownerId, Critical kind) {
        critical(level, ownerId, GroupLookup.representative(level, groupId, ownerId), kind, GroupLookup.name(level, groupId));
    }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        COOLDOWNS.clear();
    }
}
