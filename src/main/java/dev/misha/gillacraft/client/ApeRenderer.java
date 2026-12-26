package dev.misha.gillacraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.misha.gillacraft.ApeState;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Draws players as apes, or as the thing hunting them. */
public final class ApeRenderer {
    private ApeRenderer() {}

    /** Sizes that go with the meshes. Lengths in blocks. */
    private record Build(Map<String, Mesh> mesh, float shoulder, float shoulderDrop, float neck, float upper, float lower) {}

    private static final Build APE = new Build(Mesh.APE, 0.21F, 0.20F, 0.16F, 0.36F, 0.36F),
        LISTENER = new Build(Mesh.LISTENER, 0.29F, 0.20F, 0.14F, 0.62F, 0.64F);

    public static boolean showsName(Player p) {
        ApeState s = ApeState.peek(p);
        return !s.monster && !s.gibbed;
    }

    private static boolean firstPerson(Player p) {
        Minecraft mc = Minecraft.getInstance();
        return p == mc.getCameraEntity() && !mc.gameRenderer.getMainCamera().isDetached();
    }

    /** @param stack origin at the player's interpolated position */
    public static void render(AbstractClientPlayer p, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        ApeState s = ApeState.peek(p);
        if (s.gibbed || p.isInvisible() || firstPerson(p)) return;
        ApePose pose = ApePose.of(p);
        Vec3 origin = p.getPosition(partial);
        int overlay = OverlayTexture.pack(0, OverlayTexture.v(p.hurtTime > 0 || p.deathTime > 0));
        stack.pushPose();
        if (p.isSleeping()) {
            var bed = p.getBedOrientation();
            stack.mulPose(Axis.YP.rotationDegrees(bed == null ? 0 : -bed.toYRot()));
            stack.translate(0, 0.18, 0.1);
            stack.mulPose(Axis.XP.rotationDegrees(-90));
            stack.translate(0, -0.7, 0);
            resting(stack, buffers.getBuffer(Mesh.TYPE), s, light, overlay);
            stack.popPose();
            return;
        }
        if (p.deathTime > 0) stack.mulPose(Axis.ZP.rotationDegrees(Math.min(1, (p.deathTime + partial) / 12F) * 80));
        Vec3 head = pose.headBefore.lerp(pose.head, partial).subtract(origin);
        body(stack, buffers, p, s, pose, head, partial, light, overlay);
        arms(stack, buffers, p, s, head, pose.left.at(partial).subtract(origin), pose.right.at(partial).subtract(origin), pose, partial, light, overlay, true, true);
        stack.popPose();
    }

    private static void body(PoseStack stack, MultiBufferSource buffers, AbstractClientPlayer p, ApeState s, ApePose pose, Vec3 head, float partial, int light, int overlay) {
        Build b = s.monster ? LISTENER : APE;
        VertexConsumer out = buffers.getBuffer(Mesh.TYPE);
        float yaw = Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot), look = Mth.rotLerp(partial, p.yHeadRotO, p.yHeadRot);
        if (s.vr) yaw = look;
        float pitch = p.getViewXRot(partial), talk = Mth.lerp(partial, pose.talkBefore, pose.talk);
        float breath = Mth.sin((p.tickCount + partial) * 0.11F) * 0.012F;

        // torso swings under the neck
        stack.pushPose();
        stack.translate(head.x, head.y - b.neck - (s.monster ? 0.16 : 0.10) + breath, head.z);
        stack.mulPose(Axis.YP.rotationDegrees(-yaw));
        stack.translate(0, 0, s.monster ? -0.16 : -0.04);
        float lean = Mth.lerp(partial, pose.leanBefore, pose.lean) + (s.monster ? 24 : 9);
        stack.mulPose(Axis.XP.rotationDegrees(lean));
        b.mesh.get("torso").draw(stack, out, s.color, light, overlay);
        if (s.monster) {
            stack.pushPose();
            stack.translate(0, -0.9, -0.04);
            stack.mulPose(Axis.ZP.rotationDegrees(Mth.sin((p.tickCount + partial) * 0.13F) * 14));
            stack.translate(0, 0.9, 0.04);
            b.mesh.get("tail").draw(stack, out, s.color, light, overlay);
            stack.popPose();
        } else {
            armor(stack, out, p, EquipmentSlot.CHEST, "armor_chest", light, overlay);
            armor(stack, out, p, EquipmentSlot.LEGS, "armor_legs", light, overlay);
        }
        stack.popPose();

