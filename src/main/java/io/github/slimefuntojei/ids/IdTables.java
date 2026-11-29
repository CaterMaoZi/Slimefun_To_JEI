// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import io.github.slimefuntojei.ids.via.ViaIds;

import java.util.Set;

/** Id tables per client protocol: the server's own numbering, or a Via translation of it. */
public final class IdTables {

    private IdTables() {
    }

    /** Table for a client of {@code protocol} or the reason why there is none. */
    public record Result(IdTable table, String reason) {
        public static Result ok(IdTable t) {
            return new Result(t, null);
        }

        public static Result no(String why) {
            return new Result(null, why);
        }
    }

    /** The server's own numbering (also what a native client of the same version uses). */
    public static IdTable nativeTable() throws ReflectiveOperationException {
        return new MapIdTable(serverProtocol(), NativeIds.builtIn("ITEM"), NativeIds.builtIn("DATA_COMPONENT_TYPE"),
                "server registry");
    }

    public static int serverProtocol() {
        return NativeIds.serverProtocol();
    }

    public static boolean viaPresent() {
        return org.bukkit.Bukkit.getPluginManager().isPluginEnabled("ViaVersion");
    }

    /**
     * Ids for a client of {@code clientProtocol}: the native table for the server's own version, else ViaVersion /
     * ViaBackwards mapping data along the protocol path (every step listed in {@code verifiedSteps} unless
     * {@code allowUnverified}).
     */
    public static Result forClient(int clientProtocol, IdTable nativeTable, int maxViaSteps, Set<String> verifiedSteps,
                                   boolean allowUnverified) {
        if (clientProtocol == nativeTable.protocol()) return Result.ok(nativeTable);
        if (!viaPresent()) return Result.no("ViaVersion is not installed on this server");
        try {
            return ViaIds.table(nativeTable, clientProtocol, maxViaSteps, verifiedSteps, allowUnverified);
        } catch (LinkageError ex) {
            return Result.no("ViaVersion API not usable: " + ex);
        }
    }

    /** Null when the server's marker enchantment ids are also the client's, else the reason. */
    public static String markerOrderProblem(int serverProtocol, int clientProtocol) {
        if (serverProtocol == clientProtocol) return null;
        if (!viaPresent()) return "ViaVersion is not installed";
        try {
            return ViaIds.enchantmentOrderProblem(serverProtocol, clientProtocol);
        } catch (LinkageError ex) {
            return "ViaVersion API not usable: " + ex;
        }
    }
}
