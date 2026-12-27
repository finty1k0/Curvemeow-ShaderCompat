package io.finty.curvemeow.shadercompat.lod;

import static io.finty.curvemeow.shadercompat.lod.LodTable.*;

import static org.lwjgl.opengl.GL45C.*;

import io.finty.curvemeow.shadercompat.lod.SectionCache.Key;

import org.joml.Matrix4f;

import java.util.*;

/**
 * Slots are shared between the terrain mask and indirect triangle draws. A missing, over-budget or
 * not-yet-baked batch never suppresses the fallback terrain.
 */
final class LodRenderer {
    private static final int MAX_VERTICES = 1_500_000;
    private final int[] words = new int[WORDS];
    private final int[] commands = new int[LOOKUP];
    private final List<Batch> batches = new ArrayList<>();
    private final Matrix4f transform = new Matrix4f();

    private record Batch(Key key, TileMesh mesh) {}

    private Key center;
    private long revision = -1;
    private boolean pending;
    private int table;
    private int program, vertex, fragment, savedIndexed, savedGlobal;

    void release() {
        batches.clear();
        if (table != 0) glDeleteBuffers(table);
        table = 0;
        center = null;
    }

    boolean prepare(SectionCache cache, Key camera) {
        if (cache.sections.isEmpty()) {
            if (table != 0) release();
            return false;
        }
        glMemoryBarrier(GL_BUFFER_UPDATE_BARRIER_BIT);
        if (camera.equals(center) && revision == cache.revision && !pending) {
            if (!batches.isEmpty()) glNamedBufferSubData(table, 0, commands);
            return !batches.isEmpty();
        }
        center = camera;
        revision = cache.revision;
        pending = false;
        batches.clear();
        Arrays.fill(words, 0);
        Arrays.fill(commands, 0);
        var order = new ArrayList<>(cache.sections.entrySet());
        order.sort(Comparator.comparingInt(e -> center.distance(e.getKey())));
        int budget = MAX_VERTICES;
        int builds = 0;
        for (var e : order) {
            Key key = e.getKey();
            var section = e.getValue();
            int addr = address(key.x() - center.x(), key.y() - center.y(), key.z() - center.z());
            if (addr < 0 || batches.size() == LIMIT || budget < 3) {
                section.clearGpu();
                continue;
            }
            if (section.dirty) {
                if (builds >= 2) {
                    section.clearGpu();
                    pending = true;
                    continue;
                }
                section.clearGpu();
                var geometry = new TileGeometry();
                for (var child : section.children.values()) {
                    if (child.indexed && child.geometry == null) continue;
                    if (child.packed == null) child.packed = TileGeometry.pack(child);
                    geometry.add(child.packed);
                }
                section.gpu = TileMesh.upload(geometry);
                section.dirty = false;
                builds++;
            }
            var mesh = section.gpu;
            if (mesh == null) continue;
            if (mesh.vertices > budget) {
                section.clearGpu();
                continue;
            }
            int slot = batches.size();
            words[addr] = slot + 1;
            commands[slot * 4] = words[slot * 4] = mesh.vertices;
            System.arraycopy(mesh.bits, 0, words, MASKS + slot * MASK_WORDS, MASK_WORDS);
            batches.add(new Batch(key, mesh));
            budget -= mesh.vertices;
        }
        if (batches.isEmpty()) return false;
        if (table == 0) {
            table = glCreateBuffers();
            glNamedBufferData(table, WORDS * 4L, GL_DYNAMIC_DRAW);
            if (table == 0 || glGetNamedBufferParameteri(table, GL_BUFFER_SIZE) != WORDS * 4)
                throw new IllegalStateException("LOD table upload failed");
        }
        glNamedBufferSubData(table, 0, words);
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
            for (int i = 0; i < batches.size(); i++) {
                Batch batch = batches.get(i);
                Key key = batch.key;
                transform
                        .set(matrix)
                        .translate(
                                (float) (key.x() * 32 - x),
                                (float) (key.y() * 32 - y),
                                (float) (key.z() * 32 - z));
                api.transform.invoke(null, transform);
                glBindVertexArray(batch.mesh.vao);
                glDrawArraysIndirect(GL_TRIANGLES, i * 16L);
            }
        } finally {
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER, prior);
            glBindVertexArray(priorVao);
            glUseProgram(priorProgram);
        }
    }
}
