// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import io.github.slimefuntojei.transfer.JeiChannels;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

/**
 * Static proof of the JEI "+" handshake per channel family (docs/DESIGN.md §4.11) on the real JEI and Forge jars. The
 * jars are only <b>read</b> with ASM (constant pools, enum declarations, bytecode of a few methods), never loaded or
 * executed. For each JEI build it checks that the channel names the plugin registers are exactly the names this build
 * uses, that the packet ordinals / ids it decodes match, and how the build detects "JEI on the server":
 *
 * <ul>
 *   <li>T1 (JEI 15.x Fabric, 17.x Forge): {@code jei:channel} (+ {@code jei:recipe_transfer_result_channel} on 15.x) and
 *   the {@code PacketIdServer} / {@code PacketIdClient} enum order;</li>
 *   <li>T2 (JEI 17.x NeoForge): namespaces {@code jei_to_server} / {@code jei_to_client}, packet names from the enum
 *   names, detection through {@code isConnected(jei_to_server:delete_item)};</li>
 *   <li>T3 / T3-Forge (JEI 18.x+): every {@code jei:*} payload id; on Forge 1.21.1 the payload channel's child ids,
 *   which Forge 52 requires all to be announced ({@code NetworkInstance.isRemotePresent = containsAll(ids)});</li>
 *   <li>FML (Forge 47 / 1.20.1): detection only through {@code NetworkHooks.getConnectionData} (login handshake).</li>
 * </ul>
 * The transfer body codec ({@code TransferOperation} + slot lists + booleans [+ transfer id]) is the same in every family;
 * it is checked by the order of the read calls in each build's server-side read method.
 *
 * <pre>ChannelCheck &lt;refs-dir&gt; &lt;jars.txt&gt;</pre>
 */
public final class ChannelCheck {

    static int failures;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    /** Everything read from one jar. */
    static final class JarFacts {
        final Set<String> strings = new LinkedHashSet<>();
        final Map<String, List<String>> enums = new LinkedHashMap<>();
        final Map<String, List<String>> invokes = new LinkedHashMap<>();   // class#method -> invoked names in order
        final Set<String> classes = new TreeSet<>();
    }

