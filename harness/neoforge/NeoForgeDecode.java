// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.slimefuntojei.encode.CompiledPayload;
import io.github.slimefuntojei.encode.Detail;
import io.github.slimefuntojei.encode.NeoForgeTables;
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
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.context.ContextMap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Offline decoder for {@code neoforge:recipe_content} on one client version (1.21.4 – 26.3, protocols 769–777).
 * Runs on the official Mojang server jar of that version (remapped to Mojang names for 1.21.x by {@code Remap}) and
 * decodes payloads with <b>NeoForge's own {@code RecipeContentPayload.STREAM_CODEC}</b>, loaded from the NeoForge
 * universal jar of the same version: recipe-type set, then {@code RecipeHolder.STREAM_CODEC} list (ids, numeric
 * serializer ids, serializer stream codecs), exactly what the client's {@code ClientPayloadHandler} receives.
 *
 * <p>NeoForge patches two codecs used inside: {@code Ingredient.CONTENTS_STREAM_CODEC} (a first VarInt of -1000 selects
 * a custom ingredient, anything else resets the reader and runs the vanilla codec) and {@code ByteBufCodecs.holderSet}
 * (negative VarInts select custom holder sets). Here the vanilla codecs run; a payload they decode never starts an
 * ingredient with a negative VarInt (the vanilla holder-set codec rejects those), so NeoForge takes the vanilla path for
 * every ingredient of it and decodes the same values.
 *
 * <pre>
 *   registry &lt;out.tsv&gt;           only the registry dump (no NeoForge class needed)
 *   run &lt;server.jar&gt; &lt;outDir&gt; [payload.bin ...]
 *       1. NeoForgeTables vs. this version's recipe_serializer / recipe_type registries (every entry, by name)
 *       2. all vanilla recipes of the jar + generic Slimefun-like samples, plugin encoder in this version's numbering,
 *          every detail level, open / all locked / mixed: decode, fully consumed, unique ids, serializers and types as
 *          intended, display() of every recipe, names / lore / locked grid / not-craftable grid / machine line
 *       3. registry.tsv (items, data components) for the Via step checks
 *       4. decode the given payload files (/slimefuntojei dump neoforge-jei &lt;protocol|player&gt;)
 * </pre>
 * Executes only Mojang's server classes, NeoForge's {@code RecipeContentPayload} and the plugin's pure encoder classes.
 */
public final class NeoForgeDecode {

    static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
    static RegistryAccess access;
    static ContextMap context;
    static int failures;
    static int protocol;
    static Class<?> payloadClass;
    static StreamCodec<RegistryFriendlyByteBuf, ?> payloadCodec;

