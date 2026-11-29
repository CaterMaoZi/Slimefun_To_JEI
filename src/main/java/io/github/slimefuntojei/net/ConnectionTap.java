// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import io.github.slimefuntojei.ids.via.ViaPlayers;
import io.github.slimefuntojei.platform.Nms;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * One handler per connection, placed before {@code packet_handler}. Vanilla sends
 * {@code ClientboundUpdateRecipesPacket} during {@code PlayerList.placeNewPlayer}, before any Bukkit join event, and
 * the recipe viewers decide right around it whether the server synced recipes; so this handler writes the targets'
 * packets immediately before / after every such packet. It also reports full recipe-book resets and answers clicks on
 * our display-only recipe-book entries (never passed to the server). It never throws: any failure only means
 * "nothing extra sent".
 */
public final class ConnectionTap extends ChannelDuplexHandler {

    private final NettyInstaller owner;
    final ClientInfo info;
    private volatile Object lastRecipes;

    ConnectionTap(NettyInstaller owner, Channel channel) {
        this.owner = owner;
        this.info = new ClientInfo(this, channel);
    }

    public ClientInfo info() {
        return info;
    }

    @Override
    public boolean isSharable() {
        return false;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg != null) {
            Class<?> k = msg.getClass();
            if (k == owner.updateRecipes) {
                recipes(ctx, msg, promise);
                return;
            }
            try {
                if (k == owner.finishConfiguration) {
                    early(ctx);
                    writeBefore(ctx, owner.callbacks.configEnd(info));
                }
                else if (k == owner.bookAdd && owner.isReplacingBook(msg)) {
                    // a full book one of our targets sent itself was already reported to every target
                    if (info.ownBookResets.getAndUpdate(n -> Math.max(0, n - 1)) == 0) owner.callbacks.bookReset(info);
                }
            } catch (Throwable t) {
                owner.callbacks.warnOnce("tap-write", "Recipe sync handler failed (nothing extra sent): " + t, t);
            }
        }
        super.write(ctx, msg, promise);
    }

    private void recipes(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        List<Object> after = List.of();
        try {
            boolean first = !info.identified;
            lastRecipes = msg;
            if (first) {
                identify(ctx);
                info.identified = true;
                owner.identified(info);
                owner.callbacks.identified(info);
            } else if (info.ownResends.getAndUpdate(n -> Math.max(0, n - 1)) == 0) {
                owner.callbacks.externalRecipeUpdate();
            }
            writeBefore(ctx, owner.callbacks.beforeRecipes(info, first));
            after = owner.callbacks.afterRecipes(info, first);
        } catch (Throwable t) {
            owner.callbacks.warnOnce("tap-recipes", "Recipe sync skipped for a connection: " + t, t);
        }
        super.write(ctx, msg, promise);
        try {
            writeBefore(ctx, after);
        } catch (Throwable t) {
            owner.callbacks.warnOnce("tap-after", "Recipe sync (after) skipped: " + t, t);
        }
    }

    private void writeBefore(ChannelHandlerContext ctx, List<Object> packets) {
        if (packets == null) return;
        for (Object p : packets) {
            if (p == null) continue;
            ChannelPromise pr = ctx.newPromise();
            pr.addListener(f -> {
                if (!f.isSuccess()) owner.callbacks.warnOnce("send", "A recipe sync packet was not sent: " + f.cause(), f.cause());
            });
            ctx.write(p, pr);
        }
    }

    /** Minimum time between two ghost-recipe answers of one connection (clicks in between are dropped). */
    static final long GHOST_INTERVAL_NANOS = 100_000_000L;
    private long lastGhost = Long.MIN_VALUE;

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg != null && msg.getClass() == owner.placeRecipe) {
            int[] click = owner.placeRecipe(msg);
            if (click != null && click[1] >= NettyInstaller.DISPLAY_ID_BASE) {
                // Answered here, before the server's packet limiter: at most one answer per 100 ms per connection.
                long now = System.nanoTime();
                if (lastGhost != Long.MIN_VALUE && now - lastGhost < GHOST_INTERVAL_NANOS) return;
                lastGhost = now;
                try {
                    Object answer = owner.callbacks.placeRecipe(info, click[0], click[1]);
                    if (answer != null) ctx.channel().writeAndFlush(answer);
                } catch (Throwable t) {
                    owner.callbacks.warnOnce("ghost", "Recipe-book ghost recipe not sent: " + t, t);
                }
                return;                                    // our display-only entry: the server knows no such recipe
            }
        }
        super.channelRead(ctx, msg);
    }

    /**
     * End of configuration: the brand (the client sends it at the start of configuration) and the client protocol, so
     * targets can decide on configuration-phase packets. Full identification happens at the first recipe update.
     */
    private void early(ChannelHandlerContext ctx) {
        try {
            if (info.brand == null) {
                ChannelHandler conn = ctx.pipeline().get("packet_handler");
                Object listener = conn == null ? null : Nms.method(conn.getClass(), "getPacketListener").invoke(conn);
                if (listener != null) {
                    for (String f : List.of("clientBrand", "playerBrand", "clientBrandName", "brand")) {
                        Object b = Nms.getOrNull(listener, f);
                        if (b != null) {
                            info.brand = b.toString();
                            break;
                        }
                    }
                }
            }
            info.loader = Loader.fromBrand(info.brand);
            if (info.protocol <= 0) info.protocol = viaProtocol(ctx);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            owner.callbacks.warnOnce("identify-config", "Could not read the configuration listener: " + ex, null);
        }
    }

    /** Who is this (uuid, name, brand) and which protocol does the client speak. */
    private void identify(ChannelHandlerContext ctx) {
        try {
            ChannelHandler conn = ctx.pipeline().get("packet_handler");
            Object listener = conn == null ? null : Nms.method(conn.getClass(), "getPacketListener").invoke(conn);
            Object player = listener == null ? null : Nms.getOrNull(listener, "player");
            if (player != null) {
                if (Nms.method(player.getClass(), "getUUID").invoke(player) instanceof UUID u) info.uuid = u;
                Object bukkit = Nms.methodOrNull(player.getClass(), "getBukkitEntity") == null ? null
                        : Nms.method(player.getClass(), "getBukkitEntity").invoke(player);
                if (bukkit instanceof org.bukkit.entity.Player p) {
                    info.player = p;
                    info.name = p.getName();
                    try {
                        info.brand = p.getClientBrandName();
                    } catch (RuntimeException ignored) {
                        // fields below
                    }
                }
            }
            if (info.brand == null && listener != null) {
                for (String f : List.of("clientBrand", "playerBrand")) {
                    Object b = Nms.getOrNull(listener, f);
                    if (b != null) {
                        info.brand = b.toString();
                        break;
                    }
                }
            }
            if (info.brand == null && player != null) {
                Object b = Nms.getOrNull(player, "clientBrandName");
                if (b != null) info.brand = b.toString();
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            owner.callbacks.warnOnce("identify", "Could not read the connection listener: " + ex, null);
        }
        info.loader = Loader.fromBrand(info.brand);
        info.protocol = viaProtocol(ctx);
        info.bedrock = info.loader == Loader.BEDROCK || owner.isFloodgate(info.uuid);
    }

    private int viaProtocol(ChannelHandlerContext ctx) {
        for (Map.Entry<String, ChannelHandler> e : ctx.pipeline()) {
            ChannelHandler h = e.getValue();
            if (!h.getClass().getName().startsWith("com.viaversion.")) continue;
            int v = ViaPlayers.fromHandler(h);
            if (v > 0) return v;
        }
        return owner.serverProtocol;
    }

    void adopt(org.bukkit.entity.Player p, int protocol) {
        info.player = p;
        info.uuid = p.getUniqueId();
        info.name = p.getName();
        try {
            info.brand = p.getClientBrandName();
        } catch (RuntimeException ignored) {
            // unknown
        }
        info.loader = Loader.fromBrand(info.brand);
        info.protocol = protocol;
        info.bedrock = info.loader == Loader.BEDROCK || owner.isFloodgate(info.uuid);
        info.identified = true;
    }

    boolean resend(Supplier<Object> fresh) {
        Channel ch = info.channel;
        if (ch == null || !ch.isOpen()) return false;
        ch.eventLoop().execute(() -> {
            try {
                Object recipes = lastRecipes;
                if (recipes == null && fresh != null) recipes = fresh.get();
                if (recipes == null) return;
                info.ownResends.incrementAndGet();
                ChannelPromise p = ch.newPromise();
                p.addListener(f -> {
                    if (!f.isSuccess()) {
                        info.ownResends.updateAndGet(n -> Math.max(0, n - 1));
                        owner.callbacks.warnOnce("resend", "Recipe resend failed: " + f.cause(), f.cause());
                    }
                });
                ch.writeAndFlush(recipes, p);
            } catch (Throwable t) {
                owner.callbacks.warnOnce("resend", "Recipe resend failed: " + t, t);
            }
        });
        return true;
    }

    void writeAll(List<Object> packets) {
        Channel ch = info.channel;
        if (ch == null || !ch.isOpen() || packets == null || packets.isEmpty()) return;
        ch.eventLoop().execute(() -> {
            for (Object p : packets) {
                if (p != null) ch.write(p);
            }
            ch.flush();
        });
    }
}
