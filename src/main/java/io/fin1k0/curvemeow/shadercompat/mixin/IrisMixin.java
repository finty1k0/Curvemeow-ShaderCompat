package io.fin1k0.curvemeow.shadercompat.mixin;

import io.fin1k0.curvemeow.shadercompat.client.OculusAdapter;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

import java.io.IOException;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.Iris", remap = false)
abstract class IrisMixin {
    @Shadow
    public static void reload() throws IOException {
        throw new AssertionError();
    }

    @Shadow
    public static boolean isFallback() {
        throw new AssertionError();
    }

    @Inject(method = "loadShaderpack", at = @At("HEAD"))
    private static void cmsc$reset(CallbackInfo ci) {
        OculusAdapter.reset();
    }

    @Inject(method = "loadExternalShaderpack", at = @At("HEAD"))
    private static void cmsc$start(String name, CallbackInfoReturnable<Boolean> ci) {
        OculusAdapter.start(name);
    }

    @Inject(method = "loadExternalShaderpack", at = @At("RETURN"))
    private static void cmsc$finish(String name, CallbackInfoReturnable<Boolean> ci) {
        OculusAdapter.finish(ci.getReturnValueZ(), IrisMixin::reload);
    }

    @Inject(method = "createPipeline", at = @At("RETURN"))
    private static void cmsc$fallback(CallbackInfoReturnable<Object> ci) {
        if (isFallback()) OculusAdapter.failure(IrisMixin::reload);
    }
}
