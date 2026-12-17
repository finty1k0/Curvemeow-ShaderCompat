package io.fin1k0.curvemeow.shadercompat.lod;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.client.model.data.ModelData;

import java.util.*;

/**
 * Keep only client-authorized snapshots. Leaving render distance must not erase them. A subsequent
 * full snapshot replaces the entire chunk, including an empty one.
 */
final class SectionCache {
    record Key(int x, int y, int z) {
        static Key at(BlockPos p) {
            return new Key(p.getX() >> 5, p.getY() >> 5, p.getZ() >> 5);
        }

        static Key camera(double x, double y, double z) {
            return new Key(
                    (int) Math.floor(x / 32), (int) Math.floor(y / 32), (int) Math.floor(z / 32));
        }

        int distance(Key other) {
            int dx = x - other.x, dy = y - other.y, dz = z - other.z;
            if (LodTable.address(dx, dy, dz) < 0) return Integer.MAX_VALUE;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    static final class Section {
        final Map<BlockPos, LodSample> cells = new LinkedHashMap<>();
        boolean dirty = true;
        TileMesh gpu;

        void clearGpu() {
            if (gpu != null) gpu.free();
            gpu = null;
            dirty = true;
        }
    }

    final LinkedHashMap<Key, Section> sections = new LinkedHashMap<>(64, .75f, true);
    private int total;
    private ClientLevel world;
    long revision;

    void reset(ClientLevel level) {
        if (world == level) return;
        invalidate();
        sections.clear();
        world = level;
        total = 0;
    }

    void invalidate() {
        sections.values().forEach(Section::clearGpu);
        revision++;
    }

    void receive(Object data) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null) return;
        reset(level);
        var reply = (Wire.Reply) data;
        var cells = Cells.of(level);
        Set<Long> changed = new HashSet<>();
        if (reply.snapshot() != null) changed.add(reply.snapshot());
        for (var u : reply.updates()) changed.add(ChunkPos.asLong(u.target().pos()));
        if (changed.isEmpty()) return;
        // Only the vertical column of a received chunk can change. Empty terrain
        // snapshots should not scan all cached blocks or churn the GPU draw table.
        for (long chunk : changed) {
            int x = ChunkPos.getX(chunk) >> 1, z = ChunkPos.getZ(chunk) >> 1;
            for (int y = level.getMinBuildHeight() >> 5;
                    y <= ((level.getMaxBuildHeight() - 1) >> 5);
                    y++) {
                Key key = new Key(x, y, z);
                var section = sections.get(key);
                if (section == null) continue;
                var entries = section.cells.entrySet().iterator();
                while (entries.hasNext()) {
                    var e = entries.next();
                    if (chunk != ChunkPos.asLong(e.getKey())) continue;
                    total -= e.getValue().cost();
                    section.dirty = true;
                    entries.remove();
                    revision++;
                }
                if (section.cells.isEmpty()) {
                    section.clearGpu();
                    sections.remove(key);
                }
            }
        }
        for (long chunk : changed)
            cells.chunk(chunk)
                    .forEach(
                            (pos, c) -> {
                                BlockState state = c.block().defaultBlockState();
                                var model = mc.getBlockRenderer().getBlockModel(state);
                                var snapshot =
                                        model.getModelData(level, pos, state, ModelData.EMPTY);
                                if (snapshot == ModelData.EMPTY) return;
                                int work =
                                        c.mesh().triangles().size()
                                                + c.design().decals().size() * 8;
                                var sample =
                                        new LodSample(
                                                state,
                                                snapshot,
                                                level.getBrightness(LightLayer.BLOCK, pos.above()),
                                                level.getBrightness(LightLayer.SKY, pos.above()),
                                                work);
                                var section =
                                        sections.computeIfAbsent(Key.at(pos), k -> new Section());
                                section.cells.put(pos.immutable(), sample);
                                revision++;
                                total += work;
                                section.dirty = true;
                            });
        while (sections.size() > 2048 || total > 524288) {
            var eldest = sections.entrySet().iterator();
            var section = eldest.next().getValue();
            for (var sample : section.cells.values()) total -= sample.cost();
            section.clearGpu();
            eldest.remove();
        }
    }
}
