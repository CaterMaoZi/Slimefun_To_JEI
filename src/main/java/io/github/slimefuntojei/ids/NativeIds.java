// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import io.github.slimefuntojei.platform.Nms;

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The running server's own numbering (reflection, Mojang names): {@code BuiltInRegistries.ITEM} /
 * {@code DATA_COMPONENT_TYPE}, the data-driven enchantment registry, the world data pack folder and the pack format.
 */
public final class NativeIds {

    private NativeIds() {
    }

    /** name → id of a built-in registry ({@code ITEM}, {@code DATA_COMPONENT_TYPE}). */
    public static Map<String, Integer> builtIn(String field) throws ReflectiveOperationException {
        Class<?> regs = Nms.cls("net.minecraft.core.registries.BuiltInRegistries");
        Map<String, Integer> out = registryIds(regs.getField(field).get(null));
        if (out.isEmpty()) throw new IllegalStateException("empty registry " + field);
        return out;
    }

    /** name → id of any {@code net.minecraft.core.Registry} (ids = network ids of a synchronised registry). */
    public static Map<String, Integer> registryIds(Object registry) throws ReflectiveOperationException {
        Method size = Nms.method(registry.getClass(), "size");
        Method byId = Nms.method(registry.getClass(), "byId", int.class);
        Method getKey = Nms.method(registry.getClass(), "getKey", Object.class);
        int n = (int) size.invoke(registry);
        Map<String, Integer> out = new HashMap<>(n * 2);
        for (int i = 0; i < n; i++) {
            Object v = byId.invoke(registry, i);
            if (v == null) continue;
            Object key = getKey.invoke(registry, v);
            if (key != null) out.put(key.toString(), i);
        }
        return out;
    }

    /**
     * Network ids of the server's (data-driven, 1.21+) enchantment registry: {@code registryAccess()
     * .lookup(Registries.ENCHANTMENT)}. Loaded at startup, so a newly written search index pack is not in it yet.
     */
    public static Map<String, Integer> enchantmentIds() throws ReflectiveOperationException {
        Object server = Nms.minecraftServer();
        Object access = Nms.method(server.getClass(), "registryAccess").invoke(server);
        Class<?> keyCls = Nms.cls("net.minecraft.resources.ResourceKey");
        Object key = Nms.cls("net.minecraft.core.registries.Registries").getField("ENCHANTMENT").get(null);
        Method lookup = Nms.methodOrNull(access.getClass(), "lookup", keyCls);
        Object reg;
        if (lookup != null) {
            Object opt = lookup.invoke(access, key);
            if (!(opt instanceof Optional<?> o) || o.isEmpty()) throw new IllegalStateException("no enchantment registry");
            reg = o.get();
        } else {
            reg = Nms.method(access.getClass(), "registryOrThrow", keyCls).invoke(access, key);
        }
        return registryIds(reg);
    }

    /** {@code MinecraftServer.getWorldPath(LevelResource.DATAPACK_DIR)}: the folder of the world data packs. */
    public static Path datapackDir() throws ReflectiveOperationException {
        Object server = Nms.minecraftServer();
        Class<?> lr = Nms.cls("net.minecraft.world.level.storage.LevelResource");
        Object dir = lr.getField("DATAPACK_DIR").get(null);
        return (Path) Nms.method(server.getClass(), "getWorldPath", lr).invoke(server, dir);
    }

    /**
     * Data pack format (major) of this server. Shapes: {@code getCurrentVersion().packVersion(SERVER_DATA)} returning
     * a {@code PackFormat} with {@code major()} (1.21.9+) or an int; older {@code getPackVersion(PackType)} int.
     */
    public static int dataPackFormat() throws ReflectiveOperationException {
        Object version = Nms.cls("net.minecraft.SharedConstants").getMethod("getCurrentVersion").invoke(null);
        Class<?> packType = Nms.cls("net.minecraft.server.packs.PackType");
        Object serverData = packType.getField("SERVER_DATA").get(null);
        Method m = Nms.methodOrNull(version.getClass(), "packVersion", packType);
        if (m == null) m = Nms.method(version.getClass(), "getPackVersion", packType);
        Object v = m.invoke(version, serverData);
        if (v instanceof Integer i) return i;
        return (int) Nms.method(v.getClass(), "major").invoke(v);
    }

    /** The server's own protocol ({@code SharedConstants.getProtocolVersion()}, Bukkit's unsafe value as fallback). */
    @SuppressWarnings("deprecation")
    public static int serverProtocol() {
        try {
            return (int) Nms.cls("net.minecraft.SharedConstants").getMethod("getProtocolVersion").invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return org.bukkit.Bukkit.getUnsafe().getProtocolVersion();
        }
    }
}
