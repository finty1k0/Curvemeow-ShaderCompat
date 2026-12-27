package io.finty.curvemeow.shadercompat.lod;

import io.finty.curvemeow.decoration.Decal;
import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.shadercompat.lod.LodFiles.*;
import io.finty.curvemeow.templates.*;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class PersistenceChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("LOD disk persistence");
    }

    public static void run() throws Exception {
        var root =
                Files.createTempDirectory(
                        Files.createDirectories(Path.of("build/lod-checks")), "world-");
        String world = LodFiles.identity("local:/save", "minecraft:overworld", "test");
        check(!world.equals(LodFiles.identity("local:/save", "minecraft:the_nether", "test")));
        check(!world.equals(LodFiles.identity("remote:/save", "minecraft:overworld", "test")));
        check(!world.equals(LodFiles.identity("local:/save", "minecraft:overworld", "other")));
        var store = new LodFiles(root, world, 1 << 20);
        var ramp = Mesh.RAMP;
        var tri = ramp.triangles().get(0);
        var whole = Decal.of(tri, false, 2, "minecraft:oak_planks", List.of());
        var partial = Decal.of(tri, false, 2, "#FFBB11", List.of(V.ZERO, V.X, new V(1, .5, 0)));
        var d = new Design(new Form(ramp), List.of(), List.of(whole, partial));
        for (int xz : new int[] {0, -29000000}) {
            var origin = new V(xz, -55, xz);
            var source =
                    Surface.create(
                            origin,
                            Face.of(List.of(V.ZERO, V.X.plus(V.Y), V.ONE, V.Z), true),
                            Surface.Kind.PROFILE);
            for (int dx : new int[] {-17, -16, -1, 0, 15, 16, 31, 32})
                for (int dz : new int[] {-1, 0, 16}) {
                    var at = origin.plus(new V(dx, 0, dz));
                    var col = new Column((xz + dx) >> 4, (xz + dz) >> 4);
                    var one = new Cell("minecraft:stone", d, 2, 14, source.bind(at, d));
                    var cmp = Map.of(at, one);
                    store.replace(col, cmp);
                    check(new LodFiles(root, world, 1 << 20).read(col).equals(cmp));
                    check(LodTable.bit(xz + dx, -55, xz + dz) == LodTable.bit(dx, -55, dz));
                    store.remove(col);
                }
            var keys = new HashSet<Long>();
            var mask = new BitSet();
            for (int x = 0; x < 32; x++)
                for (int z = 0; z < 32; z++)
                    for (int y = -64; y < -32; y++) {
                        var p = new net.minecraft.core.BlockPos(xz + x, y, xz + z);
                        keys.add(io.finty.curvemeow.render.SectionGeometry.section(p));
                        mask.set(LodTable.bit(p.getX(), p.getY(), p.getZ()));
                    }
            check(keys.size() == 8 && mask.cardinality() == 32768);
            System.out.println(
                    "RENDER CHECK child masks and saved curved surfaces at " + xz + " pass");
        }
        var first = new Cell("minecraft:stone", d, 2, 14);
        var second = new Cell("minecraft:oak_planks", Design.CUBE, 15, 0);
        var key = new Column(-33, 32);
        var pos = new V(-513, -55, 513);
        var map = Map.of(pos, first, pos.minus(V.X), second);
        store.replace(key, map);
        check(store.nearby(-17, 16).equals(List.of(key)));
        check(store.nearby(0, 0).isEmpty());
        store = new LodFiles(root, world, 1 << 20);
        check(store.read(key).equals(map));
        store.replace(key, Map.of(pos, second));
        check(new LodFiles(root, world, 1 << 20).read(key).equals(Map.of(pos, second)));
        store.replace(key, Map.of());
        check(!Files.exists(root.resolve(world).resolve(key.name())));
        store.replace(key, map);
        var file = root.resolve(world).resolve(key.name());
        var data = Files.readAllBytes(file);
        data[data.length - 6] ^= 1;
        Files.write(file, data);
        try {
            store.read(key);
            throw new AssertionError("Damaged cache loaded");
        } catch (IOException expected) {
        }
        store.replace(key, map);
        check(new LodFiles(root, world, 1).nearby(-17, 16).isEmpty());
        var disk = new LodDisk(root, world);
        disk.save(key, map);
        disk.save(key, Map.of(pos, second));
        var reopened = new LodDisk(root, world);
        var restored = new HashMap<Column, Map<V, Cell>>();
        long stop = System.nanoTime() + 5_000_000_000L;
        while (restored.isEmpty() && System.nanoTime() < stop) {
            reopened.pump(-17, 16, Set.of(), restored::put);
            Thread.sleep(2);
        }
        check(restored.get(key).equals(Map.of(pos, second)));
        var fresh = new LodDisk(root, world);
        fresh.pump(-17, 16, Set.of(), (k, v) -> {});
        fresh.save(key, Map.of());
        var neighbor = new Column(-32, 32);
        fresh.save(neighbor, Map.of(pos.plus(V.X), first));
        var last = new LodDisk(root, world);
        restored.clear();
        while (restored.isEmpty() && System.nanoTime() < stop) {
            fresh.pump(
                    -17,
                    16,
                    Set.of(neighbor),
                    (k, v) -> {
                        throw new AssertionError("Live deletion was ignored");
                    });
            last.pump(-17, 16, Set.of(), restored::put);
            Thread.sleep(2);
        }
        check(restored.keySet().equals(Set.of(neighbor)));
        System.out.println(
                "LOD persistent cache, replacement, invalidation, corruption and isolation passed");
    }
}
