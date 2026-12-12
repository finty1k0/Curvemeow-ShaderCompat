package io.fin1k0.curvemeow.shadercompat.client;

import com.mojang.logging.LogUtils;

import io.fin1k0.curvemeow.shadercompat.rules.PatchPlan;
import io.fin1k0.curvemeow.shadercompat.rules.RuleBook;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.loading.FMLPaths;

import org.lwjgl.opengl.GL11;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;

/** Oculus reads properties and the include graph synchronously on the loading thread. */
public final class OculusAdapter {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ThreadLocal<PackSession> LOADING = new ThreadLocal<>();
    private static final ReloadGuard RETRY = new ReloadGuard();

    private OculusAdapter() {}

    public static void reset() {
        RETRY.reset();
        LOADING.remove();
    }

    public static void start(String name) {
        if (!RETRY.retrying()) LOADING.set(new PackSession(name));
    }

    public static String properties(Path root, String file) {
        PackSession session = LOADING.get();
        if (session == null) return null;
        session.prepare(() -> plan(root, session.pack()));
        return source(root.resolve(file));
    }

    private static PatchPlan plan(Path root, String pack) {
        try {
            RuleBook rules = RuleBook.load(FMLPaths.CONFIGDIR.get());
            String gpu =
                    GL11.glGetString(GL11.GL_VENDOR) + " " + GL11.glGetString(GL11.GL_RENDERER);
            PatchPlan plan =
                    PatchPlan.build(
                            rules, root, pack, gpu, msg -> LOG.info("[CMSC] {}: {}", pack, msg));
            LOG.info("[CMSC] {} rules={} planned={}", pack, rules.source(), plan.applied());
            return plan;
        } catch (IOException | RuntimeException e) {
            LOG.error("[CMSC] Cannot plan {}. Using original sources: {}", pack, e.toString());
            return PatchPlan.EMPTY;
        }
    }

    public static String source(Path file) {
        PackSession session = LOADING.get();
        if (session == null) return null;
        String result = session.source(file);
        if (result != null) LOG.info("[CMSC] In-memory edit: {}", file);
        return result;
    }

    public static void finish(boolean loaded, Reload reload) {
        PackSession session = LOADING.get();
        LOADING.remove();
        if (session == null || !session.modified()) return;
        RETRY.arm(session.pack());
        if (!loaded) failure(reload);
    }

    public interface Reload {
        void run() throws IOException;
    }

    public static void failure(Reload reload) {
        RETRY.failure(
                task -> Minecraft.getInstance().tell(task),
                name -> {
                    LOG.warn("[CMSC] Retrying {} once without patches after Oculus fallback", name);
                    try {
                        reload.run();
                    } catch (IOException | RuntimeException e) {
                        LOG.error("[CMSC] Original pack reload failed", e);
                    } finally {
                        LOADING.remove();
                    }
                });
    }
}
