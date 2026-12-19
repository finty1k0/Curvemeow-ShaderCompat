package io.finty.curvemeow.shadercompat.mixin;

import io.finty.curvemeow.shadercompat.lod.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.AbstractRenderPipeline", remap = false)
abstract class LodPipelineMixin {

    @Inject(method = "runPipeline", at = @At("HEAD"), require = 0)
    private void cmsc$frame(
            @Coerce Object viewport, int target, int width, int height, CallbackInfo ci) {
        LodBridge.begin(this, viewport);
    }
}
