package io.fin1k0.curvemeow.shadercompat.lod;

import static org.lwjgl.opengl.GL45C.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;

import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.*;

/**
 * Build triangles directly from CurveMeow's already partitioned Forge baked quads. Buffer and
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

    static TileMesh bake(Map<BlockPos, LodSample> cells, int maxVertices) {
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var random = RandomSource.create(0);
        var tile = new TileMesh();
        ByteBuffer data = MemoryUtil.memAlloc(Math.min(maxVertices, 3072) * STRIDE);
        try {
            for (var e : cells.entrySet()) {
                var sample = e.getValue();
                var model = renderer.getBlockModel(sample.state());
                var faces =
                        model.getQuads(
                                sample.state(), null, random, sample.model(), RenderType.solid());
                if (faces.isEmpty() || tile.vertices + faces.size() * 3 > maxVertices) continue;
                var pos = e.getKey();
                int bit = LodTable.bit(pos.getX(), pos.getY(), pos.getZ());
                int begin = data.position();
                int required = begin + faces.size() * 3 * STRIDE;
                if (required > data.capacity())
                    data =
                            MemoryUtil.memRealloc(
                                    data, Math.min(maxVertices * STRIDE, required * 2));
                for (var face : faces) {
                    int[] q = face.getVertices();
                    // The core's SurfaceQuad repeats vertex A in the fourth slot.
                    if (q.length != 32 || q[0] != q[24] || q[1] != q[25] || q[2] != q[26]) {
                        data.position(begin);
                        break;
                    }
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
                if (data.position() == begin) continue;
                tile.vertices = data.position() / STRIDE;
                tile.bits[bit >>> 5] |= 1 << (bit & 31);
            }
            if (tile.vertices == 0) return null;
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
