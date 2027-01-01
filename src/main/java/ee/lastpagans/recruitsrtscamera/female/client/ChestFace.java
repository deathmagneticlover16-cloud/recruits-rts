package ee.lastpagans.recruitsrtscamera.female.client;

import com.mojang.blaze3d.vertex.DefaultedVertexConsumer;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.texture.OverlayTexture;

import java.util.ArrayList;
import java.util.List;

/**
 * The front (chest) face of a torso, in body-local model pixels, with an affine map from position to
 * normalised texture coordinates. Read from any armor model by rendering its body part into a
 * capture buffer and keeping the largest forward-facing quad, so vanilla, Epic Knights and generated
 * uniform models all give the figure their own texture, exactly as the plate itself samples it.
 */
public record ChestFace(float x0, float x1, float y0, float y1, float z,
                        float ua, float ub, float uc, float va, float vb, float vc) {
    /** The bare body (64x64 player-layout skin): front face x -4..4, y 0..12, z -2, u 20..28, v 20..32. */
    public static final ChestFace SKIN = fromCorners(-4F, 4F, 0F, 12F, -2F, 20F / 64F, 28F / 64F, 20F / 64F, 32F / 64F);

    public float u(float x, float y) { return ua + ub * x + uc * y; }

    public float v(float x, float y) { return va + vb * x + vc * y; }

    /** Stable id for mesh caching (distinct UV layouts must not share a GPU mesh). */
    public String id() {
        return String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f,%.2f,%.2f|%.5f,%.5f,%.5f|%.5f,%.5f,%.5f",
                x0, x1, y0, y1, z, ua, ub, uc, va, vb, vc);
    }

    static ChestFace fromCorners(float x0, float x1, float y0, float y1, float z,
                                 float u0, float u1, float v0, float v1) {
        float ub = (u1 - u0) / (x1 - x0);
        float vc = (v1 - v0) / (y1 - y0);
        return new ChestFace(x0, x1, y0, y1, z, u0 - ub * x0, ub, 0F, v0 - vc * y0, 0F, vc);
    }

    /** Extracts the chest face of an armor model's body part, or null if it has none. */
    public static ChestFace extract(HumanoidModel<?> model) {
        ModelPart body = model.body;
        PartPose saved = body.storePose();
        boolean visible = body.visible;
        boolean skip = body.skipDraw;
        QuadCollector collector = new QuadCollector();
        try {
            body.loadPose(PartPose.ZERO); // body-local, independent of the current animation
            body.visible = true;
            body.skipDraw = false;
            body.render(new PoseStack(), collector, 0x00F000F0, OverlayTexture.NO_OVERLAY);
        } finally {
            body.loadPose(saved);
            body.visible = visible;
            body.skipDraw = skip;
        }
        float[] best = null;
        float bestArea = 0F;
        for (float[] q : collector.quads) {
            // q: 4 x (x, y, z, u, v) in pixels, then nx, ny, nz
            if (q[22] > -0.97F) continue; // facing straight forward (not a tilted wing or strap)
            float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
            float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
            for (int i = 0; i < 4; i++) {
                minX = Math.min(minX, q[i * 5]); maxX = Math.max(maxX, q[i * 5]);
                minY = Math.min(minY, q[i * 5 + 1]); maxY = Math.max(maxY, q[i * 5 + 1]);
                minZ = Math.min(minZ, q[i * 5 + 2]); maxZ = Math.max(maxZ, q[i * 5 + 2]);
            }
            if (maxZ - minZ > 0.5F) continue; // not a flat front plate
            // True polygon area (diagonal cross product): zero-width planes have none.
            float d1x = q[10] - q[0], d1y = q[11] - q[1], d2x = q[15] - q[5], d2y = q[16] - q[6];
            float area = Math.abs(d1x * d2y - d1y * d2x) * 0.5F;
            // The torso plate, not a belt or buckle: must reach the upper chest and be wide.
            if (maxX - minX < 4F || minY > 3F || maxY < 6F) continue;
            if (area > bestArea + 0.01F || (Math.abs(area - bestArea) <= 0.01F && best != null && q[2] < best[2])) {
                best = q;
                bestArea = area;
            }
        }
        return best == null ? null : fromQuad(best);
    }

    private static ChestFace fromQuad(float[] q) {
        // Solve u = a + b*x + c*y and v likewise from three non-collinear corners.
        float x1 = q[0], y1 = q[1], x2 = q[5], y2 = q[6], x3 = q[10], y3 = q[11];
        float det = (x2 - x1) * (y3 - y1) - (x3 - x1) * (y2 - y1);
        if (Math.abs(det) < 1e-6F) return null;
        float[] u = solve(x1, y1, q[3], x2, y2, q[8], x3, y3, q[13], det);
        float[] v = solve(x1, y1, q[4], x2, y2, q[9], x3, y3, q[14], det);
        float minX = Math.min(Math.min(q[0], q[5]), Math.min(q[10], q[15]));
        float maxX = Math.max(Math.max(q[0], q[5]), Math.max(q[10], q[15]));
        float minY = Math.min(Math.min(q[1], q[6]), Math.min(q[11], q[16]));
        float maxY = Math.max(Math.max(q[1], q[6]), Math.max(q[11], q[16]));
        return new ChestFace(minX, maxX, minY, maxY, q[2], u[0], u[1], u[2], v[0], v[1], v[2]);
    }

    private static float[] solve(float x1, float y1, float f1, float x2, float y2, float f2,
                                 float x3, float y3, float f3, float det) {
        float b = ((f2 - f1) * (y3 - y1) - (f3 - f1) * (y2 - y1)) / det;
        float c = ((x2 - x1) * (f3 - f1) - (x3 - x1) * (f2 - f1)) / det;
        return new float[]{f1 - b * x1 - c * y1, b, c};
    }

    /** Collects rendered quads as pixel-space positions, UVs and the face normal. */
    private static final class QuadCollector extends DefaultedVertexConsumer {
        final List<float[]> quads = new ArrayList<>();
        private final float[] current = new float[23];
        private int vertex;
        private float x, y, z, u, v, nx, ny, nz;

        @Override public VertexConsumer vertex(double px, double py, double pz) {
            x = (float) px * 16F; y = (float) py * 16F; z = (float) pz * 16F; return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer uv(float pu, float pv) { u = pu; v = pv; return this; }
        @Override public VertexConsumer overlayCoords(int a, int b) { return this; }
        @Override public VertexConsumer uv2(int a, int b) { return this; }
        @Override public VertexConsumer normal(float px, float py, float pz) { nx = px; ny = py; nz = pz; return this; }

        @Override public void endVertex() {
            int o = vertex * 5;
            current[o] = x; current[o + 1] = y; current[o + 2] = z; current[o + 3] = u; current[o + 4] = v;
            if (++vertex == 4) {
                current[20] = nx; current[21] = ny; current[22] = nz;
                quads.add(current.clone());
                vertex = 0;
            }
        }
    }
}
