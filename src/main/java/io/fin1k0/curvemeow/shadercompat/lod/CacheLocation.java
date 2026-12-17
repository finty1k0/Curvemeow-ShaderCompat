package io.fin1k0.curvemeow.shadercompat.lod;

import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/** Never share cache entries between unrelated saves, servers, players or dimensions. */
final class CacheLocation {
    static LodDisk open(ClientLevel level) {
        if (Boolean.getBoolean("cmsc.disableLodDisk")) return null;
        try {
            var mc = Minecraft.getInstance();
            var local = mc.getSingleplayerServer();
            String scope;
            if (local != null)
                scope =
                        "local:"
                                + local.getWorldPath(LevelResource.ROOT)
                                        .toAbsolutePath()
                                        .normalize();
            else {
                var remote = mc.getCurrentServer();
                if (remote == null || remote.ip.isBlank() || mc.player == null) return null;
                scope = "remote:" + mc.player.getUUID() + ":" + remote.ip;
            }
            Class<?> type = Class.forName("me.cortex.voxy.commonImpl.WorldIdentifier");
            Object identifier = type.getMethod("of", Level.class).invoke(null, level);
            if (identifier == null) return null;
            String worldId = (String) type.getMethod("getWorldId").invoke(identifier);
            String identity =
                    LodFiles.identity(scope, level.dimension().location().toString(), worldId);
            return new LodDisk(mc.gameDirectory.toPath().resolve(".curvemeow/lod/v1"), identity);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            LogUtils.getLogger()
                    .warn("[CMSC] Cannot identify persistent LOD cache, using memory only", e);
            return null;
        }
    }
}
