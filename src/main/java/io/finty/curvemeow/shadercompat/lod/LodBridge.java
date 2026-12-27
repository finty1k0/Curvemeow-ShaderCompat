package io.finty.curvemeow.shadercompat.lod;

import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Activate only if both mods and the supported render hook are present. */
@Mod.EventBusSubscriber(modid = "curvemeow_shader_compat", value = Dist.CLIENT)
public final class LodBridge {
    private static NeoHooks api;
    private static SectionCache cache;
    private static LodRenderer renderer;
    private static Object pipeline, viewport;
    private static int shader;
    private static boolean bound, reported;

    public static boolean enabled() {
        return api != null;
    }

    public static void install() {
        if (Boolean.getBoolean("cmsc.disableLod")) return;
        try {
            Class.forName(
                    "io.finty.curvemeow.client.ClientGeometry",
                    false,
                    LodBridge.class.getClassLoader());
            var hooks = new NeoHooks();
            hooks.register(LodBridge::callback);
            cache = new SectionCache();
            cache.subscribe(LodBridge::enabled, LodBridge::fail);
            renderer = new LodRenderer();
            api = hooks;
            LogUtils.getLogger().info("[CMSC] NeoVoxy LOD0 hook installed");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private static Object callback(Object proxy, java.lang.reflect.Method method, Object[] args) {
        switch (method.getName()) {
            case "render" -> render(args[0], args[1], (Integer) args[2]);
            case "onResourceReload" -> reload();
            case "equals" -> {
                return proxy == args[0];
            }
            case "hashCode" -> {
                return System.identityHashCode(proxy);
            }
            case "toString" -> {
                return "Curvemeow LOD0";
            }
        }
        return null;
    }

    static void fail(Throwable e) {
        api = null;
        try {
            clear();
        } catch (RuntimeException | LinkageError cleanup) {
            if (cleanup != e) e.addSuppressed(cleanup);
        }
        LogUtils.getLogger().warn("[CMSC] Optional LOD bridge disabled. Keeping normal terrain", e);
    }

    public static void begin(Object owner, Object view) {
        pipeline = viewport = null;
        bound = false;
        if (!enabled()) return;
        try {
            var level = Minecraft.getInstance().level;
            cache.reset(level);
            if (level == null) {
                renderer.release();
                return;
            }
            if (api.curve.getInt(api.config.get(null)) >= 50) return;
            var center =
                    SectionCache.Key.camera(
                            api.x.getDouble(view), api.y.getDouble(view), api.z.getDouble(view));
            cache.restoreNear(center);
            if (!renderer.prepare(cache, center)) return;
            shader = (Integer) api.id.invoke(api.shader.invoke(null, owner));
            if (shader == 0) return;
            pipeline = owner;
            viewport = view;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    public static void bind() {
        if (pipeline == null) return;
        try {
            bound |= renderer.bind();
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    public static void unbind() {
        if (renderer != null) {
            try {
                renderer.unbind();
            } catch (RuntimeException | LinkageError e) {
                fail(e);
            }
        }
    }

    static void render(Object owner, Object view, int depth) {
        if (!bound || owner != pipeline || view != viewport) return;
        try {
            renderer.draw(api, view, depth, shader);
            if (!reported) {
                reported = true;
                LogUtils.getLogger().info("[CMSC] Curvemeow LOD0 batches submitted");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            fail(e);
        } finally {
            pipeline = viewport = null;
        }
    }

    static void reload() {
        pipeline = viewport = null;
        bound = false;
        if (renderer != null) renderer.release();
    }

    private static void clear() {
        if (cache != null) cache.reset(null);
        reload();
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut e) {
        clear();
    }

    @SubscribeEvent
    public static void unload(LevelEvent.Unload e) {
        if (e.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel) clear();
    }
}
