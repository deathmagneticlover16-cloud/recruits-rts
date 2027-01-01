package ee.lastpagans.recruitsrtscamera.crowd.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.math.Axis;
import ee.lastpagans.recruitsrtscamera.crowd.CrowdRendering;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.BetterCombatCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.CruorBodyCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.DistantHorizonsCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.EmbeddiumCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.IcysHorsesCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.compat.ShaderPackCompat;
import ee.lastpagans.recruitsrtscamera.crowd.client.gpu.CrowdShader;
import ee.lastpagans.recruitsrtscamera.crowd.client.gpu.CrowdPoseBuffer;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.MeshCache;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.MeshHandle;
import ee.lastpagans.recruitsrtscamera.crowd.client.mesh.HorseModelAdapter;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.InstanceData;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.HumanoidPoseEvaluator;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.MeshKey;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.PoseData;
import ee.lastpagans.recruitsrtscamera.crowd.client.scene.RecruitVisualLayers;
import ee.lastpagans.recruitsrtscamera.crowd.config.CrowdRendererConfig;
import ee.lastpagans.recruitsrtscamera.crowd.runtime.RecruitIntrospector;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE1;
import static org.lwjgl.opengl.GL13C.GL_TEXTURE2;
import static org.lwjgl.opengl.GL13C.GL_ACTIVE_TEXTURE;
import static org.lwjgl.opengl.GL13C.glActiveTexture;
import static org.lwjgl.opengl.GL14C.GL_BLEND_DST_ALPHA;
import static org.lwjgl.opengl.GL14C.GL_BLEND_DST_RGB;
import static org.lwjgl.opengl.GL14C.GL_BLEND_SRC_ALPHA;
import static org.lwjgl.opengl.GL14C.GL_BLEND_SRC_RGB;
import static org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER;
import static org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER_BINDING;
import static org.lwjgl.opengl.GL15C.glBindBuffer;
import static org.lwjgl.opengl.GL20C.GL_CURRENT_PROGRAM;
import static org.lwjgl.opengl.GL20C.glUseProgram;
import static org.lwjgl.opengl.GL30C.GL_VERTEX_ARRAY_BINDING;
import static org.lwjgl.opengl.GL30C.glBindVertexArray;
import static org.lwjgl.opengl.GL31C.GL_TEXTURE_BINDING_BUFFER;
import static org.lwjgl.opengl.GL31C.GL_TEXTURE_BUFFER;

public final class CrowdRenderer {
    private static final CrowdRenderer INSTANCE = new CrowdRenderer();

    private final Map<MeshKey, Batch> batches = new LinkedHashMap<>();
    private final Set<Integer> submittedEntities = new HashSet<>();
    private final Set<Integer> fallbackEntities = new HashSet<>();
    private final Set<String> warnedConversions = new HashSet<>();
    private final List<PoseData> poses = new ArrayList<>();
    private final Map<LivingEntity, CachedPose> poseCache = new WeakHashMap<>();
    private final Map<LivingEntity, Boolean> geometryDetail = new WeakHashMap<>();
    private final List<Nameplate> nameplates = new ArrayList<>();
    private final List<CruorWound> cruorWounds = new ArrayList<>();
    private MeshCache cache;
    private CrowdShader shader;
    private CrowdPoseBuffer poseBuffer;
    private boolean failed;
    private boolean worldEntityPass;
    private FrameContext shaderFrame;

    public static CrowdRenderer get() { return INSTANCE; }

