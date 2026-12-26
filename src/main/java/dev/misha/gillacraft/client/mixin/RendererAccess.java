package dev.misha.gillacraft.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(EntityRenderer.class)
public interface RendererAccess<T extends Entity> {
    @Invoker("shouldShowName") boolean gilla$shouldShowName(T entity);
    @Invoker("renderNameTag") void gilla$renderNameTag(T entity, Component name, PoseStack pose, MultiBufferSource buffers, int light, float partial);
}
