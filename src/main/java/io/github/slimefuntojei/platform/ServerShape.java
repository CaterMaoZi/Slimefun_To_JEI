// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import java.lang.reflect.Constructor;

/**
 * The server-internal shapes the plugin depends on, detected once (never by version string): the id class
 * ({@code Identifier} 1.21.11+ / {@code ResourceLocation}), the {@code DiscardedPayload} constructor
 * ({@code byte[]} on 1.21.2+, {@code ByteBuf} on 1.20.6/1.21.1), the recipe packets and whether the server sends
 * full recipes (≤ 1.21.1) or only item property sets (1.21.2+).
 */
public final class ServerShape {

    public final Class<?> identifier;
    public final Class<?> updateRecipes;
    public final Class<?> finishConfiguration;
    public final Class<?> customPayloadPacket;
    public final Class<?> packet;
    private final Constructor<?> discarded;
    private final Constructor<?> customPayload;
    private final boolean byteBufPayload;
    /** True on 1.21.2+: {@code ClientboundUpdateRecipesPacket} carries no recipes (item sets + stonecutter list). */
    public final boolean recipeDisplays;

    private ServerShape() throws ReflectiveOperationException {
        Class<?> id = Nms.firstClass("net.minecraft.resources.Identifier", "net.minecraft.resources.ResourceLocation");
        if (id == null) throw new ClassNotFoundException("Identifier / ResourceLocation");
        identifier = id;
        updateRecipes = Nms.cls("net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket");
        finishConfiguration = Nms.firstClass("net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket");
        packet = Nms.cls("net.minecraft.network.protocol.Packet");
        Class<?> discardedCls = Nms.cls("net.minecraft.network.protocol.common.custom.DiscardedPayload");
        Constructor<?> bytes = null, buf = null;
        for (Constructor<?> c : discardedCls.getConstructors()) {
            Class<?>[] p = c.getParameterTypes();
            if (p.length == 2 && p[0] == id && p[1] == byte[].class) bytes = c;
            if (p.length == 2 && p[0] == id && p[1].getName().equals("io.netty.buffer.ByteBuf")) buf = c;
        }
        if (bytes == null && buf == null) throw new NoSuchMethodException("DiscardedPayload(" + id.getSimpleName() + ", byte[] | ByteBuf)");
        discarded = bytes != null ? bytes : buf;
        byteBufPayload = bytes == null;
        Class<?> payloadIface = Nms.cls("net.minecraft.network.protocol.common.custom.CustomPacketPayload");
        customPayloadPacket = Nms.cls("net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket");
        customPayload = customPayloadPacket.getConstructor(payloadIface);
        boolean displays = false;
        for (Constructor<?> c : updateRecipes.getConstructors()) {
            if (c.getParameterCount() == 2 && java.util.Map.class.isAssignableFrom(c.getParameterTypes()[0])) displays = true;
        }
        recipeDisplays = displays;
    }

    private static volatile ServerShape instance;

    /** Detected shape (cached); throws when the server is not a supported Mojang-named Paper build. */
    public static ServerShape get() throws ReflectiveOperationException {
        ServerShape s = instance;
        if (s == null) {
            s = new ServerShape();
            instance = s;
        }
        return s;
    }

    /** Short label for logs. */
    public String describe() {
        return identifier.getSimpleName() + ", payload " + (byteBufPayload ? "ByteBuf" : "byte[]")
                + ", recipes " + (recipeDisplays ? "1.21.2+ (displays)" : "full list (≤ 1.21.1)");
    }

    /** {@code Identifier.tryParse(s)} / {@code ResourceLocation.tryParse(s)}. */
    public Object id(String s) throws ReflectiveOperationException {
        Object v = identifier.getMethod("tryParse", String.class).invoke(null, s);
        if (v == null) throw new IllegalArgumentException("bad identifier " + s);
        return v;
    }

    /**
     * {@code new ClientboundCustomPayloadPacket(new DiscardedPayload(channel, data))}. With the {@code ByteBuf}
     * constructor a fresh buffer is built per packet, because the server codec consumes it: never reuse one packet
     * object for two writes.
     */
    public Object customPayload(String channel, byte[] data) throws ReflectiveOperationException {
        Object body = byteBufPayload ? io.netty.buffer.Unpooled.wrappedBuffer(data.clone()) : data;
        return customPayload.newInstance(discarded.newInstance(id(channel), body));
    }

    /**
     * A fresh {@code ClientboundUpdateRecipesPacket} for the current server recipes (1.21.2+:
     * {@code new ClientboundUpdateRecipesPacket(rm.getSynchronizedItemProperties(), rm.getSynchronizedStonecutterRecipes())}).
     */
    public Object freshUpdateRecipes() throws ReflectiveOperationException {
        Object server = Nms.minecraftServer();
        Object rm = Nms.method(server.getClass(), "getRecipeManager").invoke(server);
        Object props = Nms.method(rm.getClass(), "getSynchronizedItemProperties").invoke(rm);
        Object stone = Nms.method(rm.getClass(), "getSynchronizedStonecutterRecipes").invoke(rm);
        for (Constructor<?> c : updateRecipes.getConstructors()) {
            if (c.getParameterCount() == 2) return c.newInstance(props, stone);
        }
        throw new NoSuchMethodException("ClientboundUpdateRecipesPacket(Map, SingleInputSet)");
    }
}
