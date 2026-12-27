package io.finty.curvemeow.shadercompat.lod;

import net.minecraft.client.Minecraft;

import java.nio.ByteBuffer;
import java.util.*;

/** One CPU-side vertex stream and its matching terrain mask, ready for upload. */
final class TileGeometry {
    static final int STRIDE = 32;
    static final int MAX_VERTICES = 196608;

    private final List<Packed> included = new ArrayList<>();
    final int[] bits = new int[LodTable.MASK_WORDS];
    private int vertices;

    // Interior caps can be culled within a child. Include its entire stream and mask together.
    void add(Packed part) {
        int count = part.data.length / STRIDE;
        if (count == 0 || vertices + count > MAX_VERTICES) return;
        included.add(part);
        vertices += count;
        for (int i = 0; i < part.bits.length; i++) bits[i] |= part.bits[i];
    }

    int vertices() {
        return vertices;
    }

    void write(ByteBuffer data) {
        for (var part : included) data.put(part.data);
    }

    record Packed(byte[] data, int[] bits) {
        static final Packed EMPTY = new Packed(new byte[0], new int[0]);
    }

    // No GL objects are borrowed from the terrain renderer. Repack only the 16-cube child
    // whose geometry, lighting or atlas changed, retaining the other seven streams.
    static Packed pack(SectionCache.Child child) {
        final int limit = MAX_VERTICES;
        var renderer = Minecraft.getInstance().getBlockRenderer();
        int[] bits = new int[LodTable.MASK_WORDS];
        var data = ByteBuffer.allocate(3072 * STRIDE).order(java.nio.ByteOrder.nativeOrder());
        for (var entry : child.cells.entrySet()) {
            var pos = entry.getKey();
            var sample = entry.getValue();
            var model = renderer.getBlockModel(sample.state());
            if (!(model instanceof io.finty.curvemeow.client.CarvedModel carved))
                return Packed.EMPTY;
            var span = child.geometry == null ? null : child.geometry.mesh().span(pos);
            var faces = span == null ? carved.faces(sample.input().design()) : carved.faces(span);
            if (faces.isEmpty() && span == null) return Packed.EMPTY;
            int required = data.position() + faces.size() * 3 * STRIDE;
            if (required > limit * STRIDE) return Packed.EMPTY;
            if (required > data.capacity()) {
                var larger =
                        ByteBuffer.allocate(Math.min(limit * STRIDE, required * 2))
                                .order(data.order());
                larger.put(data.flip());
                data = larger;
            }
            for (var face : faces) {
                int[] q = face.getVertices();
                if (q.length != 32 || q[0] != q[24] || q[1] != q[25] || q[2] != q[26])
                    return Packed.EMPTY;
                var dir = face.getDirection();
                float shade =
                        switch (dir) {
                            case UP -> 1f;
                            case DOWN -> .55f;
                            case NORTH, SOUTH -> .82f;
                            default -> .68f;
                        };
                for (int i = 0; i < 24; i += 8) {
                    data.putFloat((pos.getX() & 31) + Float.intBitsToFloat(q[i]));
                    data.putFloat((pos.getY() & 31) + Float.intBitsToFloat(q[i + 1]));
                    data.putFloat((pos.getZ() & 31) + Float.intBitsToFloat(q[i + 2]));
                    int color = q[i + 3];
                    for (int shift = 0; shift < 24; shift += 8)
                        data.put((byte) Math.round(((color >>> shift) & 255) * shade));
                    data.put((byte) 255);
                    data.putInt(q[i + 4]).putInt(q[i + 5]);
                    data.put((byte) (sample.blockLight() * 16 + 8))
                            .put((byte) (sample.skyLight() * 16 + 8));
                    data.putShort((short) dir.ordinal()).putInt(0);
                }
            }
            int bit = LodTable.bit(pos.getX(), pos.getY(), pos.getZ());
            bits[bit >>> 5] |= 1 << (bit & 31);
        }
        return new Packed(Arrays.copyOf(data.array(), data.position()), bits);
    }
}
