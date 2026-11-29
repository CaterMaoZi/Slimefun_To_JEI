// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import io.netty.channel.Channel;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What is known about one connection. Decided at the first {@code ClientboundUpdateRecipesPacket} (configuration is
 * finished then): uuid / name, brand, loader, client protocol (Via handler in the same pipeline, else the server
 * protocol). Targets keep their per-connection state in {@link #state}. Fields are written on the Netty thread and
 * read anywhere.
 */
public final class ClientInfo {

    final ConnectionTap tap;
    final Channel channel;
    volatile UUID uuid;
    volatile String name;
    volatile String brand;
    volatile Loader loader = Loader.UNKNOWN;
    volatile int protocol = -1;
    volatile boolean bedrock;
    volatile boolean identified;
    /** The Bukkit player of this connection (set at identification; dies with the connection). */
    volatile org.bukkit.entity.Player player;
    /** Set by the sync service at identification: the player may receive recipe data ({@code slimefuntojei.sync}). */
    public volatile boolean syncAllowed = true;
    final AtomicInteger ownResends = new AtomicInteger();
    /** Full recipe books a target sent itself and already reported ({@link #expectOwnBookReset}). */
    final AtomicInteger ownBookResets = new AtomicInteger();
    private final Map<String, Object> state = new ConcurrentHashMap<>();
    /**
     * Keys claimed with {@link #firstOnConnection}, kept as an attribute of the Netty channel: {@code /slimefuntojei
     * reload} (and a plugin reload) attach a new tap with a new {@code ClientInfo} to the same connection, and the
     * claim must outlive that. The value is a JDK set, so another class loader of this plugin can read it.
     */
    static final io.netty.util.AttributeKey<java.util.Set<String>> ONCE =
            io.netty.util.AttributeKey.valueOf("slimefuntojei_once_per_connection");
    private final java.util.Set<String> onceWithoutChannel = ConcurrentHashMap.newKeySet();

    ClientInfo(ConnectionTap tap, Channel channel) {
        this.tap = tap;
        this.channel = channel;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public String brand() {
        return brand;
    }

    public Loader loader() {
        return loader;
    }

    public int protocol() {
        return protocol;
    }

    public boolean bedrock() {
        return bedrock;
    }

    public boolean identified() {
        return identified;
    }

    /** Bukkit player of this connection, null before identification. */
    public org.bukkit.entity.Player player() {
        return player;
    }

    public boolean open() {
        return channel != null && channel.isOpen();
    }

    /** Per-target state object for this connection (created on first use). */
    @SuppressWarnings("unchecked")
    public <T> T state(String key, java.util.function.Supplier<T> create) {
        return (T) state.computeIfAbsent(key, k -> create.get());
    }

    @SuppressWarnings("unchecked")
    public <T> T stateOrNull(String key) {
        return (T) state.get(key);
    }

    /**
     * True exactly once per connection for {@code key} (something to do once per login, such as a chat hint), also
     * across {@code /slimefuntojei reload}, which starts with fresh per-connection {@link #state}. Any thread.
     */
    public boolean firstOnConnection(String key) {
        java.util.Set<String> claimed = onceWithoutChannel;
        if (channel != null) {
            try {
                io.netty.util.Attribute<java.util.Set<String>> a = channel.attr(ONCE);
                java.util.Set<String> cur = a.get();
                if (cur == null) {
                    java.util.Set<String> fresh = ConcurrentHashMap.newKeySet();
                    cur = a.setIfAbsent(fresh);
                    if (cur == null) cur = fresh;
                }
                claimed = cur;
            } catch (RuntimeException | LinkageError ex) {
                // no channel attributes: once per ClientInfo
            }
        }
        return claimed.add(key);
    }

    /**
     * Writes the last {@code ClientboundUpdateRecipesPacket} again (or {@code fresh} when none was seen), so the
     * client restarts its recipe viewer; the tap then writes the current before/after packets around it. Any thread.
     */
    public boolean resendRecipes(java.util.function.Supplier<Object> fresh) {
        return tap.resend(fresh);
    }

    /**
     * A target is about to send the player's full recipe book itself and tells the other targets directly; the tap
     * then does not report that one reset again. {@link #cancelOwnBookReset} if the send failed.
     */
    public void expectOwnBookReset() {
        ownBookResets.incrementAndGet();
    }

    public void cancelOwnBookReset() {
        ownBookResets.updateAndGet(n -> Math.max(0, n - 1));
    }

    /** Writes {@code packets} to the connection in order (any thread; goes through the normal encoder). */
    public void write(java.util.List<Object> packets) {
        tap.writeAll(packets);
    }

    @Override
    public String toString() {
        return (name == null ? String.valueOf(uuid) : name) + " brand=" + brand + " loader=" + loader + " protocol=" + protocol;
    }
}
