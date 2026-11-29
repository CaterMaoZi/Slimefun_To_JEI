// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.slimefuntojei.encode.CompiledPayload;
import io.github.slimefuntojei.encode.Detail;
import io.github.slimefuntojei.encode.PayloadFormat;
import io.github.slimefuntojei.encode.SearchOptions;
import io.github.slimefuntojei.ids.MapIdTable;
import io.github.slimefuntojei.model.Cooking;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Mark;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Profile;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeIds;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import io.github.slimefuntojei.model.Text;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.enchantment.Enchantment;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Offline decoder for {@code fabric:recipe_sync} on the 26.x wire layout (protocols 775–777). Runs on the official
 * Mojang server jar of the client version (same registries and codecs as the client) and decodes payloads exactly as
 * Fabric API's {@code ClientboundRecipeSyncPayload.Entry.read} does: serializer id, recipe ids, the
 * {@code fabric:components} custom ingredient branch ({@code VarInt -1}, type id, base ingredient, non-empty
 * component patch) with the vanilla codecs, every other recipe additionally through the vanilla serializer codec
 * over the same byte range, {@code display()} of every crafting recipe, payload fully consumed.
 *
 * <pre>
 *   gen &lt;server.jar&gt; &lt;outDir&gt;   encode all vanilla recipes of that jar + generic Slimefun-like samples with the
 *                                   plugin encoder (this version's numbering), decode every detail level, write dumps
 *   decode [--server &lt;server.jar&gt;] [--pack &lt;dir&gt;] [--order &lt;file&gt;] &lt;file&gt;...
 *                                   decode payload files (e.g. from /slimefuntojei dump fabric-jei 777); with --pack
 *                                   (the server's world/datapacks/slimefuntojei_index) the client enchantment registry
 *                                   includes the search markers ({@link LiveRegistry}: order from --order, the dump's
 *                                   JSON sidecar, or the server's own order) and every marker book's name is checked
 *   registry &lt;out.tsv&gt;             item / data component ids of this version (input for the Via check)
 * </pre>
 * Executes only Mojang's server classes and the plugin's pure encoder classes. Never part of the plugin jar.
 */
public final class FabricDecode {

    static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
    /** Registries the decoder resolves holders with (built-in; plus the enchantment registry for marker checks). */
    public static RegistryAccess access;
    public static int failures;

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        bindItemComponents();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        OUT.println("Minecraft " + SharedConstants.getCurrentVersion().name() + " protocol " + SharedConstants.getProtocolVersion()
                + ", items " + BuiltInRegistries.ITEM.size() + ", data components " + BuiltInRegistries.DATA_COMPONENT_TYPE.size());
        switch (args[0]) {
            case "gen" -> gen(Path.of(args[1]), Path.of(args[2]));
            case "decode" -> decodeFiles(Arrays.copyOfRange(args, 1, args.length));
            case "registry" -> registry(Path.of(args[1]));
            default -> throw new IllegalArgumentException(args[0]);
        }
        OUT.println(failures == 0 ? "HARNESS OK" : "HARNESS FAILED: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    /** {@code decode} mode: options, then payload files. */
    static void decodeFiles(String[] args) throws Exception {
        Path server = null, pack = null, order = null;
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--server" -> server = Path.of(args[++i]);
                case "--pack" -> pack = Path.of(args[++i]);
                case "--order" -> order = Path.of(args[++i]);
                default -> files.add(Path.of(args[i]));
            }
        }
        RegistryAccess builtIn = access;
        for (Path f : files) {
            byte[] b = Files.readAllBytes(f);
            OUT.println("== " + f + " (" + b.length + " bytes)");
            LiveRegistry.Live live = null;
            if (pack != null) {
                if (server == null) throw new IllegalArgumentException("--pack needs --server <server.jar>");
                live = LiveRegistry.build(pack, order, f, server);
                access = live.access();
                OUT.println("client enchantment registry: " + live.enchantments().size() + " entries, " + live.markers()
                        + " markers from the pack (" + live.orderSource() + ")");
            } else {
                access = builtIn;
            }
            Decoded d = decode(b);
            d.print(10);
            summary(d, live);
        }
        access = builtIn;
    }

    /** Live dump summary: what the payload carries, and (with markers) that every marker book shows its item's name. */
    static void summary(Decoded d, LiveRegistry.Live live) {
        int server = 0, sf = 0, sfm = 0, sfu = 0, search = 0, marked = 0, badNames = 0, locked = 0;
        List<String> bad = new ArrayList<>();
        for (DecodedRecipe r : d.byId.values()) {
            if (!r.id.startsWith("slimefuntojei:")) server++;
            else if (r.id.startsWith("slimefuntojei:search/")) search++;
            else if (r.id.startsWith("slimefuntojei:sfm/")) sfm++;
            else if (r.id.startsWith("slimefuntojei:sfu/")) sfu++;
            else sf++;
            if (!r.ingredientItems.isEmpty() && r.ingredientItems.stream().allMatch("minecraft:black_wool"::equals)) locked++;
            if (live != null && !r.resultStored.isEmpty()) {
                marked++;
                for (String k : r.resultStored) {
                    Enchantment e = live.enchantments().getValue(Identifier.parse(k));
                    String desc = e == null ? null : e.description().getString();
                    if (desc == null || !desc.equals(r.resultName)) {
                        badNames++;
                        if (bad.size() < 5) bad.add(k + ": enchantment \"" + desc + "\" vs result \"" + r.resultName + "\"");
                    }
                }
            }
        }
        OUT.println("summary: server " + server + ", slimefun " + sf + ", machine work " + sfm + ", not craftable " + sfu
                + ", search copies " + search + ", locked grids " + locked
                + (live == null ? "" : ", marker results " + marked + " (name mismatches " + badNames + ")"));
        for (String s : bad) OUT.println("  MISMATCH " + s);
        check(badNames == 0, "every marker book is named like its item");
    }

    /** Item default components need the data-driven registries (26.x); bound from the vanilla lookup built from code. */
    public static void bindItemComponents() throws Exception {
        Class<?> vr = Class.forName("net.minecraft.data.registries.VanillaRegistries");
        java.lang.reflect.Method m;
        try {
            m = vr.getMethod("createWorldLookup");
        } catch (NoSuchMethodException ex) {
            m = vr.getMethod("createLookup");
        }
        net.minecraft.core.HolderLookup.Provider p = (net.minecraft.core.HolderLookup.Provider) m.invoke(null);
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS.build(p).forEach(net.minecraft.core.component.DataComponentInitializers.PendingComponents::apply);
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            OUT.println("FAIL: " + what);
        }
    }

    // ------------------------------------------------------------------ ids of this version

    public static MapIdTable ids() {
        Map<String, Integer> items = new HashMap<>(), comps = new HashMap<>();
        for (int i = 0; i < BuiltInRegistries.ITEM.size(); i++) items.put(BuiltInRegistries.ITEM.getKey(BuiltInRegistries.ITEM.byId(i)).toString(), i);
        for (int i = 0; i < BuiltInRegistries.DATA_COMPONENT_TYPE.size(); i++) {
            comps.put(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(BuiltInRegistries.DATA_COMPONENT_TYPE.byId(i)).toString(), i);
        }
        return new MapIdTable(SharedConstants.getProtocolVersion(), items, comps, "harness registry");
    }

    static void registry(Path out) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < BuiltInRegistries.ITEM.size(); i++) {
            b.append("item\t").append(i).append('\t').append(BuiltInRegistries.ITEM.getKey(BuiltInRegistries.ITEM.byId(i))).append('\n');
        }
        for (int i = 0; i < BuiltInRegistries.DATA_COMPONENT_TYPE.size(); i++) {
            b.append("component\t").append(i).append('\t')
                    .append(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(BuiltInRegistries.DATA_COMPONENT_TYPE.byId(i))).append('\n');
        }
        Files.writeString(out, b.toString());
        OUT.println("wrote " + out);
    }

    // ------------------------------------------------------------------ generation

    public static final Placeholders PH = Placeholders.of(Text.legacy("&7Locked"), Text.legacy("&7Research it in the Slimefun Guide"),
            Text.legacy("&cRecipe locked"), Text.legacy("&7Not craftable"));

    static void gen(Path jar, Path outDir) throws Exception {
        Files.createDirectories(outDir);
        List<Recipe> recipes = new ArrayList<>(vanilla(jar));
        int vanillaCount = recipes.size();
        recipes.addAll(samples());
        OUT.println("model: " + vanillaCount + " vanilla recipes + " + (recipes.size() - vanillaCount) + " Slimefun-like samples");
        RecipeSet set = new RecipeSet(recipes, Map.of(), List.of());
        MapIdTable ids = ids();
        int proto = ids.protocol();
        for (int level = 0; level <= Detail.MAX_LEVEL; level++) {
            CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set, ids, Detail.of(level), SearchOptions.DEFAULT, PH, false);
            byte[] open = c.assemble(LockView.NONE);
            byte[] locked = c.assemble(k -> true);
            OUT.println("detail " + level + ": " + c.recipes() + " recipes " + c.counts() + ", skipped " + c.skipped()
                    + ", open " + open.length + " bytes, all locked " + locked.length + " bytes, worst " + c.worstCaseSize());
            for (String p : c.problems()) OUT.println("  skipped " + p);
            check(c.skipped() == 0, "nothing skipped at level " + level);
            check(c.worstCaseSize() >= Math.max(open.length, locked.length), "worst case bound at level " + level);
            Decoded dOpen = decode(open), dLocked = decode(locked);
            check(dOpen.total == c.recipes() && dLocked.total == c.recipes(), "decoded all recipes at level " + level);
            if (level == 0) {
                Files.write(outDir.resolve("fabric-jei-" + proto + "-open.bin"), open);
                Files.write(outDir.resolve("fabric-jei-" + proto + "-locked.bin"), locked);
                spotChecks(dOpen, dLocked);
                dOpen.print(12);
            }
            if (Detail.of(level).compactLock()) {
                DecodedRecipe m = dLocked.byId.get("slimefuntojei:sf/magnet");
                check(m != null && m.ingredientNames.equals(List.of("Locked")) && m.ingredientItems.size() == 9
                        && m.ingredientItems.stream().allMatch("minecraft:black_wool"::equals),
                        "compact Locked grid at level " + level + ": one named cell, nine black wool: " + m);
            }
        }
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set, ids, Detail.of(0), SearchOptions.DEFAULT, PH, false);
        Decoded mixed = decode(c.assemble(LockView.of(Set.of("sf:MAGNET"))));
        check(mixed.byId.get("slimefuntojei:sf/magnet").ingredientNames.stream().filter("Locked"::equals).count() == 9, "mixed: magnet locked");
        check(!mixed.byId.get("slimefuntojei:sf/electro_magnet").ingredientNames.contains("Locked"), "mixed: electro magnet open");
    }

    static void spotChecks(Decoded open, Decoded locked) {
        DecodedRecipe magnet = open.byId.get("slimefuntojei:sf/magnet");
        check(magnet != null, "magnet present");
        if (magnet == null) return;
        check(magnet.resultLore.size() >= 2 && magnet.resultLore.get(0).equals("Crafted in the Enhanced Crafting Table")
                && magnet.resultLore.get(1).equals("A magnet"), "machine line first, own lore after: " + magnet.resultLore);
        check("Magnet".equals(magnet.resultName) && magnet.resultGlint, "result name + glint: " + magnet);
        check(magnet.ingredientNames.contains("Copper Wire") && magnet.ingredientNames.contains("铁锭 ×2"), "named ingredients: " + magnet.ingredientNames);
        DecodedRecipe lockedMagnet = locked.byId.get("slimefuntojei:sf/magnet");
        check(lockedMagnet.ingredientNames.stream().filter("Locked"::equals).count() == 9, "9 Locked cells: " + lockedMagnet.ingredientNames);
        check(lockedMagnet.ingredientItems.stream().allMatch("minecraft:black_wool"::equals), "Locked cells are black wool");
        check("Magnet".equals(lockedMagnet.resultName), "locked recipe keeps the real result");
        DecodedRecipe head = open.byId.get("slimefuntojei:sf/head_thing");
        check(head != null && head.resultProfile && head.resultCount == 2, "head with textures, count 2: " + head);
        DecodedRecipe unsupported = open.byId.get("slimefuntojei:sfu/salt");
        check(unsupported != null && unsupported.ingredientNames.stream().filter("Not craftable"::equals).count() == 9
                && unsupported.ingredientItems.stream().allMatch("minecraft:barrier"::equals), "Not craftable grid: " + unsupported);
        DecodedRecipe hex = open.byId.get("slimefuntojei:sf/rainbow");
        check(hex != null && "彩虹 Rainbow ✨".equals(hex.resultName) && hex.resultStyle.contains("#FF00AA"), "hex colour structured name: " + hex);
        DecodedRecipe tr = open.byId.get("slimefuntojei:sfm/press/0");
        check(tr != null && tr.resultLore.get(0).equals("Processed in the Compressor") && tr.resultLore.get(1).equals("Also produces: Coal Dust ×2, Bucket"),
                "machine pair, translated by-product name (item.minecraft.bucket): " + tr);
        DecodedRecipe itemName = open.byId.get("slimefuntojei:sf/item_name");
        check(itemName != null && "Item Name".equals(itemName.resultName), "item_name component: " + itemName);
        DecodedRecipe milk = open.byId.get("slimefuntojei:sf/christmas_milk");
        check(milk != null && "minecraft:potion".equals(milk.resultItem) && milk.resultCount == 4,
                "potion ×4 result is a valid stack of 4 (max_stack_size): " + milk);
    }

    // ------------------------------------------------------------------ model: vanilla recipes of this jar

    public static List<Recipe> vanilla(Path jarPath) throws IOException {
        List<Recipe> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            Map<String, JsonObject> tags = new HashMap<>();
            Map<String, JsonObject> recipes = new TreeMap<>();
            for (Enumeration<JarEntry> en = jar.entries(); en.hasMoreElements(); ) {
                JarEntry e = en.nextElement();
                String n = e.getName();
                if (n.startsWith("data/minecraft/tags/item/") && n.endsWith(".json")) {
                    tags.put("minecraft:" + n.substring("data/minecraft/tags/item/".length(), n.length() - 5), read(jar, e));
                } else if (n.startsWith("data/minecraft/recipe/") && n.endsWith(".json")) {
                    recipes.put("minecraft:" + n.substring("data/minecraft/recipe/".length(), n.length() - 5), read(jar, e));
                }
            }
            int skipped = 0;
            for (Map.Entry<String, JsonObject> r : recipes.entrySet()) {
                Recipe m = vanillaRecipe(RecipeIds.unique(r.getKey(), used), r.getValue(), tags);
                if (m != null) out.add(m);
                else skipped++;
            }
            OUT.println("vanilla: " + recipes.size() + " recipe files, " + out.size() + " converted, " + skipped + " special/skipped");
        }
        return out;
    }

    static JsonObject read(JarFile jar, JarEntry e) throws IOException {
        try (InputStream in = jar.getInputStream(e)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    static Recipe vanillaRecipe(String id, JsonObject j, Map<String, JsonObject> tags) {
        String type = j.get("type").getAsString().replace("minecraft:", "");
        String group = j.has("group") ? j.get("group").getAsString() : "";
        String cat = j.has("category") ? j.get("category").getAsString() : "misc";
        int craftCat = switch (cat) {
            case "building" -> 0;
            case "redstone" -> 1;
            case "equipment" -> 2;
            default -> 3;
        };
        int cookCat = switch (cat) {
            case "food" -> 0;
            case "blocks" -> 1;
            default -> 2;
        };
        switch (type) {
            case "crafting_shaped" -> {
                JsonArray pattern = j.getAsJsonArray("pattern");
                JsonObject key = j.getAsJsonObject("key");
                int h = pattern.size(), w = 0;
                for (JsonElement row : pattern) w = Math.max(w, row.getAsString().length());
                List<Ingr> cells = new ArrayList<>();
                for (JsonElement row : pattern) {
                    String s = row.getAsString();
                    for (int x = 0; x < w; x++) {
                        char ch = x < s.length() ? s.charAt(x) : ' ';
                        cells.add(ch == ' ' ? null : ingredient(key.get(String.valueOf(ch)), tags));
                    }
                }
                return new Shaped(id, group, craftCat, w, h, cells, result(j.get("result")), null, null, Origin.SERVER);
            }
            case "crafting_shapeless" -> {
                List<Ingr> list = new ArrayList<>();
                for (JsonElement e : j.getAsJsonArray("ingredients")) list.add(ingredient(e, tags));
                return new Shapeless(id, group, craftCat, list, result(j.get("result")), null, null, false, Origin.SERVER);
            }
            case "crafting_transmute" -> {
                JsonObject ro = j.getAsJsonObject("result");
                Ingr input = ingredient(j.get("input"), tags);
                Display res = ro.has("id") ? result(ro) : Display.plain(((Items) input).items().get(0), 1);
                return new Shapeless(id, group, craftCat, List.of(input, ingredient(j.get("material"), tags)), res, null, null,
                        false, Origin.SERVER);
            }
            case "smelting", "blasting", "smoking", "campfire_cooking" -> {
                float xp = j.has("experience") ? j.get("experience").getAsFloat() : 0;
                int time = j.has("cookingtime") ? j.get("cookingtime").getAsInt() : 200;
                return new Cooking("minecraft:" + type, id, group, cookCat, ingredient(j.get("ingredient"), tags),
                        result(j.get("result")), xp, time, Origin.SERVER);
            }
            case "stonecutting" -> {
                return new Stonecut(id, ingredient(j.get("ingredient"), tags), result(j.get("result")), Origin.SERVER);
            }
            case "smithing_transform" -> {
                return new Smithing(id, j.has("template") ? ingredient(j.get("template"), tags) : null,
                        ingredient(j.get("base"), tags), j.has("addition") ? ingredient(j.get("addition"), tags) : null,
                        result(j.get("result")), Origin.SERVER);
            }
            default -> {
                return null;
            }
        }
    }

    static Display result(JsonElement e) {
        if (e.isJsonPrimitive()) return Display.plain(e.getAsString(), 1);
        JsonObject o = e.getAsJsonObject();
        return Display.plain(o.get("id").getAsString(), o.has("count") ? o.get("count").getAsInt() : 1);
    }

    static Ingr ingredient(JsonElement e, Map<String, JsonObject> tags) {
        Set<String> items = new LinkedHashSet<>();
        collect(e, tags, items);
        return new Items(new ArrayList<>(items));
    }

    static void collect(JsonElement e, Map<String, JsonObject> tags, Set<String> out) {
        if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) collect(x, tags, out);
            return;
        }
        String s = e.getAsString();
        if (s.startsWith("#")) {
            JsonObject t = tags.get(s.substring(1).contains(":") ? s.substring(1) : "minecraft:" + s.substring(1));
            if (t == null) throw new IllegalStateException("unknown tag " + s);
            for (JsonElement v : t.getAsJsonArray("values")) {
                String vs = v.isJsonObject() ? v.getAsJsonObject().get("id").getAsString() : v.getAsString();
                collect(new com.google.gson.JsonPrimitive(vs), tags, out);
            }
        } else {
            out.add(s.contains(":") ? s : "minecraft:" + s);
        }
    }

    // ------------------------------------------------------------------ generic Slimefun-like samples (as the collector builds them)

    static Display sf(String id, String item, String name, String model, String... lore) {
        List<Text> l = new ArrayList<>();
        for (String s : lore) l.add(Text.legacy(s));
        return new Display(item, 1, Text.legacy(name), false, l, false, model, null, new Mark("sf:" + id, model != null ? model : item, 0));
    }

    public static List<Recipe> samples() {
        List<Recipe> out = new ArrayList<>();
        Display wire = sf("COPPER_WIRE", "minecraft:string", "&6Copper Wire", null, "&7Conducts energy");
        Display iron2 = new Display("minecraft:iron_ingot", 2, Text.legacy("&f铁锭 ×2"), false, List.of(Text.legacy("&7Needs ×2")), false, null, null, null);
        Display magnet = sf("MAGNET", "minecraft:iron_ingot", "&cMagnet", "minecraft:heavy_core", "&7A magnet");
        magnet = new Display(magnet.item(), 1, magnet.name(), false, magnet.lore(), true, magnet.model(), null, magnet.mark());
        out.add(new Shaped("slimefuntojei:sf/magnet", "", Recipe.MISC, 3, 3, Arrays.asList(
                Named.of(wire), Items.of("minecraft:redstone"), null,
                null, Named.of(iron2), null,
                Items.of("minecraft:redstone", "minecraft:glowstone_dust"), null, Named.of(wire)),
                magnet, Text.legacy("&eCrafted in the Enhanced Crafting Table"), "sf:MAGNET", Origin.SLIMEFUN));
        out.add(new Shapeless("slimefuntojei:sf/electro_magnet", "", Recipe.MISC, List.of(Named.of(magnet), Named.of(wire)),
                sf("ELECTRO_MAGNET", "minecraft:iron_ingot", "&cElectro Magnet", null), Text.legacy("&eCrafted in the Magic Workbench"),
                "sf:ELECTRO_MAGNET", false, Origin.SLIMEFUN));
        Display head = new Display("minecraft:player_head", 2, Text.legacy("&bHead Thing"), false, List.of(), false, null,
                new Profile(UUID.nameUUIDFromBytes("x".getBytes()), "eyJ0ZXh0dXJlcyI6e319", null), new Mark("sf:HEAD_THING", "minecraft:player_head", 1));
        out.add(new Shapeless("slimefuntojei:sf/head_thing", "", Recipe.MISC, List.of(Items.of("minecraft:bone")), head,
                Text.legacy("&eProcessed in the Ore Crusher"), "sf:HEAD_THING", false, Origin.SLIMEFUN));
        out.add(PH.unsupportedRecipe("slimefuntojei:sfu/salt", sf("SALT", "minecraft:sugar", "&fSalt", null),
                Text.legacy("&7Obtained by: &eGEO Miner"), Origin.UNSUPPORTED));
        Text rainbow = new Text(List.of(new Seg("彩虹 ", null, "#FF00AA", (byte) 1, (byte) 0, Seg.UNSET, Seg.UNSET, Seg.UNSET),
                new Seg("Rainbow ✨", null, "aqua", Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET)));
        out.add(new Shaped("slimefuntojei:sf/rainbow", "", Recipe.MISC, 1, 1, List.of(Items.of("minecraft:diamond")),
                new Display("minecraft:diamond", 1, rainbow, false, List.of(new Text(List.of(new Seg(null, "item.minecraft.diamond",
                        null, Seg.UNSET, (byte) 0, Seg.UNSET, Seg.UNSET, Seg.UNSET)))), false, null, null, null),
                null, "sf:RAINBOW", Origin.SLIMEFUN));
        out.add(new Shapeless("slimefuntojei:sfm/press/0", "", Recipe.MISC, List.of(Named.of(new Display("minecraft:coal", 4,
                null, false, List.of(Text.legacy("&7Needs ×4")), false, null, null, null))),
                Display.plain("minecraft:diamond", 1).withLoreLine(new Text(List.of(   // as Lang.extraOutputs builds it
                        Seg.plain("Also produces: Coal Dust ×2, ", "gray", (byte) 0),
                        new Seg(null, "item.minecraft.bucket", "gray", Seg.UNSET, (byte) 0, Seg.UNSET, Seg.UNSET, Seg.UNSET)))),
                Text.legacy("&eProcessed in the Compressor"), "sf:COMPRESSOR", true, Origin.MACHINE));
        out.add(new Shapeless("slimefuntojei:sf/item_name", "", Recipe.MISC, List.of(Items.of("minecraft:stone")),
                new Display("minecraft:stone", 1, Text.legacy("&aItem Name"), true, List.of(), false, null, null, null),
                null, null, false, Origin.SLIMEFUN));
        // a result above its base item's stack size (Slimefun's Christmas milk: potion ×4; potions stack to 1)
        out.add(new Shapeless("slimefuntojei:sf/christmas_milk", "", Recipe.MISC, List.of(Items.of("minecraft:milk_bucket"),
                Items.of("minecraft:glass_bottle")), sf("CHRISTMAS_MILK", "minecraft:potion", "&6Glass of Milk", null).withCount(4)
                .withStackLimit(1), Text.legacy("&eCrafted in the Enhanced Crafting Table"), "sf:CHRISTMAS_MILK", false, Origin.SLIMEFUN));
        return out;
    }

    // ------------------------------------------------------------------ decoding (mirrors ClientboundRecipeSyncPayload.Entry.read)

    public static final class DecodedRecipe {
        public String id, serializer, resultItem, resultName, resultStyle = "", resultModel;
        public int resultCount;
        public boolean resultProfile, resultGlint, resultHidesStored;
        public List<String> resultStored = new ArrayList<>();
        public List<String> resultLore = new ArrayList<>(), ingredientNames = new ArrayList<>(), ingredientItems = new ArrayList<>();
        public int customIngredients;

        public String toString() {
            return id + " [" + serializer + "] -> " + resultCount + "x " + resultItem + (resultName != null ? " \"" + resultName + "\"" : "")
                    + (resultProfile ? " +profile" : "") + (resultGlint ? " +glint" : "")
                    + (resultModel != null ? " model=" + resultModel : "") + (resultStored.isEmpty() ? "" : " stored=" + resultStored)
                    + (resultLore.isEmpty() ? "" : " lore=" + resultLore) + " ingredients=" + ingredientItems
                    + (ingredientNames.isEmpty() ? "" : " names=" + ingredientNames);
        }
    }

    public static final class Decoded {
        public int total, custom;
        public Map<String, Integer> perSerializer = new LinkedHashMap<>();
        public Map<String, DecodedRecipe> byId = new LinkedHashMap<>();

        void print(int sample) {
            OUT.println("decoded " + total + " recipes " + perSerializer + ", custom ingredients " + custom);
            int n = 0;
            for (DecodedRecipe r : byId.values()) if (r.id.startsWith("slimefuntojei:") && n++ < sample) OUT.println("  " + r);
        }
    }

    public static Decoded decode(byte[] payload) {
        Decoded out = new Decoded();
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(payload), access);
        try {
            int entries = buf.readVarInt();
            Set<String> ids = new HashSet<>();
            for (int e = 0; e < entries; e++) {
                Identifier serializerId = buf.readIdentifier();
                RecipeSerializer<?> serializer = BuiltInRegistries.RECIPE_SERIALIZER.getValue(serializerId);
                check(serializer != null, "known serializer " + serializerId);
                check(serializerId.getNamespace().equals("minecraft"), "JEI only marks minecraft:* serializers synced: " + serializerId);
                int count = buf.readVarInt();
                for (int i = 0; i < count; i++) {
                    ResourceKey<net.minecraft.world.item.crafting.Recipe<?>> id = buf.readResourceKey(Registries.RECIPE);
                    check(ids.add(id.identifier().toString()), "unique id " + id);
                    int start = buf.readerIndex();
                    DecodedRecipe d = new DecodedRecipe();
                    d.id = id.identifier().toString();
                    d.serializer = serializerId.toString();
                    net.minecraft.world.item.crafting.Recipe<?> recipe = decodeRecipe(serializerId.getPath(), buf, d);
                    int end = buf.readerIndex();
                    if (d.customIngredients == 0) {
                        RegistryFriendlyByteBuf copy = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(payload, start, end - start), access);
                        Object vanilla = serializer.streamCodec().decode(copy);
                        check(copy.readableBytes() == 0 && vanilla != null, "vanilla codec consumes recipe " + d.id);
                    }
                    if (recipe instanceof CraftingRecipe cr) check(!cr.display().isEmpty(), "display of " + d.id);
                    out.total++;
                    out.custom += d.customIngredients;
                    out.perSerializer.merge(serializerId.getPath(), 1, Integer::sum);
                    out.byId.put(d.id, d);
                }
            }
            check(buf.readableBytes() == 0, "payload fully consumed (" + buf.readableBytes() + " bytes left)");
        } catch (RuntimeException ex) {
            failures++;
            OUT.println("FAIL: decode exception (a client would disconnect): " + ex);
            ex.printStackTrace(OUT);
        }
        return out;
    }

    static net.minecraft.world.item.crafting.Recipe<?> decodeRecipe(String type, RegistryFriendlyByteBuf buf, DecodedRecipe d) {
        switch (type) {
            case "crafting_shaped" -> {
                var common = net.minecraft.world.item.crafting.Recipe.CommonInfo.STREAM_CODEC.decode(buf);
                var book = CraftingRecipe.CraftingBookInfo.STREAM_CODEC.decode(buf);
                int w = buf.readVarInt(), h = buf.readVarInt();
                int n = buf.readVarInt();
                check(n == w * h, "pattern size " + d.id);
                List<Optional<Ingredient>> cells = new ArrayList<>();
                for (int i = 0; i < n; i++) cells.add(optionalIngredient(buf, d));
                ItemStackTemplate result = ItemStackTemplate.STREAM_CODEC.decode(buf);
                result(result, d);
                return new ShapedRecipe(common, book, new ShapedRecipePattern(w, h, cells, Optional.empty()), result);
            }
            case "crafting_shapeless" -> {
                var common = net.minecraft.world.item.crafting.Recipe.CommonInfo.STREAM_CODEC.decode(buf);
                var book = CraftingRecipe.CraftingBookInfo.STREAM_CODEC.decode(buf);
                ItemStackTemplate result = ItemStackTemplate.STREAM_CODEC.decode(buf);
                result(result, d);
                int n = buf.readVarInt();
                List<Ingredient> list = new ArrayList<>();
                for (int i = 0; i < n; i++) list.add(ingredient(buf, d));
                return new ShapelessRecipe(common, book, result, list);
            }
            default -> {
                RecipeSerializer<?> s = BuiltInRegistries.RECIPE_SERIALIZER.getValue(Identifier.withDefaultNamespace(type));
                return (net.minecraft.world.item.crafting.Recipe<?>) s.streamCodec().decode(buf);
            }
        }
    }

    /** Fabric's OptionalCustomIngredientStreamCodec. */
    static Optional<Ingredient> optionalIngredient(RegistryFriendlyByteBuf buf, DecodedRecipe d) {
        int idx = buf.readerIndex();
        if (buf.readVarInt() != -1) {
            buf.readerIndex(idx);
            Optional<Ingredient> o = Ingredient.OPTIONAL_CONTENTS_STREAM_CODEC.decode(buf);
            o.ifPresent(i -> i.items().forEach(h -> d.ingredientItems.add(key(h))));
            return o;
        }
        return Optional.of(custom(buf, d));
    }

    /** Fabric's CustomIngredientStreamCodec. */
    static Ingredient ingredient(RegistryFriendlyByteBuf buf, DecodedRecipe d) {
        int idx = buf.readerIndex();
        if (buf.readVarInt() != -1) {
            buf.readerIndex(idx);
            Ingredient i = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
            i.items().forEach(h -> d.ingredientItems.add(key(h)));
            return i;
        }
        return custom(buf, d);
    }

    /** fabric:components = base Ingredient (CONTENTS_STREAM_CODEC) + DataComponentPatch; patch must be non-empty. */
    static Ingredient custom(RegistryFriendlyByteBuf buf, DecodedRecipe d) {
        Identifier type = buf.readIdentifier();
        check(type.toString().equals("fabric:components"), "custom ingredient type " + type);
        Ingredient base = Ingredient.CONTENTS_STREAM_CODEC.decode(buf);
        DataComponentPatch patch = DataComponentPatch.STREAM_CODEC.decode(buf);
        check(!patch.isEmpty(), "ComponentsIngredient needs at least one component");
        d.customIngredients++;
        base.items().forEach(h -> d.ingredientItems.add(key(h)));
        for (Holder<Item> h : base.items().toList()) new ItemStackTemplate(h, 1, patch).create();   // what JEI shows
        var added = patch.split().added();
        Component name = added.get(DataComponents.CUSTOM_NAME);
        if (name == null) name = added.get(DataComponents.ITEM_NAME);
        d.ingredientNames.add(name == null ? "?" : plain(name));
        return base;
    }

    static void result(ItemStackTemplate t, DecodedRecipe d) {
        var added = t.components().split().added();
        d.resultItem = key(t.item());
        d.resultCount = t.count();
        var lore = added.get(DataComponents.LORE);
        Component name = added.get(DataComponents.CUSTOM_NAME);
        if (name == null) name = added.get(DataComponents.ITEM_NAME);
        d.resultName = name == null ? null : plain(name);
        if (name != null) d.resultStyle = runs(name);
        if (lore != null) lore.lines().forEach(l -> d.resultLore.add(plain(l)));
        d.resultProfile = added.get(DataComponents.PROFILE) != null;
        d.resultGlint = Boolean.TRUE.equals(added.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
        Identifier model = added.get(DataComponents.ITEM_MODEL);
        d.resultModel = model == null ? null : model.toString();
        var stored = added.get(DataComponents.STORED_ENCHANTMENTS);
        if (stored != null) for (var h : stored.keySet()) d.resultStored.add(h.unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
        var td = added.get(DataComponents.TOOLTIP_DISPLAY);
        d.resultHidesStored = td != null && td.hiddenComponents().contains(DataComponents.STORED_ENCHANTMENTS);
        var st = t.create();
        check(!st.isEmpty() && st.getCount() == t.count(), "result stack valid (count " + t.count() + ") " + d.id);
    }

    static String plain(Component c) {
        return net.minecraft.util.StringDecomposer.getPlainText(c);
    }

    /** Effective style runs as the client renders them (legacy codes applied on the italic name root). */
    static String runs(Component c) {
        StringBuilder b = new StringBuilder();
        net.minecraft.network.chat.Style[] cur = {null};
        net.minecraft.util.StringDecomposer.iterateFormatted(c, net.minecraft.network.chat.Style.EMPTY.withItalic(true), (pos, style, cp) -> {
            if (cur[0] == null || !cur[0].equals(style)) {
                if (cur[0] != null) b.append(describe(cur[0]));
                cur[0] = style;
            }
            b.appendCodePoint(cp);
            return true;
        });
        if (cur[0] != null) b.append(describe(cur[0]));
        return b.toString();
    }

    static String describe(net.minecraft.network.chat.Style style) {
        return "{" + (style.getColor() == null ? "-" : style.getColor().serialize()) + (style.isItalic() ? ",italic" : "")
                + (style.isBold() ? ",bold" : "") + "}";
    }

    static String key(Holder<Item> h) {
        return BuiltInRegistries.ITEM.getKey(h.value()).toString();
    }
}
