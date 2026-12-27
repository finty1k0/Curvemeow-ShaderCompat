package io.finty.curvemeow.shadercompat.lod;

import java.nio.ByteBuffer;
import java.util.*;

public class LodChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("LOD0 selection");
    }

    private static void geometry() {
        var tile = new TileGeometry();
        tile.add(TileGeometry.Packed.EMPTY);
        check(tile.vertices() == 0);
        int stride = TileGeometry.STRIDE;
        var a = new byte[3 * stride];
        var b = new byte[6 * stride];
        a[0] = 11;
        b[0] = 22;
        tile.add(new TileGeometry.Packed(a, new int[] {1}));
        tile.add(new TileGeometry.Packed(b, new int[] {4, 2}));
        var bytes = ByteBuffer.allocate(9 * stride);
        tile.write(bytes);
        check(bytes.position() == 9 * stride && bytes.get(0) == 11 && bytes.get(3 * stride) == 22);
        check(tile.bits[0] == 5 && tile.bits[1] == 2);
        var full = new TileGeometry();
        full.add(
                new TileGeometry.Packed(
                        new byte[TileGeometry.MAX_VERTICES * stride], new int[] {8}));
        full.add(new TileGeometry.Packed(a, new int[] {16}));
        check(full.vertices() == TileGeometry.MAX_VERTICES && full.bits[0] == 8);
        System.out.println("LOD vertex order and whole-child mask budget passed");
    }

    public static void run() {
        geometry();
        BatchChecks.run();
        var cells = new BitSet();
        for (int x = -32; x < 0; x++)
            for (int y = -64; y < -32; y++)
                for (int z = 0; z < 32; z++) cells.set(LodTable.bit(x, y, z));
        check(cells.cardinality() == 32768 && cells.length() == 32768);
        check(LodTable.bit(31, 31, 31) == LodTable.bit(-1, -1, -1));
        int radius = LodTable.RADIUS;
        var addresses = new BitSet();
        for (int x = -radius; x <= radius; x++)
            for (int y = -radius; y <= radius; y++)
                for (int z = -radius; z <= radius; z++) addresses.set(LodTable.address(x, y, z));
        check(addresses.cardinality() == LodTable.MASKS - LodTable.LOOKUP);
        check(addresses.length() == LodTable.MASKS);
        check(LodTable.address(radius + 1, 0, 0) == -1);
        check(LodTable.address(0, -radius - 1, 0) == -1);
        String vert = "voxy:lod/gl46/quads3.vert", frag = "voxy:lod/gl46/quads.frag";
        String source = "// trackLocalPosition baseSectionPos interData\nvoid main() {\n}";
        check(LodShaders.patch(vert, source).equals(source));
        check(LodShaders.patch(frag, source).equals(source));
        String vertex = "// getLoDPosition( getLoDLevel( positionBuffer[\n" + source;
        String patched = LodShaders.patch(vert, vertex);
        check(patched.contains("atomicOr") && patched.contains("== 0u"));
        check(LodShaders.patch(frag, source).contains("discard"));
        check(LodShaders.patch(vert, patched).equals(patched));
        check(LodShaders.patch("other", vertex).equals(vertex));
        System.out.println("LOD mask, section bounds and shader guards passed");
    }
}
