package io.fin1k0.curvemeow.shadercompat.lod;

import com.mojang.logging.LogUtils;

import io.fin1k0.curvemeow.geometry.V;
import io.fin1k0.curvemeow.shadercompat.lod.LodFiles.*;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;

/** One ordered I/O lane across reconnects. Disk jobs only see immutable records, never a level. */
final class LodDisk {
    private static final ExecutorService IO =
            Executors.newSingleThreadExecutor(
                    job -> {
                        Thread worker = new Thread(job, "Curvemeow LOD cache");
                        worker.setDaemon(true);
                        return worker;
                    });

    static {
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(
                                () -> {
                                    IO.shutdown();
                                    try {
                                        IO.awaitTermination(3, TimeUnit.SECONDS);
                                    } catch (InterruptedException e) {
                                        Thread.currentThread().interrupt();
                                    }
                                },
                                "Curvemeow LOD flush"));
    }

    private record Read(Column key, CompletableFuture<Map<V, Cell>> result) {}

    private final Map<Column, Map<V, Cell>> pending = new ConcurrentHashMap<>();
    private final Set<Column> superseded = new HashSet<>();
    private final Deque<Read> reads = new ArrayDeque<>();
    private final Deque<Column> candidates = new ArrayDeque<>();
    private CompletableFuture<List<Column>> scan;
    private int centerX, centerZ;
    private boolean started;
    private LodFiles files; // worker only

    LodDisk(Path root, String identity) {
        IO.execute(
                () -> {
                    try {
                        files = new LodFiles(root, identity, 256L << 20);
                    } catch (IOException | RuntimeException e) {
                        LogUtils.getLogger().warn("[CMSC] Persistent LOD cache unavailable", e);
                    }
                });
    }

    void save(Column key, Map<V, Cell> snapshot) {
        // A live update always wins, even over a completed read waiting to be applied.
        if (started && key.distance(centerX, centerZ) != Integer.MAX_VALUE) superseded.add(key);
        if (pending.put(key, Map.copyOf(snapshot)) != null) return;
        IO.execute(
                () -> {
                    var latest = pending.remove(key);
                    if (files == null) return;
                    try {
                        files.replace(key, latest);
                    } catch (IOException | RuntimeException e) {
                        discard(key, e);
                    }
                });
    }

    private void discard(Column key, Exception e) {
        try {
            files.remove(key);
        } catch (IOException | RuntimeException failure) {
            e.addSuppressed(failure);
        }
        LogUtils.getLogger().warn("[CMSC] Skipping LOD cache {} ({})", key, e.toString());
    }

    private CompletableFuture<Map<V, Cell>> read(Column key) {
        return CompletableFuture.supplyAsync(
                () -> {
                    try {
                        return files.read(key);
                    } catch (IOException | RuntimeException e) {
                        discard(key, e);
                        return Map.of();
                    }
                },
                IO);
    }

    // Called on the render thread. Never wait for the filesystem or MPD decoding here.
    void pump(int sx, int sz, Set<Column> resident, BiConsumer<Column, Map<V, Cell>> restore) {
        if (!started || centerX != sx || centerZ != sz) {
            started = true;
            centerX = sx;
            centerZ = sz;
            superseded.clear();
            reads.clear();
            candidates.clear();
            scan =
                    CompletableFuture.supplyAsync(
                            () -> files == null ? List.of() : files.nearby(sx, sz), IO);
        }
        if (scan != null) {
            if (!scan.isDone()) return;
            candidates.addAll(scan.join());
            scan = null;
        }
        while (!reads.isEmpty() && reads.peek().result.isDone()) {
            var item = reads.remove();
            if (superseded.contains(item.key) || resident.contains(item.key)) continue;
            var snapshot = item.result.join();
            if (!snapshot.isEmpty()) {
                restore.accept(item.key, snapshot);
                break;
            }
        }
        while (reads.size() < 3 && !candidates.isEmpty()) {
            var key = candidates.remove();
            if (!resident.contains(key) && !superseded.contains(key))
                reads.add(new Read(key, read(key)));
        }
    }
}
