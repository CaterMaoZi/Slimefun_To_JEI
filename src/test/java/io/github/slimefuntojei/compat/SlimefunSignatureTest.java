// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.compat;

import io.github.slimefuntojei.source.slimefun.Layout;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Static compatibility check against real Slimefun jars (read with ASM, never loaded or executed): for every jar under
 * {@code -PcompatDir}, the layout picked from its main class (plugin.yml) must have every class and every method the
 * reflective bridge requires ({@link #REQUIRED}: by name; {@link #EXACT}: the members the bridge looks up with exact
 * parameter types, by descriptor), including the service classes reached through the main class's static getters
 * (registry, permissions, item data, localization; their class is taken from the getter's return type), and
 * {@code AContainer} / {@code MultiBlockMachine} must extend the layout's {@code SlimefunItem}. Skipped when
 * {@code -PcompatDir} is not set. A new member the bridge needs belongs in one of the two tables.
 */
class SlimefunSignatureTest {

    /** Required methods per role: name alternatives (any one must exist, public, with any descriptor). */
    static final Map<String, List<List<String>>> REQUIRED = Map.ofEntries(
            Map.entry("main", List.of(List.of("getRegistry"), List.of("getPermissionsService"), List.of("getItemDataService"),
                    List.of("getLocalization"))),
            Map.entry("item", List.of(List.of("getId", "getID"), List.of("getById", "getByID"), List.of("getByItem"), List.of("getRecipe"),
                    List.of("getRecipeType"), List.of("getRecipeOutput"), List.of("getItem"), List.of("getItemName"),
                    List.of("isHidden"), List.of("isDisabled"), List.of("hasResearch"), List.of("getResearch"), List.of("getAddon"))),
            Map.entry("recipeType", List.of(List.of("getKey"), List.of("getMachine"))),
            Map.entry("research", List.of(List.of("isEnabled"), List.of("getKey"))),
            Map.entry("profile", List.of(List.of("find"), List.of("request"), List.of("hasUnlocked"), List.of("getResearches"))),
            Map.entry("recipeDisplayItem", List.of(List.of("getDisplayRecipes"))),
            Map.entry("multiBlockMachine", List.of(List.of("getRecipes"))),
            Map.entry("aContainer", List.of(List.of("getMachineRecipes"))),
            Map.entry("machineRecipe", List.of(List.of("getInput"), List.of("getOutput"))),
            Map.entry("registry", List.of(List.of("getEnabledSlimefunItems"), List.of("getAllSlimefunItems"))),
            Map.entry("permissions", List.of(List.of("hasPermission"))),
            Map.entry("itemData", List.of(List.of("getItemData"))),
            Map.entry("localization", List.of(List.of("getDefaultLanguage"))));

    /**
     * Members looked up with exact parameter types ({@code exact(...)}, {@code twoArg(...)}, {@code firstWith(...)}):
     * name alternatives and the parameter part of the descriptor; {@code ITEM} / {@code RESEARCH} stand for the
     * layout's classes (or, for {@code twoArg}, a superclass of them).
     */
    static final Map<String, List<List<String>>> EXACT = Map.of(
            "item", List.of(List.of("getByItem", "(Lorg/bukkit/inventory/ItemStack;)"),
                    List.of("getById", "(Ljava/lang/String;)", "getByID", "(Ljava/lang/String;)")),
            "profile", List.of(List.of("find", "(Lorg/bukkit/OfflinePlayer;)"), List.of("request", "(Lorg/bukkit/OfflinePlayer;)"),
                    List.of("hasUnlocked", "(RESEARCH)")),
            "permissions", List.of(List.of("hasPermission", "(Lorg/bukkit/permissions/Permissible;ITEM)")),
            "itemData", List.of(List.of("getItemData", "(Lorg/bukkit/inventory/ItemStack;)")));

    /** Service roles reached through a static getter of the main class: role → getter. */
    static final Map<String, String> SERVICES = Map.of("registry", "getRegistry", "permissions", "getPermissionsService",
            "itemData", "getItemDataService", "localization", "getLocalization");

    /** {@code methods}: public method names; {@code descriptors}: name → every public descriptor. */
    record ClassInfo(String name, String superName, Set<String> methods, Map<String, List<String>> descriptors) {
    }

    @TestFactory
    Stream<DynamicTest> everyReferenceJar() throws IOException {
        String dir = System.getProperty("slimefuntojei.compatDir", "");
        Assumptions.assumeTrue(!dir.isBlank(), "-PcompatDir not set");
        List<Path> jars;
        try (Stream<Path> s = Files.walk(Path.of(dir), 2)) {
            jars = s.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                    .filter(p -> p.getFileName().toString().toLowerCase().contains("slimefun")).sorted().toList();
        }
        Assumptions.assumeFalse(jars.isEmpty(), "no Slimefun jars in " + dir);
        return jars.stream().map(j -> DynamicTest.dynamicTest(j.getFileName().toString(), () -> check(j)));
    }

    static void check(Path jar) throws IOException {
        try (JarFile jf = new JarFile(jar.toFile())) {
            String main = mainClass(jf);
            Layout layout = Layout.byMainClass(main);
            if (layout == null) fail("unknown main class " + main);
            Map<String, ClassInfo> cache = new HashMap<>();
            Map<String, String> roles = Map.of("main", layout.main(), "item", layout.item(), "recipeType", layout.recipeType(),
                    "research", layout.research(), "profile", layout.profile(), "recipeDisplayItem", layout.recipeDisplayItem(),
                    "multiBlockMachine", layout.multiBlockMachine(), "aContainer", Layout.ACONTAINER, "machineRecipe", Layout.MACHINE_RECIPE);
            List<String> problems = new ArrayList<>();
            Map<String, String> all = new HashMap<>(roles);
            for (Map.Entry<String, String> svc : SERVICES.entrySet()) {
                String type = returnType(jf, layout.main(), svc.getValue(), cache);
                if (type == null) problems.add(layout.main() + "." + svc.getValue() + "() has no class return type in the jar");
                else all.put(svc.getKey(), type);
            }
            for (Map.Entry<String, String> e : all.entrySet()) {
                Set<String> methods = allMethods(jf, e.getValue(), cache);
                if (methods == null) {
                    problems.add("missing class " + e.getValue());
                    continue;
                }
                for (List<String> alt : REQUIRED.getOrDefault(e.getKey(), List.of())) {
                    if (alt.stream().noneMatch(methods::contains)) problems.add(e.getValue() + " lacks " + alt);
                }
                for (List<String> alt : EXACT.getOrDefault(e.getKey(), List.of())) {
                    boolean found = false;
                    for (int i = 0; i + 1 < alt.size() && !found; i += 2) {
                        found = hasDescriptor(jf, e.getValue(), alt.get(i), alt.get(i + 1), layout, cache);
                    }
                    if (!found) problems.add(e.getValue() + " lacks " + alt + " with those parameter types");
                }
            }
            for (String sub : List.of(Layout.ACONTAINER, layout.multiBlockMachine())) {
                if (!extendsClass(jf, sub, layout.item(), cache)) problems.add(sub + " does not extend " + layout.item());
            }
            assertTrue(problems.isEmpty(), jar.getFileName() + " (" + layout.name() + "): " + problems);
        }
    }

    static String mainClass(JarFile jf) throws IOException {
        JarEntry e = jf.getJarEntry("plugin.yml");
        if (e == null) fail("no plugin.yml");
        try (InputStream in = jf.getInputStream(e)) {
            for (String line : new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\n")) {
                if (line.startsWith("main:")) return line.substring(5).trim().replace("'", "").replace("\"", "");
            }
        }
        fail("no main in plugin.yml");
        return null;
    }

    /** Class name returned by the public method {@code name()} of {@code cls} (or a superclass), if it is a class. */
    static String returnType(JarFile jf, String cls, String name, Map<String, ClassInfo> cache) throws IOException {
        for (String c = cls; c != null; ) {
            ClassInfo ci = read(jf, c, cache);
            if (ci == null) return null;
            for (String d : ci.descriptors().getOrDefault(name, List.of())) {
                if (d.startsWith("()L")) return d.substring(3, d.length() - 1).replace('/', '.');
            }
            c = ci.superName();
        }
        return null;
    }

    /**
     * True when {@code cls} (or a superclass in the jar) has a public {@code name} whose parameters are {@code params};
     * {@code ITEM} / {@code RESEARCH} in {@code params} match the layout's class or one of its superclasses.
     */
    static boolean hasDescriptor(JarFile jf, String cls, String name, String params, Layout layout, Map<String, ClassInfo> cache)
            throws IOException {
        List<String> wanted = new ArrayList<>();
        wanted.add(params);
        for (String[] role : new String[][]{{"ITEM", layout.item()}, {"RESEARCH", layout.research()}}) {
            if (!params.contains(role[0])) continue;
            List<String> next = new ArrayList<>();
            for (String w : wanted) {
                for (String s = role[1]; s != null; ) {
                    next.add(w.replace(role[0], "L" + s.replace('.', '/') + ";"));
                    ClassInfo ci = read(jf, s, cache);
                    s = ci == null ? null : ci.superName();
                }
            }
            wanted = next;
        }
        for (String c = cls; c != null; ) {
            ClassInfo ci = read(jf, c, cache);
            if (ci == null) return false;
            for (String d : ci.descriptors().getOrDefault(name, List.of())) {
                for (String w : wanted) if (d.startsWith(w)) return true;
            }
            c = ci.superName();
        }
        return false;
    }

    static ClassInfo read(JarFile jf, String name, Map<String, ClassInfo> cache) throws IOException {
        if (cache.containsKey(name)) return cache.get(name);
        JarEntry e = jf.getJarEntry(name.replace('.', '/') + ".class");
        if (e == null) {
            cache.put(name, null);
            return null;
        }
        Set<String> methods = new HashSet<>();
        Map<String, List<String>> descriptors = new HashMap<>();
        String[] sup = new String[1];
        try (InputStream in = jf.getInputStream(e)) {
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String n, String signature, String superName, String[] interfaces) {
                    sup[0] = superName == null ? null : superName.replace('/', '.');
                }

                @Override
                public MethodVisitor visitMethod(int access, String n, String descriptor, String signature, String[] exceptions) {
                    if ((access & Opcodes.ACC_PUBLIC) != 0) {
                        methods.add(n);
                        descriptors.computeIfAbsent(n, k -> new ArrayList<>()).add(descriptor);
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE);
        }
        ClassInfo ci = new ClassInfo(name, sup[0], methods, descriptors);
        cache.put(name, ci);
        return ci;
    }

    /** Public methods of {@code name} and its superclasses inside the jar; null when the class is missing. */
    static Set<String> allMethods(JarFile jf, String name, Map<String, ClassInfo> cache) throws IOException {
        ClassInfo ci = read(jf, name, cache);
        if (ci == null) return null;
        Set<String> out = new HashSet<>(ci.methods());
        for (String s = ci.superName(); s != null; ) {
            ClassInfo up = read(jf, s, cache);
            if (up == null) break;
            out.addAll(up.methods());
            s = up.superName();
        }
        return out;
    }

    static boolean extendsClass(JarFile jf, String sub, String sup, Map<String, ClassInfo> cache) throws IOException {
        for (String s = sub; s != null; ) {
            if (s.equals(sup)) return true;
            ClassInfo ci = read(jf, s, cache);
            if (ci == null) return false;
            s = ci.superName();
        }
        return false;
    }
}
