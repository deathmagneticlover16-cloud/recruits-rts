package ee.lastpagans.recruitsrtscamera.crowd.client.mesh;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.DefaultedVertexConsumer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.Map;

public final class ItemMeshConverter {
    private static final int MAX_CAPTURED_VERTICES = 32_768;
    private static final VertexConsumer DISCARD = new DiscardingVertexConsumer();

    private ItemMeshConverter() {}

    /**
     * Captures the item's base geometry split by the texture each draw call binds, in first-drawn
     * order. Throws when a base draw call binds no single texture or is not quad geometry, so the
     * caller keeps vanilla rendering instead of drawing it against the wrong sheet.
     */
    public static Map<ResourceLocation, MeshData> convertBaseByTexture(LivingEntity entity, ItemStack stack,
                                                                       boolean leftHand, ModelPart arm) {
        PartPose bind = arm.getInitialPose();
        int bone = leftHand ? HumanoidMeshConverter.LEFT_ITEM : HumanoidMeshConverter.RIGHT_ITEM;
        Map<ResourceLocation, MeshData.Builder> builders = new LinkedHashMap<>();
        Map<ResourceLocation, CaptureVertexConsumer> consumers = new LinkedHashMap<>();
        MultiBufferSource buffers = renderType -> {
            if (isCruorPass(renderType) || isBetsyRossPaintingPass(renderType, null)) return DISCARD;
            if (renderType.mode() != VertexFormat.Mode.QUADS) {
                throw new IllegalStateException("Held item draws non-quad geometry (" + renderType.mode()
                        + "); keeping the vanilla renderer");
            }
            String name = RenderTypeTextures.texture(renderType.toString());
            if (name == null) {
                throw new IllegalStateException("Held item render type binds no single texture: " + renderType);
            }
            ResourceLocation texture = new ResourceLocation(name);
            return consumers.computeIfAbsent(texture, key -> {
                MeshData.Builder builder = new MeshData.Builder();
                builders.put(key, builder);
                CaptureVertexConsumer consumer = new CaptureVertexConsumer(builder);
                consumer.bone(bone);
                consumer.pivot(bind.x / 16.0F, bind.y / 16.0F, bind.z / 16.0F);
                return consumer;
            });
        };
        render(entity, stack, leftHand, bind, buffers);
        Map<ResourceLocation, MeshData> result = new LinkedHashMap<>();
        int total = 0;
        for (Map.Entry<ResourceLocation, MeshData.Builder> entry : builders.entrySet()) {
            MeshData data = entry.getValue().buildQuads();
            total += data.vertexCount();
            if (!data.isEmpty()) result.put(entry.getKey(), data);
        }
        if (total > MAX_CAPTURED_VERTICES) {
            throw new IllegalStateException("Item capture exceeded the geometry safety limit: " + total);
        }
        return result;
    }

    public static MeshData convertCruor(LivingEntity entity, ItemStack stack, boolean leftHand, ModelPart arm) {
        return convert(entity, stack, leftHand, arm, CapturePass.CRUOR, null);
    }

    public static MeshData convertBetsyRossPainting(LivingEntity entity, ItemStack stack, boolean leftHand,
                                                     ModelPart arm, ResourceLocation texture) {
        return convert(entity, stack, leftHand, arm, CapturePass.BETSY_ROSS_PAINTING, texture);
    }

    private static MeshData convert(LivingEntity entity, ItemStack stack, boolean leftHand, ModelPart arm,
                                    CapturePass pass, ResourceLocation texture) {
        MeshData.Builder builder = new MeshData.Builder();
        CaptureVertexConsumer consumer = new CaptureVertexConsumer(builder);
        PartPose bind = arm.getInitialPose();
        consumer.bone(leftHand ? HumanoidMeshConverter.LEFT_ITEM : HumanoidMeshConverter.RIGHT_ITEM);
        consumer.pivot(bind.x / 16.0F, bind.y / 16.0F, bind.z / 16.0F);
        MultiBufferSource buffers = renderType -> {
            boolean cruor = isCruorPass(renderType);
            boolean painting = isBetsyRossPaintingPass(renderType, texture);
            boolean capture = switch (pass) {
                case BASE -> !cruor && !painting;
                case CRUOR -> cruor;
                case BETSY_ROSS_PAINTING -> painting;
            };
            return capture ? consumer : DISCARD;
        };
        render(entity, stack, leftHand, bind, buffers);
        MeshData data = builder.buildQuads();
        if (data.vertexCount() > MAX_CAPTURED_VERTICES) {
            throw new IllegalStateException("Item capture exceeded the geometry safety limit: " + data.vertexCount());
        }
        return data;
    }

    private static void render(LivingEntity entity, ItemStack stack, boolean leftHand, PartPose bind,
                               MultiBufferSource buffers) {
        PoseStack pose = new PoseStack();
        pose.translate(bind.x / 16.0F, bind.y / 16.0F, bind.z / 16.0F);
        pose.mulPose(Axis.XP.rotationDegrees(-90.0F));
        pose.mulPose(Axis.YP.rotationDegrees(180.0F));
        pose.translate((leftHand ? -1.0F : 1.0F) / 16.0F, 0.125F, -0.625F);
        Minecraft.getInstance().getItemRenderer().renderStatic(
                entity, stack,
                leftHand ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND,
                leftHand, pose, buffers, entity.level(), 0x00F000F0, OverlayTexture.NO_OVERLAY, entity.getId());
    }

    private static boolean isCruorPass(RenderType renderType) {
        String name = renderType.toString().toLowerCase(java.util.Locale.ROOT);
        return name.contains("cruor_gear") || name.contains("cruor_wound")
                || name.contains("cruor_armour_wound") || name.contains("cruor_layer_wound");
    }

    private static boolean isBetsyRossPaintingPass(RenderType renderType, ResourceLocation texture) {
        String name = renderType.toString().toLowerCase(java.util.Locale.ROOT);
        // Dynamic registrations use minecraft:dynamic/immersive_painting/* while the loading
        // placeholder uses immersive_paintings:textures/*. Both must stay off the block atlas.
        if (!name.contains("immersive_painting")) return false;
        return texture == null || name.contains(texture.toString().toLowerCase(java.util.Locale.ROOT));
    }

    private enum CapturePass { BASE, CRUOR, BETSY_ROSS_PAINTING }

    private static final class DiscardingVertexConsumer extends DefaultedVertexConsumer {
        @Override public VertexConsumer vertex(double x, double y, double z) { return this; }
        @Override public VertexConsumer color(int red, int green, int blue, int alpha) { return this; }
        @Override public VertexConsumer uv(float u, float v) { return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { return this; }
        @Override public VertexConsumer uv2(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
        @Override public void endVertex() { }
    }
}
