package io.finty.curvemeow.shadercompat.lod;

import static io.finty.curvemeow.shadercompat.lod.LodTable.*;

import com.mojang.blaze3d.systems.RenderSystem;

import io.finty.curvemeow.geometry.*;
import io.finty.curvemeow.render.SectionGeometry;
import io.finty.curvemeow.shadercompat.lod.SectionCache.*;
import io.finty.curvemeow.templates.*;

import net.minecraft.core.BlockPos;

import java.util.*;

/** Exercise the real cache, draw selection and resource lifetime without a window or GL context. */
final class BatchChecks {
    private static final Key CAMERA = new Key(0, 0, 0);

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static final class Buffer implements LodBatches.Buffer {
        boolean freed;

        public void bind() {
            check(!freed, "drawing a released mesh");
        }

        public void free() {
            check(!freed, "double release");
            freed = true;
        }
    }

    private final SectionCache cache = new SectionCache();
    private final List<Buffer> uploads = new ArrayList<>();
    private int packed;
    private boolean failUpload;
    private byte[] stream = new byte[3 * TileGeometry.STRIDE];
    private final LodBatches batches =
            new LodBatches(
                    child -> {
                        packed++;
                        int x = child.cells.keySet().iterator().next().getX();
                        return new TileGeometry.Packed(stream, new int[] {1 << (x & 31)});
                    },
                    geometry -> {
                        check(geometry.vertices() > 0, "uploaded empty geometry");
                        if (failUpload) throw new IllegalStateException("simulated upload failure");
                        var buffer = new Buffer();
                        uploads.add(buffer);
                        return buffer;
                    });

    private static BlockPos pos(int x) {
        return new BlockPos(x, 0, 0);
    }

    private static long key(int x) {
        return SectionGeometry.section(pos(x));
    }

    private void add(int x) {
        var sample = new LodSample(null, new SectionGeometry.Input(Design.CUBE, null), 3, 5);
        cache.replace(key(x), new Child(Map.of(pos(x), sample)));
    }

    private boolean frame(Key camera) {
        boolean rebuilt = batches.update(cache, camera);
        for (var batch : batches.visible()) batch.buffer().bind();
        return rebuilt;
    }

    private void children() {
        add(0);
        add(16);
        check(frame(CAMERA) && !frame(CAMERA), "unchanged frame rebuilt");
        check(packed == 2 && uploads.size() == 1, "children did not share one upload");
        check(batches.words[MASKS] == 65537 && batches.commands[0] == 6, "combined mask");
        add(17);
        check(!uploads.get(0).freed, "CPU callback released a buffer");
        frame(CAMERA);
        check(uploads.get(0).freed && packed == 3, "unchanged child repacked");
        check(batches.words[MASKS] == 131073, "old mask survived child replacement");
        cache.replace(key(16), null);
        frame(CAMERA);
        check(packed == 3 && batches.words[MASKS] == 1, "removed child masked terrain");
        cache.replace(key(0), null);
        frame(CAMERA);
        check(uploads.stream().allMatch(b -> b.freed), "eviction leaked a buffer");
        check(
                batches.visible().isEmpty() && batches.words[address(0, 0, 0)] == 0,
                "evicted tile visible");
    }

    private void publication() {
        var face = Face.of(List.of(V.ZERO, V.X, V.X.plus(V.Z), V.Z), true);
        var design = new Design(new Form(Mesh.RAMP), List.of());
        var link = Surface.create(V.ZERO, face, Surface.Kind.PROFILE).bind(V.ZERO, design);
        var input = new SectionGeometry.Input(design, link);
        var sample = new LodSample(null, input, 5, 8);
        var child = new Child(Map.of(pos(0), sample));
        cache.replace(key(0), child);
        frame(CAMERA);
        check(
                batches.visible().isEmpty() && packed == 0 && !frame(CAMERA),
                "unready child masked terrain");
        var geometry = SectionGeometry.build(key(0), 1, Map.of(pos(0), input));
        var next = new Child(child.cells);
        cache.replace(key(0), next);
        var revision = cache.revision();
        cache.publish(key(0), child, geometry);
        check(cache.revision() == revision, "stale worker result accepted");
        cache.publish(key(0), next, geometry);
        check(
                frame(CAMERA) && packed == 1 && batches.words[MASKS] == 1,
                "ready child not uploaded");
        batches.release();
    }

