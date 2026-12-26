package dev.misha.gillacraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.misha.gillacraft.GillaCraft;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.FastColor;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/** One sculpted piece, written by tools/make_meshes.py. Vertices are stored in draw order. */
final class Mesh {
    static final RenderType TYPE = RenderType.entityCutoutNoCull(GillaCraft.id("textures/entity/grain.png"));
    static final Map<String, Mesh> APE = load("ape"), LISTENER = load("listener");

    private final float[] pos, normal, rgb, tint, uv;
    private final int count;

    private Mesh(int triangles) {
        count = triangles * 4; // the entity buffers draw quads, so every triangle repeats its last corner
        pos = new float[count * 3];
        normal = new float[count * 3];
        rgb = new float[count * 3];
        tint = new float[count];
        uv = new float[count * 2];
    }

    private static float[] floats(DataInputStream in, int n) throws IOException {
        float[] out = new float[n];
        for (int i = 0; i < n; i++) out[i] = in.readFloat();
        return out;
    }

    private static Map<String, Mesh> load(String name) {
        Map<String, Mesh> parts = new HashMap<>();
        String path = "/assets/gillacraft/mesh/" + name + ".bin";
        try (InputStream raw = Mesh.class.getResourceAsStream(path); DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(raw))) {
            for (int n = in.readInt(); n > 0; n--) {
                String part = in.readUTF();
                int verts = in.readInt(), tris = in.readInt();
                float[] p = floats(in, verts * 3), nn = floats(in, verts * 3), c = floats(in, verts * 3), t = floats(in, verts);
                Mesh m = new Mesh(tris);
                for (int f = 0, o = 0; f < tris; f++) {
                    int[] idx = {in.readInt(), in.readInt(), in.readInt()};
                    // Box projection picked per triangle, so the grain never smears.
                    float ax = 0, ay = 0, az = 0;
                    for (int i : idx) { ax += Math.abs(nn[i * 3]); ay += Math.abs(nn[i * 3 + 1]); az += Math.abs(nn[i * 3 + 2]); }
                    int u = ax > ay && ax > az ? 2 : 0, v = ay > ax && ay > az ? 2 : 1;
                    for (int k = 0; k < 4; k++, o++) {
                        int i = idx[Math.min(k, 2)];
                        System.arraycopy(p, i * 3, m.pos, o * 3, 3);
                        System.arraycopy(nn, i * 3, m.normal, o * 3, 3);
                        System.arraycopy(c, i * 3, m.rgb, o * 3, 3);
                        m.tint[o] = t[i];
                        m.uv[o * 2] = p[i * 3 + u] * 2.5F;
                        m.uv[o * 2 + 1] = p[i * 3 + v] * 2.5F;
                    }
                }
                parts.put(part, m);
            }
            return parts;
        } catch (IOException | NullPointerException e) {
            throw new IllegalStateException("GillaCraft jar is damaged: can't read " + path, e);
        }
    }

    void draw(PoseStack stack, VertexConsumer out, int color, int light, int overlay) {
        Matrix4f m = stack.last().pose();
        Matrix3f nm = stack.last().normal();
        float cr = (color >> 16 & 255) / 255F, cg = (color >> 8 & 255) / 255F, cb = (color & 255) / 255F;
        for (int i = 0, j = 0; i < count; i++, j += 3) {
            float x = pos[j], y = pos[j + 1], z = pos[j + 2], a = normal[j], b = normal[j + 1], c = normal[j + 2], t = tint[i], k = 1 - t;
            float nx = nm.m00() * a + nm.m10() * b + nm.m20() * c, ny = nm.m01() * a + nm.m11() * b + nm.m21() * c, nz = nm.m02() * a + nm.m12() * b + nm.m22() * c;
            float len = (float) (1 / Math.sqrt(nx * nx + ny * ny + nz * nz));
            out.addVertex(m.m00() * x + m.m10() * y + m.m20() * z + m.m30(), m.m01() * x + m.m11() * y + m.m21() * z + m.m31(), m.m02() * x + m.m12() * y + m.m22() * z + m.m32(),
                FastColor.ARGB32.color(255, (int) (rgb[j] * (cr * t + k) * 255), (int) (rgb[j + 1] * (cg * t + k) * 255), (int) (rgb[j + 2] * (cb * t + k) * 255)),
                uv[i * 2], uv[i * 2 + 1], overlay, light, nx * len, ny * len, nz * len);
        }
    }
}