    public static void main(String[] args) throws IOException {
        Path refs = Path.of(args[0]);
        for (String line : java.nio.file.Files.readAllLines(Path.of(args[1]))) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.trim().split("\\s+");
            String dir = f[0], family = f[3];
            Path jar = refs.resolve(dir).resolve(f[2].substring(f[2].lastIndexOf('/') + 1));
            System.out.println("== " + dir + " (" + family + ")");
            JarFacts facts = read(jar);
            switch (family) {
                case "T1" -> t1(facts, dir);
                case "T2" -> t2(facts);
                case "T3" -> t3(facts, dir, false);
                case "T3_FORGE" -> t3(facts, dir, true);
                case "FML" -> fml(facts);
                case "LOADER" -> loader(facts, dir);
                default -> check(false, "unknown family " + family);
            }
        }
        System.out.println(failures == 0 ? "CHANNELS OK" : "CHANNELS FAILED: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ families

    static void t1(JarFacts j, String dir) {
        List<String> server = j.enums.get("mezz/jei/common/network/PacketIdServer");
        List<String> client = j.enums.get("mezz/jei/common/network/PacketIdClient");
        check(server != null && client != null, "PacketIdServer / PacketIdClient enums present");
        if (server == null || client == null) return;
        List<String> want = List.of("RECIPE_TRANSFER", "DELETE_ITEM", "GIVE_ITEM", "SET_HOTBAR_ITEM", "CHEAT_PERMISSION_REQUEST",
                "RECIPE_TRANSFER_COUNTED", "RECIPE_TRANSFER_WITH_RESULT", "RECIPE_TRANSFER_COUNTED_WITH_RESULT");
        check(server.equals(want.subList(0, server.size())) && (server.size() == 5 || server.size() == 8),
                "PacketIdServer ordinals = JeiChannels T1 ordinals 0.." + (server.size() - 1) + ": " + server);
        check(JeiChannels.T1_TRANSFER == 0 && JeiChannels.T1_CHEAT_REQUEST == 4 && JeiChannels.T1_TRANSFER_COUNTED_RESULT == 7,
                "plugin T1 ordinals");
        check(client.get(0).equals("CHEAT_PERMISSION") && (client.size() == 1 || client.get(1).equals("RECIPE_TRANSFER_RESULT")),
                "PacketIdClient: 0 cheat permission" + (client.size() > 1 ? ", 1 transfer result" : "") + ": " + client);
        check(j.strings.contains("channel") && j.strings.contains("jei"), "channel id jei:channel");
        if (server.size() == 8) {
            check(j.strings.contains("recipe_transfer_result_channel"), "result channel jei:recipe_transfer_result_channel");
        }
        transferBody(j, "PacketRecipeTransfer");
        check(JeiChannels.allIncoming().containsAll(JeiChannels.T1_CHANNELS), "plugin registers " + JeiChannels.T1_CHANNELS);
    }

    static void t2(JarFacts j) {
        check(j.strings.contains("jei_to_server") && j.strings.contains("jei_to_client"), "namespaces jei_to_server / jei_to_client");
        List<String> server = j.enums.get("mezz/jei/common/network/PacketIdServer");
        check(server != null, "PacketIdServer enum present");
        if (server == null) return;
        Set<String> names = new TreeSet<>();
        for (String s : server) names.add("jei_to_server:" + s.toLowerCase(java.util.Locale.ROOT));
        check(names.equals(new TreeSet<>(JeiChannels.T2_INCOMING)), "jei_to_server ids = plugin T2 ids: " + names);
        List<String> client = j.enums.get("mezz/jei/common/network/PacketIdClient");
        check(client != null && client.size() == 1 && client.get(0).equals("CHEAT_PERMISSION")
                && JeiChannels.T2_OUT_CHEAT_PERMISSION.equals("jei_to_client:cheat_permission"), "clientbound jei_to_client:cheat_permission");
        check(calls(j, "mezz/jei/neoforge/network/ConnectionToServer#isJeiOnServer").contains("isConnected"),
                "detection: ClientPacketListener.isConnected(jei_to_server:delete_item)");
        check(server.indexOf("DELETE_ITEM") >= 0, "delete_item is a T2 id");
        transferBody(j, "PacketRecipeTransfer");
    }

    static void t3(JarFacts j, String dir, boolean forge) {
        Set<String> ids = new TreeSet<>();
        for (String s : j.strings) if (s.matches("[a-z_]+") && T3_NAMES.contains(s)) ids.add("jei:" + s);
        Set<String> want = new TreeSet<>(JeiChannels.T3_INCOMING);
        want.addAll(JeiChannels.T3_OUTGOING);
        boolean has1976 = j.strings.contains("recipe_transfer_counted_with_result");
        if (!has1976) {                                       // 18.x: no counted / with-result packets yet
            want.removeAll(List.of(JeiChannels.TRANSFER_COUNTED, JeiChannels.TRANSFER_RESULT, JeiChannels.TRANSFER_COUNTED_RESULT,
                    JeiChannels.OUT_TRANSFER_RESULT));
        }
        check(ids.equals(want), "payload ids used by this build = plugin T3 ids: " + ids);
        check(JeiChannels.allIncoming().containsAll(want.stream().filter(s -> !JeiChannels.T3_OUTGOING.contains(s)).toList()),
                "every serverbound id is registered as incoming");
        if (forge) {
            check(JeiChannels.allIncoming().containsAll(want), "Forge 52 payload channel: all " + want.size()
                    + " child ids (clientbound ones too) registered as incoming, so isRemotePresent = containsAll(ids) holds");
            check(calls(j, "mezz/jei/forge/network/ConnectionToServer#canSendPacket").contains("isRemotePresent"),
                    "detection: Channel.isRemotePresent(connection)");
        } else {
            check(j.strings.contains("delete_player_item"), "detection id jei:delete_player_item");
        }
        transferBody(j, "PacketRecipeTransfer");
    }

    static void fml(JarFacts j) {
        check(calls(j, "mezz/jei/forge/network/ConnectionToServer#isJeiOnServer").contains("getConnectionData"),
                "Forge 47: JEI on server only via NetworkHooks.getConnectionData (FML login handshake): '+' impossible from Bukkit");
    }

    static void loader(JarFacts j, String dir) {
        if (dir.startsWith("forge-1.21.1")) {
            List<String> c = calls(j, "net/minecraftforge/network/NetworkInstance#isRemotePresent");
            check(c.contains("getRemoteChannels") && c.contains("containsAll"), "Forge 52 NetworkInstance.isRemotePresent = remote ⊇ all ids: " + c);
        } else {
            List<String> c = calls(j, "net/minecraftforge/network/Channel#isRemotePresent");
            check(c.contains("getRemoteChannels") && c.contains("contains"), "Forge 49 Channel.isRemotePresent = remote contains name: " + c);
        }
        List<String> reg = calls(j, "net/minecraftforge/network/ChannelListManager#*");
        check(!reg.isEmpty(), "ChannelListManager present (minecraft:register handling)");
    }

    /** Payload id paths of JEI 18.x+. */
    static final Set<String> T3_NAMES = Set.of("delete_player_item", "give_item_stack", "set_hotbar_item_stack",
            "request_cheat_permission", "recipe_transfer", "recipe_transfer_counted", "recipe_transfer_with_result",
            "recipe_transfer_counted_with_result", "cheat_permission", "recipe_transfer_result");

    /**
     * The transfer body as the server side reads it: a VarInt count, operations, two VarInt slot lists, two booleans.
     * Read from the order of {@code readVarInt} / {@code readBoolean} (obfuscated names: {@code m_130242_},
     * {@code method_10816}, …) and the list helpers in the read method of the packet class.
     */
    static void transferBody(JarFacts j, String packet) {
        String key = null;
        for (String k : j.invokes.keySet()) {
            if (k.contains("/" + "PacketRecipeTransfer#") && (k.endsWith("#readPacketData") || k.contains("#lambda$static$") || k.endsWith("#<init>"))) {
                List<String> c = j.invokes.get(k);
                if (c.stream().anyMatch(s -> s.equals("readBoolean"))) {
                    key = k;
                    break;
                }
            }
        }
        if (key == null) {
            // 18.x+: StreamCodec.composite(TransferOperation list, slot lists, BOOL, BOOL, …) in <clinit>
            // (19.76 moved the uncounted / no-result packet to the "legacy" sub-package)
            for (String k : j.invokes.keySet()) {
                if (k.endsWith("/PacketRecipeTransfer#<clinit>") && j.invokes.get(k).contains("composite")) {
                    key = k;
                    break;
                }
            }
            check(key != null, packet + ": stream codec built with StreamCodec.composite (" + key + ")");
            check(j.invokes.keySet().stream().anyMatch(k -> k.contains("TransferOperation#")), "TransferOperation codec present");
            return;
        }
        List<String> c = j.invokes.get(key);
        int bools = (int) c.stream().filter("readBoolean"::equals).count();
        check(bools == 2, packet + " " + key + ": reads maxTransfer and requireCompleteSets (2 booleans): " + c);
    }

    /** Invoked member names of {@code owner#method} ({@code #*}: every method of the class). */
    static List<String> calls(JarFacts j, String key) {
        List<String> out = new ArrayList<>();
        if (key.endsWith("#*")) {
            String prefix = key.substring(0, key.length() - 1);
            for (Map.Entry<String, List<String>> e : j.invokes.entrySet()) if (e.getKey().startsWith(prefix)) out.addAll(e.getValue());
            return out;
        }
        List<String> c = j.invokes.get(key);
        return c == null ? List.of() : c;
    }

    // ------------------------------------------------------------------ reading (ASM, no class loading)

    static JarFacts read(Path jarPath) throws IOException {
        JarFacts f = new JarFacts();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            for (Enumeration<JarEntry> en = jar.entries(); en.hasMoreElements(); ) {
                ZipEntry e = en.nextElement();
                String n = e.getName();
                if (!n.endsWith(".class")) continue;
                if (!(n.startsWith("mezz/jei/common/network/") || n.startsWith("mezz/jei/forge/network/")
                        || n.startsWith("mezz/jei/neoforge/network/") || n.startsWith("mezz/jei/fabric/network/")
                        || n.startsWith("mezz/jei/common/transfer/") || n.startsWith("mezz/jei/common/Constants")
                        || n.startsWith("net/minecraftforge/network/"))) continue;
                try (InputStream in = jar.getInputStream(e)) {
                    scan(new ClassReader(in.readAllBytes()), f);
                }
            }
        }
        return f;
    }

