package ee.lastpagans.recruitsrtscamera.female.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.talhanation.recruits.entities.AbstractRecruitEntity;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.RecruitVisualLayers;
import ee.lastpagans.recruitsrtscamera.female.FemaleRecruits;
import ee.lastpagans.recruitsrtscamera.female.RecruitBodyMath;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;

/**
 * Vanilla-renderer path: used whenever a recruit is not GPU-instanced (outlined, beyond crowd range,
 * crowd renderer off or stood down). The instanced path draws the same meshes in CrowdFigures.
 */
public final class RecruitFigureLayer extends RenderLayer<AbstractRecruitEntity, HumanoidModel<AbstractRecruitEntity>> {
    public RecruitFigureLayer(RenderLayerParent<AbstractRecruitEntity, HumanoidModel<AbstractRecruitEntity>> parent) {
        super(parent);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int light, AbstractRecruitEntity recruit,
                       float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks,
                       float netHeadYaw, float headPitch) {
        if (recruit.isInvisible()) return;
        ResourceLocation skin = getTextureLocation(recruit);
        if (!CrowdFigures.humanSkin(skin)) return;
        RecruitBodyMath.Profile profile = FemaleRecruits.profile(recruit);
        if (!profile.female()) return;
        FemaleRecruits.Chest chest = FemaleRecruits.chest(recruit.getItemBySlot(EquipmentSlot.CHEST));
        if (chest == FemaleRecruits.Chest.HIDDEN) return;
        int bucket = RecruitBodyMath.bucket(profile.bust());
        poseStack.pushPose();
        try {
            getParentModel().body.translateAndRotate(poseStack);
            if (chest == FemaleRecruits.Chest.BARE) {
                int overlay = LivingEntityRenderer.getOverlayCoords(recruit, 0.0F);
                RecruitFigureGeometry.Wedge part = RecruitFigureGeometry.wedge(bucket, ChestFace.SKIN, false);
                part.render(poseStack, buffers.getBuffer(RenderType.entityCutoutNoCull(skin)), light, overlay);
                for (RecruitVisualLayers.VisualLayer layer : RecruitVisualLayers.layers(recruit, skin)) {
                    part.render(poseStack, buffers.getBuffer(RenderType.entityCutoutNoCull(layer.texture())),
                            light, overlay);
                }
            } else {
                RecruitArmorLook.Look look = RecruitArmorLook.look(recruit, recruit.getItemBySlot(EquipmentSlot.CHEST));
                if (look == null) return;
                RecruitFigureGeometry.Wedge part = RecruitFigureGeometry.wedge(bucket, look.face(), true);
                int tint = look.tint();
                part.render(poseStack, buffers.getBuffer(RenderType.armorCutoutNoCull(look.texture())), light,
                        OverlayTexture.NO_OVERLAY, ((tint >> 16) & 255) / 255.0F, ((tint >> 8) & 255) / 255.0F,
                        (tint & 255) / 255.0F, 1.0F);
                if (look.overlay() != null) {
                    part.render(poseStack, buffers.getBuffer(RenderType.armorCutoutNoCull(look.overlay())), light,
                            OverlayTexture.NO_OVERLAY);
                }
            }
        } catch (RuntimeException unsupported) {
            // Unknown body material from an addon: stay flat rather than break the recruit's render.
        } finally {
            poseStack.popPose();
        }
    }
}
