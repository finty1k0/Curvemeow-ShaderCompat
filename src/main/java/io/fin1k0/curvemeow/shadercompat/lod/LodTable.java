package io.fin1k0.curvemeow.shadercompat.lod;

/** Camera-relative lookup, indirect draw commands and 32^3 replacement bits per section. */
final class LodTable {
    static final int RADIUS = 16, WIDTH = RADIUS * 2 + 1, LIMIT = 256, MASK_WORDS = 1024;
    static final int LOOKUP = 4 * LIMIT, MASKS = LOOKUP + WIDTH * WIDTH * WIDTH;
    static final int WORDS = MASKS + LIMIT * MASK_WORDS;

    static int address(int dx, int dy, int dz) {
        if (dx < -RADIUS
                || dy < -RADIUS
                || dz < -RADIUS
                || dx > RADIUS
                || dy > RADIUS
                || dz > RADIUS) return -1;
        return LOOKUP + dx + RADIUS + WIDTH * (dy + RADIUS + WIDTH * (dz + RADIUS));
    }

    static int bit(int x, int y, int z) {
        return (x & 31) | ((y & 31) << 5) | ((z & 31) << 10);
    }
}
