package ee.lastpagans.recruitsrtscamera.female.client;

import ee.lastpagans.recruitsrtscamera.female.RecruitBodyMath;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Static (physics-free) chest geometry for female recruits, in the body part's local space.
 *
 * <p>Each side is one 4x5 box hinged at its top front edge on the chest and tilted forward, so the
 * visible part is a wedge. Its front face samples the same chest cells of the skin (or armor) texture
 * the body uses, so shirts, cloth layers and armor line up with no new textures. The tilt grows
 * smoothly with size: bottom-edge protrusion runs from 0.6 px at size 0 to 2.8 px at Wildfire's 0.8.
 * Over armor the shape is flattened to 70% (see the config's realism note).
 */
public final class RecruitFigureGeometry {
    private static final float TOP = 1.0F;           // px below the shoulder line, as on Wildfire players
    private static final float SKIN_FRONT = -2.0F;   // body front face
    private static final float ARMOR_FRONT = -2.55F; // just in front of the outer armor layer (-3.0 after growth)
    private static final float ARMOR_FLATTEN = 0.70F;
    private static final ConcurrentHashMap<Integer, ModelPart> PARTS = new ConcurrentHashMap<>();

    private RecruitFigureGeometry() { }

    /** Forward protrusion of the bottom edge in model pixels. */
    public static float protrusion(float bust) {
        float t = Math.max(0.0F, Math.min(1.0F, bust / (float) RecruitBodyMath.WILDFIRE_MAX));
        return 0.6F + 2.2F * t;
    }

    /** Skin (armored=false, 64x64 player-layout texture) or armor (armored=true, 64x32) geometry. */
    public static ModelPart part(int bucket, boolean armored) {
        return PARTS.computeIfAbsent(bucket * 2 + (armored ? 1 : 0), key -> build(bucket, armored));
    }

    public static String geometryKey(int bucket, boolean armored) {
        return "rts-female:" + (armored ? "armor:" : "skin:") + bucket;
    }

    public static void clear() {
        PARTS.clear();
    }

    private static ModelPart build(int bucket, boolean armored) {
        float out = protrusion(RecruitBodyMath.bucketSize(bucket)) * (armored ? ARMOR_FLATTEN : 1.0F);
        float angle = (float) Math.asin(Math.min(0.95F, out / 5.0F));
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        float front = armored ? ARMOR_FRONT : SKIN_FRONT;
        CubeListBuilder left;
        CubeListBuilder right;
        if (armored) {
            // Armor layer textures are 64x32; the chest cells start at v=20. A little wider than the
            // body so it sits over the armor plate, with the two sides kept apart at the centre.
            left = CubeListBuilder.create().texOffs(16, 16).addBox(-4.3F, -0.5F, -0.5F, 4.28F, 6.0F, 4.0F);
            right = CubeListBuilder.create().texOffs(20, 16).addBox(0.02F, -0.5F, -0.5F, 4.28F, 6.0F, 4.0F);
        } else {
            // Skin textures use the 64x64 player layout; the chest cells are u 20-28, v 21-26.
            left = CubeListBuilder.create().texOffs(16, 17).addBox(-3.99F, 0.0F, 0.0F, 3.98F, 5.0F, 4.0F);
            right = CubeListBuilder.create().texOffs(20, 17).addBox(0.01F, 0.0F, 0.0F, 3.98F, 5.0F, 4.0F);
        }
        // Negative xRot swings the bottom edge forward (towards -z), like a raised humanoid arm.
        root.addOrReplaceChild("left", left, PartPose.offsetAndRotation(0.0F, TOP, front, -angle, 0.0F, 0.0F));
        root.addOrReplaceChild("right", right, PartPose.offsetAndRotation(0.0F, TOP, front, -angle, 0.0F, 0.0F));
        return LayerDefinition.create(mesh, 64, armored ? 32 : 64).bakeRoot();
    }
}
