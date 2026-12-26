package dev.misha.gillacraft.client.mixin;

import net.minecraft.client.model.AgeableListModel;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(AgeableListModel.class)
public interface AgeableHeadAccess {
    @Invoker("headParts") Iterable<ModelPart> gilla$headParts();
}
