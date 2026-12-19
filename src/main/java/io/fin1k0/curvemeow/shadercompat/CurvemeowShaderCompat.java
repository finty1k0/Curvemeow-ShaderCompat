package io.fin1k0.curvemeow.shadercompat;

import com.mojang.logging.LogUtils;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(CurvemeowShaderCompat.ID)
public final class CurvemeowShaderCompat {
    public static final String ID = "curvemeow_shader_compat";

    @Mod.EventBusSubscriber(modid = ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Client {
        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            ModList mods = ModList.get();
            if (mods.isLoaded("curvemeow") && mods.isLoaded("voxy"))
                event.enqueueWork(io.fin1k0.curvemeow.shadercompat.lod.LodBridge::install);
            LogUtils.getLogger()
                    .info(
                            "Curvemeow Shader Compat loaded (Curvemeow={}, Embeddium={},"
                                    + " Oculus={}).",
                            mods.isLoaded("curvemeow"),
                            mods.isLoaded("embeddium"),
                            mods.isLoaded("oculus"));
        }
    }
}
