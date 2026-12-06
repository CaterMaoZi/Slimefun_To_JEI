// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.encode;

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
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.search.MarkerKeys;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayloadEncoderTest {

    static final Map<String, Integer> ITEMS = Map.ofEntries(Map.entry("minecraft:stone", 1), Map.entry("minecraft:paper", 10),
            Map.entry("minecraft:black_wool", 20), Map.entry("minecraft:barrier", 21), Map.entry("minecraft:oak_planks", 30),
            Map.entry("minecraft:leather", 40), Map.entry("minecraft:rabbit_hide", 50), Map.entry("minecraft:player_head", 60),
            Map.entry("minecraft:iron_ingot", 70), Map.entry("minecraft:raw_iron", 71), Map.entry("minecraft:enchanted_book", 80),
            Map.entry("minecraft:netherite_upgrade_smithing_template", 90), Map.entry("minecraft:diamond_sword", 91),
            Map.entry("minecraft:netherite_ingot", 92), Map.entry("minecraft:netherite_sword", 93));
    static final Map<String, Integer> COMPS = Map.of("minecraft:custom_name", 6, "minecraft:item_name", 9,
            "minecraft:lore", 11, "minecraft:item_model", 10, "minecraft:enchantment_glint_override", 21, "minecraft:profile", 72,
            "minecraft:stored_enchantments", 34, "minecraft:tooltip_display", 15, "minecraft:rarity", 12,
            "minecraft:max_stack_size", 1);
    static final Placeholders PH = Placeholders.of(Text.legacy("&7Locked"), Text.legacy("&7Research it first"),
            Text.legacy("&cRecipe locked"), Text.legacy("&7Not craftable"));

    static MapIdTable ids(int protocol) {
        return new MapIdTable(protocol, ITEMS, COMPS, "test");
    }

    static RecipeSet set(Recipe... r) {
        return new RecipeSet(List.of(r), Map.of(), List.of());
    }

    static byte[] hex(String s) {
        return HexFormat.of().parseHex(s.replace(" ", ""));
    }

    static Shapeless stoneShapeless() {
        return new Shapeless("a:b", "", Recipe.MISC, List.of(Items.of("minecraft:stone")), Display.plain("minecraft:stone", 1),
                null, null, false, Origin.SERVER);
    }

    // ------------------------------------------------------------------ golden bytes

    @Test
    void goldenShapelessV26() {
        byte[] got = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(stoneShapeless()), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false)
                .assemble(LockView.NONE);
        // groups=1, "minecraft:crafting_shapeless", n=1, "a:b",
        // body: notify 1, category 3, group "", ItemStackTemplate(item 1, count 1, patch 0/0), list 1 × holder set {1}
        byte[] want = hex("01 1c" + HexFormat.of().formatHex("minecraft:crafting_shapeless".getBytes()) + "01 03 613a62"
                + "01 03 00 01 01 00 00 01 02 01");
        assertArrayEquals(want, got);
    }

    @Test
    void goldenShapelessL121() {
        byte[] got = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(stoneShapeless()), ids(774), Detail.of(0), SearchOptions.DEFAULT, PH, false)
                .assemble(LockView.NONE);
        // body: group "", category 3, ItemStack(count 1, item 1, patch 0/0), list 1 × holder set {1}
        byte[] want = hex("01 1c" + HexFormat.of().formatHex("minecraft:crafting_shapeless".getBytes()) + "01 03 613a62"
                + "00 03 01 01 00 00 01 02 01");
        assertArrayEquals(want, got);
    }

    @Test
    void goldenShapedBothWires() {
        Shaped s = new Shaped("a:s", "g", Recipe.BUILDING, 2, 1, Arrays.asList(Items.of("minecraft:stone"), null),
                Display.plain("minecraft:paper", 3), null, null, Origin.SERVER);
        String head = "01 19" + HexFormat.of().formatHex("minecraft:crafting_shaped".getBytes()) + "01 03 613a73";
        byte[] v26 = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(776), Detail.of(0), SearchOptions.DEFAULT, PH, false)
                .assemble(LockView.NONE);
        // notify, category 0, group "g", w 2, h 1, n 2, {stone}, empty optional, template(item 10, count 3, patch)
        assertArrayEquals(hex(head + "01 00 0167 02 01 02 02 01 01 0a 03 00 00"), v26);
        byte[] l121 = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(774), Detail.of(0), SearchOptions.DEFAULT, PH, false)
                .assemble(LockView.NONE);
        // group "g", category 0, w, h, n, cells, ItemStack(count 3, item 10, patch), showNotification
        assertArrayEquals(hex(head + "0167 00 02 01 02 02 01 01 03 0a 00 00 01"), l121);
    }

    @Test
    void goldenCookingAndStonecutting() {
        Cooking c = new Cooking("minecraft:smelting", "a:c", "", 2, Items.of("minecraft:raw_iron"), Display.plain("minecraft:iron_ingot", 1),
                0.5f, 200, Origin.SERVER);
        Stonecut st = new Stonecut("a:d", Items.of("minecraft:stone"), Display.plain("minecraft:stone", 2), Origin.SERVER);
        CompiledPayload p = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(c, st), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertEquals(List.of("minecraft:smelting", "minecraft:stonecutting"), List.copyOf(p.counts().keySet()));
        CompiledPayload.Entry cook = p.entries().get(0);
        // notify, category 2, group "", holder set {71}, template(70, 1, patch), float 0.5, int 200
        assertArrayEquals(hex("01 02 00 02 47 46 01 00 00 3f000000 000000c8"), cook.open());
        CompiledPayload.Entry cut = p.entries().get(1);
        assertArrayEquals(hex("01 02 01 01 02 00 00"), cut.open());
        CompiledPayload legacy = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(c, st), ids(774), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertArrayEquals(hex("00 02 02 47 01 46 00 00 3f000000 000000c8"), legacy.entries().get(0).open());
        assertArrayEquals(hex("00 02 01 02 01 00 00"), legacy.entries().get(1).open());
    }

    @Test
    void goldenNamedIngredientAndText() {
        Display look = new Display("minecraft:paper", 1, Text.legacy("&6Wire"), false, List.of(), false, null, null, null);
        Shapeless s = new Shapeless("a:n", "", 3, List.of(new Named(List.of("minecraft:paper"), look)), Display.plain("minecraft:stone", 1),
                null, null, false, Origin.SERVER);
        byte[] body = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false)
                .entries().get(0).open();
        byte[] utf = "§6Wire".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String nbt = "08" + String.format("%04x", utf.length) + HexFormat.of().formatHex(utf);
        // -1 (ff ff ff ff 0f), "fabric:components", holder set {10}, patch: 1 added, 0 removed, custom_name(6) = string tag
        String want = "01 03 00 01 01 00 00 01 ffffffff0f 11" + HexFormat.of().formatHex("fabric:components".getBytes())
                + "02 0a 01 00 06" + nbt;
        assertArrayEquals(hex(want), body);
    }

    @Test
    void customModelDataSurvivesNotesAndBothWireLayouts() {
        Display tool = Display.plain("minecraft:paper", 1).withCustomModelData(300356);
        assertTrue(tool.decorated());
        Display copied = tool.withCount(2).withItem("minecraft:stone").withStackLimit(64)
                .withMark(new Mark("sf:HAMMER", "minecraft:paper", 0))
                .withNote(Text.legacy("Made at a workbench")).withLoreLine(Text.legacy("Tool"));
        assertEquals(300356, copied.customModelData());
        var components = new java.util.HashMap<>(COMPS);
        components.put("minecraft:custom_model_data", 100);
        Shapeless recipe = new Shapeless("a:model", "", Recipe.MISC, List.of(Items.of("minecraft:stone")),
                tool, null, null, false, Origin.SERVER);
        for (int protocol : List.of(769, 774, 777)) {
            var table = new MapIdTable(protocol, ITEMS, components, "test");
            PayloadFormat format = protocol == 769 ? PayloadFormat.NEOFORGE_RECIPE_CONTENT : PayloadFormat.FABRIC_RECIPE_SYNC;
            byte[] body = format.compile(set(recipe), table, Detail.of(0),
                    SearchOptions.DEFAULT, PH, false).entries().get(0).open();
            // one model float and three empty lists; no PDC or other item data are sent
            String component = "64 01 4892a880 00 00 00";
            String expected = protocol >= 775 ? "01 03 00 0a 01 01 00" + component + "01 02 01"
                    : "00 03 01 0a 01 00" + component + "01 02 01";
            assertArrayEquals(hex(expected), body, "protocol " + protocol);
        }
    }

    @Test
    void nbtTextForms() {
        assertEquals("§7Locked", NbtText.legacy(PH.locked().look().name(), 'f'));
        assertEquals("§f盐§7§l×4", NbtText.legacy(Text.legacy("&r盐&7&l×4"), 'f'));
        assertEquals("§5说明", NbtText.legacy(Text.legacy("说明"), '5'));
        Text hex = Text.legacy("&x&f&f&0&0&a&a海&l盐");
        assertEquals(null, NbtText.legacy(hex, 'f'));
        byte[] nbt = NbtText.encode(hex, 'f');
        assertEquals(10, nbt[0]);
        assertEquals(0, nbt[nbt.length - 1]);
    }

    // ------------------------------------------------------------------ structure, locks, detail levels

    static Display named(String name, String model) {
        return new Display("minecraft:paper", 1, Text.legacy(name), false, List.of(Text.legacy("&7description")), false, model, null, null);
    }

    static List<Recipe> sample() {
        Ingr drift = new Named(List.of("minecraft:paper"), named("&6Driftwood", "minecraft:stripped_oak_log"));
        List<Recipe> r = new ArrayList<>();
        r.add(new Cooking("minecraft:smelting", "minecraft:iron_ingot", "", 2, Items.of("minecraft:raw_iron"),
                Display.plain("minecraft:iron_ingot", 1), 0.7f, 200, Origin.SERVER));
        r.add(new Shapeless("x:planks", "", 0, List.of(drift), Display.plain("minecraft:oak_planks", 4), null, null, false, Origin.SERVER));
        r.add(new Shaped("slimefuntojei:sf/leather", "", 3, 3, 3, Arrays.asList(drift, Items.of("minecraft:leather"), null,
                null, null, null, null, null, drift),
                new Display("minecraft:rabbit_hide", 4, Text.legacy("&9Shark Leather"), false, List.of(Text.legacy("&7leather")), true,
                        null, new Profile(null, "dGV4", null), new Mark("sf:SHARK_LEATHER", "minecraft:rabbit_hide", 1)),
                Text.legacy("&eCrafted in the Enhanced Crafting Table"), "sf:SHARK_LEATHER", Origin.SLIMEFUN));
        r.add(new Shapeless("x:mixed", "", 3, List.of(Items.of("modded:thing", "minecraft:paper")), Display.plain("minecraft:paper", 1),
                null, null, false, Origin.SERVER));
        r.add(new Shapeless("x:unknown", "", 3, List.of(Items.of("modded:thing")), Display.plain("minecraft:paper", 1),
                null, null, false, Origin.SERVER));
        r.add(new Shapeless("slimefuntojei:sfm/crusher/0", "", 3, List.of(Items.of("minecraft:paper")), Display.plain("minecraft:paper", 2),
                Text.legacy("&eProcessed in the Ore Crusher"), "sf:ORE_CRUSHER", true, Origin.MACHINE));
        r.add(new Smithing("minecraft:netherite_sword", Items.of("minecraft:netherite_upgrade_smithing_template"),
                Items.of("minecraft:diamond_sword"), Items.of("minecraft:netherite_ingot"), Display.plain("minecraft:netherite_sword", 1),
                Origin.SERVER));
        return r;
    }

    @Test
    void structureLocksAndDetailOnBothWires() throws Exception {
        for (int protocol : List.of(774, 777)) {
            Wire wire = Wire.forProtocol(protocol);
            CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(new RecipeSet(sample(), Map.of(), List.of()), ids(protocol),
                    Detail.of(0), SearchOptions.DEFAULT, PH, false);
            assertEquals(6, c.recipes(), "skips only the unresolvable recipe");
            assertEquals(1, c.skipped());
            assertTrue(c.problems().get(0).startsWith("x:unknown"));
            byte[] open = c.assemble(LockView.NONE);
            byte[] locked = c.assemble(LockView.of(Set.of("sf:SHARK_LEATHER")));
            PayloadWalker wo = PayloadWalker.walk(open, wire, COMPS, 20);
            PayloadWalker wl = PayloadWalker.walk(locked, wire, COMPS, 20);
            assertEquals(List.of("minecraft:crafting_shaped|slimefuntojei:sf/leather", "minecraft:crafting_shapeless|x:planks",
                    "minecraft:crafting_shapeless|x:mixed", "minecraft:crafting_shapeless|slimefuntojei:sfm/crusher/0",
                    "minecraft:smelting|minecraft:iron_ingot", "minecraft:smithing_transform|minecraft:netherite_sword"), wo.recipes);
            assertEquals(3, wo.custom);
            assertTrue(wo.names.containsAll(List.of("Driftwood", "Shark Leather")));
            assertEquals(10, wl.custom, "nine Locked cells + the planks ingredient");
            assertEquals(9, wl.names.stream().filter("Locked"::equals).count());
            assertEquals(9, wl.placeholderSlots);
            assertEquals(0, wo.placeholderSlots);
            assertEquals(wo.recipes, wl.recipes, "locked variant keeps the recipe (still searchable)");
            assertFalse(Arrays.equals(open, locked));
            assertArrayEquals(open, c.assemble(LockView.of(Set.of("sf:OTHER"))));
            assertEquals(1, wo.profiles);
            assertEquals(1, wo.glints);
            assertTrue(c.worstCaseSize() >= Math.max(open.length, locked.length));
            int at = wo.lore.indexOf("Crafted in the Enhanced Crafting Table");
            assertTrue(at >= 0 && wo.lore.get(at + 1).equals("leather"), "machine line first: " + wo.lore);
            assertTrue(wo.lore.contains("Processed in the Ore Crusher"));
            assertTrue(wl.lore.contains("Research it first"), "placeholder hint at level 0");

            CompiledPayload small = PayloadFormat.FABRIC_RECIPE_SYNC.compile(new RecipeSet(sample(), Map.of(), List.of()), ids(protocol),
                    Detail.of(Detail.MAX_LEVEL), SearchOptions.DEFAULT, PH, false);
            assertEquals(5, small.recipes(), "highest level drops optional machine work");
            assertTrue(small.worstCaseSize() < c.worstCaseSize());
            PayloadWalker ws = PayloadWalker.walk(small.assemble(k -> true), wire, COMPS, 20);
            assertTrue(ws.lore.contains("Crafted in the Enhanced Crafting Table"));
            assertFalse(ws.lore.contains("leather"), "own lore cut, note kept");
            assertFalse(ws.lore.contains("Research it first"));
        }
    }

    @Test
    void componentGatesPerProtocol() throws Exception {
        Display d = new Display("minecraft:player_head", 1, Text.of("Head"), false, List.of(), false, "x:model",
                new Profile(null, "dGV4", null), null);
        Shapeless s = new Shapeless("a:h", "", 3, List.of(Items.of("minecraft:stone")), d, null, null, false, Origin.SERVER);
        PayloadWalker w774 = PayloadWalker.walk(PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(774), Detail.of(0),
                SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE), Wire.L1_21, COMPS, 20);
        assertEquals(1, w774.profiles);
        assertEquals(1, w774.models);
        PayloadWalker w773 = PayloadWalker.walk(PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(773), Detail.of(0),
                SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE), Wire.L1_21, COMPS, 20);
        assertEquals(1, w773.profiles, "1.21.9+ profile layout");
        assertThrows(IllegalArgumentException.class, () -> PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(772), Detail.of(0),
                SearchOptions.DEFAULT, PH, false));
        assertTrue(PayloadFormat.FABRIC_RECIPE_SYNC.supports(773));
        assertFalse(PayloadFormat.FABRIC_RECIPE_SYNC.supports(778));
    }

    @Test
    void searchMarkersAddBookResultAndIngredient() throws Exception {
        String key = MarkerKeys.enchantmentKey("sf:SHARK_LEATHER");
        MapIdTable t = ids(777).withEnchantments(Map.of(key, 45));
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(new RecipeSet(sample(), Map.of(), List.of()), t, Detail.of(0),
                SearchOptions.DEFAULT, PH, false);
        assertEquals(1, c.markedResults());
        PayloadWalker w = PayloadWalker.walk(c.assemble(LockView.NONE), Wire.V26, COMPS, 20);
        assertTrue(w.recipes.contains("minecraft:crafting_shaped|slimefuntojei:search/slimefuntojei/sf/leather"), w.recipes.toString());
        assertTrue(w.recipes.contains("minecraft:crafting_shaped|slimefuntojei:sf/leather"), "real-result recipe kept");
        assertTrue(w.resultItems.contains(80), "marker book result");
        assertEquals(List.of(45), w.storedEnchantments);
        CompiledPayload only = PayloadFormat.FABRIC_RECIPE_SYNC.compile(new RecipeSet(sample(), Map.of(), List.of()), t, Detail.of(0),
                new SearchOptions(false), PH, false);
        PayloadWalker wo = PayloadWalker.walk(only.assemble(LockView.NONE), Wire.V26, COMPS, 20);
        assertTrue(wo.recipes.contains("minecraft:crafting_shaped|slimefuntojei:sf/leather"), "marker variant takes the id");
        assertFalse(wo.recipes.stream().anyMatch(r -> r.contains(":search/")));
    }

    @Test
    void plainDialectAddsLockedLineAndCompileWithinPicksLevel() throws Exception {
        CompiledPayload big = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(new RecipeSet(sample(), Map.of(), List.of()), ids(777),
                SearchOptions.DEFAULT, PH, false, 1_000_000);
        assertEquals(0, big.detail().level());
        assertThrows(IllegalStateException.class, () -> PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(
                new RecipeSet(sample(), Map.of(), List.of()), ids(777), SearchOptions.DEFAULT, PH, false, 10));
        RecipeBodyEncoder plain = new RecipeBodyEncoder(Wire.V26, new ComponentDialect(ids(777)), IngredientDialect.PLAIN, ids(777),
                Detail.of(0), PH);
        RecipeBodyEncoder.Bodies b = plain.encode(sample().get(2), -1);
        assertNotNull(b.locked());
        String text = new String(b.locked(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(text.contains("Recipe locked"), "locked result line on the plain dialect");
        assertFalse(new String(b.open(), java.nio.charset.StandardCharsets.UTF_8).contains("Recipe locked"));
    }

    @Test
    void duplicateIdsAndUnknownSerializerAreSkipped() {
        Shapeless a = stoneShapeless();
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(a, a), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertEquals(1, c.recipes());
        assertEquals(1, c.skipped());
        assertTrue(c.problems().get(0).contains("duplicate"));
    }
}
