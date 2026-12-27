package io.finty.curvemeow.shadercompat.lod;

import static io.finty.curvemeow.shadercompat.lod.LodTable.*;

import static org.lwjgl.opengl.GL45C.*;

import com.mojang.blaze3d.systems.RenderSystem;

import io.finty.curvemeow.shadercompat.lod.SectionCache.Key;

import org.joml.Matrix4f;

/**
 * Slots are shared between the terrain mask and indirect triangle draws. A missing, over-budget or
 * not-yet-baked batch never suppresses the fallback terrain.
 */
final class LodRenderer {
    private final LodBatches batches;
    private final Matrix4f transform = new Matrix4f();
    private int table;
    private int program, vertex, fragment, savedIndexed, savedGlobal;

    LodRenderer() {
        this(new LodBatches(TileGeometry::pack, TileMesh::upload));
    }

    LodRenderer(LodBatches batches) {
        this.batches = batches;
    }

    // Reload and unload callbacks can arrive outside the render pass.
    void release() {
        if (RenderSystem.isOnRenderThread()) releaseBuffers();
        else RenderSystem.recordRenderCall(this::releaseBuffers);
    }

    private void releaseBuffers() {
        try {
            unbind();
        } finally {
            batches.release();
            if (table != 0) glDeleteBuffers(table);
            table = 0;
        }
    }

    boolean prepare(SectionCache cache, Key camera) {
        if (cache.tiles().isEmpty()) {
            releaseBuffers();
            return false;
        }
        glMemoryBarrier(GL_BUFFER_UPDATE_BARRIER_BIT);
        boolean changed = batches.update(cache, camera);
        if (batches.visible().isEmpty()) return false;
        if (!changed) {
            glNamedBufferSubData(table, 0, batches.commands);
            return true;
        }
        if (table == 0) {
            table = glCreateBuffers();
            glNamedBufferData(table, WORDS * 4L, GL_DYNAMIC_DRAW);
            if (table == 0 || glGetNamedBufferParameteri(table, GL_BUFFER_SIZE) != WORDS * 4)
                throw new IllegalStateException("LOD table upload failed");
        }
        glNamedBufferSubData(table, 0, batches.words);
        return true;
    }

    boolean bind() {
        int current = glGetInteger(GL_CURRENT_PROGRAM);
        if (current == 0) return false;
        vertex = glGetUniformLocation(current, "cmscVertex");
        fragment = glGetUniformLocation(current, "cmscFragment");
        if (vertex < 0 || fragment < 0) return false;
        int slot = LodShaders.BINDING;
        savedIndexed = glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING, slot);
        savedGlobal = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        program = current;
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, slot, table);
        glProgramUniform1i(current, vertex, 1);
        glProgramUniform1i(current, fragment, 1);
        return true;
    }

    void unbind() {
        if (program == 0) return;
        glProgramUniform1i(program, vertex, 0);
        glProgramUniform1i(program, fragment, 0);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, LodShaders.BINDING, savedIndexed);
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, savedGlobal);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT | GL_COMMAND_BARRIER_BIT);
        program = 0;
    }

    // Called inside the host's guarded opaque compatibility pass, before translucency.
    void draw(NeoHooks api, Object view, int depth, int shader)
            throws ReflectiveOperationException {
        double x = api.x.getDouble(view), y = api.y.getDouble(view), z = api.z.getDouble(view);
        var matrix = (Matrix4f) api.matrix.get(view);
        int prior = glGetInteger(GL_DRAW_INDIRECT_BUFFER_BINDING);
        int priorProgram = glGetInteger(GL_CURRENT_PROGRAM);
        int priorVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        try {
            glUseProgram(shader);
            api.textures.invoke(null);
            glDepthMask(true);
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(depth);
            glDisable(GL_BLEND);
            glDisable(GL_CULL_FACE);
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, table);
            var visible = batches.visible();
            for (int i = 0; i < visible.size(); i++) {
                var batch = visible.get(i);
                Key key = batch.key();
                transform
                        .set(matrix)
                        .translate(
                                (float) (key.x() * 32 - x),
                                (float) (key.y() * 32 - y),
                                (float) (key.z() * 32 - z));
                api.transform.invoke(null, transform);
                batch.buffer().bind();
                glDrawArraysIndirect(GL_TRIANGLES, i * 16L);
            }
        } finally {
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, prior);
            glBindVertexArray(priorVao);
            glUseProgram(priorProgram);
        }
    }
}
