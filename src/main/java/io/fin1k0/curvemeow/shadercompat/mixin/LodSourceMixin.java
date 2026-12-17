package io.fin1k0.curvemeow.shadercompat.mixin;

import io.fin1k0.curvemeow.shadercompat.lod.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.gl.shader.ShaderLoader", remap = false)
abstract class LodSourceMixin {

    @Inject(
            method = "parse(Ljava/lang/String;)Ljava/lang/String;",
            at = @At("RETURN"),
            cancellable = true,
            require = 0)
    private static void cmsc$lodSource(String path, CallbackInfoReturnable<String> ci) {
        if (LodBridge.enabled()) ci.setReturnValue(LodShaders.patch(path, ci.getReturnValue()));
    }
}
