package io.finty.curvemeow.shadercompat.mixin;

import io.finty.curvemeow.shadercompat.client.OculusAdapter;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.shaderpack.include.IncludeGraph", remap = false)
abstract class IncludeGraphMixin {
    @Inject(method = "readFile", at = @At("HEAD"), cancellable = true)
    private static void cmsc$read(Path file, CallbackInfoReturnable<String> ci) {
        String source = OculusAdapter.source(file);
        if (source != null) ci.setReturnValue(source);
    }
}
