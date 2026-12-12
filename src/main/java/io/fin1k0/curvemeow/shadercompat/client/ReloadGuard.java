package io.fin1k0.curvemeow.shadercompat.client;

import java.util.function.Consumer;

/** Run at most once per patched selection. A new selection invalidates queued work. */
final class ReloadGuard {
    private long generation;
    private boolean retrying;
    private String patchedPack;

    void reset() {
        generation++;
        patchedPack = null;
    }

    boolean retrying() {
        return retrying;
    }

    void arm(String name) {
        if (!retrying) patchedPack = name;
    }

    void failure(Consumer<Runnable> schedule, Consumer<String> reload) {
        if (patchedPack == null || retrying) return;
        String name = patchedPack;
        patchedPack = null;
        long ticket = generation;
        schedule.accept(
                () -> {
                    if (generation != ticket) return;
                    retrying = true;
                    try {
                        reload.accept(name);
                    } finally {
                        retrying = false;
                    }
                });
    }
}
