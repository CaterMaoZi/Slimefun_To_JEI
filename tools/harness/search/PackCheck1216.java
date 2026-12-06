// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package harness;

import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.search.MarkerKeys;
import io.github.slimefuntojei.search.SearchIndexPack;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackCompatibility;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.validation.DirectoryValidator;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Offline proof of the search-index data pack on the official server classes of 1.21.6 (data pack format 80): the plugin's
 * {@link SearchIndexPack} writes the pack for representative Slimefun names (plus hostile names), a second write changes nothing,
 * the server's own {@code FolderRepositorySource} finds it as a compatible world pack, the server's own
 * {@code RegistryDataLoader} loads every marker (a JSON the loader rejects would stop the server from starting), every
 * marker applies to no item, and the registry order puts every marker after all vanilla enchantments (vanilla network
 * ids unchanged). Passing formats may be listed under {@code datapack-formats} in {@code compat/verified.yml}.
 *
 * <pre>PackCheck1216 &lt;server.jar&gt; &lt;work-dir&gt;</pre>
 */
public final class PackCheck1216 {
    static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
    static int failures;

    static void check(boolean ok, String what) {
        OUT.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        try {
            run(Path.of(args[0]), Path.of(args[1]));
        } catch (Throwable t) {
            t.printStackTrace(OUT);
            failures++;
        }
        OUT.println(failures == 0 ? "PACK OK format " + SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA)
                : "PACK FAILED " + failures);
        System.exit(failures == 0 ? 0 : 1);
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
        return ((java.util.stream.Stream<PackResources>) r).toList();
    }

    static void run(Path jar, Path out) throws Exception {
        int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA);
        List<SearchIndexPack.Entry> entries = new ArrayList<>();
        entries.add(new SearchIndexPack.Entry("sf:ENHANCED_CRAFTING_TABLE", Text.legacy("&e增强型工作台")));
        entries.add(new SearchIndexPack.Entry("sf:MAGIC_LUMP_3", Text.legacy("&d魔法结晶 III")));
        entries.add(new SearchIndexPack.Entry("sf:QUOTES", Text.legacy("&a\"Quoted\" \\ back\\slash")));
        entries.add(new SearchIndexPack.Entry("sf:EMOJI", Text.legacy("&x&f&f&0&0&a&a彩虹 ✨ &bRainbow")));
        entries.add(new SearchIndexPack.Entry("sf:lower_case", Text.legacy("lower case id")));
        OUT.println(entries.size() + " entries: " + entries.stream().map(SearchIndexPack.Entry::mark).toList());
        SearchIndexPack.Pack pack = SearchIndexPack.files(entries, format, "SlimeFunToJEI search index (harness)", "readme");
        check(pack.entries() == entries.size() && pack.skipped().isEmpty(), pack.entries() + " markers, none skipped " + pack.skipped());
        Path datapacks = out.resolve("world").resolve("datapacks");
        Path dir = datapacks.resolve(SearchIndexPack.PACK_DIR);
        if (Files.exists(dir)) {
            try (Stream<Path> s = Files.walk(dir)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        SearchIndexPack.Written w = SearchIndexPack.write(dir, pack.files());
        check(w.changed() && w.written() == pack.files().size(), "pack written: " + w);
        check(!SearchIndexPack.write(dir, pack.files()).changed(), "second start: unchanged, nothing written");

        List<Pack> found = new ArrayList<>();
        new FolderRepositorySource(datapacks, PackType.SERVER_DATA, PackSource.WORLD, new DirectoryValidator(p -> true)).loadPacks(found::add);
        check(found.size() == 1 && found.get(0).getId().equals("file/" + SearchIndexPack.PACK_DIR), "FolderRepositorySource finds "
                + found.stream().map(Pack::getId).toList());
        Pack p = found.get(0);
        check(p.getCompatibility() == PackCompatibility.COMPATIBLE, "pack compatibility " + p.getCompatibility());
        check(p.getPackSource() == PackSource.WORLD && PackSource.WORLD.shouldAddAutomatically(), "world pack: enabled automatically at the next start");

        Map<String, Enchantment> loaded = new LinkedHashMap<>();
        List<HolderLookup.RegistryLookup<?>> ctx = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(r -> ctx.add((HolderLookup.RegistryLookup<?>) r));
        RegistryDataLoader.RegistryData<?> data = registryData();
        List<PackResources> opened = openPack(p);
        Registry<Enchantment> reg;
        try (MultiPackResourceManager rm = new MultiPackResourceManager(PackType.SERVER_DATA, opened)) {
            var access = RegistryDataLoader.load(rm, ctx, List.of(data));
            reg = access.lookupOrThrow(Registries.ENCHANTMENT);
            check(reg.size() == entries.size(), "server registry loader: " + reg.size() + " marker enchantments, no loading error");
            for (int i = 0; i < reg.size(); i++) {
                Enchantment e = reg.byId(i);
                loaded.put(reg.getKey(e).toString(), e);
            }
        }
        for (SearchIndexPack.Entry e : entries) {
            String key = MarkerKeys.enchantmentKey(e.mark());
            Enchantment ench = loaded.get(key);
            check(ench != null && ench.description().getString().equals(e.name().plain()),
                    key + ": description = item name \"" + (ench == null ? null : ench.description().getString()) + "\"");
        }
        for (Map.Entry<String, Enchantment> le : loaded.entrySet()) {
            Enchantment ench = le.getValue();
            check(ench.getMaxLevel() == 1 && ench.getWeight() == 1 && ench.getSupportedItems().size() == 0
                    && ench.definition().slots().isEmpty() && ench.effects().isEmpty() && ench.exclusiveSet().size() == 0,
                    le.getKey() + ": level 1, weight 1, no items, slots, effects, exclusive set");
            boolean any = false;
            for (var item : List.of(Items.DIAMOND_SWORD, Items.BOOK, Items.ENCHANTED_BOOK, Items.FISHING_ROD, Items.PAPER)) {
                ItemStack st = new ItemStack(item);
                any |= ench.canEnchant(st) || ench.isSupportedItem(st) || ench.isPrimaryItem(st);
            }
            check(!any, le.getKey() + " applies to no item");
        }
        FileToIdConverter lister = FileToIdConverter.registry(Registries.ENCHANTMENT);
        TreeMap<ResourceLocation, String> files = new TreeMap<>();
        int vanilla = 0;
        try (JarFile jf = new JarFile(jar.toFile())) {
            for (Enumeration<JarEntry> en = jf.entries(); en.hasMoreElements(); ) {
                String n = en.nextElement().getName();
                if (n.startsWith("data/minecraft/enchantment/") && n.endsWith(".json")) {
                    ResourceLocation file = ResourceLocation.fromNamespaceAndPath("minecraft", n.substring("data/minecraft/".length()));
                    files.put(file, lister.fileToId(file).toString());
                    vanilla++;
                }
            }
        }
        for (String key : loaded.keySet()) files.put(lister.idToFile(ResourceLocation.parse(key)), key);
        List<String> order = new ArrayList<>(files.values());
        check(vanilla > 40 && order.subList(0, vanilla).stream().noneMatch(MarkerKeys::isMarker)
                && order.subList(vanilla, order.size()).stream().allMatch(MarkerKeys::isMarker),
                "markers come after all " + vanilla + " vanilla enchantments (vanilla network ids unchanged)");
    }

}