    public boolean acceptsWorldSubmission() { return worldEntityPass; }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public boolean submit(LivingEntity entity, LivingEntityRenderer renderer, float partialTick, int packedLight) {
        if (!CrowdRendering.active() || !CrowdRendererConfig.enabled.get() || failed) return false;
        // Oculus renders living entities in more than one world/shadow pass. Once an entity is in
        // this frame's GPU batch, every repeated source-renderer pass must remain cancelled.
        if (submittedEntities.contains(entity.getId())) return true;
        if (fallbackEntities.contains(entity.getId())) return false;
        // Outlined entities keep the vanilla renderer so Minecraft's outline pass can draw them. This asks
        // Minecraft's own decision (shouldEntityAppearGlowing), which also covers RTS selection and
        // inspection outlines; the old isCurrentlyGlowing() check missed those, so selected regiments lost
        // their outline while instanced. Not cached in fallbackEntities: deselecting returns them to the GPU.
        if (entity.isInvisible() || Minecraft.getInstance().shouldEntityAppearGlowing(entity)) return false;
        if (submittedEntities.size() >= CrowdRendererConfig.maximumInstances.get()) return false;
        if (ee.lastpagans.recruitsrtscamera.crowd.client.compat.AnimatedItemCompat.requiresVanilla(entity)) return false;
        Minecraft minecraft = Minecraft.getInstance();
        double distanceSquared = minecraft.gameRenderer.getMainCamera().getPosition().distanceToSqr(entity.position());
        double renderDistance = DistantHorizonsCompat.renderDistance(CrowdRendererConfig.renderDistance.get());
        if (distanceSquared > renderDistance * renderDistance) return false;
        Object sourceModel = renderer.getModel();
        if (IcysHorsesCompat.isMountedRecruitHorse(entity) && HorseModelAdapter.supports(sourceModel)) {
            if (!CrowdRendererConfig.gpuAnimation.get()) return false;
            if (!initialize()) return false;
            return submitHorse(entity, renderer, sourceModel, partialTick, packedLight, distanceSquared);
        }
        if (!(sourceModel instanceof HumanoidModel<?> model)) {
            fallbackEntities.add(entity.getId());
            return false;
        }
        if (!initialize()) return false;

        try {
            ResourceLocation texture = renderer.getTextureLocation(entity);
            float modelScale = RecruitVisualLayers.modelScale(texture);
            boolean fullDetail = fullGeometry(entity, distanceSquared);
            double cruorDistance = CrowdRendererConfig.cruorStainDistance.get();
            boolean cruorDetail = distanceSquared <= cruorDistance * cruorDistance;
            MeshHandle body = cache.body(model, texture, fullDetail);
            if (body == null) return false;
            int poseIndex = CrowdRendererConfig.gpuAnimation.get()
                    ? poseIndex((HumanoidModel<LivingEntity>) model, entity, partialTick) : -1;
            InstanceData instance = InstanceData.from(entity, partialTick, packedLight, poseIndex, modelScale);
            add(body, instance.tinted(body.tint()));
            List<RecruitVisualLayers.VisualLayer> visualLayers = RecruitVisualLayers.layers(entity, texture);
            for (RecruitVisualLayers.VisualLayer visualLayer : visualLayers) {
                MeshHandle layer = cache.bodyLayer(model, visualLayer.texture(), visualLayer.kind(), fullDetail);
                if (layer == null) throw new IllegalStateException("Recruits visual layer produced no geometry: "
                        + visualLayer.texture());
                add(layer, instance.tinted(layer.tint()));
            }
            // RTS: female recruit figures (Wildfire's Female Gender Mod support), skinned to the body bone.
            ee.lastpagans.recruitsrtscamera.female.client.CrowdFigures.add(entity, texture, model, visualLayers, cache,
                    handle -> add(handle, instance.tinted(handle.tint())));
            for (MeshHandle equipment : cache.equipment(entity, renderer, model, fullDetail, cruorDetail)) {
                add(equipment, instance.tinted(equipment.tint()));
            }
            if (cruorDetail) {
                Object woundLayer = CruorBodyCompat.woundLayer(renderer, entity);
                if (woundLayer != null) {
                    cruorWounds.add(new CruorWound(entity, (HumanoidModel<LivingEntity>) model,
                            woundLayer, partialTick, packedLight, instance,
                            visualLayers.stream().map(RecruitVisualLayers.VisualLayer::texture).toList()));
                }
            }
            queueNameplate(entity, partialTick, packedLight, distanceSquared);
            submittedEntities.add(entity.getId());
            return true;
        } catch (Throwable conversionFailure) {
            String key = entity.getType().toString() + ":" + conversionFailure.getMessage();
            if (warnedConversions.add(key)) {
                CrowdRendering.LOGGER.warn("Crowd conversion failed; preserving vanilla rendering for {}",
                        entity.getType(), conversionFailure);
            }
            removeEntity(entity.getId());
            fallbackEntities.add(entity.getId());
            return false;
        }
    }

