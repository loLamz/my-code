package dev.misha.gillacraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.misha.gillacraft.ApeState;
import dev.misha.gillacraft.GillaCraft;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Flying drops that become splats on whatever they hit. Fixed-size ring buffers: no garbage while it's raining. */
final class Blood {
    private Blood() {}

    private static final RenderType TYPE = RenderType.entityTranslucent(GillaCraft.id("textures/entity/blood.png"));
    private static final int DROPS = 700, SPLATS = 1500, SPLAT_LIFE = 20 * 150, FADE = 20 * 20;

    private static final double[][] drop = new double[DROPS][];   // x y z vx vy vz size
    private static final double[][] splat = new double[SPLATS][]; // x y z size
    private static final Direction[] face = new Direction[SPLATS];
    private static final int[] age = new int[SPLATS], tile = new int[SPLATS], light = new int[SPLATS];
    private static int nextDrop, nextSplat;
    private static final RandomSource random = RandomSource.create();

    static void clear() {
        java.util.Arrays.fill(drop, null);
        java.util.Arrays.fill(splat, null);
    }

    static void burst(Vec3 at, Vec3 dir, int amount) {
        for (int i = 0; i < Math.min(amount, 200); i++) {
            double speed = 0.08 + random.nextDouble() * 0.3;
            spawn(at, dir.x * speed + random.nextGaussian() * 0.09, dir.y * speed + random.nextGaussian() * 0.09 + 0.06, dir.z * speed + random.nextGaussian() * 0.09,
                0.05 + random.nextDouble() * random.nextDouble() * 0.16);
        }
    }

    private static void spawn(Vec3 at, double vx, double vy, double vz, double size) {
        drop[nextDrop] = new double[] {at.x, at.y, at.z, vx, vy, vz, size};
        nextDrop = (nextDrop + 1) % DROPS;
    }

