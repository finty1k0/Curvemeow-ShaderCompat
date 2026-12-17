package io.fin1k0.curvemeow.shadercompat.lod;

/** No copied shader assets. Attach two small stages to the live MDIC sources. */
public final class LodShaders {
    private static final String MAIN = "void main() {";
    static final int BINDING = 7;
    private static final String TABLE =
            """
            #ifndef TRANSLUCENT
            layout(std430,binding=%d) buffer CmscTable { uint cmscData[]; };
            #endif
            """
                    .formatted(BINDING);
    private static final String VERTEX =
            """
            #ifndef TRANSLUCENT
            layout(location=6) flat out uint cmscTile;
            uniform int cmscVertex;
            #endif
            """;
    // Only a terrain draw at the finest level enables the matching triangle batch.
    private static final String RECORD =
            """
            #ifndef TRANSLUCENT
            cmscTile = 0u;
            if (cmscVertex != 0) {
                uvec2 cmKey = positionBuffer[gl_BaseInstance];
                if (getLoDLevel(cmKey) == 0u) {
                    ivec3 cmCell = getLoDPosition(cmKey) - baseSectionPos + ivec3(%d);
                    if (all(lessThan(uvec3(cmCell), uvec3(%du)))) {
                        cmscTile = cmscData[%d + cmCell.x + %d*(cmCell.y + %d*cmCell.z)];
                        if (cmscTile != 0u && (gl_VertexID & 3) == 0)
                            atomicOr(cmscData[4u*cmscTile - 3u], 1u);
                    }
                }
            }
            #endif
            """
                    .formatted(
                            LodTable.RADIUS,
                            LodTable.WIDTH,
                            LodTable.LOOKUP,
                            LodTable.WIDTH,
                            LodTable.WIDTH);

    private static final String FRAGMENT =
            """
            #ifndef TRANSLUCENT
            layout(location=6) flat in uint cmscTile;
            uniform int cmscFragment;
            #endif
            """;
    // Choose the interior of each face before flooring even on negative coordinates.
    private static final String MASK =
            """
            #ifndef TRANSLUCENT
            if (cmscFragment != 0 && cmscTile != 0u) {
                int cmFace = int(bitfieldExtract(interData.x, 4, 3));
                vec3 cmP = trackLocalPosition;
                cmP[(1 + cmFace/2) %% 3] -= (cmFace %% 2 == 1 ? 0.01 : -0.01);
                uvec3 cmLocal = uvec3(ivec3(floor(cmP))) & uvec3(31u);
                uint cmBit = cmLocal.x + (cmLocal.y << 5u) + (cmLocal.z << 10u);
                uint cmWord = %du + (cmscTile-1u)*%du + cmBit/32u;
                if (bitfieldExtract(cmscData[cmWord], int(cmBit & 31u), 1) != 0u) discard;
            }
            #endif
            """
                    .formatted(LodTable.MASKS, LodTable.MASK_WORDS);

    private static final ThreadLocal<Boolean> paired = ThreadLocal.withInitial(() -> false);

    public static String patch(String resource, String src) {
        boolean vertex = "voxy:lod/gl46/quads3.vert".equals(resource);
        if (!vertex && !"voxy:lod/gl46/quads.frag".equals(resource)) return src;
        if (vertex) paired.set(false);
        int at = src.indexOf(MAIN);
        if (at < 0
                || !src.contains("trackLocalPosition")
                || !src.contains("baseSectionPos")
                || src.contains("cmscTile")) return src;
        if (vertex) {
            if (!src.contains("getLoDPosition(")
                    || !src.contains("getLoDLevel(")
                    || !src.contains("positionBuffer[")) return src;
            paired.set(true);
        } else if (!paired.get() || !src.contains("interData")) return src;
        return src.substring(0, at)
                + TABLE
                + (vertex ? VERTEX : FRAGMENT)
                + MAIN
                + "\n"
                + (vertex ? RECORD : MASK)
                + src.substring(at + MAIN.length());
    }
}
