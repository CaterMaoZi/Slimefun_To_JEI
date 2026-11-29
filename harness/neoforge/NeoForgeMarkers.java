// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import io.github.slimefuntojei.encode.CompiledPayload;
import io.github.slimefuntojei.encode.Detail;
import io.github.slimefuntojei.encode.PayloadFormat;
import io.github.slimefuntojei.encode.SearchOptions;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.search.MarkerKeys;
import io.github.slimefuntojei.search.SearchIndexPack;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.validation.DirectoryValidator;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Search markers inside {@code neoforge:recipe_content} (26.x clients, data-driven enchantments with
 * {@code tooltip_display}): the plugin's {@link SearchIndexPack} writes the marker pack for the harness samples, the
 * server's own {@code FolderRepositorySource} + {@code RegistryDataLoader} load it into an enchantment registry (the
 * registry a client receives from such a server), the samples are encoded with marker results in that numbering and
 * decoded with NeoForge's {@code RecipeContentPayload.STREAM_CODEC} on registries that include it. Passing protocols
 * may stay listed under {@code search-markers} for the NeoForge target as well.
 *
 * <pre>NeoForgeMarkers &lt;work-dir&gt;</pre>
 */
public final class NeoForgeMarkers {

    public static void main(String[] args) throws Exception {
        NeoForgeDecode.boot();
        NeoForgeDecode.loadPayloadCodec();
        Path work = Path.of(args[0]);
        Registry<Enchantment> reg = loadMarkers(work);
        Map<String, Integer> markers = new HashMap<>();
        for (int i = 0; i < reg.size(); i++) markers.put(reg.getKey(reg.byId(i)).toString(), i);
        List<Registry<?>> all = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(all::add);
        all.add(reg);
        NeoForgeDecode.access = new RegistryAccess.ImmutableRegistryAccess(all).freeze();
        var ids = NeoForgeDecode.ids().withEnchantments(markers);
        RecipeSet set = new RecipeSet(NeoForgeDecode.samples(), Map.of(), List.of());
        for (int level = 0; level <= Detail.MAX_LEVEL; level++) {
            CompiledPayload c = PayloadFormat.NEOFORGE_RECIPE_CONTENT.compile(set, ids, Detail.of(level), SearchOptions.DEFAULT,
                    NeoForgeDecode.PH, false);
            Map<String, String> expected = new HashMap<>();
            for (CompiledPayload.Entry e : c.entries()) expected.put(e.id(), e.serializer());
            var open = NeoForgeDecode.decode(c.assemble(LockView.NONE), expected);
            var locked = NeoForgeDecode.decode(c.assemble(k -> true), expected);
            NeoForgeDecode.check(open.total == c.recipes() && locked.total == c.recipes() && c.markedResults() >= 4 && c.skipped() == 0,
                    "markers level " + level + ": " + c.recipes() + " recipes with " + c.markedResults() + " marker results decode (open + locked)");
            if (level == 0) {
                var book = open.byId.get("slimefuntojei:search/slimefuntojei/sf/magnet");
                boolean ok = book != null && "minecraft:enchanted_book".equals(book.resultItem) && "Magnet".equals(book.resultName)
                        && "minecraft:heavy_core".equals(book.resultModel);
                if (ok) {
                    var stored = book.result.get(DataComponents.STORED_ENCHANTMENTS);
                    var td = book.result.get(DataComponents.TOOLTIP_DISPLAY);
                    List<String> keys = new ArrayList<>();
                    if (stored != null) for (var h : stored.keySet()) keys.add(h.unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
                    ok = keys.equals(List.of(MarkerKeys.enchantmentKey("sf:MAGNET")))
                            && td != null && td.hiddenComponents().contains(DataComponents.STORED_ENCHANTMENTS);
                }
                NeoForgeDecode.check(ok, "marker result looks like the real item (name, model, hidden stored marker): " + book);
                var real = open.byId.get("slimefuntojei:sf/magnet");
                NeoForgeDecode.check(real != null && "minecraft:iron_ingot".equals(real.resultItem), "real-result recipe kept");
                var head = open.byId.get("slimefuntojei:search/slimefuntojei/sf/head_thing");
                NeoForgeDecode.check(head != null && head.resultCount == 2, "marker book holds a stack of 2 (max_stack_size): " + head);
                var lockedBook = locked.byId.get("slimefuntojei:search/slimefuntojei/sf/magnet");
                NeoForgeDecode.check(lockedBook != null && lockedBook.ingredientItems.stream().allMatch("minecraft:black_wool"::equals)
                        && lockedBook.resultLore.contains("Recipe locked"), "locked marker recipe: " + lockedBook);
            }
        }
        NeoForgeDecode.OUT.println(NeoForgeDecode.failures == 0 ? "MARKERS OK" : "MARKERS FAILED: " + NeoForgeDecode.failures);
        System.exit(NeoForgeDecode.failures == 0 ? 0 : 1);
    }

    /** Writes the marker pack for the samples and loads it with the server's own pack repository and registry loader. */
    static Registry<Enchantment> loadMarkers(Path work) throws Exception {
        int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA).major();
        List<SearchIndexPack.Entry> entries = SearchIndexPack.entries(NeoForgeDecode.samples());
        SearchIndexPack.Pack pack = SearchIndexPack.files(entries, format, "SlimeFunToJEI search index (harness)", "readme");
        Path datapacks = work.resolve("world").resolve("datapacks");
        Path dir = datapacks.resolve(SearchIndexPack.PACK_DIR);
        if (Files.exists(dir)) {
            try (Stream<Path> s = Files.walk(dir)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        SearchIndexPack.write(dir, pack.files());
        List<Pack> found = new ArrayList<>();
        new FolderRepositorySource(datapacks, PackType.SERVER_DATA, PackSource.WORLD, new DirectoryValidator(p -> true)).loadPacks(found::add);
        NeoForgeDecode.check(found.size() == 1, "marker pack found");
        List<HolderLookup.RegistryLookup<?>> ctx = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(r -> ctx.add((HolderLookup.RegistryLookup<?>) r));
        try (MultiPackResourceManager rm = new MultiPackResourceManager(PackType.SERVER_DATA, openPack(found.get(0)))) {
            var access = RegistryDataLoader.load(rm, ctx, List.of(registryData()), Runnable::run).join();
            Registry<Enchantment> reg = access.lookupOrThrow(Registries.ENCHANTMENT);
            NeoForgeDecode.check(reg.size() == entries.size(), "registry loader: " + reg.size() + " marker enchantments");
            NeoForgeDecode.OUT.println("marker pack format " + format + ": " + reg.size() + " markers loaded");
            return reg;
        }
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
