package dev.misha.gillacraft.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hand-driven movement launches, climbs and hangs in ways vanilla reads as cheating and rubber-bands.
 * shortcut: movement is trusted from the client, add real checks before running this on a public server
 */
@Mixin(ServerGamePacketListenerImpl.class)
abstract class ServerMoveMixin {
    @Shadow private boolean clientIsFloating;

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isChangingDimension()Z"))
    private boolean gilla$trustSpeed(boolean original) {
        return true;
    }

    @ModifyExpressionValue(method = "handleMovePlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;isPlayerCollidingWithAnythingNew(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/world/phys/AABB;DDD)Z"))
    private boolean gilla$trustPosition(boolean original) {
        return false;
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void gilla$hangingIsNotFlying(CallbackInfo ci) {
        clientIsFloating = false;
    }
}
