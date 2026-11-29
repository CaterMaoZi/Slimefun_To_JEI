// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import com.viaversion.viaversion.api.Via;
import com.viaversion.viaversion.api.ViaManager;
import com.viaversion.viaversion.api.data.MappingData;
import com.viaversion.viaversion.api.data.MappingDataLoader;
import com.viaversion.viaversion.api.platform.ViaPlatform;
import io.github.slimefuntojei.ids.MapIdTable;
import io.github.slimefuntojei.ids.via.ViaIds;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline check of one ViaVersion / ViaBackwards protocol step: loads the step's own {@code MappingData} from the Via
 * jars (no server, no player), runs the plugin's {@link ViaIds#compose} over the server-side registry dump and compares
 * every mapped item / data component with the client-side registry dump by name. Passing steps may be listed under
 * {@code via-steps} in {@code compat/verified.yml} as {@code "<server protocol>><client protocol>"}.
 *
 * <pre>ViaStepCheck &lt;mapping-data&gt; &lt;server-registry.tsv&gt; &lt;client-registry.tsv&gt; &lt;server proto&gt; &lt;client proto&gt;</pre>
 * {@code mapping-data}: a ViaVersion {@code MappingData} class with a public no-arg constructor (newer client),
 * {@code forward:<protocol class>} for a ViaVersion protocol's {@code MAPPINGS} field (newer client), or
 * {@code backwards:<from>:<to>:<forward protocol class>} for ViaBackwards (older client), e.g.
 * {@code backwards:26.3:26.2:com.viaversion.viaversion.protocols.v26_2to26_3.Protocol26_2To26_3}. Registry dumps come
 * from {@code client/run.sh} ({@code registry.tsv}) of each version.
 */
public final class ViaStepCheck {

    public static void main(String[] args) throws Exception {
        Map<String, Map<String, Integer>> server = read(Path.of(args[1])), client = read(Path.of(args[2]));
        int from = Integer.parseInt(args[3]), to = Integer.parseInt(args[4]);
        initVia();
        MappingData data;
        if (args[0].startsWith("backwards:")) {
            String[] p = args[0].split(":", 4);
            initBackwards();
            MappingDataLoader.loadGlobalIdentifiers();
            Class<?> forward = Class.forName(p[3]);
            MappingData fwd = (MappingData) forward.getField("MAPPINGS").get(null);
            fwd.load();                                       // backwards item mappings wrap the forward ones
            FORWARD.put(forward, fwd);
            data = (MappingData) com.viaversion.viabackwards.api.data.BackwardsMappingData.class
                    .getConstructor(String.class, String.class, Class.class).newInstance(p[1], p[2], forward);
        } else if (args[0].startsWith("forward:")) {
            MappingDataLoader.loadGlobalIdentifiers();
            data = (MappingData) Class.forName(args[0].substring(8)).getField("MAPPINGS").get(null);
        } else {
            MappingDataLoader.loadGlobalIdentifiers();
            data = (MappingData) Class.forName(args[0]).getConstructor().newInstance();
        }
        data.load();
        MapIdTable nat = new MapIdTable(from, server.get("item"), server.get("component"), "server");
        MapIdTable t = ViaIds.compose(nat, to, List.of(data), "Via " + from + ">" + to);
        int same = 0, wrong = 0, dropped = 0, lost = 0;
        for (Map.Entry<String, Integer> e : server.get("item").entrySet()) {
            int mapped = t.item(e.getKey());
            Integer byName = client.get("item").get(e.getKey());
            if (mapped < 0) {
                dropped++;
                if (byName != null) {
                    lost++;
                    System.out.println("  item dropped although the client has it: " + e.getKey());
                }
            } else if (byName != null && byName == mapped) same++;
            else {
                wrong++;
                if (wrong <= 10) System.out.println("  WRONG item " + e.getKey() + " -> " + mapped + " (client " + byName + ")");
            }
        }
        int cSame = 0, cWrong = 0;
        for (Map.Entry<String, Integer> e : server.get("component").entrySet()) {
            int mapped = t.component(e.getKey());
            Integer byName = client.get("component").get(e.getKey());
            if (mapped < 0) continue;
            if (byName != null && byName == mapped) cSame++;
            else {
                cWrong++;
                System.out.println("  WRONG component " + e.getKey() + " -> " + mapped + " (client " + byName + ")");
            }
        }
        System.out.println(t.source() + ": items " + same + " same name, " + wrong + " wrong, " + dropped + " dropped; components "
                + cSame + " same name, " + cWrong + " wrong");
        boolean ok = wrong == 0 && cWrong == 0 && lost == 0 && same > 0 && t.component("minecraft:custom_name") >= 0;
        System.out.println(ok ? "VIA STEP OK " + from + ">" + to : "VIA STEP FAILED " + from + ">" + to);
        System.exit(ok ? 0 : 1);
    }

