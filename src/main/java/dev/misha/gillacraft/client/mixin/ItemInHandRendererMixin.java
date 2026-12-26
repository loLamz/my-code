package dev.misha.gillacraft.client.mixin;

import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
abstract class ItemInHandRendererMixin {
    /** The bare human arm is replaced by the ape arms drawn in the world. */
    @Inject(method = "renderPlayerArm", at = @At("HEAD"), cancellable = true)
    private void gilla$noHumanArm(CallbackInfo ci) {
        ci.cancel();
    }
}
