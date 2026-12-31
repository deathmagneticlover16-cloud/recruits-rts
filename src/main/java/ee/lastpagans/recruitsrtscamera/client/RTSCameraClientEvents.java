package ee.lastpagans.recruitsrtscamera.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.client.Minecraft;
import ee.lastpagans.recruitsrtscamera.network.CameraObserverPacket;
import ee.lastpagans.recruitsrtscamera.network.RTSCameraNetwork;

@Mod.EventBusSubscriber(modid = RecruitsRTSCameraMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.FORGE, value = Dist.CLIENT)
public final class RTSCameraClientEvents {
    private static boolean fadingRecruit;
    private static int observerSyncTicks;
    private static boolean observerWasActive;
    private RTSCameraClientEvents() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        // Suppress foreign mappings at both ends of the client tick. The controller's
        // own mappings are whitelisted, so it can consume them normally below.
        InputGate.suppressDisallowedKeyMappings();
        if (event.phase == TickEvent.Phase.END) {
            CinematicFieldCamera.clientTick();
            RTSCameraController.clientTick();
            if (RTSCameraController.isActive()) {
                observerWasActive = true;
                // SoundEngine normally follows the player entity. Refresh it after Freecam has
                // moved so spatial attenuation/panning follows the actual RTS viewpoint.
                Minecraft mc = Minecraft.getInstance();
                mc.getSoundManager().updateSource(mc.gameRenderer.getMainCamera());
                if (++observerSyncTicks >= 5) {
                    observerSyncTicks = 0;
                    var position = mc.gameRenderer.getMainCamera().getPosition();
                    RTSCameraNetwork.CHANNEL.sendToServer(new CameraObserverPacket(true,
                            position.x, position.y, position.z));
                }
            } else if (observerWasActive) {
                observerSyncTicks = 0;
                observerWasActive = false;
                RTSCameraNetwork.CHANNEL.sendToServer(new CameraObserverPacket(false, 0.0D, 0.0D, 0.0D));
            }
            MountedFacingClient.tick();
            ClientEnemyVisibilityState.tick();
            CavalryRumbleClient.tick();
            CavalryCameraShakeClient.tick();
            OfficerReportOverlay.tick();
            CommandFeedOverlay.tick();
            ClientPendingOrders.tick();
            InputGate.suppressDisallowedKeyMappings();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onKey(InputEvent.Key event) {
        InputGate.suppressDisallowedKeyMappings();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onInteractionKeyMapping(InputEvent.InteractionKeyMappingTriggered event) {
        // Also block vanilla attack/use/pick actions when those mappings are rebound to
        // keyboard keys. Mouse-bound versions are already stopped by MouseButton.Pre.
        if (InputGate.isBlocking()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (RTSCameraController.handleMouseButton(
                event.getButton(),
                event.getAction(),
                event.getModifiers()
        )) {
            event.setCanceled(true);
            return;
        }
        if (InputGate.shouldBlockRawMouse()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (RTSCameraController.handleMouseScroll(event.getScrollDelta())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        if (RTSCameraController.isActive()) {
            RTSCameraController.stop("RTS Camera closed because the connection ended.");
        }
        RTSCommandFacade.clearPresentationCache();
        ClientPermissionState.reset();
        ClientCommanderState.reset();
        ClientBattleState.reset();
        ClientTactics.reset();
        ClientEnemyVisibilityState.clear();
        ClientMoraleItemState.clear();
        OfficerReportOverlay.reset();
        CommandFeedOverlay.reset();
        ClientPendingOrders.reset();
        ClientGroupSubtypes.reset();
        CavalryRumbleClient.reset();
        CavalryCameraShakeClient.reset();
        CinematicFieldCamera.reset();
        TacticalWorldRenderer.reset();
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        CavalryCameraShakeClient.apply(event);
    }


    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderVanillaOverlay(RenderGuiOverlayEvent.Pre event) {
        if (!RTSCameraController.isActive()) {
            return;
        }

        // Total War mode owns the normal gameplay HUD area. Keep chat, titles, subtitles,
        // scoreboards and debug/F3 available, but suppress the Minecraft combat/status HUD.
        String path = event.getOverlay().id().getPath();
        if (path.equals("hotbar")
                || path.equals("crosshair")
                || path.equals("player_health")
                || path.equals("armor_level")
                || path.equals("food_level")
                || path.equals("mount_health")
                || path.equals("air_level")
                || path.equals("jump_bar")
                || path.equals("experience_bar")
                || path.equals("item_name")) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderLevel(RenderLevelStageEvent event) {
        TacticalWorldRenderer.render(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        fadingRecruit = false;
        if (!RTSCameraController.isActive() || !(event.getEntity() instanceof AbstractRecruitEntity recruit)
                || recruit.getGroup() == null || net.minecraft.client.Minecraft.getInstance().player == null) return;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player.getUUID().equals(recruit.getOwnerUUID()) || player.isAlliedTo(recruit)) return;
        float alpha = ClientEnemyVisibilityState.alpha(recruit.getGroup());
        if (alpha <= 0.001F) {
            event.setCanceled(true);
        } else if (alpha < 0.999F) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, alpha);
            fadingRecruit = true;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        if (fadingRecruit) {
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            fadingRecruit = false;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderHud(RenderGuiEvent.Post event) {
        RTSCameraController.renderHud(event.getGuiGraphics());
        CommandFeedOverlay.render(event.getGuiGraphics());
        OfficerReportOverlay.render(event.getGuiGraphics());
    }

    /** Keep vanilla chat messages completely out of Commander's reserved lower HUD region. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onCustomizeChat(CustomizeGuiOverlayEvent.Chat event) {
        if (!RTSCameraController.isActive()) {
            return;
        }
        event.setPosY(event.getPosY() - CommanderOverlay.reservedChatPixels());
    }

    /** Move ChatScreen's text entry line above the Commander panel as well. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenInitPost(ScreenEvent.Init.Post event) {
        if (!RTSCameraController.isActive() || !(event.getScreen() instanceof ChatScreen)) {
            return;
        }
        int y = Math.max(4, event.getScreen().height - 12 - CommanderOverlay.reservedChatPixels());
        for (var listener : event.getListenersList()) {
            if (listener instanceof EditBox editBox) {
                editBox.setY(y);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (RTSCameraController.isActive() && event.getScreen() instanceof ChatScreen) {
            CommanderOverlay.renderOverChat(event.getGuiGraphics());
            OfficerReportOverlay.render(event.getGuiGraphics());
        }
    }
}