    static Map<String, Map<String, Integer>> read(Path tsv) throws Exception {
        Map<String, Map<String, Integer>> out = new HashMap<>();
        out.put("item", new HashMap<>());
        out.put("component", new HashMap<>());
        for (String line : Files.readAllLines(tsv)) {
            String[] p = line.split("\t");
            if (p.length == 3) out.get(p[0]).put(p[2], Integer.parseInt(p[1]));
        }
        return out;
    }

    static void initBackwards() throws Exception {
        java.io.File dir = Files.createTempDirectory("viastep-vb").toFile();
        java.util.logging.Logger log = java.util.logging.Logger.getLogger("ViaStepCheck");
        Class<?> platformCls = Class.forName("com.viaversion.viabackwards.api.ViaBackwardsPlatform");
        Object platform = Proxy.newProxyInstance(ViaStepCheck.class.getClassLoader(), new Class<?>[]{platformCls},
                (proxy, m, a) -> switch (m.getName()) {
                    case "getLogger" -> log;
                    case "getDataFolder" -> dir;
                    case "hashCode" -> 3;
                    case "equals" -> proxy == a[0];
                    case "toString" -> "vb-platform";
                    default -> m.getReturnType() == boolean.class ? false : null;
                });
        Class<?> cfgCls = Class.forName("com.viaversion.viabackwards.api.ViaBackwardsConfig");
        Object cfg = Proxy.newProxyInstance(ViaStepCheck.class.getClassLoader(), new Class<?>[]{cfgCls},
                (proxy, m, a) -> m.getReturnType() == boolean.class ? false : null);
        Class.forName("com.viaversion.viabackwards.ViaBackwards").getMethod("init", platformCls, cfgCls).invoke(null, platform, cfg);
    }

    /** Forward protocol class → its loaded mapping data (what {@code getProtocolManager().getProtocol(c)} answers). */
    static final Map<Class<?>, MappingData> FORWARD = new HashMap<>();

    /**
     * Minimal ViaManager / ViaPlatform / ProtocolManager stand-ins: mapping loading only needs a logger, a data folder and
     * (for ViaBackwards) the forward protocol's mapping data.
     */
    static void initVia() throws Exception {
        java.io.File dir = Files.createTempDirectory("viastep").toFile();
        java.util.logging.Logger log = java.util.logging.Logger.getLogger("ViaStepCheck");
        Object platform = Proxy.newProxyInstance(ViaStepCheck.class.getClassLoader(), new Class<?>[]{ViaPlatform.class},
                (proxy, m, a) -> switch (m.getName()) {
                    case "getLogger" -> log;
                    case "getDataFolder" -> dir;
                    case "hashCode" -> 1;
                    case "equals" -> proxy == a[0];
                    case "toString" -> "platform";
                    default -> m.getReturnType() == boolean.class ? false : null;
                });
        ClassLoader cl = ViaStepCheck.class.getClassLoader();
        Class<?> pmCls = Class.forName("com.viaversion.viaversion.api.protocol.ProtocolManager");
        Class<?> protocolCls = Class.forName("com.viaversion.viaversion.api.protocol.Protocol");
        Object pm = Proxy.newProxyInstance(cl, new Class<?>[]{pmCls}, (proxy, m, a) -> switch (m.getName()) {
            case "getProtocol" -> {
                MappingData md = a != null && a.length == 1 && a[0] instanceof Class<?> c ? FORWARD.get(c) : null;
                yield md == null ? null : Proxy.newProxyInstance(cl, new Class<?>[]{protocolCls}, (p2, m2, a2) -> switch (m2.getName()) {
                    case "getMappingData" -> md;
                    case "hashCode" -> 5;
                    case "equals" -> p2 == a2[0];
                    case "toString" -> "protocol-stub";
                    default -> m2.getReturnType() == boolean.class ? false : null;
                });
            }
            case "hashCode" -> 4;
            case "equals" -> proxy == a[0];
            case "toString" -> "protocol-manager";
            default -> m.getReturnType() == boolean.class ? false : null;
        });
        Object manager = Proxy.newProxyInstance(ViaStepCheck.class.getClassLoader(), new Class<?>[]{ViaManager.class},
                (proxy, m, a) -> switch (m.getName()) {
                    case "getPlatform" -> platform;
                    case "getProtocolManager" -> pm;
                    case "hashCode" -> 2;
                    case "equals" -> proxy == a[0];
                    case "toString" -> "manager";
                    default -> m.getReturnType() == boolean.class ? false : null;
                });
        Via.init((ViaManager) manager);
    }
}