        stack.pushPose();
        stack.translate(head.x, head.y - (s.monster ? 0.14 : 0.15) + breath, head.z);
        stack.mulPose(Axis.YP.rotationDegrees(-look));
        stack.mulPose(Axis.XP.rotationDegrees(pitch * 0.85F));
        if (s.monster && !s.vr) stack.mulPose(Axis.ZP.rotationDegrees(Mth.sin((p.tickCount + partial) * 0.23F) * 5)); // listening
        stack.translate(0, 0, -0.03);
        head(stack, out, s, Math.max(talk, s.monster && isHolding(p) ? 1 : 0), light, overlay);
        if (!s.monster) armor(stack, out, p, EquipmentSlot.HEAD, "armor_head", light, overlay);
        stack.popPose();
    }

    private static boolean isHolding(Player p) {
        for (Player o : p.level().players()) if (ApeState.peek(o).heldBy == p.getId()) return true;
        return false;
    }

    /** @param open 0 to 1, how wide the mouth is */
    private static void head(PoseStack stack, VertexConsumer out, ApeState s, float open, int light, int overlay) {
        Map<String, Mesh> mesh = s.monster ? Mesh.LISTENER : Mesh.APE;
        mesh.get("head").draw(stack, out, s.color, light, overlay);
        if (s.monster) {
            for (int side = -1; side <= 1; side += 2) {
                stack.pushPose();
                stack.translate(side * 0.02, 0.02, 0.05);
                stack.mulPose(Axis.YP.rotationDegrees(side * (6 + 38 * open)));
                mesh.get(side > 0 ? "jaw_l" : "jaw_r").draw(stack, out, s.color, light, overlay);
                stack.popPose();
            }
        } else {
            stack.pushPose();
            stack.translate(0, 0.015, 0.06);
            stack.mulPose(Axis.XP.rotationDegrees(4 + 24 * open));
            mesh.get("jaw").draw(stack, out, s.color, light, overlay);
            stack.popPose();
        }
    }

    private static void armor(PoseStack stack, VertexConsumer out, Player p, EquipmentSlot slot, String part, int light, int overlay) {
        if (!(p.getItemBySlot(slot).getItem() instanceof ArmorItem armor)) return;
        var m = armor.getMaterial();
        int color = m.is(ArmorMaterials.LEATHER) ? 0x8A5A33 : m.is(ArmorMaterials.GOLD) ? 0xF4D04A : m.is(ArmorMaterials.DIAMOND) ? 0x54E0D0
            : m.is(ArmorMaterials.NETHERITE) ? 0x4C4549 : m.is(ArmorMaterials.TURTLE) ? 0x4BA04B : m.is(ArmorMaterials.CHAIN) ? 0x90929A : 0xE2E4E8;
        Mesh.APE.get(part).draw(stack, out, color, light, overlay);
    }

    // ------------------------------------------------------------------ arms

    private static void arms(PoseStack stack, MultiBufferSource buffers, AbstractClientPlayer p, ApeState s, Vec3 head, Vec3 left, Vec3 right, ApePose pose, float partial,
                             int light, int overlay, boolean mainArm, boolean items) {
        Build b = s.monster ? LISTENER : APE;
        float yaw = s.vr || firstPerson(p) ? p.getViewYRot(partial) : Mth.rotLerp(partial, p.yBodyRotO, p.yBodyRot);
        Vec3 fwd = Vec3.directionFromRotation(0, yaw), out = new Vec3(fwd.z, 0, -fwd.x);
        for (HumanoidArm arm : HumanoidArm.values()) {
            boolean isLeft = arm == HumanoidArm.LEFT;
            if (!mainArm && arm == p.getMainArm()) continue;
            Vec3 side = out.scale(isLeft ? 1 : -1);
            Vec3 shoulder = head.add(0, -b.shoulderDrop - (s.monster ? 0.06 : 0.02), 0).add(side.scale(b.shoulder)).subtract(fwd.scale(s.monster ? 0.16 : 0.03));
            VertexConsumer mesh = buffers.getBuffer(Mesh.TYPE);
            if (!s.has(arm)) {
                stack.pushPose();
                stack.translate(shoulder.x, shoulder.y, shoulder.z);
                stack.mulPose(Axis.YP.rotationDegrees(-yaw));
                stack.mulPose(Axis.ZP.rotationDegrees(isLeft ? 80 : -80));
                b.mesh.get("stump_arm").draw(stack, mesh, s.color, light, overlay);
                stack.popPose();
                continue;
            }
            ApePose.Arm a = isLeft ? pose.left : pose.right;
            Quaternionf held = s.vr ? new Quaternionf(a.rotBefore).slerp(a.rot, partial) : null;
            Vec3 wrist = limb(stack, mesh, b, s, isLeft, shoulder, isLeft ? left : right, side, fwd, held, light, overlay);
            if (items) item(stack, buffers, p, arm, wrist, isLeft ? left : right, held, fwd, light);
        }
    }

    /** Two-bone arm from shoulder to hand; elbows point out, back and a little down. */
    private static Vec3 limb(PoseStack stack, VertexConsumer out, Build b, ApeState s, boolean isLeft, Vec3 shoulder, Vec3 hand, Vec3 side, Vec3 fwd, Quaternionf held, int light, int overlay) {
        float handSize = s.monster ? 0.16F : 0.10F;
        Vec3 reach = hand.subtract(shoulder);
        Vec3 dir = reach.lengthSqr() < 1e-6 ? new Vec3(0, -1, 0) : reach.normalize();
        // Planted hands lie flat: fingers along the ground, wrist raised.
        Vec3 fingers = held != null ? new Vec3(held.transform(new Vector3f(0, -0.35F, -1))).normalize() : dir.scale(0.55).add(fwd.scale(0.75)).normalize();
        Vec3 wrist = hand.subtract(fingers.scale(handSize * (held != null ? 0.6 : 0.8)));
        Vec3 span = wrist.subtract(shoulder);
        double d = Math.max(span.length(), 0.05), stretch = Math.max(1, d / ((b.upper + b.lower) * 0.995));
        double u = b.upper * stretch, l = b.lower * stretch;
        d = Math.max(d, Math.abs(u - l) + 0.01);
        Vec3 n = span.normalize(), pole = side.scale(0.9).subtract(fwd.scale(0.55)).add(0, s.monster ? 0.35 : -0.1, 0);
        pole = pole.subtract(n.scale(pole.dot(n)));
        pole = pole.lengthSqr() < 1e-6 ? side : pole.normalize();
        double cos = Mth.clamp((u * u + d * d - l * l) / (2 * u * d), -1, 1);
        Vec3 elbow = shoulder.add(n.scale(u * cos)).add(pole.scale(u * Math.sqrt(1 - cos * cos)));
        segment(stack, out, b.mesh.get("upperarm"), shoulder, elbow, fwd, (float) stretch, isLeft, s.color, light, overlay);
        segment(stack, out, b.mesh.get("forearm"), elbow, wrist, fwd, (float) stretch, isLeft, s.color, light, overlay);
        Vec3 palm = held != null ? new Vec3(held.transform(new Vector3f(isLeft ? 0.9F : -0.9F, -0.45F, 0))) : new Vec3(0, -1, 0).add(fwd.scale(0.2));
        segment(stack, out, b.mesh.get("hand"), wrist, wrist.add(fingers), palm, 1, isLeft, s.color, light, overlay);
        return wrist;
    }

    /** Draws a mesh that hangs along -Y so it runs from a to b, with its +Z side facing {@code front}. */
    private static void segment(PoseStack stack, VertexConsumer out, Mesh mesh, Vec3 a, Vec3 b, Vec3 front, float stretch, boolean isLeft, int color, int light, int overlay) {
        Vector3f y = a.subtract(b).toVector3f().normalize(), z = front.toVector3f();
        z.sub(new Vector3f(y).mul(z.dot(y)));
        if (z.lengthSquared() < 1e-5F) z.set(y.z, y.x, y.y).sub(new Vector3f(y).mul(y.z * y.x + y.x * y.y + y.y * y.z));
        z.normalize();
        Vector3f x = new Vector3f(y).cross(z);
        stack.pushPose();
        stack.translate(a.x, a.y, a.z);
        stack.mulPose(new Quaternionf().setFromNormalized(new Matrix3f(x, y, z)));
        stack.scale(isLeft ? 1 : -1, stretch, 1);
        mesh.draw(stack, out, color, light, overlay);
        stack.popPose();
    }

    private static void item(PoseStack stack, MultiBufferSource buffers, Player p, HumanoidArm arm, Vec3 wrist, Vec3 hand, Quaternionf held, Vec3 fwd, int light) {
        ItemStack item = arm == p.getMainArm() ? p.getMainHandItem() : p.getOffhandItem();
        if (item.isEmpty()) return;
        stack.pushPose();
        stack.translate(hand.x, hand.y, hand.z);
        if (held != null) stack.mulPose(held);
        else stack.mulPose(Axis.YP.rotationDegrees((float) Math.toDegrees(Math.atan2(-fwd.x, -fwd.z))));
        stack.mulPose(Axis.XP.rotationDegrees(-70));
        boolean left = arm == HumanoidArm.LEFT;
        Minecraft mc = Minecraft.getInstance();
        mc.getItemRenderer().renderStatic(p, item, left ? ItemDisplayContext.THIRD_PERSON_LEFT_HAND : ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, left, stack, buffers,
            p.level(), light, OverlayTexture.NO_OVERLAY, p.getId());
        stack.popPose();
    }

    /** Your own arms, seen from your own eyes. */
    static void firstPersonArms(WorldRenderContext ctx) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || ctx.camera().isDetached() || ctx.camera().getEntity() != p || p.isSpectator() || p.isSleeping() || !p.isAlive() || ctx.consumers() == null) return;
        ApeState s = ApeState.peek(p);
        float partial = ctx.tickCounter().getGameTimeDeltaPartialTick(false);
        ApePose pose = ApePose.of(p);
        Vec3 camera = ctx.camera().getPosition();
        Vec3 head = (s.vr ? pose.headBefore.lerp(pose.head, partial) : p.getEyePosition(partial)).subtract(camera);
        Vec3 left = pose.left.at(partial).subtract(camera), right = pose.right.at(partial).subtract(camera);
        PoseStack stack = ctx.matrixStack();
        stack.pushPose();
        int light = LevelRenderer.getLightColor(p.level(), BlockPos.containing(p.getEyePosition(partial)));
        // Flat screens already show the held item in the corner of the view.
        boolean busy = !s.vr && !p.getMainHandItem().isEmpty();
        arms(stack, ctx.consumers(), p, s, head, left, right, pose, partial, light, OverlayTexture.NO_OVERLAY, !busy, false);
        stack.popPose();
    }

    // ------------------------------------------------------------------ still poses

    /** Ape sitting with its knuckles down; origin on the floor. Used by the colour screen and beds. */
    static void resting(PoseStack stack, VertexConsumer out, ApeState s, int light, int overlay) {
        stack.pushPose();
        stack.translate(0, 0.70, 0);
        stack.mulPose(Axis.XP.rotationDegrees(10));
        Mesh.APE.get("torso").draw(stack, out, s.color, light, overlay);
        stack.popPose();
        stack.pushPose();
        stack.translate(0, 0.76, 0.03);
        head(stack, out, s, 0, light, overlay);
        stack.popPose();
        Vec3 fwd = new Vec3(0, 0, 1);
        for (int i = -1; i <= 1; i += 2) {
            Vec3 side = new Vec3(i, 0, 0);
            limb(stack, out, APE, s, i > 0, new Vec3(i * 0.21, 0.67, 0), new Vec3(i * 0.40, 0.06, 0.26), side, fwd, null, light, overlay);
        }
    }
}