    static void tick(ClientLevel level) {
        for (Player p : level.players()) {
            ApeState s = ApeState.peek(p);
            if (s.bleed <= 0 || !p.isAlive()) continue;
            s.bleed--;
            if (random.nextInt(3) == 0) {
                Vec3 at = p.getBoundingBox().getCenter().add(0, 0.2, 0);
                spawn(at, random.nextGaussian() * 0.03, 0.02, random.nextGaussian() * 0.03, 0.04 + random.nextDouble() * 0.07);
            }
        }
        for (int i = 0; i < DROPS; i++) {
            double[] d = drop[i];
            if (d == null) continue;
            Vec3 from = new Vec3(d[0], d[1], d[2]), to = from.add(d[3], d[4], d[5]);
            BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, net.minecraft.world.phys.shapes.CollisionContext.empty()));
            if (hit.getType() != HitResult.Type.MISS || to.y < level.getMinBuildHeight()) {
                drop[i] = null;
                if (hit.getType() == HitResult.Type.MISS || !level.getFluidState(hit.getBlockPos()).isEmpty()) continue;
                Vec3 p = hit.getLocation();
                // Each splat sits a hair higher than the last so they never flicker against each other.
                double lift = 0.004 + nextSplat % 64 * 0.00012;
                Direction f = hit.getDirection();
                splat[nextSplat] = new double[] {p.x + f.getStepX() * lift, p.y + f.getStepY() * lift, p.z + f.getStepZ() * lift, d[6] * (1.5 + random.nextDouble() * 1.6)};
                face[nextSplat] = f;
                age[nextSplat] = 0;
                tile[nextSplat] = random.nextInt(4);
                light[nextSplat] = LevelRenderer.getLightColor(level, BlockPos.containing(p.x + f.getStepX() * 0.1, p.y + f.getStepY() * 0.1, p.z + f.getStepZ() * 0.1));
                if (random.nextInt(14) == 0) level.playLocalSound(p.x, p.y, p.z, GillaCraft.DRIP, SoundSource.NEUTRAL, 0.5F, 0.8F + random.nextFloat() * 0.4F, false);
                nextSplat = (nextSplat + 1) % SPLATS;
                continue;
            }
            d[0] = to.x; d[1] = to.y; d[2] = to.z;
            d[3] *= 0.98; d[4] = d[4] * 0.98 - 0.045; d[5] *= 0.98;
        }
        for (int i = 0; i < SPLATS; i++) {
            if (splat[i] == null) continue;
            if (++age[i] > SPLAT_LIFE) { splat[i] = null; continue; }
            // Once a second each: refresh light, and drop splats whose block is gone.
            if ((age[i] + i) % 20 == 0) {
                BlockPos air = BlockPos.containing(splat[i][0] + face[i].getStepX() * 0.1, splat[i][1] + face[i].getStepY() * 0.1, splat[i][2] + face[i].getStepZ() * 0.1);
                light[i] = LevelRenderer.getLightColor(level, air);
                BlockPos wall = BlockPos.containing(splat[i][0] - face[i].getStepX() * 0.05, splat[i][1] - face[i].getStepY() * 0.05, splat[i][2] - face[i].getStepZ() * 0.05);
                if (level.getBlockState(wall).getCollisionShape(level, wall).isEmpty()) splat[i] = null;
            }
        }
    }

    static void render(WorldRenderContext ctx) {
        if (ctx.consumers() == null) return;
        Vec3 cam = ctx.camera().getPosition();
        PoseStack stack = ctx.matrixStack();
        Matrix4f m = stack.last().pose();
        VertexConsumer out = ctx.consumers().getBuffer(TYPE);
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        for (int i = 0; i < SPLATS; i++) {
            double[] s = splat[i];
            if (s == null) continue;
            float x = (float) (s[0] - cam.x), y = (float) (s[1] - cam.y), z = (float) (s[2] - cam.z);
            if (x * x + y * y + z * z > 48 * 48) continue;
            float r = (float) s[3] * Math.min(1, 0.45F + age[i] * 0.14F);
            int alpha = (int) (255 * Math.min(1, (SPLAT_LIFE - age[i]) / (float) FADE));
            // Two axes lying in the face that was hit.
            Direction f = face[i];
            boolean flat = f.getAxis() == Direction.Axis.Y;
            float ax = flat || f.getAxis() == Direction.Axis.Z ? r : 0, az = f.getAxis() == Direction.Axis.X ? r : 0, by = flat ? 0 : r, bz = flat ? r : 0;
            float u = tile[i] % 2 * 0.5F, v = tile[i] / 2 * 0.5F;
            quad(out, m, x, y, z, ax, 0, az, 0, by, bz, u, v, alpha, light[i], f.getStepX(), f.getStepY(), f.getStepZ());
        }
        var left = ctx.camera().getLeftVector();
        var up = ctx.camera().getUpVector();
        for (double[] d : drop) {
            if (d == null) continue;
            float x = (float) (d[0] + d[3] * partial - cam.x), y = (float) (d[1] + d[4] * partial - cam.y), z = (float) (d[2] + d[5] * partial - cam.z), r = (float) d[6];
            quad(out, m, x, y, z, left.x() * r, left.y() * r, left.z() * r, up.x() * r, up.y() * r, up.z() * r, 0, 0, 255, 0xB000B0, 0, 1, 0);
        }
    }

    private static void quad(VertexConsumer out, Matrix4f m, float x, float y, float z, float ax, float ay, float az, float bx, float by, float bz,
                             float u, float v, int alpha, int light, float nx, float ny, float nz) {
        int color = alpha << 24 | 0xFFFFFF;
        for (int k = 0; k < 4; k++) {
            float s = k == 0 || k == 3 ? -1 : 1, t = k < 2 ? -1 : 1;
            out.addVertex(m, x + ax * s + bx * t, y + ay * s + by * t, z + az * s + bz * t).setColor(color).setUv(u + (s + 1) * 0.25F, v + (t + 1) * 0.25F)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(nx, ny, nz);
        }
    }
}
