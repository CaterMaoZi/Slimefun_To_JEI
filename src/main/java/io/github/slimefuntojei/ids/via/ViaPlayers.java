// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids.via;

import java.lang.reflect.Method;
import java.util.UUID;

/** Client protocol of a joined player according to ViaVersion (reflection; -1 when Via does not know it). */
public final class ViaPlayers {

    private ViaPlayers() {
    }

    public static int protocol(UUID uuid) {
        if (uuid == null) return -1;
        try {
            Class<?> via = Class.forName("com.viaversion.viaversion.api.Via", true, ViaIds.viaLoader());
            Object api = via.getMethod("getAPI").invoke(null);
            Method typed = ViaIds.methodOrNull(api.getClass(), "getPlayerProtocolVersion", UUID.class);
            if (typed != null) {
                Object v = typed.invoke(api, uuid);
                if (v != null) {
                    int n = (int) ViaIds.method(v.getClass(), "getVersion").invoke(v);
                    if (n > 0) return n;
                }
            }
            Method legacy = ViaIds.methodOrNull(api.getClass(), "getPlayerVersion", UUID.class);
            if (legacy != null && legacy.invoke(api, uuid) instanceof Integer i && i > 0) return i;
            return -1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return -1;
        }
    }

    /** Client protocol from a Via handler in a Netty pipeline ({@code connection().getProtocolInfo()}), or -1. */
    public static int fromHandler(Object handler) {
        try {
            Object user = ViaIds.method(handler.getClass(), "connection").invoke(handler);
            if (user == null) return -1;
            Object info = ViaIds.method(user.getClass(), "getProtocolInfo").invoke(user);
            Object v = ViaIds.method(info.getClass(), "getProtocolVersion").invoke(info);
            if (v instanceof Integer i) return i;
            if (v != null) return (int) ViaIds.method(v.getClass(), "getVersion").invoke(v);
            return -1;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            return -1;
        }
    }
}
