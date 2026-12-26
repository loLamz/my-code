package dev.misha.gillacraft.mixin;

import dev.misha.gillacraft.ApeState;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
abstract class PlayerMixin {
    @Unique private static final EntityDimensions gilla$APE = EntityDimensions.scalable(0.6F, 1.12F).withEyeHeight(0.92F);
    @Unique private static final EntityDimensions gilla$MONSTER = EntityDimensions.scalable(0.78F, 1.75F).withEyeHeight(1.5F);

    @Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
    private void gilla$size(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (pose != Pose.STANDING && pose != Pose.CROUCHING) return;
        ApeState s = ApeState.peek((Player) (Object) this);
        // Vivecraft measures the room against vanilla height; in VR only the hitbox changes (EntityMixin).
        if (!s.vr) cir.setReturnValue(s.monster ? gilla$MONSTER : gilla$APE);
    }

    /** In VR the entity position is under the floor, so vanilla would think there's no headroom and force a crawl. */
    @Inject(method = "canPlayerFitWithinBlocksAndEntitiesWhen", at = @At("HEAD"), cancellable = true)
    private void gilla$noForcedCrawl(Pose pose, CallbackInfoReturnable<Boolean> cir) {
        if (ApeState.peek((Player) (Object) this).vr) cir.setReturnValue(true);
    }

    /** No punching trees: the axes are in the maze. */
    @Inject(method = "getDestroySpeed", at = @At("HEAD"), cancellable = true)
    private void gilla$noPunchingTrees(BlockState state, CallbackInfoReturnable<Float> cir) {
        if (state.is(BlockTags.LOGS) && !(((Player) (Object) this).getMainHandItem().getItem() instanceof AxeItem)) cir.setReturnValue(0F);
    }
}
