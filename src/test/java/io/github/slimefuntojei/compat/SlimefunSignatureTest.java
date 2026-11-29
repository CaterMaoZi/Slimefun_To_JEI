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
 * reflective bridge requires, and {@code AContainer} / {@code MultiBlockMachine} must extend the layout's
 * {@code SlimefunItem}. Skipped when {@code -PcompatDir} is not set.
 */
class SlimefunSignatureTest {

    /** Required methods per role: name alternatives (any one must exist, public, with any descriptor). */
    static final Map<String, List<List<String>>> REQUIRED = Map.of(
            "main", List.of(List.of("getRegistry"), List.of("getPermissionsService"), List.of("getItemDataService"),
                    List.of("getLocalization")),
            "item", List.of(List.of("getId", "getID"), List.of("getById", "getByID"), List.of("getByItem"), List.of("getRecipe"),
                    List.of("getRecipeType"), List.of("getRecipeOutput"), List.of("getItem"), List.of("getItemName"),
                    List.of("isHidden"), List.of("isDisabled"), List.of("hasResearch"), List.of("getResearch"), List.of("getAddon")),
            "recipeType", List.of(List.of("getKey"), List.of("getMachine")),
            "research", List.of(List.of("isEnabled"), List.of("getKey")),
            "profile", List.of(List.of("find"), List.of("request"), List.of("hasUnlocked"), List.of("getResearches")),
            "recipeDisplayItem", List.of(List.of("getDisplayRecipes")),
            "multiBlockMachine", List.of(List.of("getRecipes")),
            "aContainer", List.of(List.of("getMachineRecipes")),
            "machineRecipe", List.of(List.of("getInput"), List.of("getOutput")));

    record ClassInfo(String name, String superName, Set<String> methods) {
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
            for (Map.Entry<String, String> e : roles.entrySet()) {
                Set<String> methods = allMethods(jf, e.getValue(), cache);
                if (methods == null) {
                    problems.add("missing class " + e.getValue());
                    continue;
                }
                for (List<String> alt : REQUIRED.getOrDefault(e.getKey(), List.of())) {
                    if (alt.stream().noneMatch(methods::contains)) problems.add(e.getValue() + " lacks " + alt);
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

    static ClassInfo read(JarFile jf, String name, Map<String, ClassInfo> cache) throws IOException {
        if (cache.containsKey(name)) return cache.get(name);
        JarEntry e = jf.getJarEntry(name.replace('.', '/') + ".class");
        if (e == null) {
            cache.put(name, null);
            return null;
        }
        Set<String> methods = new HashSet<>();
        String[] sup = new String[1];
        try (InputStream in = jf.getInputStream(e)) {
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String n, String signature, String superName, String[] interfaces) {
                    sup[0] = superName == null ? null : superName.replace('/', '.');
                }

                @Override
                public MethodVisitor visitMethod(int access, String n, String descriptor, String signature, String[] exceptions) {
                    if ((access & Opcodes.ACC_PUBLIC) != 0) methods.add(n);
                    return null;
                }
            }, ClassReader.SKIP_CODE);
        }
        ClassInfo ci = new ClassInfo(name, sup[0], methods);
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
