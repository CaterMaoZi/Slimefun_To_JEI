// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection helpers for server internals (Mojang names at runtime on Paper 1.20.5+). Lookups walk superclasses and
 * interfaces, make members accessible and are cached; nothing here guesses: a missing member throws.
 */
public final class Nms {

    private static volatile ClassLoader serverLoader;
    private static final Map<String, Field> FIELDS = new ConcurrentHashMap<>();

    private Nms() {
    }

    /** Class loader of the server implementation ({@code Bukkit.getServer().getClass().getClassLoader()}). */
    public static ClassLoader serverLoader() {
        ClassLoader cl = serverLoader;
        if (cl == null) {
            cl = org.bukkit.Bukkit.getServer().getClass().getClassLoader();
            serverLoader = cl;
        }
        return cl;
    }

    /** For the offline harness and tests: use {@code cl} instead of the running server's loader. */
    public static void useLoader(ClassLoader cl) {
        serverLoader = cl;
    }

    public static Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, true, serverLoader());
    }

    /** First of {@code names} that exists, or null. */
    public static Class<?> firstClass(String... names) {
        for (String n : names) {
            try {
                return cls(n);
            } catch (ClassNotFoundException | LinkageError ignored) {
                // next
            }
        }
        return null;
    }

    public static boolean present(String name) {
        return firstClass(name) != null;
    }

    /** Public or declared method {@code name(args)} on {@code c} or a superclass / interface, accessible. */
    public static Method method(Class<?> c, String name, Class<?>... args) throws NoSuchMethodException {
        try {
            Method m = c.getMethod(name, args);
            trySetAccessible(m);
            return m;
        } catch (NoSuchMethodException ignored) {
            // declared below
        }
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod(name, args);
                trySetAccessible(m);
                return m;
            } catch (NoSuchMethodException ignored) {
                // superclass
            }
        }
        throw new NoSuchMethodException(c.getName() + "." + name);
    }

    /** Method or null. */
    public static Method methodOrNull(Class<?> c, String name, Class<?>... args) {
        try {
            return method(c, name, args);
        } catch (NoSuchMethodException | RuntimeException ex) {
            return null;
        }
    }

    /** First method named {@code name} with {@code params} parameters (any types), or null. */
    public static Method methodByArity(Class<?> c, String name, int params) {
        for (Method m : c.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == params) {
                trySetAccessible(m);
                return m;
            }
        }
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == params) {
                    trySetAccessible(m);
                    return m;
                }
            }
        }
        return null;
    }

    public static Object call(Object target, String name) throws ReflectiveOperationException {
        return method(target.getClass(), name).invoke(target);
    }

    public static Object callStatic(Class<?> c, String name) throws ReflectiveOperationException {
        return method(c, name).invoke(null);
    }

    /** Field {@code name} on the class of {@code o} or a superclass, accessible (cached). Null when absent. */
    public static Field field(Class<?> c, String name) {
        String key = c.getName() + "#" + name;
        Field cached = FIELDS.get(key);
        if (cached != null) return cached;
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                trySetAccessible(f);
                FIELDS.put(key, f);
                return f;
            } catch (NoSuchFieldException ignored) {
                // superclass
            }
        }
        return null;
    }

    public static Object get(Object o, String name) throws ReflectiveOperationException {
        Field f = field(o.getClass(), name);
        if (f == null) throw new NoSuchFieldException(o.getClass().getName() + "." + name);
        return f.get(o);
    }

    public static Object getOrNull(Object o, String name) {
        try {
            Field f = field(o.getClass(), name);
            return f == null ? null : f.get(o);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    public static Object staticField(Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getField(name);
        if (!Modifier.isStatic(f.getModifiers())) throw new NoSuchFieldException(name + " is not static");
        return f.get(null);
    }

    /** Public constructor whose parameter types are exactly {@code types}. */
    public static Constructor<?> ctor(Class<?> c, Class<?>... types) throws NoSuchMethodException {
        Constructor<?> k = c.getConstructor(types);
        trySetAccessible(k);
        return k;
    }

    /** First public constructor with {@code n} parameters, or null. */
    public static Constructor<?> ctorByArity(Class<?> c, int n) {
        for (Constructor<?> k : c.getConstructors()) if (k.getParameterCount() == n) return k;
        return null;
    }

    private static void trySetAccessible(java.lang.reflect.AccessibleObject o) {
        try {
            o.setAccessible(true);
        } catch (RuntimeException ignored) {
            // public members of exported packages work without it
        }
    }

    /** {@code MinecraftServer.getServer()}. */
    public static Object minecraftServer() throws ReflectiveOperationException {
        return cls("net.minecraft.server.MinecraftServer").getMethod("getServer").invoke(null);
    }

    /** {@code ((CraftPlayer) p).getHandle()}. */
    public static Object handle(org.bukkit.entity.Player p) throws ReflectiveOperationException {
        return p.getClass().getMethod("getHandle").invoke(p);
    }

    /** Short description of a throwable for one-line logs. */
    public static String describe(Throwable t) {
        Throwable c = t;
        while (c instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() != null) c = ite.getCause();
        String m = c.getMessage();
        return c.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }
}
