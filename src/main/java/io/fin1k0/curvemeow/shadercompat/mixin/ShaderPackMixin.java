package io.fin1k0.curvemeow.shadercompat.mixin;

import io.fin1k0.curvemeow.shadercompat.client.OculusAdapter;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.ShaderPack", remap = false)
abstract class ShaderPackMixin {
    @Inject(method = "readProperties", at = @At("HEAD"), cancellable = true)
    private static void cmsc$properties(Path root, String name, CallbackInfoReturnable<String> ci) {
        String source = OculusAdapter.properties(root, name);
        if (source != null) ci.setReturnValue(source);
    }
}
