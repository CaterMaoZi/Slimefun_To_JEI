// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.validation.DirectoryValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * The client's enchantment registry for decoding live payload dumps that use search markers (26.x): the marker
 * enchantments come from the server's own {@code <world>/datapacks/slimefuntojei_index} pack, loaded with the server's
 * pack repository and registry loader of this version; their network ids come from the enchantment order the client
 * received. That order is, in this preference: an explicit order file (one key per line, e.g. captured by a test
 * client), the {@code "enchantments"} list of the dump's JSON sidecar (written by {@code /slimefuntojei dump}), or the
 * registry loader's own order (vanilla enchantments of the jar, then the markers, by id) = the order of a client of
 * the server's own version. Vanilla enchantments are stand-ins with the right key: a recipe never refers to them.
 * Shared by {@code tools/harness/client} (Fabric) and {@code harness/neoforge} (26.x).
 */
public final class LiveRegistry {

    /** Registries to decode with, and how they were made. */
    public record Live(RegistryAccess access, Registry<Enchantment> enchantments, int markers, String orderSource) {
    }

    private LiveRegistry() {
    }

    /** {@code payload}: the dump being decoded (its {@code .json} sidecar may carry the order); {@code orderFile} may be null. */
    public static Live build(Path packDir, Path orderFile, Path payload, Path serverJar) throws Exception {
        Map<String, Enchantment> markers = loadPack(packDir);
        List<String> order;
        String source;
        if (orderFile != null) {
            order = Files.readAllLines(orderFile).stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
            source = "order file " + orderFile.getFileName();
        } else if (payload != null && sidecarOrder(payload) != null) {
            order = sidecarOrder(payload);
            source = "dump sidecar";
        } else {
            TreeSet<String> keys = new TreeSet<>(vanillaKeys(serverJar));
            keys.addAll(markers.keySet());
            order = new ArrayList<>(keys);
            source = "registry loader order (vanilla + markers by id; a client of the server's own version)";
        }
        MappedRegistry<Enchantment> reg = new MappedRegistry<>(Registries.ENCHANTMENT, com.mojang.serialization.Lifecycle.stable());
        int mk = 0;
        for (String k : order) {
            Enchantment e = markers.get(k);
            if (e == null) {
                if (k.startsWith("slimefuntojei:")) {
                    throw new IllegalStateException("the client has marker " + k + " but the given pack does not; pass the pack the server ran with");
                }
                e = Enchantment.enchantment(Enchantment.definition(HolderSet.empty(), 1, 1, Enchantment.constantCost(1),
                        Enchantment.constantCost(1), 1)).build(Identifier.parse(k));
            } else {
                mk++;
            }
            reg.register(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(k)), e, RegistrationInfo.BUILT_IN);
        }
        reg.freeze();
        List<Registry<?>> all = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(all::add);
        all.add(reg);
        return new Live(new RegistryAccess.ImmutableRegistryAccess(all).freeze(), reg, mk, source);
    }

    /** The {@code "enchantments"} list of {@code <payload without .bin>.json}, or null. */
    static List<String> sidecarOrder(Path payload) throws IOException {
        String name = payload.getFileName().toString();
        Path json = payload.resolveSibling((name.endsWith(".bin") ? name.substring(0, name.length() - 4) : name) + ".json");
        if (!Files.isRegularFile(json)) return null;
        JsonObject o = JsonParser.parseString(Files.readString(json, StandardCharsets.UTF_8)).getAsJsonObject();
        if (!o.has("enchantments") || !o.get("enchantments").isJsonArray()) return null;
        List<String> out = new ArrayList<>();
        for (JsonElement e : o.getAsJsonArray("enchantments")) out.add(e.getAsString());
        return out.isEmpty() ? null : out;
    }

    /** Vanilla enchantment keys of the server jar ({@code data/minecraft/enchantment/*.json}). */
    static List<String> vanillaKeys(Path jar) throws IOException {
        List<String> out = new ArrayList<>();
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (Enumeration<JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
                String n = en.nextElement().getName();
                if (n.startsWith("data/minecraft/enchantment/") && n.endsWith(".json")) {
                    out.add("minecraft:" + n.substring("data/minecraft/enchantment/".length(), n.length() - 5));
                }
            }
        }
        return out;
    }

    /** Loads the marker pack folder with this version's pack repository and registry loader: key → enchantment. */
    public static Map<String, Enchantment> loadPack(Path packDir) throws Exception {
        Path tmp = Files.createTempDirectory("slimefuntojei-livepack");
        Path dp = tmp.resolve("datapacks");
        Files.createDirectories(dp);
        Files.createSymbolicLink(dp.resolve("slimefuntojei_index"), packDir.toAbsolutePath());
        List<Pack> found = new ArrayList<>();
        new FolderRepositorySource(dp, PackType.SERVER_DATA, PackSource.WORLD, new DirectoryValidator(p -> true)).loadPacks(found::add);
        if (found.size() != 1) throw new IllegalStateException("no data pack in " + packDir + " (expected the slimefuntojei_index folder)");
        List<HolderLookup.RegistryLookup<?>> ctx = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(r -> ctx.add((HolderLookup.RegistryLookup<?>) r));
        Map<String, Enchantment> out = new LinkedHashMap<>();
        try (MultiPackResourceManager rm = new MultiPackResourceManager(PackType.SERVER_DATA, openPack(found.get(0)))) {
            var access = RegistryDataLoader.load(rm, ctx, List.of(registryData()), Runnable::run).join();
            Registry<Enchantment> r = access.lookupOrThrow(Registries.ENCHANTMENT);
            for (int i = 0; i < r.size(); i++) {
                Enchantment e = r.byId(i);
                out.put(r.getKey(e).toString(), e);
            }
        } finally {
            Files.deleteIfExists(dp.resolve("slimefuntojei_index"));
            Files.deleteIfExists(dp);
            Files.deleteIfExists(tmp);
        }
        return out;
    }

    /** The enchantment entry of the loader's world registry list (field renamed in 26.3: WORLDGEN_ → WORLD_). */
    @SuppressWarnings("unchecked")
    static RegistryDataLoader.RegistryData<?> registryData() throws ReflectiveOperationException {
        java.lang.reflect.Field f;
        try {
            f = RegistryDataLoader.class.getField("WORLDGEN_REGISTRIES");
        } catch (NoSuchFieldException ex) {
            f = RegistryDataLoader.class.getField("WORLD_REGISTRIES");
        }
        return ((List<RegistryDataLoader.RegistryData<?>>) f.get(null)).stream()
                .filter(d -> d.key() == Registries.ENCHANTMENT).findFirst().orElseThrow();
    }

    /** {@code Pack.open()}: one {@code PackResources} (≤ 26.2) or a stream of them (26.3). */
    @SuppressWarnings("unchecked")
    static List<PackResources> openPack(Pack p) throws ReflectiveOperationException {
        Object r = Pack.class.getMethod("open").invoke(p);
        if (r instanceof PackResources one) return List.of(one);
        return ((Stream<PackResources>) r).toList();
    }
}
