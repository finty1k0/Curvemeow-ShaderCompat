package io.finty.curvemeow.shadercompat.lod;

import java.util.*;

public class LodChecks {
    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("LOD0 selection");
    }

    public static void run() {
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