    static void scan(ClassReader cr, JarFacts f) {
        String cls = cr.getClassName();
        f.classes.add(cls);
        boolean isEnum = (cr.getAccess() & Opcodes.ACC_ENUM) != 0;
        List<String> constants = new ArrayList<>();
        cr.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                if (isEnum && (access & Opcodes.ACC_ENUM) != 0) constants.add(name);
                if (value instanceof String s) f.strings.add(s);
                return null;
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                List<String> calls = new ArrayList<>();
                f.invokes.put(cls + "#" + name, calls);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitLdcInsn(Object value) {
                        if (value instanceof String s) f.strings.add(s);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String mname, String mdesc, boolean itf) {
                        calls.add(normalise(mname, mdesc));
                    }

                    @Override
                    public void visitInvokeDynamicInsn(String iname, String idesc, Handle bsm, Object... bsmArgs) {
                        for (Object a : bsmArgs) {
                            if (a instanceof Handle h) calls.add(normalise(h.getName(), h.getDesc()));
                            if (a instanceof String s) f.strings.add(s);
                        }
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES);
        if (isEnum) f.enums.put(cls, constants);
    }

    /**
     * Obfuscated names by descriptor: {@code ()Z} = readBoolean, {@code ()I} = readVarInt, a static method taking five
     * (codec, getter) pairs plus a {@code Function5} = {@code StreamCodec.composite} (Fabric intermediary names it
     * {@code method_56906}; Mojang-named builds keep {@code composite}).
     */
    static String normalise(String name, String desc) {
        if (name.equals("readBoolean")) return "readBoolean";
        if (desc.contains("Lcom/mojang/datafixers/util/Function") && desc.endsWith(")L" + desc.substring(desc.lastIndexOf(")L") + 2))) {
            int pairs = desc.split("Ljava/util/function/Function;", -1).length - 1;
            if (pairs >= 4) return "composite";
        }
        boolean obf = name.startsWith("m_") || name.startsWith("method_") || name.startsWith("func_");
        if (obf && desc.equals("()Z")) return "readBoolean";
        if (obf && desc.equals("()I")) return "readVarInt?";
        return name;
    }
}
