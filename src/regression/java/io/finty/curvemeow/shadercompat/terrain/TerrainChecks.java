package io.finty.curvemeow.shadercompat.terrain;

import java.lang.invoke.*;

public final class TerrainChecks {
    private static boolean known(Object mask, int i) {
        return i != (int) mask;
    }

    private static int block(long v) {
        return (int) (v >> 8);
    }

    private static long sample(Object view, int x, int y, int z) {
        return ((long[]) view)[(y << 10) | (z << 5) | x];
    }

    public static void run() throws Exception {
        var lookup = MethodHandles.lookup();
        var known =
                lookup.findStatic(
                        TerrainChecks.class,
                        "known",
                        MethodType.methodType(boolean.class, Object.class, int.class));
        var block =
                lookup.findStatic(
                        TerrainChecks.class, "block", MethodType.methodType(int.class, long.class));
        long[] data = new long[32768];
        int[] out = new int[data.length];
        data[0] = 255;
        data[1057] = 257;
        data[32767] = 512;
        NeoTerrain.decode(data, 1057, known, block, out);
        assert out[0] == 0 && out[1057] == -1 && out[32767] == 2;
        NeoTerrain.decode(data, 32767, known, block, out);
        assert out[1057] == 1 && out[32767] == -1;
        var fetch =
                lookup.findStatic(
                        TerrainChecks.class,
                        "sample",
                        MethodType.methodType(
                                long.class, Object.class, int.class, int.class, int.class));
        data[2051] = 1024;
        var selected = new SectionSamples(data, 1057, known, fetch, block);
        try (selected) {
            var names = new BiomePalette(block, new String[] {"a", "b", "c"});
            assert selected.biome(1057, names) == null;
            assert selected.biome(2051, names) == null;
            assert selected.biome(32767, names).equals("c");
            assert selected.biome(0, names).equals("a");
            assert selected.applyAsInt(1057) == -1
                    && selected.applyAsInt(2051) == 4
                    && selected.applyAsInt(32767) == 2;
        }
        try {
            selected.applyAsInt(0);
            throw new AssertionError("Escaped section");
        } catch (IllegalStateException expected) {
        }
        try {
            new NeoTerrain();
            throw new AssertionError("Unexpected NeoVoxy runtime");
        } catch (ClassNotFoundException expected) {
        }
        System.out.println("TERRAIN COVERAGE AND OPTIONAL API PASS");
    }
}