    private boolean submitHorse(LivingEntity horse, LivingEntityRenderer<?, ?> renderer, Object model,
                                float partialTick, int packedLight, double distanceSquared) {
        try {
            @SuppressWarnings("unchecked") LivingEntityRenderer<LivingEntity, ?> typedRenderer =
                    (LivingEntityRenderer<LivingEntity, ?>) renderer;
            ResourceLocation texture = typedRenderer.getTextureLocation(horse);
            boolean fullDetail = fullGeometry(horse, distanceSquared);
            MeshHandle body = cache.horse(model, texture, 0xFFFFFFFF, MeshKey.Kind.HORSE_BODY, fullDetail);
            if (body == null) return false;
            int poseIndex = poses.size();
            poses.add(HorseModelAdapter.evaluate(model, horse, partialTick));
            InstanceData instance = InstanceData.from(horse, partialTick, packedLight, poseIndex, 1.0F);
            add(body, instance);
            for (IcysHorsesCompat.Tack tack : IcysHorsesCompat.tacks(renderer, horse)) {
                MeshHandle handle = cache.horse(tack.model(), tack.texture(), tack.tint(),
                        MeshKey.Kind.HORSE_TACK, fullDetail);
                if (handle == null) throw new IllegalStateException("Icy horse tack produced no geometry");
                add(handle, instance.tinted(handle.tint()));
            }
            submittedEntities.add(horse.getId());
            return true;
        } catch (Throwable conversionFailure) {
            String key = horse.getType() + ":" + conversionFailure.getMessage();
            if (warnedConversions.add(key)) {
                CrowdRendering.LOGGER.warn("Mounted Icy horse conversion failed; preserving vanilla rendering for {}",
                        horse.getType(), conversionFailure);
            }
            removeEntity(horse.getId());
            fallbackEntities.add(horse.getId());
            return false;
        }
    }

