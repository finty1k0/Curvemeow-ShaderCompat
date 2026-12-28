package io.finty.curvemeow.shadercompat.terrain;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;

/** Request-scoped, single-worker access to the existing client cache. Close on every exit. */
public final class TerrainReader implements AutoCloseable {
    private final NeoTerrain api;
    private final Object engine, mapper;
    private final AutoCloseable view;
    private boolean closed;
    private BiomePalette biomes;

    /** Returns null when no live cache is attached. Never creates an engine or a vanilla chunk. */
    public static TerrainReader open(Level level) throws ReflectiveOperationException {
        NeoTerrain api = new NeoTerrain();
        Object engine = api.current.invoke(null, level);
        if (engine == null || !(boolean) api.live.invoke(engine)) return null;
        return new TerrainReader(api, engine);
    }

    private TerrainReader(NeoTerrain api, Object engine) throws ReflectiveOperationException {
        this.api = api;
        this.engine = engine;
        view = (AutoCloseable) api.view.newInstance();
        mapper = api.mapper.invoke(engine);
        api.retain.invoke(engine);
    }

    /**
     * Read a 32³ section in LOD coordinates (voxel width 1 &lt;&lt; lod blocks). Index (y &lt;&lt;
     * 10) | (z &lt;&lt; 5) | x. -1 unknown, 0 known air, positive values are local to this reader.
     * False means the entire section is missing.
     */
    public boolean read(int lod, int x, int y, int z, int[] out) throws Exception {
        if (out.length != 32768) throw new IllegalArgumentException("Expected 32 cubed samples");
        int status = access(lod, x, y, z, out, null);
        if (status <= 0) Arrays.fill(out, status);
        return status >= 0;
    }

    /**
     * Visit selected samples without copying or resolving an entire section. The callback is
     * synchronous, its index operator expires on return. Result -1 means missing, 0 means fully
     * known air (neither invokes the callback), 1 means visited. Same index layout as read.
     */
    public int visit(int lod, int x, int y, int z, Consumer<IntUnaryOperator> receiver)
            throws Exception {
        return access(lod, x, y, z, null, java.util.Objects.requireNonNull(receiver));
    }

    private boolean visiting;

    /**
     * Optional name lookup for selected samples. Null means unknown. Both operators expire when the
     * callback returns. The palette is requested only for biome-aware surveys.
     */
    public int visitBiomes(
            int lod,
            int x,
            int y,
            int z,
            BiConsumer<IntUnaryOperator, IntFunction<String>> receiver)
            throws Exception {
        if (closed) throw new IllegalStateException("Reader closed");
        if (biomes == null) biomes = BiomePalette.load(mapper);
        return access(
                lod,
                x,
                y,
                z,
                null,
                samples -> receiver.accept(samples, index -> samples.biome(index, biomes)));
    }

    private int access(
            int lod, int x, int y, int z, int[] out, Consumer<? super SectionSamples> receiver)
            throws Exception {
        if (closed) throw new IllegalStateException("Reader closed");
        if (visiting) throw new IllegalStateException("Nested terrain visit");
        if (lod < 0
                || lod > 4
                || y < -128
                || y > 127
                || x < -8388608
                || x > 8388607
                || z < -8388608
                || z > 8388607) throw new IllegalArgumentException("Invalid NeoVoxy section");
        Object section = api.acquire.invoke(engine, lod, x, y, z);
        if (section == null) return -1;
        visiting = true;
        try (var borrowed = view) {
            Object mask = api.coverage.invoke(section);
            if (receiver != null
                    && (int) api.mode.invoke(mask) == 1
                    && (int) api.blocks.invoke(section) == 0
                    && (byte) api.children.invoke(section) == 0) return 0;
            api.open.invoke(borrowed, engine, section);
            // SurfaceWorldView resolves uniform storage and surface carriers. Its array
            // may alias a live section or view scratch space and must never escape.
            if (receiver == null)
                NeoTerrain.decode((long[]) api.data.invoke(borrowed), mask, api.known, api.id, out);
            else
                try (var samples =
                        new SectionSamples(borrowed, mask, api.known, api.voxel, api.id)) {
                    receiver.accept(samples);
                }
            return 1;
        } finally {
            visiting = false;
            api.drop.invoke(section);
        }
    }

    public BlockState state(int id) throws ReflectiveOperationException {
        if (closed) throw new IllegalStateException("Reader closed");
        if (id <= 0) throw new IllegalArgumentException("Expected a material ID");
        return (BlockState) api.block.invoke(mapper, id);
    }

    @Override
    public void close() throws ReflectiveOperationException {
        if (visiting) throw new IllegalStateException("Terrain visit still in progress");
        if (!closed) {
            closed = true;
            api.release.invoke(engine);
        }
    }
}
