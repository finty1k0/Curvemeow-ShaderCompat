package io.fin1k0.curvemeow.shadercompat.lod;

import com.mojang.logging.LogUtils;

import io.fin1k0.curvemeow.forge.Cells;
import io.fin1k0.curvemeow.forge.Coordinates;
import io.fin1k0.curvemeow.forge.Materials;
import io.fin1k0.curvemeow.forge.WorldQueries;
import io.fin1k0.curvemeow.geometry.V;
import io.fin1k0.curvemeow.shadercompat.lod.LodFiles.*;
import io.fin1k0.curvemeow.shadercompat.mixin.CarvedModelAccessor;
import io.fin1k0.curvemeow.sync.Wire;
import io.fin1k0.curvemeow.templates.Design;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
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
    private final Set<Column> resident = new HashSet<>();
    private LodDisk disk;
    private int total;
    private ClientLevel world;
    long revision;

    void reset(ClientLevel level) {
        if (world == level) return;
        invalidate();
        sections.clear();
        resident.clear();
        world = level;
        disk = level == null ? null : CacheLocation.open(level);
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

        for (long chunk : changed) {
            var column = new Column(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
            remove(column);
            Map<V, Cell> saved = new HashMap<>();
            for (var e : cells.chunk(chunk).entrySet()) {
                var pos = e.getKey();
                var c = e.getValue();
                BlockState state = c.block().defaultBlockState();
                var model = mc.getBlockRenderer().getBlockModel(state);
                var snapshot = model.getModelData(level, pos, state, ModelData.EMPTY);
                int block = level.getBrightness(LightLayer.BLOCK, pos.above());
                int sky = level.getBrightness(LightLayer.SKY, pos.above());
                if (disk != null)
                    saved.put(
                            Coordinates.v(pos),
                            new Cell(
                                    BuiltInRegistries.BLOCK.getKey(c.block()).toString(),
                                    c.design(),
                                    block,
                                    sky));
                if (snapshot != ModelData.EMPTY) add(pos, state, snapshot, c.design(), block, sky);
            }
            if (disk != null) disk.save(column, saved);
        }
        trim();
    }

    void restoreNear(Key camera) {
        if (disk == null) return;
        try {
            disk.pump(camera.x, camera.z, resident, this::restore);
        } catch (RuntimeException | LinkageError | AssertionError failure) {
            disk = null;
            LogUtils.getLogger()
                    .warn(
                            "[CMSC] Disk restore disabled for this level, keeping live snapshots",
                            failure);
        }
    }

    private void restore(Column key, Map<V, Cell> entries) {
        // Never call Cells.put/update for a cached record. It is strictly visual.
        remove(key);
        for (var e : entries.entrySet()) {
            var record = e.getValue();
            var pos = WorldQueries.pos(e.getKey());
            if (world.isOutsideBuildHeight(pos)) continue;
            var id = ResourceLocation.tryParse(record.block());
            if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) continue;
            var block = BuiltInRegistries.BLOCK.get(id);
            if (!Materials.allowed(block)) continue;
            var data =
                    ModelData.EMPTY
                            .derive()
                            .with(CarvedModelAccessor.cmsc$design(), record.design())
                            .build();
            add(
                    pos,
                    block.defaultBlockState(),
                    data,
                    record.design(),
                    record.blockLight(),
                    record.skyLight());
        }
        trim();
        if (resident.contains(key))
            LogUtils.getLogger()
                    .debug("[CMSC] Restored LOD column {} ({} cells)", key, entries.size());
    }

    private void add(
            BlockPos pos, BlockState state, ModelData model, Design design, int block, int sky) {
        int work = design.shape().mesh().triangles().size() + design.decals().size() * 8;
        var section = sections.computeIfAbsent(Key.at(pos), k -> new Section());
        section.cells.put(pos.immutable(), new LodSample(state, model, block, sky, work));
        resident.add(new Column(pos.getX() >> 4, pos.getZ() >> 4));
        revision++;
        total += work;
        section.dirty = true;
    }

    private void remove(Column column) {
        resident.remove(column);
        int x = column.x() >> 1, z = column.z() >> 1;
        long chunk = ChunkPos.asLong(column.x(), column.z());
        for (int y = world.getMinBuildHeight() >> 5;
                y <= ((world.getMaxBuildHeight() - 1) >> 5);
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

    private void trim() {
        while (sections.size() > 2048 || total > 524288) {
            var eldest = sections.entrySet().iterator();
            var section = eldest.next().getValue();
            section.clearGpu();
            for (var e : section.cells.entrySet()) {
                total -= e.getValue().cost();
                var pos = e.getKey();
                resident.remove(new Column(pos.getX() >> 4, pos.getZ() >> 4));
            }
            eldest.remove();
        }
    }
}
