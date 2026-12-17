package io.fin1k0.curvemeow.shadercompat.mixin;

import io.fin1k0.curvemeow.shadercompat.lod.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(
        targets = "me.cortex.voxy.client.core.rendering.section.backend.mdic.MDICSectionRenderer",
        remap = false)
abstract class LodTerrainMixin {

    @Inject(
            method = "renderTerrain",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICSectionRenderer;bindRenderingBuffers(Lme/cortex/voxy/client/core/rendering/section/backend/mdic/MDICViewport;)V",
                            shift = At.Shift.AFTER),
            require = 0)
    private void cmsc$bind(CallbackInfo ci) {
        LodBridge.bind();
    }

    @Inject(method = "renderTerrain", at = @At("RETURN"), require = 0)
    private void cmsc$unbind(CallbackInfo ci) {
        LodBridge.unbind();
    }
}
