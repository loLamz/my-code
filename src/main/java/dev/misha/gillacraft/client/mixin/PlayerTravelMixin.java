package dev.misha.gillacraft.client.mixin;

import dev.misha.gillacraft.client.ApeMotion;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class PlayerTravelMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void gilla$armsDriveTheBody(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player && ApeMotion.travel(player)) ci.cancel();
    }

    @Inject(method = "travel", at = @At("RETURN"))
    private void gilla$afterTravel(Vec3 input, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer player) ApeMotion.afterVanillaTravel(player);
    }
}
