package io.fin1k0.curvemeow.shadercompat.lod;

import org.joml.Matrix4f;

import java.lang.reflect.*;

/** Resolve the optional client API once. There is no compile-time Voxy dependency. */
final class NeoHooks {
    private static Class<?> type(String id) throws ClassNotFoundException {
        return Class.forName("me.cortex.voxy.client." + id, false, NeoHooks.class.getClassLoader());
    }

    final Field x, y, z, matrix, config, curve;
    final Method shader, id, textures, transform;

    NeoHooks() throws ReflectiveOperationException {
        Class<?> viewport = type("core.rendering.Viewport");
        x = viewport.getField("cameraX");
        y = viewport.getField("cameraY");
        z = viewport.getField("cameraZ");
        matrix = viewport.getField("MVP");
        Class<?> cfg = type("config.VoxyConfig");
        config = cfg.getField("CONFIG");
        curve = cfg.getField("earthCurveRatio");
        Class<?> material = type("compat.distant.DistantBlockShader");
        shader = material.getMethod("get", type("core.AbstractRenderPipeline"));
        id = shader.getReturnType().getMethod("id");
        textures = material.getMethod("bindTextures");
        transform = material.getMethod("uploadTransform", Matrix4f.class);
    }

    void register(InvocationHandler callback) throws ReflectiveOperationException {
        Class<?> api = type("compat.LodPipelineHooks"),
                renderer = type("compat.LodPipelineHooks$Renderer");
        renderer.getMethod(
                "render",
                type("core.AbstractRenderPipeline"),
                type("core.rendering.Viewport"),
                int.class);
        Object listener =
                Proxy.newProxyInstance(
                        renderer.getClassLoader(), new Class<?>[] {renderer}, callback);
        api.getMethod("register", renderer).invoke(null, listener);
    }
}