    public void render(RenderLevelStageEvent event) {
        RenderLevelStageEvent.Stage stage = event.getStage();
        if (stage == RenderLevelStageEvent.Stage.AFTER_SKY) {
            worldEntityPass = true;
            return;
        }
        if (stage != RenderLevelStageEvent.Stage.AFTER_ENTITIES
                && stage != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            // Standard world entity traversal is complete. Do not let later stage renderers or
            // screen previews enter this frame's crowd batch.
            worldEntityPass = false;
            submitDistantRecruits(event);
        }
        boolean shaderPack = ShaderPackCompat.isShaderPackActive();
        if (shaderPack) {
            if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES && !batches.isEmpty() && !failed) {
                // AFTER_LEVEL's event PoseStack is not the live entity view on every Forge/Oculus
                // combination. Preserve the matrices while the entity stage is still active.
                shaderFrame = FrameContext.capture(event);
            }
            if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL && !batches.isEmpty() && !failed) {
                // Oculus finalizes its level pipeline from LevelRenderer's RETURN injection.
                // Forge posts AFTER_LEVEL only after that method has returned, so this is already
                // post-composite and still precedes hand/HUD rendering with world depth intact.
                FrameContext frame = shaderFrame;
                if (frame != null) renderFrame(frame, true);
            }
            if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
                shaderFrame = null;
                // Never let a frame whose matrices were unavailable leak instances or pose
                // indices into the next frame.
                if (!batches.isEmpty()) clearFrame();
            }
            return;
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_ENTITIES && !batches.isEmpty() && !failed) {
            renderFrame(FrameContext.capture(event), false);
        }
        if (stage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            shaderFrame = null;
            if (!batches.isEmpty()) clearFrame();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void submitDistantRecruits(RenderLevelStageEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || failed || !CrowdRendering.active() || !CrowdRendererConfig.enabled.get()) return;
        Vec3 camera = event.getCamera().getPosition();
        double embeddiumDistance = minecraft.options.getEffectiveRenderDistance() * 16.0D;
        double embeddiumDistanceSquared = embeddiumDistance * embeddiumDistance;
        for (Entity candidate : minecraft.level.entitiesForRendering()) {
            if (!(candidate instanceof LivingEntity entity) || submittedEntities.contains(entity.getId())
                    || fallbackEntities.contains(entity.getId())) continue;
            if (!RecruitIntrospector.isRecruit(entity) && !IcysHorsesCompat.isMountedRecruitHorse(entity)) continue;
            if (!event.getFrustum().isVisible(entity.getBoundingBoxForCulling())) continue;
            // Embeddium has no render-section visibility outside its own chunk radius. Reuse its
            // occlusion result only where that result is defined; DH depth handles the far field.
            if (camera.distanceToSqr(entity.position()) <= embeddiumDistanceSquared
                    && !EmbeddiumCompat.isVisible(entity)) continue;
            EntityRenderer renderer = minecraft.getEntityRenderDispatcher().getRenderer(entity);
            if (!(renderer instanceof LivingEntityRenderer livingRenderer)) continue;
            int packedLight = renderer.getPackedLightCoords(entity, event.getPartialTick());
            submit(entity, livingRenderer, event.getPartialTick(), packedLight);
        }
    }

    private void renderFrame(FrameContext frame, boolean bindMainTarget) {
        boolean lightLayerEnabled = false;
        GpuState state = null;
        try {
            // Forge stage renderers, including Corpsebound, may still have vertices queued in the
            // shared BufferSource. Flush them before raw GL changes VAOs, programs and textures.
            Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
            state = GpuState.capture();
            // Oculus' final pass leaves the completed scene in Minecraft's main target. Rebind it
            // explicitly because a shader pack is free to leave another framebuffer active.
            if (bindMainTarget) Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
            Vec3 camera = frame.camera();

            glActiveTexture(GL_TEXTURE1);
            poseBuffer.upload(poses);
            poseBuffer.bind();

            RenderSystem.enableDepthTest();
            // Body cloth, biome skins, armor dye overlays and Epic Knights decorations are
            // intentionally coplanar source-renderer layers. Minecraft renders those with
            // LEQUAL; inheriting LESS from an Oculus pass rejects every layer after the first.
            RenderSystem.depthFunc(GL_LEQUAL);
            RenderSystem.depthMask(true);
            RenderSystem.enableCull();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            shader.uniforms(frame.projection(), frame.view(), camera.x, camera.y, camera.z,
                    CrowdRendererConfig.gpuAnimation.get(), poses.size());

            // Packed sky light is deliberately still 15 outdoors at midnight. Minecraft applies
            // day/night, weather, dimension ambient light and gamma through this live 16x16
            // lightmap; reducing the packed values to max(block, sky) made crowds full-bright.
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.gameRenderer.lightTexture().turnOnLightLayer();
            lightLayerEnabled = true;
            glActiveTexture(GL_TEXTURE2);
            glBindTexture(GL_TEXTURE_2D, RenderSystem.getShaderTexture(2));
            glActiveTexture(GL_TEXTURE0);
            List<Batch> orderedBatches = new ArrayList<>(batches.values());
            orderedBatches.sort(Comparator.comparingInt(
                    batch -> batch.handle.key().kind().renderOrder()));
            for (Batch batch : orderedBatches) {
                if (batch.instances.isEmpty()) continue;
                if (batch.handle.cull()) RenderSystem.enableCull(); else RenderSystem.disableCull();
                batch.handle.mesh().upload(batch.instances);
                int texture = Minecraft.getInstance().getTextureManager().getTexture(batch.handle.texture()).getId();
                glBindTexture(GL_TEXTURE_2D, texture);
                batch.handle.mesh().draw(batch.instances.size());
            }
            cache.trim(batches.keySet());
            state.restoreBindings();
            renderCompatibilityLayers(frame, bindMainTarget);
        } catch (Throwable renderFailure) {
            failed = true;
            CrowdRendering.LOGGER.error("Disabling Recruits crowd renderer after GPU failure", renderFailure);
        } finally {
            if (lightLayerEnabled) {
                Minecraft.getInstance().gameRenderer.lightTexture().turnOffLightLayer();
                glActiveTexture(GL_TEXTURE2);
                glBindTexture(GL_TEXTURE_2D, 0);
            }
            if (state != null) state.restore();
            clearFrame();
        }
    }

    public void reload() {
        Runnable close = () -> {
            batches.clear();
            submittedEntities.clear();
            fallbackEntities.clear();
            poses.clear();
            poseCache.clear();
            geometryDetail.clear();
            nameplates.clear();
            cruorWounds.clear();
            CruorBodyCompat.clear();
            if (cache != null) cache.close();
            if (shader != null) shader.close();
            if (poseBuffer != null) poseBuffer.close();
            cache = null;
            shader = null;
            poseBuffer = null;
            failed = false;
            worldEntityPass = false;
            shaderFrame = null;
        };
        if (RenderSystem.isOnRenderThread()) close.run(); else RenderSystem.recordRenderCall(close::run);
    }

    private boolean initialize() {
        if (shader != null && cache != null && poseBuffer != null) return true;
        try {
            shader = new CrowdShader();
            cache = new MeshCache();
            poseBuffer = new CrowdPoseBuffer();
            return true;
        } catch (Throwable initializationFailure) {
            if (poseBuffer != null) poseBuffer.close();
            if (cache != null) cache.close();
            if (shader != null) shader.close();
            poseBuffer = null;
            cache = null;
            shader = null;
            failed = true;
            CrowdRendering.LOGGER.error("Crowd renderer initialization failed", initializationFailure);
            return false;
        }
    }

    private void add(MeshHandle handle, InstanceData instance) {
        batches.computeIfAbsent(handle.key(), ignored -> new Batch(handle)).instances.add(instance);
    }

    private void clearFrame() {
        batches.clear();
        submittedEntities.clear();
        fallbackEntities.clear();
        poses.clear();
        nameplates.clear();
        cruorWounds.clear();
    }

    private boolean fullGeometry(LivingEntity entity, double distanceSquared) {
        double boundary = CrowdRendererConfig.geometryLodDistance.get();
        Boolean previous = geometryDetail.get(entity);
        if (previous != null) {
            // A small dead band keeps a moving entity/camera from alternating mesh sets every
            // frame at the LOD boundary. The native pose remains unchanged on both sides.
            boundary += previous ? 4.0D : -4.0D;
            boundary = Math.max(0.0D, boundary);
        }
        boolean fullDetail = distanceSquared <= boundary * boundary;
        geometryDetail.put(entity, fullDetail);
        return fullDetail;
    }

    private int poseIndex(HumanoidModel<LivingEntity> model, LivingEntity entity, float partialTick) {
        CachedPose cached = poseCache.computeIfAbsent(entity, ignored -> new CachedPose());
        PoseData pose = cached.sample(model, entity, partialTick);
        int index = poses.size();
        poses.add(pose);
        return index;
    }

    private void removeEntity(int entityId) {
        batches.values().forEach(batch -> batch.instances.removeIf(instance -> instance.entityId() == entityId));
        cruorWounds.removeIf(wound -> wound.entity().getId() == entityId);
        submittedEntities.remove(entityId);
    }

    private void queueNameplate(LivingEntity entity, float partialTick, int packedLight, double distanceSquared) {
        if (!RecruitIntrospector.isRecruit(entity)) return;
        double range = entity.isDiscrete() ? 32.0D : 64.0D;
        if (Minecraft.getInstance().crosshairPickEntity != entity || distanceSquared > range * range) return;
        nameplates.add(new Nameplate(entity.getDisplayName(),
                net.minecraft.util.Mth.lerp(partialTick, entity.xOld, entity.getX()),
                net.minecraft.util.Mth.lerp(partialTick, entity.yOld, entity.getY()) + entity.getBbHeight() + 0.5D,
                net.minecraft.util.Mth.lerp(partialTick, entity.zOld, entity.getZ()),
                entity.isDiscrete(), packedLight));
    }

    private void renderNameplates(FrameContext frame) {
        if (nameplates.isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        PoseStack pose = new PoseStack();
        pose.mulPoseMatrix(new Matrix4f(frame.view()));
        Vec3 camera = frame.camera();
        for (Nameplate label : nameplates) {
            pose.pushPose();
            pose.translate(label.x - camera.x, label.y - camera.y, label.z - camera.z);
            pose.mulPose(minecraft.getEntityRenderDispatcher().cameraOrientation());
            pose.scale(-0.025F, -0.025F, 0.025F);
            float x = -font.width(label.text) / 2.0F;
            int background = (int) (minecraft.options.getBackgroundOpacity(0.25F) * 255.0F) << 24;
            Font.DisplayMode firstPass = label.discrete ? Font.DisplayMode.NORMAL : Font.DisplayMode.SEE_THROUGH;
            font.drawInBatch(label.text, x, 0.0F, 0x20FFFFFF, false, pose.last().pose(),
                    buffers, firstPass, background, label.packedLight);
            if (!label.discrete) {
                font.drawInBatch(label.text, x, 0.0F, 0xFFFFFFFF, false, pose.last().pose(),
                        buffers, Font.DisplayMode.NORMAL, 0, label.packedLight);
            }
            pose.popPose();
        }
        buffers.endBatch();
    }

    private void renderCruorWounds(FrameContext frame) {
        if (cruorWounds.isEmpty()) return;
        Minecraft minecraft = Minecraft.getInstance();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        Vec3 camera = frame.camera();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL_LEQUAL);
        for (CruorWound wound : cruorWounds) {
            try {
                // Recreate the same native humanoid pose used by this recruit's GPU matrices.
                // Cruor then owns wound placement, stacked-UV remapping, drying and texture upload.
                HumanoidPoseEvaluator.evaluate(wound.model(), wound.entity(), wound.partialTick());
                InstanceData instance = wound.instance();
                PoseStack pose = new PoseStack();
                pose.mulPoseMatrix(new Matrix4f(frame.view()));
                pose.translate(instance.x() - camera.x, instance.y() - camera.y,
                        instance.z() - camera.z);
                pose.mulPose(Axis.YP.rotation(instance.mountYaw()));
                pose.mulPose(Axis.XP.rotation(-instance.mountPitch()));
                pose.mulPose(Axis.ZP.rotation(instance.mountRoll()));
                pose.mulPose(Axis.YP.rotation(-instance.mountYaw()));
                pose.translate(0.0F, instance.mountAnchor(), 0.0F);
                pose.mulPose(Axis.YP.rotation(instance.yawRadians()));
                pose.scale(-instance.scale(), -instance.scale(), instance.scale());
                pose.translate(0.0F, -1.5F, 0.0F);
                for (ResourceLocation layerTexture : wound.materialLayers()) {
                    CruorBodyCompat.registerLayer(wound.model(), layerTexture, pose, buffers,
                            wound.entity(), wound.packedLight());
                }
                CruorBodyCompat.render(wound.layer(), pose, buffers, wound.packedLight(),
                        wound.entity(), wound.partialTick());
            } catch (Throwable failure) {
                String key = "cruor-body:" + wound.entity().getType();
                if (warnedConversions.add(key)) {
                    CrowdRendering.LOGGER.warn(
                            "Cruor body-wound overlay failed for {}; keeping the instanced recruit",
                            wound.entity().getType(), failure);
                }
            }
        }
        buffers.endBatch();
    }

    private void renderCompatibilityLayers(FrameContext frame, boolean shaderPackPass) {
        if (!shaderPackPass) {
            renderCruorWounds(frame);
            renderNameplates(frame);
            return;
        }

        // Oculus' final pass is allowed to leave its fullscreen projection/model-view installed.
        // Our instancing shader receives the event's world matrices directly, but Cruor and font
        // RenderTypes use RenderSystem globals. Temporarily install the saved world projection and
        // an identity model-view (their submitted vertices already contain frame.view), then
        // restore the post-composite state before hand and HUD rendering continue.
        Matrix4f previousProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting previousSorting = RenderSystem.getVertexSorting();
        RenderSystem.getModelViewStack().pushPose();
        try {
            RenderSystem.getModelViewStack().last().pose().identity();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(frame.projection(), VertexSorting.DISTANCE_TO_ORIGIN);
            renderCruorWounds(frame);
            renderNameplates(frame);
        } finally {
            RenderSystem.getModelViewStack().popPose();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.setProjectionMatrix(previousProjection, previousSorting);
        }
    }

    private record GpuState(int program, int vao, int arrayBuffer, int activeTexture,
                            int[] textures2d, int[] textureBuffers,
                            boolean depthTest, boolean blend, boolean cull, boolean depthMask,
                            int depthFunc, int blendSrcRgb, int blendDstRgb,
                            int blendSrcAlpha, int blendDstAlpha) {
        private static GpuState capture() {
            int active = glGetInteger(GL_ACTIVE_TEXTURE);
            int[] textures2d = new int[3];
            int[] textureBuffers = new int[3];
            for (int index = 0; index < 3; index++) {
                glActiveTexture(GL_TEXTURE0 + index);
                textures2d[index] = glGetInteger(GL_TEXTURE_BINDING_2D);
                textureBuffers[index] = glGetInteger(GL_TEXTURE_BINDING_BUFFER);
            }
            glActiveTexture(active);
            return new GpuState(glGetInteger(GL_CURRENT_PROGRAM), glGetInteger(GL_VERTEX_ARRAY_BINDING),
                    glGetInteger(GL_ARRAY_BUFFER_BINDING), active, textures2d, textureBuffers,
                    glIsEnabled(GL_DEPTH_TEST), glIsEnabled(GL_BLEND), glIsEnabled(GL_CULL_FACE),
                    glGetBoolean(GL_DEPTH_WRITEMASK), glGetInteger(GL_DEPTH_FUNC),
                    glGetInteger(GL_BLEND_SRC_RGB), glGetInteger(GL_BLEND_DST_RGB),
                    glGetInteger(GL_BLEND_SRC_ALPHA), glGetInteger(GL_BLEND_DST_ALPHA));
        }

        private void restoreBindings() {
            glUseProgram(program);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER, arrayBuffer);
            for (int index = 0; index < 3; index++) {
                glActiveTexture(GL_TEXTURE0 + index);
                // Use RenderSystem for 2D textures so its binding cache matches restored GL.
                RenderSystem.setShaderTexture(index, textures2d[index]);
                glBindTexture(GL_TEXTURE_BUFFER, textureBuffers[index]);
            }
            glActiveTexture(activeTexture);
        }

        private void restore() {
            restoreBindings();
            if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
            if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
            if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
            RenderSystem.depthMask(depthMask);
            RenderSystem.depthFunc(depthFunc);
            GlStateManager._blendFuncSeparate(blendSrcRgb, blendDstRgb, blendSrcAlpha, blendDstAlpha);
        }
    }

    private static final class Batch {
        private final MeshHandle handle;
        private final List<InstanceData> instances = new ArrayList<>();

        private Batch(MeshHandle handle) { this.handle = handle; }
    }

    private record Nameplate(Component text, double x, double y, double z,
                             boolean discrete, int packedLight) {}

    private record CruorWound(LivingEntity entity, HumanoidModel<LivingEntity> model, Object layer,
                              float partialTick, int packedLight, InstanceData instance,
                              List<ResourceLocation> materialLayers) {}

    private record FrameContext(Matrix4f projection, Matrix4f view, Vec3 camera) {
        private static FrameContext capture(RenderLevelStageEvent event) {
            return new FrameContext(new Matrix4f(event.getProjectionMatrix()),
                    new Matrix4f(event.getPoseStack().last().pose()), event.getCamera().getPosition());
        }
    }

    private static final class CachedPose {
        private HumanoidModel<LivingEntity> model;
        private int tick = Integer.MIN_VALUE;
        private PoseData start;
        private PoseData end;
        private PoseData interpolated;

        private PoseData sample(HumanoidModel<LivingEntity> source, LivingEntity entity, float partialTick) {
            // Better Combat curves and item channels are already interpolated by Player Animation
            // Library. Sampling their actual render tick avoids inventing a second interpolation,
            // which visibly shears fast swings and held weapons.
            if (BetterCombatCompat.hasActiveCombatAnimation(entity)) {
                model = source;
                tick = entity.tickCount;
                PoseData exact = HumanoidPoseEvaluator.evaluate(source, entity, partialTick);
                start = exact;
                end = null;
                return exact;
            }
            if (model != source || tick != entity.tickCount) {
                boolean consecutive = model == source && end != null && entity.tickCount == tick + 1;
                model = source;
                tick = entity.tickCount;
                start = consecutive ? end : HumanoidPoseEvaluator.evaluate(source, entity, 0.0F);
                end = HumanoidPoseEvaluator.evaluate(source, entity, 1.0F);
                if (interpolated == null) {
                    interpolated = new PoseData(new float[PoseData.BONE_COUNT * PoseData.FLOATS_PER_BONE]);
                }
            }
            PoseData.interpolate(start, end, partialTick, interpolated);
            return interpolated;
        }
    }
}
