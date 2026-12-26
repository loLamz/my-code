package dev.misha.gillacraft.mixin;

import dev.misha.gillacraft.ApeState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class LivingEntityMixin {
    /** Keyboard gorillas climb any wall they push against, and cling to it while sneaking. */
    @Inject(method = "onClimbable", at = @At("RETURN"), cancellable = true)
    private void gilla$climbWalls(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || !((Object) this instanceof Player p) || p.isSpectator() || p.getAbilities().flying) return;
        ApeState s = ApeState.peek(p);
        if (s.vr || s.missing == (ApeState.LEFT | ApeState.RIGHT) || s.heldBy >= 0) return;
        if (p.horizontalCollision || p.isShiftKeyDown() && !p.onGround() && !p.level().noCollision(p, p.getBoundingBox().inflate(0.1, -0.1, 0.1)))
            cir.setReturnValue(true);
    }
}
