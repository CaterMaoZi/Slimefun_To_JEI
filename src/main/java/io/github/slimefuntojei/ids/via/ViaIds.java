// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids.via;

import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.ids.IdTables;
import io.github.slimefuntojei.ids.MapIdTable;
import io.github.slimefuntojei.ids.Verified;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Client numbering through ViaVersion / ViaBackwards {@code MappingData} (Via never translates custom-payload bodies,
 * so every numeric id inside them must already be in the client's numbering). Everything is reached by reflection,
 * so one jar survives Via API changes, and {@link #compose} / {@link #enchantmentOrderKept} also run in the offline
 * harness on the real Via classes. Only loaded when ViaVersion is enabled; callers catch {@link LinkageError}.
 */
public final class ViaIds {

    private ViaIds() {
    }

    /** One protocol step, server side first: {@code from} = server-side protocol, {@code to} = client-side. */
    public record Step(Object protocol, int from, int to) {
        public String name() {
            return Verified.step(from, to);
        }
    }

    static ClassLoader viaLoader() {
        var plugin = org.bukkit.Bukkit.getPluginManager().getPlugin("ViaVersion");
        if (plugin == null) throw new IllegalStateException("ViaVersion not installed");
        return plugin.getClass().getClassLoader();
    }

    static Object protocolManager() throws ReflectiveOperationException {
        Class<?> via = Class.forName("com.viaversion.viaversion.api.Via", true, viaLoader());
        Object manager = via.getMethod("getManager").invoke(null);
        return method(manager.getClass(), "getProtocolManager").invoke(manager);
    }

    /** Via finished loading its mapping data (built asynchronously at startup); true when it cannot tell. */
    public static boolean mappingsLoaded() {
        try {
            Object pm = protocolManager();
            Method m = methodOrNull(pm.getClass(), "hasLoadedMappings");
            return m == null || Boolean.TRUE.equals(m.invoke(pm));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    /** Via's protocol steps from the server to {@code clientProtocol}, server side first. */
    public static List<Step> steps(int serverProtocol, int clientProtocol) throws ReflectiveOperationException {
        Object pm = protocolManager();
        Object path = null;
        try {
            Class<?> pv = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion", true, viaLoader());
            Method get = pv.getMethod("getProtocol", int.class);
            Object c = get.invoke(null, clientProtocol), s = get.invoke(null, serverProtocol);
            Method m = methodOrNull(pm.getClass(), "getProtocolPath", pv, pv);
            if (m != null) path = m.invoke(pm, c, s);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // older API: int overload below
        }
        if (path == null) {
            Method m = methodOrNull(pm.getClass(), "getProtocolPath", int.class, int.class);
            if (m != null) path = m.invoke(pm, clientProtocol, serverProtocol);
        }
        if (!(path instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalStateException("no Via protocol path " + serverProtocol + " -> " + clientProtocol);
        }
        // The path runs client -> server; each entry's output version is the server-side version of that step.
        int[] outputs = new int[list.size()];
        Object[] protocols = new Object[list.size()];
        for (int i = 0; i < list.size(); i++) {
            Object entry = list.get(i);
            protocols[i] = method(entry.getClass(), "protocol").invoke(entry);
            outputs[i] = version(method(entry.getClass(), "outputProtocolVersion").invoke(entry));
        }
        List<Step> out = new ArrayList<>(list.size());
        for (int i = list.size() - 1; i >= 0; i--) {
            int to = i == 0 ? clientProtocol : outputs[i - 1];
            out.add(new Step(protocols[i], outputs[i], to));
        }
        return out;
    }

    private static int version(Object v) throws ReflectiveOperationException {
        if (v instanceof Integer i) return i;
        return (int) method(v.getClass(), "getVersion").invoke(v);
    }

    /** {@link IdTables#forClient} through Via. */
    public static IdTables.Result table(IdTable nat, int clientProtocol, int maxSteps, Set<String> verifiedSteps,
                                        boolean allowUnverified) {
        try {
            if (!mappingsLoaded()) return IdTables.Result.no("ViaVersion mappings are still loading");
            List<Step> steps = steps(nat.protocol(), clientProtocol);
            if (steps.size() > maxSteps) return IdTables.Result.no("Via path has " + steps.size() + " steps (max " + maxSteps + ")");
            List<Object> data = new ArrayList<>(steps.size());
            StringBuilder names = new StringBuilder("Via ");
            for (Step s : steps) {
                if (!allowUnverified && !verifiedSteps.contains(s.name())) {
                    return IdTables.Result.no("Via step " + s.name() + " is not verified");
                }
                Object d = method(s.protocol().getClass(), "getMappingData").invoke(s.protocol());
                if (d == null) return IdTables.Result.no("no Via mapping data for step " + s.name());
                data.add(d);
                if (names.length() > 4) names.append(", ");
                names.append(s.name());
            }
            return IdTables.Result.ok(compose(nat, clientProtocol, data, names.toString()));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return IdTables.Result.no("Via mapping failed: " + describe(ex));
        }
    }

    /**
     * Maps the server's ids through Via {@code MappingData} objects (server → client order). The first step must have
     * the server numbering on its unmapped side (checked by name); an item or component is kept only if it keeps its
     * name on the client (checked with the last step's mapped identifiers, when it has them: ViaBackwards maps items an
     * old client lacks to look-alikes, which must never appear in recipes); nothing may turn into air. Sanity gates:
     * {@code custom_name} and {@code lore} must resolve and ≥ 90 % of the server's items must map. Reflection only,
     * no Bukkit: the offline harness calls it with mapping data loaded from the jars.
     */
    public static MapIdTable compose(IdTable nat, int clientProtocol, List<Object> steps, String source)
            throws ReflectiveOperationException {
        if (!(nat instanceof MapIdTable table)) throw new IllegalArgumentException("native table must be a MapIdTable");
        if (steps.isEmpty()) throw new IllegalStateException("no Via steps");
        int n = steps.size();
        Method[] newItem = new Method[n];
        Object[] compMappings = new Object[n];
        Method[] newComp = new Method[n];
        for (int i = 0; i < n; i++) {
            Object d = steps.get(i);
            newItem[i] = method(d.getClass(), "getNewItemId", int.class);
            compMappings[i] = method(d.getClass(), "getDataComponentSerializerMappings").invoke(d);
            if (compMappings[i] == null) throw new IllegalStateException("no Via data component mappings");
            newComp[i] = method(compMappings[i].getClass(), "getNewId", int.class);
        }
        // Direction check: the first step's unmapped side must be the server numbering.
        Object fullItems = method(steps.get(0).getClass(), "getFullItemMappings").invoke(steps.get(0));
        if (fullItems != null) {
            Method identifier = method(fullItems.getClass(), "identifier", int.class);
            int checked = 0, bad = 0;
            for (String k : List.of("minecraft:iron_ingot", "minecraft:stripped_oak_log", "minecraft:barrier",
                    "minecraft:player_head", "minecraft:diamond_sword")) {
                Integer id = table.items().get(k);
                if (id == null) continue;
                checked++;
                Object name = identifier.invoke(fullItems, id);
                if (name == null || !normal(name.toString()).equals(k)) bad++;
            }
            if (checked == 0 || bad > 0) throw new IllegalStateException("Via item numbering does not match the server");
        } else if (n > 1) {
            throw new IllegalStateException("Via mapping data has no item identifiers");
        }
        // Name check on the client side.
        Object lastItems = method(steps.get(n - 1).getClass(), "getFullItemMappings").invoke(steps.get(n - 1));
        Method lastItemName = lastItems == null ? null : methodOrNull(lastItems.getClass(), "mappedIdentifier", int.class);
        Method lastCompName = methodOrNull(compMappings[n - 1].getClass(), "mappedIdentifier", int.class);
        if (n > 1 && (lastItemName == null || lastCompName == null)) {
            throw new IllegalStateException("Via mapping data has no client-side identifiers");
        }
        Map<String, Integer> items = new HashMap<>(table.items().size() * 2);
        int missing = 0;
        for (Map.Entry<String, Integer> e : table.items().entrySet()) {
            int id = e.getValue();
            for (int i = 0; i < n && id >= 0; i++) id = (int) newItem[i].invoke(steps.get(i), id);
            if (id > 0 && lastItemName != null) {
                Object name = lastItemName.invoke(lastItems, id);
                if (name == null || !normal(name.toString()).equals(e.getKey())) id = -1;
            }
            // never let an item turn into air on the client (an air ingredient / result fails to decode)
            if (id > 0 || (id == 0 && e.getKey().equals("minecraft:air"))) items.put(e.getKey(), id);
            else missing++;
        }
        Map<String, Integer> comps = new HashMap<>();
        for (Map.Entry<String, Integer> e : table.components().entrySet()) {
            int id = e.getValue();
            for (int i = 0; i < n && id >= 0; i++) id = (int) newComp[i].invoke(compMappings[i], id);
            if (id >= 0 && lastCompName != null) {
                Object name = lastCompName.invoke(compMappings[n - 1], id);
                if (name == null || !normal(name.toString()).equals(e.getKey())) id = -1;
            }
            if (id >= 0) comps.put(e.getKey(), id);
        }
        for (String needed : List.of("minecraft:custom_name", "minecraft:lore")) {
            if (!comps.containsKey(needed)) throw new IllegalStateException("Via has no mapping for " + needed);
        }
        if (items.size() < table.items().size() * 9 / 10) throw new IllegalStateException("Via item mapping incomplete");
        return new MapIdTable(clientProtocol, items, comps, source + (missing > 0 ? " (" + missing + " unmapped items)" : ""));
    }

    // ------------------------------------------------------------------ enchantment registry order (search markers)

    static final String REGISTRY_REWRITER = "com.viaversion.viaversion.rewriter.RegistryDataRewriter";
    /**
     * Via registry rewriter classes whose {@code handle} methods keep the entries of a registry they have no
     * per-registry rule for in order (checked in the ViaVersion 5.12.3 / ViaBackwards 5.12.x bytecode).
     */
    static final Set<String> VERIFIED_REGISTRY_REWRITERS = Set.of(REGISTRY_REWRITER,
            "com.viaversion.viabackwards.api.rewriters.BackwardsRegistryRewriter");

    /** Null when Via keeps the server's enchantment registry entries in order for that client, else the reason. */
    public static String enchantmentOrderProblem(int serverProtocol, int clientProtocol) {
        try {
            List<Object> protocols = new ArrayList<>();
            for (Step s : steps(serverProtocol, clientProtocol)) protocols.add(s.protocol());
            return enchantmentOrderKept(protocols);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return "Via check failed: " + describe(ex);
        }
    }

    /**
     * Per step: no registry rewriter, or one built on Via's {@code RegistryDataRewriter} whose {@code handle} methods
     * come from a verified class and whose additions ({@code toAdd}), per-registry handlers
     * ({@code registryEntryHandlers}) and removed registries ({@code toRemove}) do not name the enchantment registry.
     * A marker id past the end of the client's registry would fail the whole payload and disconnect the player.
     */
    public static String enchantmentOrderKept(List<?> protocols) throws ReflectiveOperationException {
        if (protocols == null || protocols.isEmpty()) return "no Via steps";
        for (Object protocol : protocols) {
            String step = protocol.getClass().getSimpleName();
            Method getter = methodOrNull(protocol.getClass(), "getRegistryDataRewriter");
            Object rw = getter == null ? null : getter.invoke(protocol);
            if (rw == null) continue;
            Class<?> base = rewriterBase(rw);
            if (base == null) return step + ": unknown registry rewriter " + rw.getClass().getName();
            for (Method m : rw.getClass().getMethods()) {
                if (!m.getName().equals("handle") || m.getDeclaringClass().isInterface()) continue;
                if (!VERIFIED_REGISTRY_REWRITERS.contains(m.getDeclaringClass().getName())) {
                    return step + ": registry rewriter " + m.getDeclaringClass().getName() + " not verified";
                }
            }
            for (String name : List.of("toAdd", "registryEntryHandlers", "toRemove")) {
                Object v = rule(base, rw, name);
                boolean touches;
                if (v instanceof Map<?, ?> m) touches = m.containsKey("enchantment") || m.containsKey("minecraft:enchantment");
                else if (v instanceof Collection<?> c) touches = c.contains("enchantment") || c.contains("minecraft:enchantment");
                else touches = true;                       // unknown shape: not the verified rewriter
                if (touches) return step + ": Via " + name + " changes the enchantment registry";
            }
        }
        return null;
    }

    private static Class<?> rewriterBase(Object rw) {
        for (Class<?> c = rw.getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals(REGISTRY_REWRITER)) return c;
        }
        return null;
    }

    private static Object rule(Class<?> base, Object rw, String name) throws ReflectiveOperationException {
        Field f = base.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(rw);
    }

    // ------------------------------------------------------------------ helpers

    static String normal(String id) {
        return id.indexOf(':') < 0 ? "minecraft:" + id : id;
    }

    static Method method(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        Method m = methodOrNull(c, name, args);
        if (m == null) throw new NoSuchMethodException(c.getName() + "." + name);
        return m;
    }

    static Method methodOrNull(Class<?> c, String name, Class<?>... args) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getMethod(name, args);
                try {
                    m.setAccessible(true);
                } catch (RuntimeException ignored) {
                    // public API
                }
                return m;
            } catch (NoSuchMethodException ignored) {
                // superclass
            }
        }
        return null;
    }

    static String describe(Throwable t) {
        Throwable c = t instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : t;
        return c.getClass().getSimpleName() + (c.getMessage() == null ? "" : ": " + c.getMessage());
    }
}
