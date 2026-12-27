package io.finty.curvemeow.shadercompat.lod;

import com.mojang.logging.LogUtils;

import io.finty.curvemeow.client.ClientGeometry;
import io.finty.curvemeow.forge.Cells;
import io.finty.curvemeow.forge.Coordinates;
import io.finty.curvemeow.forge.Materials;
import io.finty.curvemeow.forge.WorldQueries;
import io.finty.curvemeow.geometry.V;
import io.finty.curvemeow.render.SectionGeometry;
import io.finty.curvemeow.shadercompat.lod.LodFiles.*;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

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

    // Eight independently invalidated CPU meshes share one NeoVoxy lookup and GPU batch.
    static final class Child {
        final Map<BlockPos, LodSample> cells;
        final int cost;
        final boolean indexed;
        final SectionGeometry geometry;

        Child(Map<BlockPos, LodSample> cells) {
            geometry = null;
            this.cells = Map.copyOf(cells);
            cost = cells.values().stream().mapToInt(LodSample::cost).sum();
            indexed = cells.values().stream().anyMatch(s -> s.input().binding() != null);
        }

        private Child(Child source, SectionGeometry geometry) {
            this.cells = source.cells;
            this.cost = source.cost;
            this.indexed = source.indexed;
            this.geometry = geometry;
        }

        boolean matches(SectionGeometry g) {
            if (g == null || g.cells().size() != cells.size()) return false;
            for (var e : cells.entrySet()) {
                var actual = g.cells().get(e.getKey());
                if (actual == null
                        || actual.design() != e.getValue().input().design()
                        || actual.binding() != e.getValue().input().binding()) return false;
            }
            return true;
        }
    }

    /** Read-only to the renderer. Child identity changes when its samples or mesh change. */
    static final class Tile {
        private final Map<Long, Child> children = new LinkedHashMap<>();
        private final Collection<Child> view =
                Collections.unmodifiableCollection(children.values());
        private long version;

        Collection<Child> children() {
            return view;
        }

        long version() {
            return version;
        }
    }

    private final LinkedHashMap<Key, Tile> sections = new LinkedHashMap<>(64, .75f, true);
    private final Map<Key, Tile> view = Collections.unmodifiableMap(sections);
    private final Set<Column> resident = new HashSet<>();
    private final Map<Long, Child> pending = new LinkedHashMap<>();
    private final ArrayDeque<Build> builds = new ArrayDeque<>();
    private static final ExecutorService worker =
            Executors.newSingleThreadExecutor(
                    job -> {
                        var t = new Thread(job, "Curvemeow LOD sections");
                        t.setDaemon(true);
                        return t;
                    });

    private record Build(long key, Child child, CompletableFuture<SectionGeometry> result) {}

    private LodDisk disk;
    private int total;
    private ClientLevel world;
    private long revision;

    long revision() {
        return revision;
    }

    Map<Key, Tile> tiles() {
        return view;
    }

    void reset(ClientLevel level) {
        if (world == level) return;
        revision++;
        sections.clear();
        resident.clear();
        pending.clear();
        for (var build : builds) build.result.cancel(false);
        builds.clear();
        world = level;
        disk = level == null ? null : CacheLocation.open(level);
        total = 0;
    }

    void subscribe(BooleanSupplier enabled, Consumer<Throwable> failure) {
        ClientGeometry.listen(
                new ClientGeometry.Listener() {
                    public void changed(
                            ClientLevel level, long column, Set<Long> keys, boolean reset) {
                        if (!enabled.getAsBoolean()) return;
                        try {
                            receive(level, column, keys, reset);
                        } catch (RuntimeException | LinkageError e) {
                            failure.accept(e);
                        }
                    }

                    public void ready(ClientLevel level, SectionGeometry geometry) {
                        if (!enabled.getAsBoolean() || level != world) return;
                        var key = geometry.key();
                        var section = sections.get(parent(key));
                        if (section == null) return;
                        var child = section.children.get(key);
                        if (child != null && child.indexed && child.matches(geometry))
                            publish(key, child, geometry);
                    }
                });
    }

    private void receive(ClientLevel level, long key, Set<Long> keys, boolean replace) {
        reset(level);
        var column = new Column(ChunkPos.getX(key), ChunkPos.getZ(key));
        boolean full = replace || !resident.contains(column);
        if (full) remove(column);
        var samples = new LinkedHashMap<Long, Map<BlockPos, LodSample>>();
        Map<V, Cell> saved = new HashMap<>();
        for (var e : Cells.of(level).chunk(key).entrySet()) {
            var pos = e.getKey();
            long child = SectionGeometry.section(pos);
            if (!full && !keys.contains(child) && disk == null) continue;
            var c = e.getValue();
            int light = sampleLight(level, pos);
            int block = light & 15, sky = light >>> 4;
            if (disk != null)
                saved.put(
                        Coordinates.v(pos),
                        new Cell(
                                BuiltInRegistries.BLOCK.getKey(c.block()).toString(),
                                c.design(),
                                block,
                                sky,
                                c.surface()));
            if (full || keys.contains(child))
                samples.computeIfAbsent(child, k -> new LinkedHashMap<>())
                        .put(
                                pos,
                                new LodSample(
                                        c.block().defaultBlockState(),
                                        new SectionGeometry.Input(c.design(), c.surface()),
                                        block,
                                        sky));
        }
        if (!full) for (long child : keys) if (!samples.containsKey(child)) replace(child, null);
        samples.forEach((child, data) -> replace(child, new Child(data)));
        if (disk != null) disk.save(column, saved);
        trim();
    }

    private static final net.minecraft.core.Direction[] SIDES =
            net.minecraft.core.Direction.values();

    // A wall can be opaque overhead and fully exposed on its sides. Never sample an
    // unloaded neighboring column or use a global full-bright fallback underground.
    private static int sampleLight(ClientLevel level, BlockPos pos) {
        int block = 0, sky = 0;
        for (var side : SIDES) {
            var sample = pos.relative(side);
            if (level.getChunkSource().getChunkNow(sample.getX() >> 4, sample.getZ() >> 4) == null)
                continue;
            block = Math.max(block, level.getBrightness(LightLayer.BLOCK, sample));
            sky = Math.max(sky, level.getBrightness(LightLayer.SKY, sample));
            if (block == 15 && sky == 15) break;
        }
        return block | (sky << 4);
    }

    private static Key parent(long key) {
        return Key.at(SectionPos.of(key).origin());
    }

    void replace(long key, Child next) {
        pending.remove(key);
        var parent = parent(key);
        var tile = sections.get(parent);
        if (tile == null) {
            if (next == null) return;
            sections.put(parent, tile = new Tile());
        }
        var old = tile.children.remove(key);
        if (old != null) total -= old.cost;
        if (next != null) {
            var origin = SectionPos.of(key).origin();
            resident.add(new Column(origin.getX() >> 4, origin.getZ() >> 4));
            total += next.cost;
            if (next.indexed) {
                var live = ClientGeometry.section(key);
                if (next.matches(live)) next = new Child(next, live);
                else pending.put(key, next);
            }
            tile.children.put(key, next);
        }
        tile.version = ++revision;
        if (tile.children.isEmpty()) sections.remove(parent);
    }

    void publish(long key, Child child, SectionGeometry geometry) {
        var tile = sections.get(parent(key));
        if (tile == null || tile.children.get(key) != child || child.geometry == geometry) return;
        pending.remove(key);
        tile.children.put(key, new Child(child, geometry));
        tile.version = ++revision;
    }

    // Disk entries and columns that left the live world before publication build independently.
    private void pump() {
        while (!builds.isEmpty() && builds.getFirst().result().isDone()) {
            var b = builds.removeFirst();
            try {
                publish(b.key, b.child, b.result.join());
            } catch (CompletionException ex) {
                LogUtils.getLogger().warn("Skipping invalid LOD section", ex.getCause());
            }
        }
        for (var it = pending.entrySet().iterator(); it.hasNext() && builds.size() < 2; ) {
            var e = it.next();
            long key = e.getKey();
            var child = e.getValue();
            var origin = SectionPos.of(key).origin();
            if (world.getChunkSource().getChunkNow(origin.getX() >> 4, origin.getZ() >> 4) != null
                    && Cells.of(world).at(child.cells.keySet().iterator().next()) != null) continue;
            it.remove();
            long stamp = revision;
            builds.add(
                    new Build(
                            key,
                            child,
                            CompletableFuture.supplyAsync(
                                    () -> {
                                        var input = new HashMap<BlockPos, SectionGeometry.Input>();
                                        child.cells.forEach((pos, s) -> input.put(pos, s.input()));
                                        return SectionGeometry.build(key, stamp, input);
                                    },
                                    worker)));
        }
    }

    void restoreNear(Key camera) {
        if (disk != null)
            try {
                disk.pump(camera.x, camera.z, resident, this::restore);
            } catch (RuntimeException | LinkageError | AssertionError failure) {
                disk = null;
                LogUtils.getLogger().warn("[CMSC] Disk restore disabled for this level", failure);
            }
        pump();
    }

    private void restore(Column key, Map<V, Cell> entries) {
        remove(key);
        var samples = new LinkedHashMap<Long, Map<BlockPos, LodSample>>();
        entries.forEach(
                (v, record) -> {
                    var pos = WorldQueries.pos(v);
                    if (world.isOutsideBuildHeight(pos)) return;
                    var id = ResourceLocation.tryParse(record.block());
                    if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return;
                    var block = BuiltInRegistries.BLOCK.get(id);
                    if (!Materials.allowed(block)) return;
                    var input = new SectionGeometry.Input(record.design(), record.surface());
                    samples.computeIfAbsent(
                                    SectionGeometry.section(pos), k -> new LinkedHashMap<>())
                            .put(
                                    pos,
                                    new LodSample(
                                            block.defaultBlockState(),
                                            input,
                                            record.blockLight(),
                                            record.skyLight()));
                });
        samples.forEach((k, data) -> replace(k, new Child(data)));
        trim();
    }

    private void remove(Column column) {
        resident.remove(column);
        for (int y = world.getMinSection(); y < world.getMaxSection(); y++) {
            long key = SectionPos.asLong(column.x(), y, column.z());
            var tile = sections.get(parent(key));
            if (tile != null && tile.children.containsKey(key)) replace(key, null);
        }
    }

    void trim() {
        while (sections.size() > 2048 || total > 524288) {
            var eldest = sections.entrySet().iterator();
            var tile = eldest.next().getValue();
            tile.children.forEach(
                    (key, child) -> {
                        total -= child.cost;
                        pending.remove(key);
                        var pos = SectionPos.of(key).origin();
                        resident.remove(new Column(pos.getX() >> 4, pos.getZ() >> 4));
                    });
            eldest.remove();
            revision++;
        }
    }
}
