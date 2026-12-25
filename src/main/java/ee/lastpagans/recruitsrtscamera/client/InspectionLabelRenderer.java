package ee.lastpagans.recruitsrtscamera.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.RecruitsRTSCameraMod;
import ee.lastpagans.recruitsrtscamera.regiment.InspectionPolicy;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Small camera-facing labels above inspected recruits: an icon and a short value, in the same
 * diagnostic colour as the recruit's vanilla outline. The outline itself is Minecraft's own
 * entity-outline pass (see {@link RTSOutlineRegistry}); this class only draws the supplementary
 * labels, through the vanilla buffer source, so render state is restored by the batch.
 */
public final class InspectionLabelRenderer {
    private static final Minecraft MC = Minecraft.getInstance();
    private static final ResourceLocation BREAD = new ResourceLocation("minecraft", "textures/item/bread.png");
    private static final ResourceLocation EXPERIENCE = new ResourceLocation("minecraft", "textures/item/experience_bottle.png");
    private static final ResourceLocation ARROW = new ResourceLocation("minecraft", "textures/item/arrow.png");
    private static final ResourceLocation EXHAUSTION = new ResourceLocation("minecraft", "textures/mob_effect/slowness.png");
    private static final ResourceLocation WEIGHT = icon("weight");
    private static final ResourceLocation MORALE = icon("morale");
    private static final ResourceLocation SHIELD = icon("shield");
    private static final ResourceLocation FORMATION = icon("formation");
    /** Labels are culled beyond this distance; the outline remains visible regardless. */
    private static final double MAX_DISTANCE = 192.0D;
    /** Upper bound on labels drawn per frame (well above a 300+ man formation). */
    private static final int MAX_LABELS = 1024;
    private static final int ICON = 9;
    private static final int LIGHT = LightTexture.FULL_BRIGHT;

    private InspectionLabelRenderer() { }

    private static ResourceLocation icon(String name) {
        return new ResourceLocation(RecruitsRTSCameraMod.MOD_ID, "textures/gui/inspection/" + name + ".png");
    }

    static ResourceLocation iconFor(InspectionPolicy.Field field) {
        if (field == null) return null;
        return switch (field) {
            case FOOD -> BREAD;
            case EXPERIENCE -> EXPERIENCE;
            case AMMUNITION -> ARROW;
            case EXHAUSTION -> EXHAUSTION;
            case ENCUMBRANCE -> WEIGHT;
            case MORALE -> MORALE;
            case PROTECTION -> SHIELD;
            case COHESION -> FORMATION;
            case OFFICER -> null;
        };
    }

    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || MC.level == null || MC.font == null) return;
        List<RegimentInspectionState.Labelled> labels = RegimentInspectionState.labels();
        InspectionPolicy.Field field = RegimentInspectionState.field();
        if (labels.isEmpty() || field == null) return;
        Camera camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        float partial = event.getPartialTick();
        ResourceLocation icon = iconFor(field);
        PoseStack pose = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = MC.renderBuffers().bufferSource();
        Font font = MC.font;
        List<Placed> placed = new java.util.ArrayList<>(Math.min(labels.size(), MAX_LABELS));
        for (RegimentInspectionState.Labelled label : labels) {
            if (placed.size() >= MAX_LABELS) break;
            AbstractRecruitEntity recruit = label.recruit();
            if (recruit == null || recruit.isRemoved() || !recruit.isAlive() || recruit.level() != MC.level) continue;
            // Interpolated like the entity renderer, so the label stays on the moving model.
            double x = Mth.lerp(partial, recruit.xo, recruit.getX());
            double y = Mth.lerp(partial, recruit.yo, recruit.getY()) + recruit.getBbHeight() + 0.45D;
            double z = Mth.lerp(partial, recruit.zo, recruit.getZ());
            double distance = Math.sqrt(cameraPos.distanceToSqr(x, y, z));
            if (distance > MAX_DISTANCE) continue;
            if (event.getFrustum() != null && !event.getFrustum().isVisible(recruit.getBoundingBox().inflate(1.0D))) continue;
            // Constant on-screen size between ~9 and ~70 blocks, then shrinking gently.
            float scale = 0.025F * (float) Mth.clamp(distance / 9.0D, 1.0D, 7.5D);
            boolean officer = label.status() == InspectionPolicy.Status.OFFICER;
            String text = label.text() == null ? "" : label.text();
            boolean withIcon = icon != null && !officer;
            int width = (withIcon ? ICON + 2 : 0) + font.width(text);
            pose.pushPose();
            pose.translate(x - cameraPos.x, y - cameraPos.y, z - cameraPos.z);
            pose.mulPose(camera.rotation());
            pose.scale(-scale, -scale, scale);
            placed.add(new Placed(new Matrix4f(pose.last().pose()), 0xFF000000 | RegimentInspectionState.colour(label.status()),
                    text, withIcon, -width / 2, width));
            pose.popPose();
        }
        if (placed.isEmpty()) return;
        // Three batched passes: plates, icons, text. Each pass is one draw per render type.
        VertexConsumer plate = buffers.getBuffer(RenderType.textBackgroundSeeThrough());
        for (Placed p : placed) {
            quad(plate, p.matrix, p.left - 3, -2, p.left + p.width + 3, ICON + 1, p.colour, 0.02F);
            quad(plate, p.matrix, p.left - 2, -1, p.left + p.width + 2, ICON, 0xD0101010, 0.01F);
        }
        buffers.endBatch(RenderType.textBackgroundSeeThrough());
        if (icon != null) {
            RenderType iconType = RenderType.textSeeThrough(icon);
            VertexConsumer sprite = buffers.getBuffer(iconType);
            for (Placed p : placed) if (p.withIcon) texturedQuad(sprite, p.matrix, p.left, -1, p.left + ICON, ICON - 1);
            buffers.endBatch(iconType);
        }
        for (Placed p : placed) {
            font.drawInBatch(p.text, p.left + (p.withIcon ? ICON + 2 : 0), 0, p.colour, false, p.matrix, buffers,
                    Font.DisplayMode.SEE_THROUGH, 0, LIGHT);
        }
        buffers.endBatch();
    }

    private record Placed(Matrix4f matrix, int colour, String text, boolean withIcon, int left, int width) { }

    private static void quad(VertexConsumer buffer, Matrix4f matrix, float x1, float y1, float x2, float y2, int argb, float depth) {
        buffer.vertex(matrix, x1, y1, depth).color(argb).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x1, y2, depth).color(argb).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x2, y2, depth).color(argb).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x2, y1, depth).color(argb).uv2(LIGHT).endVertex();
    }

    private static void texturedQuad(VertexConsumer buffer, Matrix4f matrix, float x1, float y1, float x2, float y2) {
        buffer.vertex(matrix, x1, y1, 0.0F).color(255, 255, 255, 255).uv(0.0F, 0.0F).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x1, y2, 0.0F).color(255, 255, 255, 255).uv(0.0F, 1.0F).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x2, y2, 0.0F).color(255, 255, 255, 255).uv(1.0F, 1.0F).uv2(LIGHT).endVertex();
        buffer.vertex(matrix, x2, y1, 0.0F).color(255, 255, 255, 255).uv(1.0F, 0.0F).uv2(LIGHT).endVertex();
    }
}
