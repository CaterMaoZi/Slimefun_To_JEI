// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.MethodRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

/**
 * Remaps an official (obfuscated) Mojang server jar to Mojang names with Mojang's own published server mappings
 * (ProGuard format), so the harness can load the 1.21.x classes the same way as the unobfuscated 26.x jars. Only class,
 * field, method and record-component names change; code, constants and resources are copied unchanged. Member lookups
 * follow the class hierarchy of the jar (a reference through a subclass finds the declaring class's mapping), and the
 * interface method name of every {@code LambdaMetafactory} call site is remapped through the functional interface.
 *
 * <pre>Remap &lt;obfuscated-server.jar&gt; &lt;server-mappings.txt&gt; &lt;out.jar&gt;</pre>
 */
public final class Remap {

    private static final Pattern CLASS = Pattern.compile("^(\\S+) -> (\\S+):$");
    private static final Pattern METHOD = Pattern.compile("^(?:\\d+:\\d+:)?(\\S+) (\\S+)\\((.*)\\)(?::\\d+:\\d+)? -> (\\S+)$");
    private static final Pattern FIELD = Pattern.compile("^(\\S+) (\\S+) -> (\\S+)$");

    final Map<String, String> classes = new HashMap<>();        // obf internal -> named internal
    final Map<String, String> namedToObf = new HashMap<>();
    final Map<String, String> methods = new HashMap<>();        // obfOwner.obfName obfDesc -> named
    final Map<String, String> fields = new HashMap<>();         // obfOwner.obfName:obfDesc -> named
    final Map<String, String[]> supers = new HashMap<>();       // obf internal -> super + interfaces
    private final Map<String, String> methodCache = new HashMap<>(), fieldCache = new HashMap<>();

    public static void main(String[] args) throws IOException {
        Remap r = new Remap();
        r.readMappings(Path.of(args[1]));
        int n = r.remapJar(Path.of(args[0]), Path.of(args[2]));
        System.out.println("remapped " + n + " classes (" + r.classes.size() + " mapped classes, " + r.methods.size()
                + " methods, " + r.fields.size() + " fields) -> " + args[2]);
    }

    void readMappings(Path file) throws IOException {
        List<String> lines = Files.readAllLines(file);
        for (String l : lines) {
            if (l.startsWith("#") || l.startsWith(" ") || l.isBlank()) continue;
            Matcher m = CLASS.matcher(l);
            if (!m.matches()) throw new IOException("bad class line: " + l);
            String named = m.group(1).replace('.', '/'), obf = m.group(2).replace('.', '/');
            classes.put(obf, named);
            namedToObf.put(named, obf);
        }
        String owner = null;
        for (String l : lines) {
            if (l.isBlank() || l.startsWith("#")) continue;
            if (!l.startsWith(" ")) {
                Matcher m = CLASS.matcher(l);
                m.matches();
                owner = m.group(2).replace('.', '/');
                continue;
            }
            String t = l.trim();
            if (t.startsWith("#")) continue;
            Matcher mm = METHOD.matcher(t);
            if (mm.matches()) {
                String name = mm.group(2), obf = mm.group(4);
                if (name.startsWith("<")) continue;
                StringBuilder d = new StringBuilder("(");
                if (!mm.group(3).isEmpty()) for (String a : mm.group(3).split(",")) d.append(desc(a));
                d.append(')').append(desc(mm.group(1)));
                methods.put(owner + "." + obf + d, name);
                continue;
            }
            Matcher fm = FIELD.matcher(t);
            if (fm.matches()) {
                fields.put(owner + "." + fm.group(3) + ":" + desc(fm.group(1)), fm.group(2));
                continue;
            }
            throw new IOException("bad member line: " + l);
        }
    }

    /** Named Java type ({@code int[]}, {@code net.minecraft.Foo}) to an obfuscated descriptor. */
    private String desc(String type) {
        int dims = 0;
        while (type.endsWith("[]")) {
            dims++;
            type = type.substring(0, type.length() - 2);
        }
        String base = switch (type) {
            case "boolean" -> "Z";
            case "byte" -> "B";
            case "char" -> "C";
            case "short" -> "S";
            case "int" -> "I";
            case "long" -> "J";
            case "float" -> "F";
            case "double" -> "D";
            case "void" -> "V";
            default -> {
                String internal = type.replace('.', '/');
                yield "L" + namedToObf.getOrDefault(internal, internal) + ";";
            }
        };
        return "[".repeat(dims) + base;
    }

    String mapClass(String obf) {
        String n = classes.get(obf);
        if (n != null) return n;
        int i = obf.lastIndexOf('$');
        if (i > 0) {                                           // unlisted inner class of a mapped class
            String outer = mapClass(obf.substring(0, i));
            if (!outer.equals(obf.substring(0, i))) return outer + obf.substring(i);
        }
        return obf;
    }

    String mapMethod(String owner, String name, String desc) {
        if (name.startsWith("<")) return name;
        String key = owner + "." + name + desc;
        String c = methodCache.get(key);
        if (c != null) return c;
        String found = findMethod(owner, name, desc, new java.util.HashSet<>());
        String out = found == null ? name : found;
        methodCache.put(key, out);
        return out;
    }

