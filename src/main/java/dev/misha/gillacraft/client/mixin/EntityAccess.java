package dev.misha.gillacraft.client.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Entity.class)
public interface EntityAccess {
    @Invoker("collide") Vec3 gilla$collide(Vec3 move);
    @Invoker("makeBoundingBox") AABB gilla$box();
    @Invoker("checkInsideBlocks") void gilla$touchBlocks();
}
