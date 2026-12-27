package io.finty.curvemeow.shadercompat.lod;

import static org.lwjgl.opengl.GL45C.*;

import net.minecraft.client.Minecraft;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.*;

/**
 * Build triangles directly from Curvemeow's already partitioned Forge baked quads. Buffer and
 * vertex layout are owned here, not borrowed from the terrain renderer.
 */
final class TileMesh {
    private static final int STRIDE = 32;
    final int[] bits = new int[LodTable.MASK_WORDS];
    int vao, vbo, vertices;

    void free() {
        if (vao != 0) glDeleteVertexArrays(vao);
        if (vbo != 0) glDeleteBuffers(vbo);
        vao = vbo = 0;
    }

    private void attribute(int index, int size, int type, boolean normalized, int offset) {
        glEnableVertexArrayAttrib(vao, index);
        if (index == 4) glVertexArrayAttribIFormat(vao, index, size, type, offset);
        else glVertexArrayAttribFormat(vao, index, size, type, normalized, offset);
        glVertexArrayAttribBinding(vao, index, 0);
    }

    record Packed(byte[] data, int[] bits) {
        static final Packed EMPTY = new Packed(new byte[0], new int[0]);
    }

    // No GL objects are borrowed from the terrain renderer. Repack only the 16-cube child
    // whose geometry, lighting or atlas changed, retaining the other seven streams.
    private static Packed pack(SectionCache.Child child, int limit) {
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

    static TileMesh bake(Collection<SectionCache.Child> children, int maxVertices) {
        var tile = new TileMesh();
        var included = new ArrayList<Packed>();
        for (var child : children) {
            if (child.indexed && child.geometry == null) continue;
            if (child.packed == null) child.packed = pack(child, 196608);
            var part = child.packed;
            int count = part.data.length / STRIDE;
            // Culled interior caps require the entire child. Its mask and geometry are atomic.
            if (count == 0 || tile.vertices + count > maxVertices) continue;
            included.add(part);
            tile.vertices += count;
            for (int i = 0; i < part.bits.length; i++) tile.bits[i] |= part.bits[i];
        }
        if (tile.vertices == 0) return null;
        var data = MemoryUtil.memAlloc(tile.vertices * STRIDE);
        try {
            for (var part : included) data.put(part.data);
            tile.vbo = glCreateBuffers();
            tile.vao = glCreateVertexArrays();
            if (tile.vbo == 0 || tile.vao == 0)
                throw new IllegalStateException("Cannot allocate LOD buffers");
            glNamedBufferData(tile.vbo, data.flip(), GL_STATIC_DRAW);
            if (glGetNamedBufferParameteri(tile.vbo, GL_BUFFER_SIZE) != tile.vertices * STRIDE)
                throw new IllegalStateException("LOD upload incomplete");
            glVertexArrayVertexBuffer(tile.vao, 0, tile.vbo, 0, STRIDE);
            tile.attribute(0, 3, GL_FLOAT, false, 0);
            tile.attribute(1, 2, GL_FLOAT, false, 16);
            tile.attribute(2, 2, GL_UNSIGNED_BYTE, true, 24);
            tile.attribute(3, 4, GL_UNSIGNED_BYTE, true, 12);
            tile.attribute(4, 1, GL_UNSIGNED_SHORT, false, 26);
            return tile;
        } catch (RuntimeException | Error ex) {
            tile.free();
            throw ex;
        } finally {
            MemoryUtil.memFree(data);
        }
    }
}
