package dev.misha.gillacraft.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.misha.gillacraft.ApeState;
import dev.misha.gillacraft.BodyPart;
import dev.misha.gillacraft.GillaCraft;
import dev.misha.gillacraft.client.mixin.AgeableHeadAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

final class BodyPartRenderer extends EntityRenderer<BodyPart> {
    private static final Map<String, Mesh> M = Mesh.APE;

    BodyPartRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0.2F;
    }

    @Override
    public ResourceLocation getTextureLocation(BodyPart part) {
        return GillaCraft.id("textures/entity/grain.png");
    }

    @Override
    public void render(BodyPart part, float yaw, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(-Mth.rotLerp(partial, part.yRotO, part.getYRot())));
        if (part.kind() == BodyPart.Kind.MOB) {
            mob(part, partial, stack, buffers, light);
            stack.popPose();
            return;
        }
        VertexConsumer out = buffers.getBuffer(Mesh.TYPE);
        float roll = Mth.lerp(partial, part.rollOld, part.roll);
        int c = part.color(), none = OverlayTexture.NO_OVERLAY;
        switch (part.kind()) {
            case ARM_LEFT, ARM_RIGHT -> {
                boolean left = part.kind() == BodyPart.Kind.ARM_LEFT;
                stack.translate(0, 0.08, -0.35);
                stack.mulPose(Axis.ZP.rotationDegrees(roll));
                stack.mulPose(Axis.XP.rotationDegrees(-84));
                arm(stack, out, left, c, light);
            }
            case HEAD -> {
                stack.translate(0, 0.16, 0);
                stack.mulPose(Axis.XP.rotationDegrees(roll));
                stack.translate(0, -0.15, 0);
                M.get("head").draw(stack, out, c, light, none);
                stack.pushPose();
                stack.translate(0, 0.005, 0.06);
                stack.mulPose(Axis.XP.rotationDegrees(20));
                M.get("jaw").draw(stack, out, c, light, none);
                stack.popPose();
                stack.translate(0, 0.03, 0);
                M.get("stump_neck").draw(stack, out, c, light, none);
            }
            case HEADLESS, UPPER -> {
                boolean whole = part.kind() == BodyPart.Kind.HEADLESS;
                stack.translate(0, 0.17, whole ? 0.25 : 0.1);
                stack.mulPose(Axis.XP.rotationDegrees(83)); // face down
                M.get(whole ? "torso" : "upper").draw(stack, out, c, light, none);
                stack.pushPose();
                if (whole) {
                    stack.translate(0, 0.06, 0.02);
                    stack.mulPose(Axis.XP.rotationDegrees(180));
                    M.get("stump_neck").draw(stack, out, c, light, none);
                } else {
                    stack.pushPose();
                    stack.translate(0, 0.07, 0.03);
                    stack.mulPose(Axis.YP.rotationDegrees(35));
                    stack.mulPose(Axis.XP.rotationDegrees(-40));
                    M.get("head").draw(stack, out, c, light, none);
                    M.get("jaw").draw(stack, out, c, light, none);
                    stack.popPose();
                    stack.translate(0, -0.30, 0);
                    M.get("stump_waist").draw(stack, out, c, light, none);
                    M.get("guts").draw(stack, out, c, light, none);
                }
                stack.popPose();
                for (int side = -1; side <= 1; side += 2) {
                    boolean gone = (part.missingArms() & (side > 0 ? ApeState.LEFT : ApeState.RIGHT)) != 0;
                    stack.pushPose();
                    stack.translate(side * 0.2, -0.03, 0);
                    stack.mulPose(Axis.ZP.rotationDegrees(side * (gone ? 80 : 62)));
                    if (gone) M.get("stump_arm").draw(stack, out, c, light, none);
                    else arm(stack, out, side > 0, c, light);
                    stack.popPose();
                }
            }
            case LOWER -> {
                stack.translate(0, 0.15, -0.35);
                stack.mulPose(Axis.XP.rotationDegrees(-80));
                stack.translate(0, 0.30, 0);
                M.get("lower").draw(stack, out, c, light, none);
                stack.translate(0, -0.31, 0);
                stack.mulPose(Axis.XP.rotationDegrees(180));
                M.get("stump_waist").draw(stack, out, c, light, none);
            }
            case HEART -> { // still beating
                float t = (part.tickCount + partial) % 22 / 22, beat = 1 + 0.16F * (float) (Math.exp(-t * 14) + 0.7 * Math.exp(-Math.abs(t - 0.22) * 22));
                stack.translate(0, 0.09, 0);
                stack.mulPose(Axis.ZP.rotationDegrees(68 + roll));
                stack.scale(beat, beat, beat);
                M.get("heart").draw(stack, out, c, light, none);
            }
            default -> {}
        }
        stack.popPose();
    }

    private static void arm(PoseStack stack, VertexConsumer out, boolean left, int color, int light) {
        int none = OverlayTexture.NO_OVERLAY;
        stack.pushPose();
        stack.scale(left ? 1 : -1, 1, 1);
        stack.pushPose();
        stack.translate(0, 0.04, 0);
        stack.mulPose(Axis.XP.rotationDegrees(180));
        M.get("stump_arm").draw(stack, out, color, light, none);
        stack.popPose();
        M.get("upperarm").draw(stack, out, color, light, none);
        stack.translate(0, -0.36, 0);
        stack.mulPose(Axis.XP.rotationDegrees(-28));
        M.get("forearm").draw(stack, out, color, light, none);
        stack.translate(0, -0.36, 0);
        stack.mulPose(Axis.XP.rotationDegrees(-20));
        M.get("hand").draw(stack, out, color, light, none);
        stack.popPose();
    }

    /** The vanilla animal or villager lying on its side, with its head missing. */
    private void mob(BodyPart part, float partial, PoseStack stack, MultiBufferSource buffers, int light) {
        if (part.mobModel == null) {
            part.mobModel = EntityType.byString(part.mob()).map(t -> (Entity) t.create(part.level())).orElse(null);
            if (part.mobModel == null) return;
        }
        if (!(entityRenderDispatcher.getRenderer(part.mobModel) instanceof LivingEntityRenderer<?, ?> renderer) || !(part.mobModel instanceof LivingEntity living)) return;
        List<ModelPart> heads = new ArrayList<>();
        if (renderer.getModel() instanceof HeadedModel h) heads.add(h.getHead());
        else if (renderer.getModel() instanceof AgeableListModel<?> a) ((AgeableHeadAccess) a).gilla$headParts().forEach(heads::add);
        stack.translate(living.getBbHeight() * 0.4, living.getBbWidth() * 0.42, 0);
        stack.mulPose(Axis.ZP.rotationDegrees(90));
        heads.forEach(h -> h.visible = false);
        try {
            entityRenderDispatcher.getRenderer(living).render(living, 0, 0, stack, buffers, light);
        } finally {
            heads.forEach(h -> h.visible = true);
        }
    }
}