    public static void main(String[] args) throws Exception {
        boot();
        if ("registry".equals(args[0])) {                    // Via step input only (versions without NeoForge JEI)
            OUT.println("Minecraft " + versionName() + " protocol " + protocol);
            registry(Path.of(args[1]));
            System.exit(0);
        }
        loadPayloadCodec();
        if (!"run".equals(args[0])) throw new IllegalArgumentException(args[0]);
        Path outDir = Path.of(args[2]);
        Files.createDirectories(outDir);
        OUT.println("### tables");
        tables();
        OUT.println("### encode + decode (vanilla recipes of this jar + samples)");
        gen(Path.of(args[1]), outDir);
        OUT.println("### registry dump");
        registry(outDir.resolve("registry.tsv"));
        for (int i = 3; i < args.length; i++) {
            byte[] b = Files.readAllBytes(Path.of(args[i]));
            OUT.println("### decode " + args[i] + " (" + b.length + " bytes)");
            decode(b, null).print(10);
        }
        OUT.println(failures == 0 ? "HARNESS OK" : "HARNESS FAILED: " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    /** Minecraft bootstrap, built-in registries, empty slot-display context, this version's protocol. */
    static void boot() throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        bindItemComponents();
        access = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        context = emptyContext();
        protocol = SharedConstants.getProtocolVersion();
    }

    /** NeoForge's {@code RecipeContentPayload.STREAM_CODEC} (the class must be on the class path). */
    static void loadPayloadCodec() throws Exception {
        payloadClass = Class.forName("net.neoforged.neoforge.network.payload.RecipeContentPayload");
        @SuppressWarnings("unchecked")
        StreamCodec<RegistryFriendlyByteBuf, ?> codec = (StreamCodec<RegistryFriendlyByteBuf, ?>) payloadClass.getField("STREAM_CODEC").get(null);
        payloadCodec = codec;
        Object type = payloadClass.getField("TYPE").get(null);
        OUT.println("Minecraft " + versionName() + " protocol " + protocol + ", items " + BuiltInRegistries.ITEM.size()
                + ", data components " + BuiltInRegistries.DATA_COMPONENT_TYPE.size() + ", NeoForge payload " + type);
        check(String.valueOf(type).contains(PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel()), "payload id is " + PayloadFormat.NEOFORGE_RECIPE_CONTENT.channel());
        check(PayloadFormat.NEOFORGE_RECIPE_CONTENT.supports(protocol), "encoder knows protocol " + protocol);
    }

    // ------------------------------------------------------------------ version helpers (reflection where 1.21.x and 26.x differ)

    static String versionName() {
        Object v = SharedConstants.getCurrentVersion();
        for (String m : List.of("name", "getName")) {
            try {
                return String.valueOf(v.getClass().getMethod(m).invoke(v));
            } catch (ReflectiveOperationException ignored) {
                // next
            }
        }
        return "?";
    }

    /** 26.x: item default components are data-driven; bind them from the vanilla lookup built from code. */
    static void bindItemComponents() throws Exception {
        java.lang.reflect.Field f;
        try {
            f = BuiltInRegistries.class.getField("DATA_COMPONENT_INITIALIZERS");
        } catch (NoSuchFieldException ex) {
            return;                                            // 1.21.x: components are part of the item properties
        }
        Class<?> vr = Class.forName("net.minecraft.data.registries.VanillaRegistries");
        Method m;
        try {
            m = vr.getMethod("createWorldLookup");
        } catch (NoSuchMethodException ex) {
            m = vr.getMethod("createLookup");
        }
        Object provider = m.invoke(null);
        Object inits = f.get(null);
        Method build = null;
        for (Method k : inits.getClass().getMethods()) if (k.getName().equals("build") && k.getParameterCount() == 1) build = k;
        Object list = build.invoke(inits, provider);
        Iterator<?> it = list instanceof Iterable<?> i ? i.iterator() : ((java.util.stream.Stream<?>) list).iterator();
        while (it.hasNext()) {
            Object pc = it.next();
            Method apply = pc.getClass().getMethod("apply");
            apply.setAccessible(true);
            apply.invoke(pc);
        }
    }

    /** An empty slot-display context: 1.21.x {@code new Builder().create(CONTEXT)}, 26.x {@code ContextMap.EMPTY}. */
    static ContextMap emptyContext() throws ReflectiveOperationException {
        try {
            return (ContextMap) ContextMap.class.getField("EMPTY").get(null);
        } catch (NoSuchFieldException ex) {
            var ctor = ContextMap.Builder.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Object b = ctor.newInstance();
            return (ContextMap) ContextMap.Builder.class.getMethod("create", net.minecraft.util.context.ContextKeySet.class)
                    .invoke(b, SlotDisplayContext.CONTEXT);
        }
    }

    /** {@code ResourceKey.location()} (≤ 1.21.10) / {@code identifier()} (1.21.11+) as a string. */
    static String keyId(Object resourceKey) {
        for (String m : List.of("identifier", "location")) {
            try {
                return String.valueOf(resourceKey.getClass().getMethod(m).invoke(resourceKey));
            } catch (ReflectiveOperationException ignored) {
                // next
            }
        }
        throw new IllegalStateException("ResourceKey id of " + resourceKey);
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            failures++;
            OUT.println("FAIL: " + what);
        }
    }

    // ------------------------------------------------------------------ 1. numeric tables

