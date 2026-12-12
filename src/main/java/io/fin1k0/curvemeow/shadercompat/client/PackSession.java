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

/** Oculus constructs its source graph synchronously. Drop the snapshot before closing the ZIP. */
public final class PackSession {
    private static final Logger LOG = LogUtils.getLogger();
    private static final ThreadLocal<PackSession> LOADING = new ThreadLocal<>();
    private static long generation;
    private static boolean retrying;
    private static String patchedPack;

    private final String pack;
    private PatchPlan plan;
    private int hits;

    private PackSession(String pack) {
        this.pack = pack;
    }

    public static void reset() {
        generation++;
        patchedPack = null;
        LOADING.remove();
    }

    public static void start(String name) {
        if (!retrying) LOADING.set(new PackSession(name));
    }

    // ShaderPack reads dimension.properties before constructing its IncludeGraph.
    public static String properties(Path root, String file) {
        PackSession session = LOADING.get();
        if (session == null) return null;
        if (session.plan == null) session.prepare(root);
        return source(root.resolve(file));
    }

    private void prepare(Path root) {
        plan = PatchPlan.EMPTY;
        try {
            RuleBook rules = RuleBook.load(FMLPaths.CONFIGDIR.get());
            String gpu =
                    GL11.glGetString(GL11.GL_VENDOR) + " " + GL11.glGetString(GL11.GL_RENDERER);
            plan =
                    PatchPlan.build(
                            rules, root, pack, gpu, msg -> LOG.info("[CMSC] {}: {}", pack, msg));
            LOG.info("[CMSC] {} rules={} planned={}", pack, rules.source(), plan.applied());
        } catch (IOException | RuntimeException e) {
            LOG.error("[CMSC] Cannot plan {}. Using original sources: {}", pack, e.toString());
        }
    }

    public static String source(Path file) {
        PackSession session = LOADING.get();
        if (session == null || session.plan == null) return null;
        String result = session.plan.lookup(file);
        if (result != null) {
            session.hits++;
            LOG.info("[CMSC] In-memory edit: {}", file);
        }
        return result;
    }

    public static void finish(boolean loaded, Reload reload) {
        PackSession session = LOADING.get();
        LOADING.remove();
        if (session == null || session.hits == 0) return;
        patchedPack = session.pack;
        if (!loaded) failure(reload);
    }

    public interface Reload {
        void run() throws IOException;
    }

    /** Defer until Oculus has unwound its failed pipeline. Never retry another selection. */
    public static void failure(Reload reload) {
        if (patchedPack == null || retrying) return;
        String name = patchedPack;
        patchedPack = null;
        long ticket = generation;
        Minecraft.getInstance()
                .tell(
                        () -> {
                            if (generation != ticket) return;
                            LOG.warn(
                                    "[CMSC] Retrying {} once without patches after Oculus fallback",
                                    name);
                            retrying = true;
                            try {
                                reload.run();
                            } catch (IOException | RuntimeException e) {
                                LOG.error("[CMSC] Original pack reload failed", e);
                            } finally {
                                retrying = false;
                                LOADING.remove();
                            }
                        });
    }
}
