// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import org.bukkit.entity.Player;

import java.lang.reflect.Method;

/** Sending server packets to a player through the normal connection (so ViaVersion translates them). */
public final class Packets {

    private static volatile Method send;

    private Packets() {
    }

    /** {@code ((CraftPlayer) p).getHandle().connection}, or null while the player has no connection. */
    public static Object connection(Player p) throws ReflectiveOperationException {
        return Nms.get(Nms.handle(p), "connection");
    }

    /** Netty channel of {@code p}: {@code handle.connection.connection.channel}. */
    public static io.netty.channel.Channel channel(Player p) throws ReflectiveOperationException {
        Object listener = connection(p);
        if (listener == null) return null;
        Object connection = Nms.get(listener, "connection");
        Object ch = Nms.get(connection, "channel");
        return ch instanceof io.netty.channel.Channel c ? c : null;
    }

    /** {@code connection.send(packet)}. */
    public static void send(Player p, Object packet) throws ReflectiveOperationException {
        Object connection = connection(p);
        if (connection == null) return;
        Method m = send;
        if (m == null || !m.getDeclaringClass().isInstance(connection)) {
            Class<?> packetIface = ServerShape.get().packet;
            m = null;
            for (Class<?> c = connection.getClass(); c != null && m == null; c = c.getSuperclass()) {
                for (Method cand : c.getDeclaredMethods()) {
                    if (cand.getName().equals("send") && cand.getParameterCount() == 1 && cand.getParameterTypes()[0] == packetIface) {
                        cand.setAccessible(true);
                        m = cand;
                        break;
                    }
                }
            }
            if (m == null) throw new NoSuchMethodException("connection.send(Packet)");
            send = m;
        }
        m.invoke(connection, packet);
    }
}
