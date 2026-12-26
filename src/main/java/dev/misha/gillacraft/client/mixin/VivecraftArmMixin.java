package dev.misha.gillacraft.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.vivecraft.client_vr.render.VRArmRenderer", remap = false)
abstract class VivecraftArmMixin {
    /** Hides Vivecraft's block arms (items in hand still show). It overrides vanilla methods, so both names are listed. */
    @Inject(method = {"renderRightHand", "renderLeftHand", "method_4220", "method_4221"}, at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void gilla$noBlockArms(CallbackInfo ci) {
        ci.cancel();
    }
}
