package ee.lastpagans.recruitsrtscamera.female.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import ee.lastpagans.recruitsrtscamera.female.RecruitBodyMath;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Static (physics-free) chest geometry for female recruits, in the body part's local space.
 *
 * <p>Each side is one box hinged at its top front edge on a torso face and tilted forward, so the
 * visible part is a wedge. Its front samples the face's own texture at the chest, as the torso does
 * (the bare skin, or any armor plate via {@link ChestFace}); the other faces sample the adjacent edge
 * texels, so the wedge always looks like the same material. On a 12 px torso it is 5 px tall from
 * 1 px below the shoulders; the bottom edge protrudes 0.6 px at size 0 to 2.8 px at Wildfire's 0.8,
 * measured from whatever surface it sits on. Over armor it is not flattened: drawn in the plate's
 * own texture, a flattened shape disappeared into the plate (seen in game), and Wildfire does not
 * shrink it either. {@code showInArmor=false} is the realistic option.
 */
public final class RecruitFigureGeometry {
    private static final float ARMOR_STANDOFF = 0.05F; // just in front of the plate, against z-fighting
    private static final ConcurrentHashMap<String, Wedge> WEDGES = new ConcurrentHashMap<>();

    private RecruitFigureGeometry() { }

    /** Forward protrusion of the bottom edge in model pixels (on a 12 px torso). */
    public static float protrusion(float bust) {
        float t = Math.max(0.0F, Math.min(1.0F, bust / (float) RecruitBodyMath.WILDFIRE_MAX));
        return 0.6F + 2.2F * t;
    }

    public static Wedge wedge(int bucket, ChestFace face, boolean armored) {
        return WEDGES.computeIfAbsent(geometryKey(bucket, face, armored), key -> new Wedge(bucket, face, armored));
    }

    public static String geometryKey(int bucket, ChestFace face, boolean armored) {
        return "rts-female:" + (armored ? "armor:" : "skin:") + bucket + ":" + face.id();
    }

    public static void clear() {
        WEDGES.clear();
    }

    /** Two boxes as 12 quads of (x, y, z, u, v) x4 + normal, in model pixels. */
    public static final class Wedge {
        private final float[][] quads;

        Wedge(int bucket, ChestFace f, boolean armored) {
            float height = f.y1() - f.y0();
            float scale = height / 12F;
            float top = f.y0() + scale;
            float tall = 5F * scale;
            float deep = 4F * scale;
            float front = f.z() - (armored ? ARMOR_STANDOFF : 0F);
            float out = protrusion(RecruitBodyMath.bucketSize(bucket)) * scale;
            float angle = (float) Math.asin(Math.min(0.95F, out / tall));
            float mid = (f.x0() + f.x1()) * 0.5F;
            float gap = 0.01F;
            float[][] left = box(f, f.x0() + gap, mid - gap, top, tall, front, deep, angle);
            float[][] right = box(f, mid + gap, f.x1() - gap, top, tall, front, deep, angle);
            quads = new float[12][];
            System.arraycopy(left, 0, quads, 0, 6);
            System.arraycopy(right, 0, quads, 6, 6);
        }

        public void render(PoseStack pose, VertexConsumer consumer, int light, int overlay,
                           float r, float g, float b, float a) {
            Matrix4f matrix = pose.last().pose();
            Matrix3f normal = pose.last().normal();
            for (float[] q : quads) {
                for (int i = 0; i < 4; i++) {
                    int o = i * 5;
                    consumer.vertex(matrix, q[o] / 16F, q[o + 1] / 16F, q[o + 2] / 16F)
                            .color(r, g, b, a).uv(q[o + 3], q[o + 4]).overlayCoords(overlay).uv2(light)
                            .normal(normal, q[20], q[21], q[22]).endVertex();
                }
            }
        }

        public void render(PoseStack pose, VertexConsumer consumer, int light, int overlay) {
            render(pose, consumer, light, overlay, 1F, 1F, 1F, 1F);
        }

        private static float[][] box(ChestFace f, float xa, float xb, float top, float tall, float front,
                                     float deep, float angle) {
            float cos = (float) Math.cos(angle);
            float sin = (float) Math.sin(angle);
            // Texture: the front samples the chest cells; edges sample the nearest texel line inside.
            float inset = Math.min(0.25F, (xb - xa) * 0.1F);
            float yTop = top + 0.25F;
            float yBottom = top + tall - 0.25F;
            float[][] out = new float[6][];
            // local corners (x, dy, dz) -> rotated about the hinge (top, front)
            out[0] = quad(f, cos, sin, top, front, // front
                    new float[]{xb, 0, 0, xa, 0, 0, xa, tall, 0, xb, tall, 0},
                    new float[]{xb, top, xa, top, xa, top + tall, xb, top + tall}, 0, 0, -1);
            out[1] = quad(f, cos, sin, top, front, // back (inside the torso)
                    new float[]{xa, 0, deep, xb, 0, deep, xb, tall, deep, xa, tall, deep},
                    new float[]{xa, top, xb, top, xb, top + tall, xa, top + tall}, 0, 0, 1);
            out[2] = quad(f, cos, sin, top, front, // top
                    new float[]{xa, 0, deep, xb, 0, deep, xb, 0, 0, xa, 0, 0},
                    new float[]{xa, yTop, xb, yTop, xb, yTop, xa, yTop}, -1, 0, 0);
            out[3] = quad(f, cos, sin, top, front, // bottom (the visible underside)
                    new float[]{xa, tall, 0, xb, tall, 0, xb, tall, deep, xa, tall, deep},
                    new float[]{xa, yBottom, xb, yBottom, xb, yBottom, xa, yBottom}, 1, 0, 0);
            out[4] = quad(f, cos, sin, top, front, // outer/inner side at xa
                    new float[]{xa, 0, deep, xa, 0, 0, xa, tall, 0, xa, tall, deep},
                    new float[]{xa + inset, top, xa + inset, top, xa + inset, top + tall, xa + inset, top + tall}, 0, -1, 0);
            out[5] = quad(f, cos, sin, top, front, // side at xb
                    new float[]{xb, 0, 0, xb, 0, deep, xb, tall, deep, xb, tall, 0},
                    new float[]{xb - inset, top, xb - inset, top, xb - inset, top + tall, xb - inset, top + tall}, 0, 1, 0);
            return out;
        }

        /**
         * @param local  4 corners as (x, dy, dz) relative to the hinge
         * @param sample 4 texture sample points (x, y) on the face
         * @param ny,nx,nz face normal before rotation given as (dy, x, dz) components
         */
        private static float[] quad(ChestFace f, float cos, float sin, float top, float front,
                                    float[] local, float[] sample, float ny, float nx, float nz) {
            float[] q = new float[23];
            for (int i = 0; i < 4; i++) {
                float x = local[i * 3];
                float dy = local[i * 3 + 1];
                float dz = local[i * 3 + 2];
                q[i * 5] = x;
                q[i * 5 + 1] = top + dy * cos + dz * sin;
                q[i * 5 + 2] = front - dy * sin + dz * cos;
                q[i * 5 + 3] = f.u(sample[i * 2], sample[i * 2 + 1]);
                q[i * 5 + 4] = f.v(sample[i * 2], sample[i * 2 + 1]);
            }
            q[20] = nx;
            q[21] = ny * cos + nz * sin;
            q[22] = -ny * sin + nz * cos;
            return q;
        }
    }
}
