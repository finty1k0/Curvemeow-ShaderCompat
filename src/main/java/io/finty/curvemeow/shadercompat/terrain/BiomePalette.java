package io.finty.curvemeow.shadercompat.terrain;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;

/**
 * Request-local snapshot. A new mapper entry appearing mid-survey stays unknown until next call.
 */
record BiomePalette(MethodHandle biomeId, String[] names) {
    static BiomePalette load(Object mapper) throws ReflectiveOperationException {
        var type = mapper.getClass();
        var method = type.getMethod("getBiomeEntries");
        var entries = (Object[]) method.invoke(mapper);
        var field = method.getReturnType().getComponentType().getField("biome");
        String[] names = new String[entries.length];
        for (int i = 0; i < entries.length; i++)
            if (entries[i] != null) names[i] = (String) field.get(entries[i]);
        return new BiomePalette(
                MethodHandles.lookup().unreflect(type.getMethod("getBiomeId", long.class)), names);
    }

    String name(long value) {
        try {
            int id = (int) biomeId.invokeExact(value);
            return id >= 0 && id < names.length ? names[id] : null;
        } catch (Throwable t) {
            if (t instanceof Error fatal) throw fatal;
            throw new IllegalStateException("Cannot decode NeoVoxy biome", t);
        }
    }
}
