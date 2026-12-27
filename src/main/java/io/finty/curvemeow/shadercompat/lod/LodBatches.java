package io.finty.curvemeow.shadercompat.lod;

import static io.finty.curvemeow.shadercompat.lod.LodTable.*;

import io.finty.curvemeow.shadercompat.lod.SectionCache.*;
import io.finty.curvemeow.shadercompat.lod.TileGeometry.Packed;

import java.util.*;
import java.util.function.Function;

/** Render-thread ownership of packed children and uploaded tiles. Cache updates never call GL. */
final class LodBatches {
    private static final int MAX_VERTICES = 1_500_000;
    private static final int BUILDS_PER_FRAME = 2;

    interface Buffer {
        void bind();

        void free();
    }

    record Batch(Key key, Buffer buffer, int vertices, int[] mask) {}

    private static final class Resource {
        final Map<Child, Packed> streams = new IdentityHashMap<>(8);
        long version = -1;
        boolean dirty = true;
        Batch batch;

        void update(Tile tile) {
            if (version == tile.version()) return;
            discard();
            streams.keySet().retainAll(tile.children());
            version = tile.version();
        }

        // Keep CPU streams across camera moves. A resource reload drops the entire resource.
        void discard() {
            if (batch != null) batch.buffer().free();
            batch = null;
            dirty = true;
        }
    }

    private final Function<Child, Packed> pack;
    private final Function<TileGeometry, Buffer> upload;
    private final Map<Key, Resource> resources = new HashMap<>();
    private final List<Batch> visible = new ArrayList<>();
    private final List<Batch> view = Collections.unmodifiableList(visible);
    final int[] words = new int[WORDS];
    final int[] commands = new int[LOOKUP];
    private Key center;
    private long revision = -1;
    private boolean pending;

    LodBatches(Function<Child, Packed> pack, Function<TileGeometry, Buffer> upload) {
        this.pack = pack;
        this.upload = upload;
    }

    List<Batch> visible() {
        return view;
    }

    void release() {
        visible.clear();
        resources.values().forEach(Resource::discard);
        resources.clear();
        center = null;
        pending = false;
    }

    private void bake(Key key, Tile tile, Resource resource) {
        var geometry = new TileGeometry();
        for (var child : tile.children()) {
            if (child.indexed && child.geometry == null) continue;
            geometry.add(resource.streams.computeIfAbsent(child, pack));
        }
        if (geometry.vertices() != 0)
            resource.batch =
                    new Batch(key, upload.apply(geometry), geometry.vertices(), geometry.bits);
        // Also cache an empty result until a child changes.
        resource.dirty = false;
    }

    /** Return true if the table must be replaced. An unchanged frame only resets draw commands. */
    boolean update(SectionCache cache, Key camera) {
        if (camera.equals(center) && revision == cache.revision() && !pending) return false;
        var tiles = cache.tiles();
        visible.clear();
        resources
                .entrySet()
                .removeIf(
                        e -> {
                            if (tiles.containsKey(e.getKey())) return false;
                            e.getValue().discard();
                            return true;
                        });
        center = camera;
        revision = cache.revision();
        pending = false;
        Arrays.fill(words, 0);
        Arrays.fill(commands, 0);
        var order = new ArrayList<>(tiles.entrySet());
        order.sort(Comparator.comparingInt(e -> center.distance(e.getKey())));
        int budget = MAX_VERTICES;
        int builds = 0;
        for (var e : order) {
            Key key = e.getKey();
            var tile = e.getValue();
            int addr = address(key.x() - center.x(), key.y() - center.y(), key.z() - center.z());
            if (addr < 0 || visible.size() == LIMIT || budget < 3) {
                var old = resources.get(key);
                if (old != null) {
                    old.update(tile);
                    old.discard();
                }
                continue;
            }
            var resource = resources.computeIfAbsent(key, k -> new Resource());
            resource.update(tile);
            if (resource.dirty) {
                if (builds >= BUILDS_PER_FRAME) {
                    pending = true;
                    continue;
                }
                bake(key, tile, resource);
                builds++;
            }
            var batch = resource.batch;
            if (batch == null) continue;
            if (batch.vertices() > budget) {
                resource.discard();
                continue;
            }
            int slot = visible.size();
            words[addr] = slot + 1;
            commands[slot * 4] = words[slot * 4] = batch.vertices();
            System.arraycopy(batch.mask(), 0, words, MASKS + slot * MASK_WORDS, MASK_WORDS);
            visible.add(batch);
            budget -= batch.vertices();
        }
        return true;
    }
}
