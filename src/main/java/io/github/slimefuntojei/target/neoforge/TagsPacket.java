// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.neoforge;

import io.github.slimefuntojei.platform.Nms;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * A fresh {@code ClientboundUpdateTagsPacket} with the server's current tags:
 * {@code new ClientboundUpdateTagsPacket(TagNetworkSerialization.serializeTagsToNetwork(server.registries()))}, the
 * same packet vanilla broadcasts after {@code /reload} (ViaVersion translates it for other client versions).
 * NeoForge JEI start model N-1 restarts only after a tags event and a recipes event, so a refresh is
 * {@code neoforge:recipe_content} followed by this packet; N-2 builds ignore the tags and restart on the payload.
 * Resolved once; call on the main / global region thread.
 */
final class TagsPacket {

    private final Method registries;
    private final Method serialize;
    private final Constructor<?> packet;

    TagsPacket() throws ReflectiveOperationException {
        Class<?> server = Nms.cls("net.minecraft.server.MinecraftServer");
        registries = Nms.method(server, "registries");
        Class<?> tns = Nms.cls("net.minecraft.tags.TagNetworkSerialization");
        Method found = null;
        for (Method m : tns.getMethods()) {
            if (m.getName().equals("serializeTagsToNetwork") && m.getParameterCount() == 1 && Modifier.isStatic(m.getModifiers())
                    && m.getParameterTypes()[0].isAssignableFrom(registries.getReturnType())) {
                found = m;
                break;
            }
        }
        if (found == null) throw new NoSuchMethodException("TagNetworkSerialization.serializeTagsToNetwork(LayeredRegistryAccess)");
        serialize = found;
        Class<?> pk = Nms.cls("net.minecraft.network.protocol.common.ClientboundUpdateTagsPacket");
        Constructor<?> c = null;
        for (Constructor<?> k : pk.getConstructors()) {
            if (k.getParameterCount() == 1 && java.util.Map.class.isAssignableFrom(k.getParameterTypes()[0])) c = k;
        }
        if (c == null) throw new NoSuchMethodException("ClientboundUpdateTagsPacket(Map)");
        packet = c;
    }

    Object fresh() throws ReflectiveOperationException {
        Object server = Nms.minecraftServer();
        Object map = serialize.invoke(null, registries.invoke(server));
        return packet.newInstance(map);
    }
}