    private String findMethod(String owner, String name, String desc, java.util.Set<String> seen) {
        if (owner == null || !seen.add(owner)) return null;
        String n = methods.get(owner + "." + name + desc);
        if (n != null) return n;
        String[] s = supers.get(owner);
        if (s == null) return null;
        for (String p : s) {
            String f = findMethod(p, name, desc, seen);
            if (f != null) return f;
        }
        return null;
    }

    String mapField(String owner, String name, String desc) {
        String key = owner + "." + name + ":" + desc;
        String c = fieldCache.get(key);
        if (c != null) return c;
        String found = findField(owner, name, desc, new java.util.HashSet<>());
        String out = found == null ? name : found;
        fieldCache.put(key, out);
        return out;
    }

    private String findField(String owner, String name, String desc, java.util.Set<String> seen) {
        if (owner == null || !seen.add(owner)) return null;
        String n = fields.get(owner + "." + name + ":" + desc);
        if (n != null) return n;
        String[] s = supers.get(owner);
        if (s == null) return null;
        for (String p : s) {
            String f = findField(p, name, desc, seen);
            if (f != null) return f;
        }
        return null;
    }

    final Remapper remapper = new Remapper() {
        @Override
        public String map(String internalName) {
            return mapClass(internalName);
        }

        @Override
        public String mapMethodName(String owner, String name, String descriptor) {
            return mapMethod(owner, name, descriptor);
        }

        @Override
        public String mapFieldName(String owner, String name, String descriptor) {
            return mapField(owner, name, descriptor);
        }

        @Override
        public String mapRecordComponentName(String owner, String name, String descriptor) {
            return mapField(owner, name, descriptor);
        }
    };

    int remapJar(Path in, Path out) throws IOException {
        Map<String, byte[]> classFiles = new LinkedHashMap<>();
        Map<String, byte[]> resources = new LinkedHashMap<>();
        try (JarFile jar = new JarFile(in.toFile())) {
            for (Enumeration<JarEntry> en = jar.entries(); en.hasMoreElements(); ) {
                JarEntry e = en.nextElement();
                if (e.isDirectory()) continue;
                String n = e.getName();
                if (n.startsWith("META-INF/") && (n.endsWith(".SF") || n.endsWith(".RSA") || n.endsWith(".DSA"))) continue;
                byte[] b;
                try (InputStream is = jar.getInputStream(e)) {
                    b = is.readAllBytes();
                }
                if (n.endsWith(".class")) classFiles.put(n, b);
                else resources.put(n, b);
            }
        }
        for (byte[] b : classFiles.values()) {
            ClassReader cr = new ClassReader(b);
            List<String> s = new ArrayList<>();
            if (cr.getSuperName() != null) s.add(cr.getSuperName());
            s.addAll(List.of(cr.getInterfaces()));
            supers.put(cr.getClassName(), s.toArray(String[]::new));
        }
        int n = 0;
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (OutputStream fo = Files.newOutputStream(out); JarOutputStream jo = new JarOutputStream(fo)) {
            for (byte[] b : classFiles.values()) {
                ClassReader cr = new ClassReader(b);
                ClassWriter cw = new ClassWriter(0);
                cr.accept(new LambdaAwareRemapper(cw), 0);
                jo.putNextEntry(new JarEntry(mapClass(cr.getClassName()) + ".class"));
                jo.write(cw.toByteArray());
                jo.closeEntry();
                n++;
            }
            for (Map.Entry<String, byte[]> e : resources.entrySet()) {
                jo.putNextEntry(new JarEntry(e.getKey()));
                jo.write(e.getValue());
                jo.closeEntry();
            }
        }
        return n;
    }

    /** {@link ClassRemapper} whose call sites also remap lambda interface method names and record component names. */
    final class LambdaAwareRemapper extends ClassRemapper {
        LambdaAwareRemapper(ClassVisitor cv) {
            super(Opcodes.ASM9, cv, Remap.this.remapper);
        }

        @Override
        protected MethodVisitor createMethodRemapper(MethodVisitor mv) {
            return new MethodRemapper(Opcodes.ASM9, mv, Remap.this.remapper) {
                @Override
                public void visitInvokeDynamicInsn(String name, String descriptor, Handle bsm, Object... args) {
                    String newName = name;
                    Object[] mapped = new Object[args.length];
                    for (int i = 0; i < args.length; i++) mapped[i] = remapper.mapValue(args[i]);
                    if (bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory") && args.length > 0 && args[0] instanceof Type sam) {
                        newName = mapMethod(Type.getReturnType(descriptor).getInternalName(), name, sam.getDescriptor());
                    } else if (bsm.getOwner().equals("java/lang/runtime/ObjectMethods") && args.length >= 2 && args[1] instanceof String names) {
                        List<String> out = new ArrayList<>();
                        for (int i = 2; i < args.length; i++) {
                            if (args[i] instanceof Handle h) out.add(mapField(h.getOwner(), h.getName(), h.getDesc()));
                        }
                        if (!names.isEmpty() && out.size() == names.split(";").length) mapped[1] = String.join(";", out);
                    }
                    if (mv != null) {
                        mv.visitInvokeDynamicInsn(newName, remapper.mapMethodDesc(descriptor), (Handle) remapper.mapValue(bsm), mapped);
                    }
                }
            };
        }
    }
}
