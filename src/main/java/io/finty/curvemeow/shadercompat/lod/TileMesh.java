package io.finty.curvemeow.shadercompat.lod;

import static io.finty.curvemeow.shadercompat.lod.TileGeometry.STRIDE;

import static org.lwjgl.opengl.GL45C.*;

import org.lwjgl.system.MemoryUtil;

/** Owns the OpenGL buffers for one uploaded tile. */
final class TileMesh {
    final int[] bits;
    final int vertices;
    int vao;
    private int vbo;

    private TileMesh(TileGeometry geometry) {
        bits = geometry.bits;
        vertices = geometry.vertices();
    }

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

    static TileMesh upload(TileGeometry geometry) {
        if (geometry.vertices() == 0) return null;
        var tile = new TileMesh(geometry);
        var data = MemoryUtil.memAlloc(tile.vertices * STRIDE);
        try {
            geometry.write(data);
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
