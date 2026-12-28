package io.finty.curvemeow.shadercompat.terrain;

import java.lang.invoke.MethodHandle;
import java.util.function.IntUnaryOperator;

/** Valid exclusively on the visiting thread while the origin and its neighbors are retained. */
final class SectionSamples implements IntUnaryOperator, AutoCloseable {
    private final Thread owner = Thread.currentThread();
    private Object view, mask;
    private final MethodHandle known, fetch, id;
    private int lastIndex = -1;
    private long lastValue;

    SectionSamples(
            Object view, Object mask, MethodHandle known, MethodHandle fetch, MethodHandle id) {
        this.view = view;
        this.mask = mask;
        this.known = known;
        this.fetch = fetch;
        this.id = id;
    }

    @Override
    public int applyAsInt(int index) {
        if (Thread.currentThread() != owner || view == null)
            throw new IllegalStateException("Expired terrain section");
        if (index < 0 || index >= 32768) throw new IndexOutOfBoundsException(index);
        try {
            if (!(boolean) known.invokeExact(mask, index)) return -1;
            lastValue = (long) fetch.invokeExact(view, index & 31, index >> 10, (index >> 5) & 31);
            lastIndex = index;
            return (int) id.invokeExact(lastValue);
        } catch (Throwable t) {
            if (t instanceof Error fatal) throw fatal;
            throw new IllegalStateException("Unable to sample NeoVoxy voxel", t);
        }
    }

    String biome(int index, BiomePalette palette) {
        if (Thread.currentThread() != owner || view == null)
            throw new IllegalStateException("Expired terrain section");
        if (index < 0 || index != lastIndex) {
            if (applyAsInt(index) < 0) return null;
        }
        return palette.name(lastValue);
    }

    @Override
    public void close() {
        view = null;
        mask = null;
    }
}
