// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness.rei;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mojang names → runtime names. Identity for the unobfuscated 26.x jars; for 1.21.x jars it reads the official ProGuard
 * mapping file Mojang publishes next to the server jar ({@code server.txt}), so the harness calls the real, obfuscated
 * codecs of that version by their Mojang names. Lookups never guess: a missing name throws.
 */
final class Names {

    private record M(String name, List<String> params, String obf) {
    }

    private final ClassLoader loader;
    private final boolean identity;
    private final Map<String, String> classes = new HashMap<>();          // named binary name -> obf binary name
    private final Map<String, String> reverse = new HashMap<>();
    private final Map<String, Map<String, String>> fields = new HashMap<>();
    private final Map<String, List<M>> methods = new HashMap<>();

    private Names(ClassLoader loader, boolean identity) {
        this.loader = loader;
        this.identity = identity;
    }

    static Names identity(ClassLoader loader) {
        return new Names(loader, true);
    }

    static Names proguard(ClassLoader loader, Path mapping) throws IOException {
        Names n = new Names(loader, false);
        String cls = null;
        for (String line : Files.readAllLines(mapping)) {
            if (line.startsWith("#") || line.isBlank()) continue;
            if (!line.startsWith(" ")) {
                int arrow = line.indexOf(" -> ");
                cls = line.substring(0, arrow);
                String obf = line.substring(arrow + 4, line.length() - 1);
                n.classes.put(cls, obf);
                n.reverse.put(obf, cls);
                continue;
            }
            String t = line.trim();
            if (t.startsWith("#") || cls == null) continue;
            int arrow = t.indexOf(" -> ");
            if (arrow < 0) continue;
            String left = t.substring(0, arrow), obf = t.substring(arrow + 4);
            int paren = left.indexOf('(');
            if (paren < 0) {
                String name = left.substring(left.lastIndexOf(' ') + 1);
                n.fields.computeIfAbsent(cls, k -> new HashMap<>()).put(name, obf);
            } else {
                String head = left.substring(0, paren);
                head = head.replaceFirst("^\\d+:\\d+:", "");
                String name = head.substring(head.lastIndexOf(' ') + 1);
                String ps = left.substring(paren + 1, left.indexOf(')'));
                List<String> params = ps.isEmpty() ? List.of() : List.of(ps.split(","));
                n.methods.computeIfAbsent(cls, k -> new ArrayList<>()).add(new M(name, params, obf));
            }
        }
        return n;
    }

    /** Runtime binary name of the Mojang-named class or array type {@code named}. */
    String runtime(String named) {
        if (named.endsWith("[]")) return named;                // only used for comparisons below
        if (identity) return named;
        return classes.getOrDefault(named, named);
    }

    Class<?> cls(String named) throws ClassNotFoundException {
        return Class.forName(runtime(named), true, loader);
    }

    /** Mojang name of a runtime class (for messages). */
    String named(Class<?> c) {
        return identity ? c.getName() : reverse.getOrDefault(c.getName(), c.getName());
    }

    Object staticField(String cls, String name) throws ReflectiveOperationException {
        Class<?> c = cls(cls);
        Field f = c.getField(identity ? name : obfField(cls, name));
        return f.get(null);
    }

    private String obfField(String cls, String name) throws NoSuchFieldException {
        Map<String, String> m = fields.get(cls);
        String o = m == null ? null : m.get(name);
        if (o == null) throw new NoSuchFieldException(cls + "." + name);
        return o;
    }

    /** Method {@code name(params)} declared (by Mojang name) in {@code cls}; parameter types are Mojang names. */
    Method method(String cls, String name, String... params) throws ReflectiveOperationException {
        Class<?> c = cls(cls);
        String obf = name;
        if (!identity) {
            obf = null;
            for (M m : methods.getOrDefault(cls, List.of())) {
                if (m.name.equals(name) && m.params.equals(List.of(params))) {
                    obf = m.obf;
                    break;
                }
            }
            if (obf == null) throw new NoSuchMethodException(cls + "." + name + List.of(params));
        }
        for (Method m : c.getDeclaredMethods()) {
            if (!m.getName().equals(obf) || m.getParameterCount() != params.length) continue;
            boolean ok = true;
            for (int i = 0; i < params.length && ok; i++) ok = typeName(m.getParameterTypes()[i]).equals(runtimeType(params[i]));
            if (ok) {
                m.setAccessible(true);
                return m;
            }
        }
        throw new NoSuchMethodException(cls + "." + name + List.of(params) + " (runtime " + c.getName() + "." + obf + ")");
    }

    /** Runtime name of the method {@code name(params)} of {@code cls} (for proxies implementing that interface). */
    String methodName(String cls, String name, String... params) throws ReflectiveOperationException {
        return method(cls, name, params).getName();
    }

    Constructor<?> ctor(String cls, String... params) throws ReflectiveOperationException {
        Class<?> c = cls(cls);
        for (Constructor<?> k : c.getDeclaredConstructors()) {
            if (k.getParameterCount() != params.length) continue;
            boolean ok = true;
            for (int i = 0; i < params.length && ok; i++) ok = typeName(k.getParameterTypes()[i]).equals(runtimeType(params[i]));
            if (ok) {
                k.setAccessible(true);
                return k;
            }
        }
        throw new NoSuchMethodException(cls + ".<init>" + List.of(params));
    }

    private String runtimeType(String named) {
        if (named.endsWith("[]")) return runtimeType(named.substring(0, named.length() - 2)) + "[]";
        return runtime(named);
    }

    private static String typeName(Class<?> c) {
        return c.isArray() ? typeName(c.getComponentType()) + "[]" : c.getName();
    }
}
