// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.platform.Packets;
import io.github.slimefuntojei.platform.ServerShape;
import io.netty.channel.Channel;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.ToIntFunction;

/**
 * Installs a {@link ConnectionTap} into every connection: Paper's {@code ChannelInitializeListenerHolder} (a
 * {@link Proxy} of {@code ChannelInitializeListener}) for new connections, plus the channels of players already
 * online. Handler name {@code slimefuntojei}, before {@code packet_handler}. {@link #uninstall} removes everything.
 */
public final class NettyInstaller {

    public static final String HANDLER = "slimefuntojei";
    /** First recipe-book display id we use; the server numbers its own displays 0 … n. */
    public static final int DISPLAY_ID_BASE = 1_000_000;

    final TapCallbacks callbacks;
    final int serverProtocol;
    final Class<?> updateRecipes, finishConfiguration;
    final Class<?> bookAdd, placeRecipe;
    private final Method bookReplace, placeContainer, placeRecipeId, displayIndex;
    private final Map<UUID, ConnectionTap> taps = new ConcurrentHashMap<>();
    private final Map<Channel, ConnectionTap> byChannel = new ConcurrentHashMap<>();
    private Object listenerKey;
    private Class<?> holder;
    private Method floodgateCheck;
    private Object floodgateApi;

    public NettyInstaller(TapCallbacks callbacks, int serverProtocol) throws ReflectiveOperationException {
        this.callbacks = callbacks;
        this.serverProtocol = serverProtocol;
        ServerShape shape = ServerShape.get();
        updateRecipes = shape.updateRecipes;
        finishConfiguration = shape.finishConfiguration;
        bookAdd = Nms.firstClass("net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket");
        placeRecipe = Nms.firstClass("net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket");
        bookReplace = bookAdd == null ? null : Nms.methodOrNull(bookAdd, "replace");
        placeContainer = placeRecipe == null ? null : Nms.methodOrNull(placeRecipe, "containerId");
        placeRecipeId = placeRecipe == null ? null : Nms.methodOrNull(placeRecipe, "recipe");
        Class<?> idCls = Nms.firstClass("net.minecraft.world.item.crafting.display.RecipeDisplayId");
        displayIndex = idCls == null ? null : Nms.methodOrNull(idCls, "index");
        try {
            var fg = Bukkit.getPluginManager().getPlugin("floodgate");
            if (fg != null && fg.isEnabled()) {
                Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi", true, fg.getClass().getClassLoader());
                floodgateApi = api.getMethod("getInstance").invoke(null);
                floodgateCheck = api.getMethod("isFloodgatePlayer", UUID.class);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            floodgateApi = null;
        }
    }

    /** Adds the handler to every new connection and to the players already online. */
    public void install(ToIntFunction<UUID> protocolOfOnline) throws ReflectiveOperationException {
        holder = Nms.cls("io.papermc.paper.network.ChannelInitializeListenerHolder");
        Class<?> listenerIface = Nms.cls("io.papermc.paper.network.ChannelInitializeListener");
        Object listener = Proxy.newProxyInstance(listenerIface.getClassLoader(), new Class<?>[]{listenerIface}, (proxy, m, args) -> {
            if (m.getName().equals("afterInitChannel") && args != null && args.length == 1 && args[0] instanceof Channel ch) {
                attach(ch);
                return null;
            }
            return switch (m.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "SlimeFunToJEI channel listener";
                default -> null;
            };
        });
        listenerKey = net.kyori.adventure.key.Key.key("slimefuntojei", "tap");
        holder.getMethod("addListener", net.kyori.adventure.key.Key.class, listenerIface).invoke(null, listenerKey, listener);
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                Channel ch = Packets.channel(p);
                if (ch == null) continue;
                ConnectionTap tap = attach(ch);
                if (tap != null) {
                    int proto = protocolOfOnline == null ? -1 : protocolOfOnline.applyAsInt(p.getUniqueId());
                    tap.adopt(p, proto > 0 ? proto : serverProtocol);
                    identified(tap.info);
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                callbacks.warnOnce("attach-online", "Could not reach a player's connection: " + ex, null);
            }
        }
    }

    /** Removes the initializer listener and every handler (plugin disable / reload). */
    public void uninstall() {
        try {
            if (holder != null && listenerKey != null) {
                holder.getMethod("removeListener", net.kyori.adventure.key.Key.class).invoke(null, listenerKey);
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            callbacks.warnOnce("uninstall", "Could not remove the channel listener: " + ex, null);
        }
        for (Channel ch : byChannel.keySet()) {
            try {
                ch.eventLoop().execute(() -> {
                    try {
                        if (ch.pipeline().get(HANDLER) != null) ch.pipeline().remove(HANDLER);
                    } catch (RuntimeException ignored) {
                        // closed
                    }
                });
            } catch (RuntimeException ignored) {
                // event loop gone
            }
        }
        byChannel.clear();
        taps.clear();
    }

    private ConnectionTap attach(Channel ch) {
        try {
            if (ch.pipeline().get(HANDLER) instanceof ConnectionTap existing) return existing;
            ConnectionTap tap = new ConnectionTap(this, ch);
            if (ch.pipeline().get("packet_handler") != null) ch.pipeline().addBefore("packet_handler", HANDLER, tap);
            else ch.pipeline().addLast(HANDLER, tap);
            byChannel.put(ch, tap);
            ch.closeFuture().addListener(f -> {
                byChannel.remove(ch);
                UUID id = tap.info.uuid;
                if (id != null) taps.remove(id, tap);
            });
            return tap;
        } catch (RuntimeException ex) {
            callbacks.warnOnce("attach", "Could not add the channel handler: " + ex, null);
            return null;
        }
    }

    void identified(ClientInfo c) {
        if (c.uuid != null) taps.put(c.uuid, c.tap);
    }

    /** Client info of a player (null before the first recipe update of its connection). */
    public ClientInfo client(UUID uuid) {
        ConnectionTap t = uuid == null ? null : taps.get(uuid);
        return t == null ? null : t.info;
    }

    public Collection<ConnectionTap> taps() {
        return taps.values();
    }

    public void forget(UUID uuid) {
        if (uuid != null) taps.remove(uuid);
    }

    boolean isReplacingBook(Object msg) {
        if (bookReplace == null) return false;
        try {
            return Boolean.TRUE.equals(bookReplace.invoke(msg));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /** {container id, display id} of a recipe-book click, or null. */
    int[] placeRecipe(Object msg) {
        if (placeContainer == null || placeRecipeId == null || displayIndex == null) return null;
        try {
            Object id = placeRecipeId.invoke(msg);
            if (id == null || !displayIndex.getDeclaringClass().isInstance(id)) return null;
            return new int[]{(Integer) placeContainer.invoke(msg), (Integer) displayIndex.invoke(id)};
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    boolean isFloodgate(UUID uuid) {
        if (uuid == null || floodgateApi == null) return false;
        try {
            return Boolean.TRUE.equals(floodgateCheck.invoke(floodgateApi, uuid));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }
}
