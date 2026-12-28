package io.finty.curvemeow.shadercompat.terrain;

import net.minecraft.world.level.Level;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/** NeoVoxy's optional CPU API. No shader, renderer or raw storage dependencies. */
final class NeoTerrain {
    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName("me.cortex.voxy." + name, false, NeoTerrain.class.getClassLoader());
    }

    final Method current, live, retain, release, mapper, block, acquire, drop, coverage, open, data;
    final Constructor<?> view;
    final Method mode, blocks, children;
    final MethodHandle known, id, voxel;

    NeoTerrain() throws ReflectiveOperationException {
        Class<?> engine = type("common.world.WorldEngine"),
                section = type("common.world.WorldSection");
        Class<?> surface = type("common.world.SurfaceWorldView"),
                mappings = type("common.world.other.Mapper");
        current = type("commonImpl.WorldIdentifier").getMethod("ofEngineNullable", Level.class);
        live = engine.getMethod("isLive");
        retain = engine.getMethod("acquireRef");
        release = engine.getMethod("releaseRef");
        mapper = engine.getMethod("getMapper");
        block = mappings.getMethod("getBlockStateFromBlockId", int.class);
        acquire = engine.getMethod("acquireIfExists", int.class, int.class, int.class, int.class);
        drop = section.getMethod("release");
        coverage = section.getMethod("getSurfaceData");
        mode = coverage.getReturnType().getMethod("mode");
        blocks = section.getMethod("getNonEmptyBlockCount");
        children = section.getMethod("getNonEmptyChildren");
        view = surface.getConstructor();
        open = surface.getMethod("open", engine, section);
        data = surface.getMethod("sectionData");
        var lookup = MethodHandles.lookup();
        known =
                lookup.unreflect(coverage.getReturnType().getMethod("isKnownVoxel", int.class))
                        .asType(MethodType.methodType(boolean.class, Object.class, int.class));
        id = lookup.unreflect(mappings.getMethod("getBlockId", long.class));
        voxel =
                lookup.unreflect(surface.getMethod("get", int.class, int.class, int.class))
                        .asType(
                                MethodType.methodType(
                                        long.class, Object.class, int.class, int.class, int.class));
    }

    // Resolve coverage and palette indices without per-voxel reflection or boxing.
    static void decode(
            long[] data, Object coverage, MethodHandle known, MethodHandle id, int[] out) {
        try {
            for (int i = 0; i < out.length; i++)
                out[i] =
                        (boolean) known.invokeExact(coverage, i)
                                ? (int) id.invokeExact(data[i])
                                : -1;
        } catch (Throwable t) {
            if (t instanceof Error fatal) throw fatal;
            throw new IllegalStateException("NeoVoxy voxel decoding failed", t);
        }
    }
}
