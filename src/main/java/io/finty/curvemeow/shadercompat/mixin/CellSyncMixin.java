package io.finty.curvemeow.shadercompat.mixin;

import io.finty.curvemeow.shadercompat.lod.*;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets = "io.finty.curvemeow.client.ClientSync", remap = false)
abstract class CellSyncMixin {

    @Inject(method = "receive", at = @At("TAIL"), require = 0)
    private static void cmsc$accept(@Coerce Object packet, CallbackInfo ci) {
        if (LodBridge.enabled()) LodBridge.snapshot(packet);
    }
}
