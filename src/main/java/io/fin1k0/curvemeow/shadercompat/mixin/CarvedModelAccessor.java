package io.fin1k0.curvemeow.shadercompat.mixin;

import io.fin1k0.curvemeow.templates.Design;

import net.minecraftforge.client.model.data.ModelProperty;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Build model data for a distant block without inserting it into the live world. */
@Pseudo
@Mixin(targets = "io.fin1k0.curvemeow.client.CarvedModel", remap = false)
public interface CarvedModelAccessor {
    @Accessor(value = "SHAPE", remap = false)
    static ModelProperty<Design> cmsc$design() {
        throw new AssertionError("CarvedModel accessor unavailable");
    }
}
