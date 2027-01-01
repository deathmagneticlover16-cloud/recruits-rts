package ee.lastpagans.recruitsrtscamera.female.client;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.CaptureVertexConsumer;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.HumanoidMeshConverter;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.MeshCache;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.MeshData;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.MeshHandle;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.MeshKey;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.RecruitVisualLayers;
import ee.lastpagans.recruitsrtscamera.female.FemaleRecruits;
import ee.lastpagans.recruitsrtscamera.female.RecruitBodyMath;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;

import java.util.List;
import java.util.function.Consumer;

/**
 * GPU crowd path: adds the chest meshes to an instanced recruit. They are skinned to the body bone,
 * so they follow the body's pose, and share meshes per size bucket and texture, so a large army adds
 * only a handful of batches.
 */
public final class CrowdFigures {
    private CrowdFigures() { }

    public static boolean humanSkin(ResourceLocation skin) {
        return skin != null && skin.getPath().contains("/human/");
    }

    public static void add(LivingEntity entity, ResourceLocation skin, HumanoidModel<?> model,
                           List<RecruitVisualLayers.VisualLayer> visualLayers, MeshCache cache,
                           Consumer<MeshHandle> sink) {
        if (!humanSkin(skin)) return;
        RecruitBodyMath.Profile profile = FemaleRecruits.profile(entity);
        if (!profile.female()) return;
        FemaleRecruits.Chest chest = FemaleRecruits.chest(entity.getItemBySlot(EquipmentSlot.CHEST));
        if (chest == FemaleRecruits.Chest.HIDDEN) return;
        int bucket = RecruitBodyMath.bucket(profile.bust());
        if (chest == FemaleRecruits.Chest.BARE) {
            String geometry = RecruitFigureGeometry.geometryKey(bucket, ChestFace.SKIN, false) + ":" + model.getClass().getName();
            addMesh(cache, sink, geometry, skin, MeshKey.Kind.BODY, 0xFFFFFFFF, model, bucket, ChestFace.SKIN, false);
            for (RecruitVisualLayers.VisualLayer layer : visualLayers) {
                addMesh(cache, sink, geometry, layer.texture(), layer.kind(), 0xFFFFFFFF, model, bucket, ChestFace.SKIN, false);
            }
            return;
        }
        RecruitArmorLook.Look look = RecruitArmorLook.look(entity, entity.getItemBySlot(EquipmentSlot.CHEST));
        if (look == null) return;
        String geometry = RecruitFigureGeometry.geometryKey(bucket, look.face(), true) + ":" + model.getClass().getName();
        addMesh(cache, sink, geometry, look.texture(), MeshKey.Kind.ARMOR, look.tint(), model, bucket, look.face(), true);
        if (look.overlay() != null) {
            addMesh(cache, sink, geometry, look.overlay(), MeshKey.Kind.ARMOR_OVERLAY, 0xFFFFFFFF, model, bucket, look.face(), true);
        }
    }

    private static void addMesh(MeshCache cache, Consumer<MeshHandle> sink, String geometry, ResourceLocation texture,
                                MeshKey.Kind kind, int tint, HumanoidModel<?> model, int bucket, ChestFace face,
                                boolean armored) {
        MeshHandle handle = cache.attached(geometry, texture, kind, tint, () -> capture(model, bucket, face, armored));
        if (handle != null) sink.accept(handle);
    }

    /** Captures the geometry in the body's bind pose, exactly as the body mesh itself is captured. */
    private static MeshData capture(HumanoidModel<?> model, int bucket, ChestFace face, boolean armored) {
        MeshData.Builder builder = new MeshData.Builder();
        CaptureVertexConsumer consumer = new CaptureVertexConsumer(builder);
        PartPose bind = model.body.getInitialPose();
        consumer.bone(HumanoidMeshConverter.BODY);
        consumer.pivot(bind.x / 16.0F, bind.y / 16.0F, bind.z / 16.0F);
        PoseStack pose = new PoseStack();
        pose.translate(bind.x / 16.0F, bind.y / 16.0F, bind.z / 16.0F);
        RecruitFigureGeometry.wedge(bucket, face, armored).render(pose, consumer, 0x00F000F0, OverlayTexture.NO_OVERLAY);
        return builder.buildQuads();
    }
}
