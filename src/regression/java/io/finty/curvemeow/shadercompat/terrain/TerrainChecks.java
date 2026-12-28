package io.finty.curvemeow.shadercompat.terrain;

import java.lang.invoke.*;

public final class TerrainChecks {
    private static boolean known(Object mask, int i) {
        return i != (int) mask;
    }

    private static int block(long v) {
        return (int) (v >> 8);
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
        try {
            new NeoTerrain();
            throw new AssertionError("Unexpected NeoVoxy runtime");
        } catch (ClassNotFoundException expected) {
        }
        System.out.println("TERRAIN COVERAGE AND OPTIONAL API PASS");
    }
}