    private void lifecycle() {
        add(64);
        add(32);
        add(0);
        frame(CAMERA);
        check(
                uploads.size() == 2
                        && batches.words[address(0, 0, 0)] == 1
                        && batches.words[address(1, 0, 0)] == 2
                        && batches.words[address(2, 0, 0)] == 0,
                "nearest first and frame budget");
        check(frame(CAMERA) && uploads.size() == 3 && !frame(CAMERA), "pending batch lost");
        frame(new Key(50, 0, 0));
        check(
                batches.visible().isEmpty() && uploads.stream().allMatch(b -> b.freed),
                "out-of-range tile retained");
        frame(CAMERA);
        check(packed == 3 && uploads.size() == 5, "camera move discarded reusable streams");
        batches.release();
        batches.release();
        check(uploads.stream().allMatch(b -> b.freed), "reload leaked meshes");
        frame(CAMERA);
        check(packed == 5 && uploads.size() == 7, "resource reload reused stale textures");
        batches.release();
    }

    private void eviction() {
        add(0);
        frame(CAMERA);
        for (int i = 1; i <= 2048; i++) add(i * 32);
        cache.trim();
        check(cache.tiles().size() == 2048 && !cache.tiles().containsKey(CAMERA), "LRU trim");
        check(!uploads.get(0).freed, "trim touched a live GPU buffer");
        frame(CAMERA);
        check(
                uploads.get(0).freed && batches.words[address(0, 0, 0)] == 0,
                "evicted tile still drawn");
        batches.release();
    }

    private void cleanup() {
        RenderSystem.initRenderThread();
        var renderer = new LodRenderer(batches);
        add(0);
        frame(CAMERA);
        java.util.concurrent.CompletableFuture.runAsync(renderer::release).join();
        check(!uploads.get(0).freed, "worker deleted the buffer");
        RenderSystem.replayQueue();
        check(uploads.get(0).freed, "queued release was skipped");
        frame(CAMERA);
        add(32);
        failUpload = true;
        try {
            frame(CAMERA);
            throw new AssertionError("upload failure not propagated");
        } catch (IllegalStateException failure) {
            check("simulated upload failure".equals(failure.getMessage()), "unexpected error");
            renderer.release();
        }
        check(
                batches.visible().isEmpty() && uploads.stream().allMatch(b -> b.freed),
                "failure cleanup");
        failUpload = false;
        check(frame(CAMERA) && batches.visible().size() == 2, "lost cache after reset");
        renderer.release();
    }

    private void vertexBudget() {
        stream = new byte[TileGeometry.MAX_VERTICES * TileGeometry.STRIDE];
        for (int i = 0; i < 8; i++) add(32 * i);
        for (int i = 0; i < 4; i++) frame(CAMERA);
        check(
                batches.visible().size() == 7 && uploads.size() == 8 && uploads.get(7).freed,
                "frame vertex limit");
        check(
                batches.words[address(7, 0, 0)] == 0 && batches.commands[7 * 4] == 0,
                "over-budget mask");
        batches.release();
        check(uploads.stream().allMatch(b -> b.freed), "live mesh after shutdown");
    }

    static void run() {
        new BatchChecks().children();
        new BatchChecks().publication();
        new BatchChecks().lifecycle();
        new BatchChecks().vertexBudget();
        new BatchChecks().eviction();
        new BatchChecks().cleanup();
        System.out.println("LOD cache, pending geometry, budgets and buffer ownership passed");
    }
}