    static void tables() {
        List<String> ser = new ArrayList<>(), types = new ArrayList<>();
        for (int i = 0; i < BuiltInRegistries.RECIPE_SERIALIZER.size(); i++) {
            ser.add(String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(BuiltInRegistries.RECIPE_SERIALIZER.byId(i))));
        }
        for (int i = 0; i < BuiltInRegistries.RECIPE_TYPE.size(); i++) {
            types.add(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(BuiltInRegistries.RECIPE_TYPE.byId(i))));
        }
        OUT.println("recipe_serializer " + ser);
        OUT.println("recipe_type " + types);
        check(ser.equals(NeoForgeTables.serializers(protocol)), "NeoForgeTables.serializers(" + protocol + ") = registry order, table "
                + NeoForgeTables.serializers(protocol));
        check(types.equals(NeoForgeTables.recipeTypes(protocol)), "NeoForgeTables.recipeTypes(" + protocol + ") = registry order, table "
                + NeoForgeTables.recipeTypes(protocol));
        for (String s : PayloadFormat.SERIALIZERS) {
            String t = NeoForgeTables.typeOf(s);
            check(t != null && NeoForgeTables.syncedTypes(protocol).contains(t), "type of " + s + " is announced as synced");
            check(NeoForgeTables.serializerId(protocol, s) >= 0, "serializer id of " + s);
        }
        for (String t : NeoForgeTables.syncedTypes(protocol)) check(types.contains(t), "synced type " + t + " exists");
    }

    // ------------------------------------------------------------------ ids of this version

    static MapIdTable ids() {
        Map<String, Integer> items = new HashMap<>(), comps = new HashMap<>();
        for (int i = 0; i < BuiltInRegistries.ITEM.size(); i++) items.put(String.valueOf(BuiltInRegistries.ITEM.getKey(BuiltInRegistries.ITEM.byId(i))), i);
        for (int i = 0; i < BuiltInRegistries.DATA_COMPONENT_TYPE.size(); i++) {
            comps.put(String.valueOf(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(BuiltInRegistries.DATA_COMPONENT_TYPE.byId(i))), i);
        }
        return new MapIdTable(protocol, items, comps, "harness registry");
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

    // ------------------------------------------------------------------ 2. generation

    static final Placeholders PH = Placeholders.of(Text.legacy("&7Locked"), Text.legacy("&7Research it in the Slimefun Guide"),
            Text.legacy("&cRecipe locked"), Text.legacy("&7Not craftable"));

    static void gen(Path jar, Path outDir) throws Exception {
        List<Recipe> recipes = new ArrayList<>(vanilla(jar));
        int vanillaCount = recipes.size();
        recipes.addAll(samples());
        OUT.println("model: " + vanillaCount + " vanilla recipes + " + (recipes.size() - vanillaCount) + " Slimefun-like samples");
        RecipeSet set = new RecipeSet(recipes, Map.of(), List.of());
        MapIdTable ids = ids();
        for (int level = 0; level <= Detail.MAX_LEVEL; level++) {
            CompiledPayload c = PayloadFormat.NEOFORGE_RECIPE_CONTENT.compile(set, ids, Detail.of(level), SearchOptions.DEFAULT, PH, false);
            byte[] open = c.assemble(LockView.NONE);
            byte[] locked = c.assemble(k -> true);
            OUT.println("detail " + level + ": " + c.recipes() + " recipes " + c.counts() + ", skipped " + c.skipped()
                    + ", open " + open.length + " bytes, all locked " + locked.length + " bytes, worst " + c.worstCaseSize());
            for (String p : c.problems()) OUT.println("  skipped " + p);
            boolean smithingSkipOk = protocol == 769 && c.problems().stream().allMatch(p -> p.contains("1.21.4 smithing layout"));
            check(c.skipped() == 0 || smithingSkipOk, "nothing skipped at level " + level + " (769: only smithing_transform)");
            check(c.worstCaseSize() >= Math.max(open.length, locked.length), "worst case bound at level " + level);
            Map<String, String> expected = new HashMap<>();
            for (CompiledPayload.Entry e : c.entries()) expected.put(e.id(), e.serializer());
            Decoded dOpen = decode(open, expected), dLocked = decode(locked, expected);
            check(dOpen.total == c.recipes() && dLocked.total == c.recipes(), "decoded all recipes at level " + level
                    + " (" + dOpen.total + " / " + dLocked.total + " of " + c.recipes() + ")");
            if (level == 0) {
                Files.write(outDir.resolve("neoforge-jei-" + protocol + "-open.bin"), open);
                Files.write(outDir.resolve("neoforge-jei-" + protocol + "-locked.bin"), locked);
                spotChecks(dOpen, dLocked);
                dOpen.print(12);
            }
        }
        CompiledPayload c = PayloadFormat.NEOFORGE_RECIPE_CONTENT.compile(set, ids, Detail.of(0), SearchOptions.DEFAULT, PH, false);
        Decoded mixed = decode(c.assemble(LockView.of(Set.of("sf:MAGNET"))), null);
        DecodedRecipe m = mixed.byId.get("slimefuntojei:sf/magnet"), e = mixed.byId.get("slimefuntojei:sf/electro_magnet");
        check(m != null && m.ingredientItems.stream().filter("minecraft:black_wool"::equals).count() == 9, "mixed: magnet locked");
        check(e != null && !e.ingredientItems.contains("minecraft:black_wool") && !e.resultLore.contains("Recipe locked"), "mixed: electro magnet open");
    }

    static void spotChecks(Decoded open, Decoded locked) {
        DecodedRecipe magnet = open.byId.get("slimefuntojei:sf/magnet");
        check(magnet != null, "magnet present");
        if (magnet == null) return;
        check(magnet.resultLore.size() >= 2 && magnet.resultLore.get(0).equals("Crafted in the Enhanced Crafting Table")
                && magnet.resultLore.get(1).equals("A magnet"), "machine line first, own lore after: " + magnet.resultLore);
        check("Magnet".equals(magnet.resultName) && magnet.resultGlint, "result name + glint: " + magnet);
        check(magnet.ingredientItems.containsAll(List.of("minecraft:string", "minecraft:iron_ingot", "minecraft:redstone",
                "minecraft:glowstone_dust")) && magnet.ingredientNames.isEmpty(), "plain ingredients (items only, no names): " + magnet);
        check(magnet.ingredientSlots == 9 && magnet.shapedWidth == 3, "3x3 pattern with empty cells: " + magnet);
        DecodedRecipe lockedMagnet = locked.byId.get("slimefuntojei:sf/magnet");
        check(lockedMagnet.ingredientItems.size() == 9 && lockedMagnet.ingredientItems.stream().allMatch("minecraft:black_wool"::equals),
                "locked: 9 black wool cells: " + lockedMagnet.ingredientItems);
        check("Magnet".equals(lockedMagnet.resultName), "locked recipe keeps the real result");
        check(lockedMagnet.resultLore.size() >= 2 && lockedMagnet.resultLore.get(0).equals("Crafted in the Enhanced Crafting Table")
                && lockedMagnet.resultLore.get(1).equals("Recipe locked"), "locked: machine line, then the locked line: " + lockedMagnet.resultLore);
        DecodedRecipe lockedShapeless = locked.byId.get("slimefuntojei:sf/electro_magnet");
        check(lockedShapeless.ingredientItems.size() == 9 && lockedShapeless.resultLore.contains("Recipe locked"), "locked shapeless: " + lockedShapeless);
        DecodedRecipe head = open.byId.get("slimefuntojei:sf/head_thing");
        check(head != null && head.resultCount == 2 && head.resultProfile == (protocol >= 773),
                "head count 2, textures only on 1.21.9+ clients: " + head);
        DecodedRecipe unsupported = open.byId.get("slimefuntojei:sfu/salt");
        check(unsupported != null && unsupported.ingredientItems.size() == 9
                && unsupported.ingredientItems.stream().allMatch("minecraft:barrier"::equals)
                && unsupported.resultLore.size() >= 1 && unsupported.resultLore.get(0).equals("Obtained by: GEO Miner"),
                "Not craftable grid + obtained-by line: " + unsupported);
        DecodedRecipe hex = open.byId.get("slimefuntojei:sf/rainbow");
        check(hex != null && "彩虹 Rainbow ✨".equals(hex.resultName) && hex.resultStyle.contains("#FF00AA"), "hex colour structured name: " + hex);
        DecodedRecipe tr = open.byId.get("slimefuntojei:sfm/press/0");
        check(tr != null && tr.resultLore.get(0).equals("Processed in the Compressor") && tr.resultLore.get(1).equals("Also produces: Coal Dust ×2, Bucket"),
                "machine pair, translated by-product name (item.minecraft.bucket): " + tr);
        DecodedRecipe itemName = open.byId.get("slimefuntojei:sf/item_name");
        check(itemName != null && "Item Name".equals(itemName.resultName), "item_name component: " + itemName);
        DecodedRecipe milk = open.byId.get("slimefuntojei:sf/christmas_milk");
        check(milk != null && "minecraft:potion".equals(milk.resultItem) && milk.resultCount == 4,
                "potion ×4 result is a stack of 4, not an empty slot (max_stack_size): " + milk);
        DecodedRecipe smelt = open.byId.get("minecraft:iron_ingot_from_smelting_raw_iron");
        check(smelt != null && "minecraft:smelting".equals(smelt.type) && "minecraft:iron_ingot".equals(smelt.resultItem), "smelting: " + smelt);
    }

    // ------------------------------------------------------------------ model: vanilla recipes of this jar

    static List<Recipe> vanilla(Path jarPath) throws IOException {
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
            case "crafting_transmute" -> {           // 1.21.4: result is an item id; 1.21.5+: {"id": …}
                JsonElement re = j.get("result");
                Ingr input = ingredient(j.get("input"), tags);
                Display res = re.isJsonPrimitive() || re.getAsJsonObject().has("id") ? result(re)
                        : Display.plain(((Items) input).items().get(0), 1);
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
        if (e.isJsonObject()) {                              // older object form {"item": …} / {"tag": …}
            JsonObject o = e.getAsJsonObject();
            collect(new com.google.gson.JsonPrimitive(o.has("tag") ? "#" + o.get("tag").getAsString() : o.get("item").getAsString()), tags, out);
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

    static List<Recipe> samples() {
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

    // ------------------------------------------------------------------ decoding with NeoForge's RecipeContentPayload codec

    static final class DecodedRecipe {
        String id, serializer, type, resultItem, resultName, resultStyle = "", resultModel;
        ItemStack result;
        int resultCount, ingredientSlots, shapedWidth;
        boolean resultProfile, resultGlint;
        List<String> resultLore = new ArrayList<>(), ingredientNames = new ArrayList<>(), ingredientItems = new ArrayList<>();

        public String toString() {
            return id + " [" + serializer + " / " + type + "] -> " + resultCount + "x " + resultItem
                    + (resultName != null ? " \"" + resultName + "\"" : "") + (resultProfile ? " +profile" : "") + (resultGlint ? " +glint" : "")
                    + (resultLore.isEmpty() ? "" : " lore=" + resultLore) + " ingredients=" + ingredientItems
                    + (ingredientNames.isEmpty() ? "" : " names=" + ingredientNames);
        }
    }

    static final class Decoded {
        int total;
        Set<String> types = new TreeSet<>();
        Map<String, Integer> perSerializer = new LinkedHashMap<>();
        Map<String, DecodedRecipe> byId = new LinkedHashMap<>();

        void print(int sample) {
            OUT.println("decoded " + total + " recipes " + perSerializer + ", synced types " + types);
            int n = 0;
            for (DecodedRecipe r : byId.values()) if (r.id.startsWith("slimefuntojei:") && n++ < sample) OUT.println("  " + r);
        }
    }

    /** {@code expected}: recipe id → serializer the encoder wrote (null: not checked). */
    static Decoded decode(byte[] payload, Map<String, String> expected) {
        Decoded out = new Decoded();
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(payload), access);
        try {
            Object p = payloadCodec.decode(buf);
            check(buf.readableBytes() == 0, "payload fully consumed (" + buf.readableBytes() + " bytes left)");
            Set<?> types = (Set<?>) payloadClass.getMethod("recipeTypes").invoke(p);
            List<?> recipes = (List<?>) payloadClass.getMethod("recipes").invoke(p);
            for (Object t : types) out.types.add(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey((RecipeType<?>) t)));
            check(out.types.equals(new TreeSet<>(NeoForgeTables.syncedTypes(protocol))) && !out.types.isEmpty(),
                    "synced type set " + out.types);
            recipeMap(recipes);
            Set<String> ids = new HashSet<>();
            for (Object o : recipes) {
                RecipeHolder<?> h = (RecipeHolder<?>) o;
                DecodedRecipe d = new DecodedRecipe();
                d.id = keyId(h.id());
                net.minecraft.world.item.crafting.Recipe<?> r = h.value();
                d.serializer = String.valueOf(BuiltInRegistries.RECIPE_SERIALIZER.getKey(r.getSerializer()));
                d.type = String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(r.getType()));
                check(ids.add(d.id), "unique id " + d.id);
                check(out.types.contains(d.type), "recipe type " + d.type + " of " + d.id + " is in the synced set");
                if (expected != null) check(d.serializer.equals(expected.get(d.id)), "serializer of " + d.id + ": " + d.serializer
                        + " (encoded " + expected.get(d.id) + ")");
                check(NeoForgeTables.typeOf(d.serializer) != null && NeoForgeTables.typeOf(d.serializer).equals(d.type),
                        "type of " + d.id + " = " + d.type);
                display(r, d);
                out.total++;
                out.perSerializer.merge(d.serializer, 1, Integer::sum);
                out.byId.put(d.id, d);
            }
        } catch (Throwable ex) {
            failures++;
            OUT.println("FAIL: decode exception (a NeoForge client would disconnect): " + ex);
            ex.printStackTrace(OUT);
        }
        return out;
    }

    /**
     * What the client does with the list next: {@code RecipeMap.create(recipes)} (1.21.x vanilla; 26.x NeoForge's
     * {@code createClient}, also keyed by id). Duplicate ids would throw there.
     */
    static void recipeMap(List<?> recipes) throws ReflectiveOperationException {
        Class<?> rm = Class.forName("net.minecraft.world.item.crafting.RecipeMap");
        for (Method m : rm.getMethods()) {
            if (m.getName().equals("create") && m.getParameterCount() == 1 && m.getParameterTypes()[0] == Iterable.class) {
                m.invoke(null, recipes);
                return;
            }
        }
        Map<String, Object> byKey = new HashMap<>();
        for (Object o : recipes) check(byKey.put(keyId(((RecipeHolder<?>) o).id()), o) == null, "RecipeMap: unique id");
    }

    /** {@code display()} as JEI / the recipe book use it: result stack, ingredient stacks of crafting grids. */
    static void display(net.minecraft.world.item.crafting.Recipe<?> r, DecodedRecipe d) throws ReflectiveOperationException {
        List<RecipeDisplay> displays = r.display();
        check(!displays.isEmpty(), "display of " + d.id);
        if (displays.isEmpty()) return;
        RecipeDisplay disp = displays.get(0);
        ItemStack result = disp.result().resolveForFirstStack(context);
        check(!result.isEmpty(), "result stack of " + d.id);
        d.result = result;
        d.resultItem = String.valueOf(BuiltInRegistries.ITEM.getKey(result.getItem()));
        Object model = result.getComponentsPatch().split().added().get(DataComponents.ITEM_MODEL);
        d.resultModel = model == null ? null : String.valueOf(model);
        d.resultCount = result.getCount();
        Component name = result.get(DataComponents.CUSTOM_NAME);
        if (name == null && result.getComponentsPatch().split().added().get(DataComponents.ITEM_NAME) != null) {
            name = result.get(DataComponents.ITEM_NAME);
        }
        d.resultName = name == null ? null : plain(name);
        if (name != null) d.resultStyle = runs(name);
        var lore = result.get(DataComponents.LORE);
        if (lore != null) lore.lines().forEach(l -> d.resultLore.add(plain(l)));
        d.resultProfile = result.get(DataComponents.PROFILE) != null;
        d.resultGlint = Boolean.TRUE.equals(result.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE));
        Method ingredients = null;
        try {
            ingredients = disp.getClass().getMethod("ingredients");
        } catch (NoSuchMethodException ignored) {
            // not a crafting grid
        }
        if (ingredients == null) return;
        try {
            d.shapedWidth = (Integer) disp.getClass().getMethod("width").invoke(disp);
        } catch (NoSuchMethodException ignored) {
            // shapeless
        }
        for (Object slot : (List<?>) ingredients.invoke(disp)) {
            d.ingredientSlots++;
            List<ItemStack> stacks = ((SlotDisplay) slot).resolveForStacks(context);
            for (ItemStack s : stacks) {
                if (s.isEmpty()) continue;
                d.ingredientItems.add(String.valueOf(BuiltInRegistries.ITEM.getKey(s.getItem())));
                Component n = s.get(DataComponents.CUSTOM_NAME);
                if (n != null) d.ingredientNames.add(plain(n));
            }
        }
    }

    /** Text as the client renders it (legacy formatting codes applied, not shown). */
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
}
