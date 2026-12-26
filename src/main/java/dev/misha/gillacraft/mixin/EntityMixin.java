package dev.misha.gillacraft.mixin;

import dev.misha.gillacraft.ApeState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class EntityMixin {
    /** VR bodies hang from the headset: the hitbox floats above the room floor, so hands can reach the ground. */
    @Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
    private void gilla$hangFromHead(CallbackInfoReturnable<AABB> cir) {
        if (!((Object) this instanceof Player player)) return;
        ApeState s = ApeState.peek(player);
        if (!s.vr || player.isSleeping()) return;
        double w = s.monster ? 0.38 : 0.28, h = s.monster ? 1.45 : 0.98, y = player.getY() + s.lift;
        cir.setReturnValue(new AABB(player.getX() - w, y, player.getZ() - w, player.getX() + w, y + h, player.getZ() + w));
    }
}
