package io.fin1k0.curvemeow.shadercompat.client;

import io.fin1k0.curvemeow.shadercompat.rules.PatchPlan;

import java.nio.file.Path;
import java.util.function.Supplier;

/** One snapshot per pack load. Never start patching after a source has been consumed. */
final class PackSession {
    private final String pack;
    private PatchPlan plan;
    private boolean modified;

    PackSession(String pack) {
        this.pack = pack;
    }

    String pack() {
        return pack;
    }

    boolean modified() {
        return modified;
    }

    void prepare(Supplier<PatchPlan> build) {
        if (plan == null) plan = build.get();
    }

    String source(Path file) {
        if (plan == null) plan = PatchPlan.EMPTY;
        String result = plan.lookup(file);
        if (result != null) modified = true;
        return result;
    }
}
