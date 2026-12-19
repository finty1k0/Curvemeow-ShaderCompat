package io.finty.curvemeow.shadercompat.mixin;

import io.finty.curvemeow.templates.Design;

import net.minecraftforge.client.model.data.ModelProperty;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Build model data for a distant block without inserting it into the live world. */
@Pseudo
@Mixin(targets = "io.finty.curvemeow.client.CarvedModel", remap = false)
public interface CarvedModelAccessor {
    @Accessor(value = "SHAPE", remap = false)
    static ModelProperty<Design> cmsc$design() {
        throw new AssertionError("CarvedModel accessor unavailable");
    }
}
