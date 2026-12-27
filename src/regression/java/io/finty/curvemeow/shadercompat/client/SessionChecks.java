package io.finty.curvemeow.shadercompat.client;

import io.finty.curvemeow.shadercompat.rules.PatchPlan;

import java.nio.file.Path;
import java.util.*;

public final class SessionChecks {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Load session invariant");
    }

    public static void run() {
        Path source = Path.of("terrain.vsh").toAbsolutePath();
        var patch = new PatchPlan(Map.of(source, "edited"), List.of("test"));
        var session = new PackSession("valid");
        session.prepare(() -> patch);
        session.prepare(
                () -> {
                    throw new AssertionError("planned twice");
                });
        check(session.source(Path.of("unused")) == null && !session.modified());
        check("edited".equals(session.source(source)) && session.modified());

        var early = new PackSession("source-before-root");
        check(early.source(source) == null);
        early.prepare(() -> patch);
        check(early.source(source) == null && !early.modified());

        var guard = new ReloadGuard();
        var queue = new ArrayDeque<Runnable>();
        List<String> retried = new ArrayList<>();
        guard.arm("old");
        guard.failure(queue::add, retried::add);
        guard.reset();
        guard.arm("new");
        queue.remove().run();
        check(retried.isEmpty());
        guard.failure(
                queue::add,
                name -> {
                    check(guard.retrying());
                    guard.arm("recursive");
                    guard.failure(queue::add, retried::add);
                    retried.add(name);
                });
        guard.failure(queue::add, retried::add);
        queue.remove().run();
        check(queue.isEmpty() && retried.equals(List.of("new")) && !guard.retrying());
        System.out.println("Session checks passed");
    }
}
