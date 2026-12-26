package dev.misha.gillacraft.client.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.misha.gillacraft.client.ApeRenderer;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderDispatcher.class)
abstract class EntityRenderDispatcherMixin {
    /** Wrapping the call catches the vanilla player renderer and Vivecraft's replacements alike. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;render(Lnet/minecraft/world/entity/Entity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
    private void gilla$drawApe(EntityRenderer<Entity> renderer, Entity entity, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light, Operation<Void> original) {
        if (entity instanceof AbstractClientPlayer player && !player.isSpectator()) {
            ApeRenderer.render(player, partial, pose, buffers, light);
            @SuppressWarnings("unchecked") RendererAccess<Entity> access = (RendererAccess<Entity>) renderer;
            if (ApeRenderer.showsName(player) && access.gilla$shouldShowName(player))
                access.gilla$renderNameTag(player, player.getDisplayName(), pose, buffers, light, partial);
        } else original.call(renderer, entity, yaw, partial, pose, buffers, light);
    }
}
