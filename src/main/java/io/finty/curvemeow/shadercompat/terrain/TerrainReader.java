package io.finty.curvemeow.shadercompat.terrain;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/** Request-scoped, single-worker access to the existing client cache. Close on every exit. */
public final class TerrainReader implements AutoCloseable {
    private final NeoTerrain api;
    private final Object engine, mapper;
    private final AutoCloseable view;
    private boolean closed;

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
        if (closed) throw new IllegalStateException("Reader closed");
        if (lod < 0
                || lod > 4
                || out.length != 32768
                || y < -128
                || y > 127
                || x < -8388608
                || x > 8388607
                || z < -8388608
                || z > 8388607) throw new IllegalArgumentException("Invalid NeoVoxy section");
        Object section = api.acquire.invoke(engine, lod, x, y, z);
        if (section == null) {
            Arrays.fill(out, -1);
            return false;
        }
        try (var borrowed = view) {
            api.open.invoke(borrowed, engine, section);
            // SurfaceWorldView resolves uniform storage and surface carriers. Its array
            // may alias a live section or view scratch space and must never escape.
            Object mask = api.coverage.invoke(section);
            NeoTerrain.decode((long[]) api.data.invoke(borrowed), mask, api.known, api.id, out);
            return true;
        } finally {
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
        if (!closed) {
            closed = true;
            api.release.invoke(engine);
        }
    }
}
