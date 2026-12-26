package dev.misha.gillacraft.client.mixin;

import dev.misha.gillacraft.client.ApeMotion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "org.vivecraft.client_vr.gameplay.VRPlayer", remap = false)
abstract class VivecraftRoomMixin {
    /** Vivecraft would put the hitbox back on the room floor and step it up out of the ground; ApeMotion does this instead. */
    @Inject(method = "doPlayerMoveInRoom", at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void gilla$bodyFollowsHead(CallbackInfo ci) {
        if (ApeMotion.drivesBody()) ci.cancel();
    }
}
