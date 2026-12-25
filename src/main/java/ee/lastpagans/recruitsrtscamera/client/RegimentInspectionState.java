package ee.lastpagans.recruitsrtscamera.client;

import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.battle.GroupBattleSnapshot;
import ee.lastpagans.recruitsrtscamera.network.InspectionReportPacket;
import ee.lastpagans.recruitsrtscamera.network.InspectionRequestPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The single client owner of individual regiment inspection: which regiment and field are being
 * inspected, the request generation, the validated read-only member snapshot and the effective
 * visual state (outline colours in {@link RTSOutlineRegistry}, labels drawn by
 * {@link InspectionLabelRenderer}).
 *
 * <p>The Commander inspector calls {@link #updateHover} once per frame with the row under the
 * pointer. Leaving the row clears outlines and labels in the same frame; nothing waits for the
 * server. Nothing here is persisted or sent to other players.</p>
 */
@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RegimentInspectionState {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final InspectionSessionCore CORE = new InspectionSessionCore();
    private static Level level;
    /** Recruits currently labelled, with their entry (render thread). */
    private static volatile List<Labelled> labelled = List.of();

    /** One overhead label: the entity, its diagnostic status, display value and flags. */
    public record Labelled(AbstractRecruitEntity recruit, InspectionPolicy.Status status, float value, int flags, String text) { }

    private RegimentInspectionState() { }

    public static InspectionPolicy.Field field() { return CORE.field(); }

    public static UUID group() { return CORE.group(); }

    public static List<Labelled> labels() { return labelled; }

    /** Called once per inspector frame. Nulls mean no supported row is hovered. */
    public static void updateHover(UUID groupId, InspectionPolicy.Field field) {
        if (MC.level == null || MC.player == null) groupId = null;
        if (groupId != null && level != MC.level) {
            apply(CORE.end());
            level = MC.level;
        }
        apply(CORE.hover(groupId, field, System.currentTimeMillis()));
    }

    /** End inspection immediately (RTS exit, logout, world change). */
    public static void clear() {
        apply(CORE.end());
        RTSOutlineRegistry.clearInspection();
        labelled = List.of();
    }

    public static void acceptReport(InspectionReportPacket packet) {
        if (packet == null || MC.level == null || MC.level != level) return;
        List<Map.Entry<UUID, InspectionSessionCore.Entry>> entries = new ArrayList<>(packet.entries().size());
        for (InspectionReportPacket.Entry entry : packet.entries()) {
            entries.add(new AbstractMap.SimpleImmutableEntry<>(entry.recruitId(),
                    new InspectionSessionCore.Entry(entry.status(), entry.value(), entry.flags())));
        }
        if (CORE.accept(packet.groupId(), packet.field(), packet.generation(), packet.sequence(),
                packet.chunk(), packet.chunkCount(), entries, System.currentTimeMillis())) {
            refreshVisuals();
        }
    }

    private static void apply(InspectionSessionCore.Outcome outcome) {
        if (outcome.request() != InspectionSessionCore.Request.NONE && outcome.group() != null
                && outcome.field() != null && MC.getConnection() != null) {
            InspectionRequestPacket.Action action = switch (outcome.request()) {
                case START -> InspectionRequestPacket.Action.START;
                case REFRESH -> InspectionRequestPacket.Action.REFRESH;
                default -> InspectionRequestPacket.Action.STOP;
            };
            RTSCameraNetwork.CHANNEL.sendToServer(new InspectionRequestPacket(action, outcome.group(),
                    outcome.field().ordinal(), outcome.generation()));
        }
        if (outcome.visualsChanged()) refreshVisuals();
    }

    /**
     * Rebuild outline colours and labels from the active snapshot and the client's loaded,
     * owned recruits of exactly the inspected regiment. Nothing else is ever outlined.
     */
    private static void refreshVisuals() {
        UUID groupId = CORE.group();
        InspectionPolicy.Field field = CORE.field();
        if (groupId == null || field == null || MC.level == null || MC.player == null) {
            RTSOutlineRegistry.clearInspection();
            labelled = List.of();
            return;
        }
        Map<UUID, Integer> colours = new HashMap<>();
        List<Labelled> labels = new ArrayList<>();
        if (field == InspectionPolicy.Field.OFFICER) {
            GroupBattleSnapshot battle = ClientBattleState.get(groupId);
            GroupBattleSnapshot.OfficerView officer = battle == null ? null : battle.officer();
            if (officer != null && officer.officerId() != null) {
                for (AbstractRecruitEntity recruit : RTSCameraController.commanderLoadedOwnedRecruits()) {
                    if (officer.officerId().equals(recruit.getUUID()) && groupId.equals(recruit.getGroup())) {
                        colours.put(recruit.getUUID(), RTSOutlineRegistry.OFFICER);
                        String name = officer.name() != null ? officer.name() : recruit.getName().getString();
                        labels.add(new Labelled(recruit, InspectionPolicy.Status.OFFICER, Float.NaN, 0, name));
                        break;
                    }
                }
            }
        } else {
            Map<UUID, InspectionSessionCore.Entry> entries = CORE.entries();
            if (!entries.isEmpty()) {
                for (AbstractRecruitEntity recruit : RTSCameraController.commanderLoadedOwnedRecruits()) {
                    if (!groupId.equals(recruit.getGroup())) continue;
                    InspectionSessionCore.Entry entry = entries.get(recruit.getUUID());
                    if (entry == null || entry.status() == InspectionPolicy.Status.NONE) continue;
                    int colour = colour(entry.status());
                    if (entry.status() != InspectionPolicy.Status.UNAVAILABLE) colours.put(recruit.getUUID(), colour);
                    labels.add(new Labelled(recruit, entry.status(), entry.value(), entry.flags(),
                            InspectionLabels.text(field, entry.status(), entry.value(), entry.flags())));
                }
            }
        }
        RTSOutlineRegistry.replaceInspection(colours);
        labelled = List.copyOf(labels);
    }

    /** Safe status-to-colour mapping; the client never decides a status. */
    public static int colour(InspectionPolicy.Status status) {
        return switch (status) {
            case GOOD -> RTSOutlineRegistry.GOOD;
            case WARNING -> RTSOutlineRegistry.WARNING;
            case CRITICAL -> RTSOutlineRegistry.CRITICAL;
            case OFFICER -> RTSOutlineRegistry.OFFICER;
            default -> RTSOutlineRegistry.UNAVAILABLE;
        };
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!CORE.active()) return;
        if (MC.level == null || MC.level != level || MC.player == null || !RTSCameraController.isActive()) {
            clear();
            return;
        }
        InspectionSessionCore.Outcome outcome = CORE.tick(System.currentTimeMillis());
        apply(outcome);
        // Entities move in and out of tracking, transfer between regiments and officers change:
        // re-resolve against the live client world every tick.
        if (CORE.active()) refreshVisuals();
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        level = null;
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            clear();
            level = null;
        }
    }
}
