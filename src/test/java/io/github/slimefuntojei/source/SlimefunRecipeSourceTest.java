// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Mark;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.source.slimefun.RecipeTypeNames;
import io.github.slimefuntojei.source.slimefun.SfItemView;
import io.github.slimefuntojei.source.slimefun.SfMachineRecipe;
import io.github.slimefuntojei.source.slimefun.SlimefunRecipeSource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SlimefunRecipeSourceTest {

    static final RecipeTexts TEXTS = new RecipeTexts() {
        public Text craftedIn(String m) {
            return Text.of("Crafted in the " + m);
        }

        public Text processedIn(String m) {
            return Text.of("Processed in the " + m);
        }

        public Text obtainedBy(String t) {
            return Text.of("Obtained by: " + t);
        }

        public Text amount(int c) {
            return Text.of("Needs x" + c);
        }

        public Text extraOutputs(List<Text> items) {
            List<Seg> segs = new ArrayList<>(Text.of("Also produces: ").segs());
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) segs.add(Seg.plain(", ", null, (byte) 0));
                segs.addAll(items.get(i).segs());
            }
            return new Text(segs);
        }

        public String defaultTypeName() {
            return "Slimefun";
        }

        public Text gridTooLarge() {
            return Text.of("too large");
        }
    };
    static final Placeholders PH = Placeholders.of(Text.of("Locked"), Text.of("hint"), Text.of("line"), Text.of("Not craftable"));

    static Settings.Slimefun cfg(String yaml) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        return Settings.load(y, null).sources().slimefun();
    }

    static Display sf(String id, String item, int count) {
        return new Display(item, count, Text.legacy("&6" + id), false, List.of(), false, null, null, new Mark("sf:" + id, item, 1));
    }

    static SfItemView item(String id, String type, String machine, boolean pairs, Display... grid) {
        return new SfItemView(id, "Slimefun", sf(id, "minecraft:paper", 1), type, "Type " + type, machine,
                machine == null ? null : machine + " name", pairs, Arrays.asList(grid));
    }

    static List<Recipe> run(Settings.Slimefun c, List<SfItemView> items, List<SfMachineRecipe> machines, Collector stats) {
        List<Recipe> out = new ArrayList<>();
        new SlimefunRecipeSource(c, TEXTS, PH).collect(items, machines, out, new HashSet<>(), stats);
        return out;
    }

    @Test
    void gridMachineAndUnsupported() throws Exception {
        Settings.Slimefun c = cfg("");
        Display iron = Display.plain("minecraft:iron_ingot", 1);
        Display[] grid = new Display[9];
        grid[0] = iron;
        grid[4] = sf("COPPER_WIRE", "minecraft:string", 3);
        List<SfItemView> items = List.of(
                item("MAGNET", "slimefun:enhanced_crafting_table", "ENHANCED_CRAFTING_TABLE", false, grid),
                item("DUST", "slimefun:ore_crusher", "ORE_CRUSHER", true, iron),
                item("SALT", "slimefun:geo_miner", null, false),
                item("NOTHING", "slimefun:null", null, false, iron),
                item("EMPTY", "slimefun:enhanced_crafting_table", "ENHANCED_CRAFTING_TABLE", false));
        Collector stats = new Collector();
        List<Recipe> out = run(c, items, List.of(), stats);
        assertEquals(3, out.size());
        Shaped magnet = (Shaped) out.get(0);
        assertEquals("slimefuntojei:sf/magnet", magnet.id());
        assertEquals(9, magnet.cells().size());
        assertEquals(Items.of("minecraft:iron_ingot"), magnet.cells().get(0));
        Named wire = (Named) magnet.cells().get(4);
        assertEquals("Needs x3", wire.look().lore().get(wire.look().lore().size() - 1).plain());
        assertEquals("Crafted in the ENHANCED_CRAFTING_TABLE name", magnet.note().plain());
        assertEquals("sf:MAGNET", magnet.lockKey());
        assertEquals(Origin.SLIMEFUN, magnet.origin());
        Shapeless dust = (Shapeless) out.get(1);
        assertEquals("Processed in the ORE_CRUSHER name", dust.note().plain());
        assertEquals(Origin.SLIMEFUN, dust.origin());
        Shaped salt = (Shaped) out.get(2);
        assertEquals(Origin.UNSUPPORTED, salt.origin());
        assertNull(salt.lockKey());
        assertEquals("slimefuntojei:sfu/salt", salt.id());
        assertEquals("Obtained by: Type slimefun:geo_miner", ((Named) salt.cells().get(0)).look().lore().get(0).plain());
        assertEquals(1, stats.stats().get("unsupported"));
    }

    @Test
    void largeGridsExclusionsAndLockSwitch() throws Exception {
        Display[] big = new Display[36];
        big[20] = Display.plain("minecraft:stone", 1);
        List<SfItemView> items = List.of(
                item("BIG", "infinity:workbench", "INFINITY_TABLE", false, big),
                item("HIDDEN_ONE", "slimefun:enhanced_crafting_table", "T", false, Display.plain("minecraft:stone", 1)),
                new SfItemView("OTHER", "SomeAddon", sf("OTHER", "minecraft:paper", 1), "slimefun:enhanced_crafting_table", "",
                        "T", "T", false, List.of(Display.plain("minecraft:stone", 1))));
        List<Recipe> out = run(cfg("sources:\n  slimefun:\n    exclude-items: ['hidden_*']\n    exclude-addons: [someaddon]\n"
                + "    lock-unresearched: false\n"), items, List.of(), new Collector());
        assertEquals(1, out.size());
        Shaped s = (Shaped) out.get(0);
        assertEquals(Origin.UNSUPPORTED, s.origin());
        assertEquals("too large", ((Named) s.cells().get(0)).look().lore().get(0).plain());
        assertEquals("Crafted in the INFINITY_TABLE name", s.result().lore().get(0).plain(), "machine line on the result");
        List<Recipe> unlocked = run(cfg("sources:\n  slimefun:\n    lock-unresearched: false\n"),
                List.of(item("A", "slimefun:enhanced_crafting_table", "T", false, Display.plain("minecraft:stone", 1))), List.of(), new Collector());
        assertNull(unlocked.get(0).lockKey());
    }

    @Test
    void machinePairs() throws Exception {
        Settings.Slimefun c = cfg("sources:\n  slimefun:\n    display-only-input-machines: [net_winch]\n");
        List<SfItemView> items = List.of(item("DUST", "slimefun:ore_crusher", "ORE_CRUSHER", true, Display.plain("minecraft:iron_ore", 1)));
        Display dust = sf("DUST", "minecraft:paper", 1);
        List<Display> grid = new ArrayList<>(Collections.nCopies(9, null));
        grid.set(1, Display.plain("minecraft:stick", 1));
        List<SfMachineRecipe> machines = List.of(
                new SfMachineRecipe("ORE_CRUSHER", "Ore Crusher", "Slimefun", List.of(Display.plain("minecraft:iron_ore", 1)),
                        List.of(dust), SfMachineRecipe.Kind.MULTIBLOCK, true),
                new SfMachineRecipe("ORE_CRUSHER", "Ore Crusher", "Slimefun", List.of(Display.plain("minecraft:gold_ore", 1)),
                        List.of(Display.plain("minecraft:raw_gold", 2), Display.plain("minecraft:gravel", 1)), SfMachineRecipe.Kind.MULTIBLOCK, true),
                new SfMachineRecipe("NET_WINCH", "Net Winch", "Addon", List.of(Display.plain("minecraft:string", 1)),
                        List.of(Display.plain("minecraft:oak_log", 1)), SfMachineRecipe.Kind.CONTAINER, true),
                new SfMachineRecipe("ENHANCED_CRAFTING_TABLE", "Enhanced Crafting Table", "Slimefun", grid,
                        List.of(Display.plain("minecraft:torch", 1)), SfMachineRecipe.Kind.MULTIBLOCK, false));
        Collector stats = new Collector();
        List<Recipe> out = run(c, items, machines, stats);
        assertEquals(4, out.size(), "the crusher pair that is DUST's own recipe is not repeated");
        assertEquals("slimefuntojei:sf/dust", out.get(0).id(), "item recipes first, then machine work sorted by id");
        Shapeless gold = (Shapeless) byPrefix(out, "slimefuntojei:sfm/ore_crusher/");
        assertTrue(gold.id().matches("slimefuntojei:sfm/ore_crusher/[0-9a-f]{8}"), gold.id());
        assertTrue(gold.optional());
        assertEquals(Origin.MACHINE, gold.origin());
        assertEquals("sf:ORE_CRUSHER", gold.lockKey());
        assertEquals("Processed in the Ore Crusher", gold.note().plain());
        assertEquals("Also produces: [item.minecraft.gravel]", gold.result().lore().get(0).plain(),
                "a vanilla by-product is named by its translation key (each client shows its own name)");
        Shaped winch = (Shaped) byPrefix(out, "slimefuntojei:sfm/net_winch/");
        assertEquals(Origin.UNSUPPORTED, winch.origin());
        Shaped table = assertInstanceOf(Shaped.class, byPrefix(out, "slimefuntojei:sfm/enhanced_crafting_table/"),
                "crafting-table multiblock keeps its grid");
        assertEquals(out.subList(1, 4).stream().map(Recipe::id).sorted().toList(), out.subList(1, 4).stream().map(Recipe::id).toList());
        assertEquals(Items.of("minecraft:stick"), table.cells().get(1));
        assertEquals("Crafted in the Enhanced Crafting Table", table.note().plain());
        assertEquals(2, stats.stats().get("machine"));
    }

    @Test
    void identicalWorkOfSeveralMachinesIsOneRecipe() throws Exception {
        Display ore = Display.plain("minecraft:iron_ore", 1), ingot = Display.plain("minecraft:iron_ingot", 1);
        Display sand = Display.plain("minecraft:sand", 1), glass = Display.plain("minecraft:glass", 1);
        List<SfMachineRecipe> machines = List.of(
                new SfMachineRecipe("ELECTRIC_FURNACE", "Electric Furnace", "Slimefun", List.of(ore), List.of(ingot), SfMachineRecipe.Kind.CONTAINER, true),
                new SfMachineRecipe("ELECTRIC_FURNACE", "Electric Furnace", "Slimefun", List.of(sand), List.of(glass), SfMachineRecipe.Kind.CONTAINER, true),
                new SfMachineRecipe("ELECTRIC_FURNACE_2", "Electric Furnace II", "Slimefun", List.of(ore), List.of(ingot), SfMachineRecipe.Kind.CONTAINER, true),
                new SfMachineRecipe("ELECTRIC_FURNACE_3", "Electric Furnace III", "Slimefun", List.of(ore), List.of(ingot), SfMachineRecipe.Kind.CONTAINER, true),
                new SfMachineRecipe("ELECTRIC_FURNACE_3", "Electric Furnace III", "Slimefun", List.of(ore), List.of(ingot), SfMachineRecipe.Kind.CONTAINER, true));
        Collector stats = new Collector();
        List<Recipe> out = run(cfg(""), List.of(), machines, stats);
        assertEquals(2, out.size(), "ore -> ingot once for all three tiers, sand -> glass once");
        Shapeless ingotWork = (Shapeless) out.stream().filter(r -> r.lockKey().contains("|")).findFirst().orElseThrow();
        Recipe glassWork = out.stream().filter(r -> !r.lockKey().contains("|")).findFirst().orElseThrow();
        assertTrue(ingotWork.id().matches("slimefuntojei:sfm/electric_furnace/[0-9a-f]{8}"), "first machine id in order: " + ingotWork.id());
        assertEquals("Processed in the Electric Furnace / Electric Furnace II / Electric Furnace III", ingotWork.note().plain());
        assertEquals("sf:ELECTRIC_FURNACE|sf:ELECTRIC_FURNACE_2|sf:ELECTRIC_FURNACE_3", ingotWork.lockKey());
        assertEquals("sf:ELECTRIC_FURNACE", glassWork.lockKey(), "one machine: its own key");
        assertEquals(2, stats.stats().get("machine"));
        assertEquals(2, stats.stats().get("machine_merged"));
        // locked only while every one of the machines is locked
        io.github.slimefuntojei.model.LockView tier2Unlocked = io.github.slimefuntojei.model.LockKeys.aware(k -> !k.equals("sf:ELECTRIC_FURNACE_2"));
        assertTrue(!tier2Unlocked.locked(ingotWork.lockKey()));
        assertTrue(tier2Unlocked.locked(glassWork.lockKey()));
        assertTrue(io.github.slimefuntojei.model.LockKeys.aware(k -> true).locked(ingotWork.lockKey()));
        // switched off: one recipe per machine
        List<Recipe> separate = run(cfg("sources:\n  slimefun:\n    merge-machine-recipes: false\n"), List.of(), machines, new Collector());
        assertEquals(4, separate.size(), "the exact duplicate of one machine is still listed once");
    }

    @Test
    void noNotCraftableEntryForWhatAMachineMakes() throws Exception {
        List<SfItemView> items = List.of(
                new SfItemView("FUEL", "Addon", sf("FUEL", "minecraft:paper", 1), "addon:refinery_output", "Refinery", null, null,
                        false, List.of()),
                new SfItemView("SALT", "Slimefun", sf("SALT", "minecraft:sugar", 1), "slimefun:geo_miner", "GEO Miner", null, null,
                        false, List.of()));
        List<SfMachineRecipe> machines = List.of(new SfMachineRecipe("REFINERY", "Refinery", "Addon",
                List.of(Display.plain("minecraft:coal", 1)), List.of(sf("FUEL", "minecraft:paper", 1)), SfMachineRecipe.Kind.CONTAINER, true));
        Collector stats = new Collector();
        List<Recipe> out = run(cfg(""), items, machines, stats);
        assertEquals(2, out.size());
        assertEquals("slimefuntojei:sfu/salt", out.get(0).id(), "SALT stays not craftable");
        assertTrue(out.get(1).id().matches("slimefuntojei:sfm/refinery/[0-9a-f]{8}"), "FUEL has the machine recipe only");
        assertEquals(1, stats.stats().get("unsupported_made_by_machine"));
        List<Recipe> excluded = run(cfg("sources:\n  slimefun:\n    exclude-items: ['SAL*']\n"), items, machines, new Collector());
        assertEquals(List.of(out.get(1).id()), excluded.stream().map(Recipe::id).toList(), "exclude-items wildcard, same id");
    }

    static Recipe byPrefix(List<Recipe> out, String prefix) {
        return out.stream().filter(r -> r.id().startsWith(prefix)).findFirst().orElseThrow(() -> new AssertionError(prefix));
    }

    /**
     * R2B-N1: Slimefun builds some machine lists in a different order on every start; the machine-work ids (and the
     * order of the machine work) must not depend on it, also for equal items with other names and for merged tiers.
     */
    @Test
    void machineWorkIdsDoNotDependOnTheListOrder() throws Exception {
        Display log = Display.plain("minecraft:oak_log", 1), planks = Display.plain("minecraft:oak_planks", 6);
        Display named = new Display("minecraft:oak_planks", 6, Text.legacy("&6Fine Planks"), false, List.of(), false, null, null, null);
        Display other = new Display("minecraft:oak_planks", 6, Text.legacy("&6Rough Planks"), false, List.of(), false, null, null, null);
        List<SfMachineRecipe> machines = new ArrayList<>();
        for (String wood : List.of("oak", "birch", "spruce", "jungle", "acacia", "dark_oak", "mangrove", "cherry")) {
            machines.add(new SfMachineRecipe("TABLE_SAW", "Table Saw", "Slimefun", List.of(Display.plain("minecraft:" + wood + "_log", 1)),
                    List.of(Display.plain("minecraft:" + wood + "_planks", 6)), SfMachineRecipe.Kind.MULTIBLOCK, true));
        }
        // same items, other display: equal hash, numbered by the full display
        machines.add(new SfMachineRecipe("TABLE_SAW", "Table Saw", "Slimefun", List.of(log), List.of(named), SfMachineRecipe.Kind.MULTIBLOCK, true));
        machines.add(new SfMachineRecipe("TABLE_SAW", "Table Saw", "Slimefun", List.of(log), List.of(other), SfMachineRecipe.Kind.MULTIBLOCK, true));
        for (String m : List.of("ELECTRIC_FURNACE", "ELECTRIC_FURNACE_2", "ELECTRIC_FURNACE_3")) {
            machines.add(new SfMachineRecipe(m, m, "Slimefun", List.of(Display.plain("minecraft:sand", 1)),
                    List.of(Display.plain("minecraft:glass", 1)), SfMachineRecipe.Kind.CONTAINER, true));
            machines.add(new SfMachineRecipe(m, m, "Slimefun", List.of(Display.plain("minecraft:cobblestone", 1)),
                    List.of(Display.plain("minecraft:stone", 1)), SfMachineRecipe.Kind.CONTAINER, true));
        }
        List<Recipe> first = run(cfg(""), List.of(), machines, new Collector());
        assertEquals(8 + 2 + 2, first.size(), "oak log -> planks is listed once per display: plain, fine, rough");
        assertEquals(first.size(), first.stream().map(Recipe::id).distinct().count());
        assertTrue(first.stream().anyMatch(r -> r.id().matches("slimefuntojei:sfm/table_saw/[0-9a-f]{8}_2")), "equal hashes get _2");
        java.util.Random rnd = new java.util.Random(42);
        for (int i = 0; i < 20; i++) {
            List<SfMachineRecipe> shuffled = new ArrayList<>(machines);
            Collections.shuffle(shuffled, rnd);
            List<Recipe> again = run(cfg(""), List.of(), shuffled, new Collector());
            assertEquals(first, again, "same recipes, same ids, same order after shuffle " + i);
        }
        Recipe glass = first.stream().filter(r -> r.result().item().equals("minecraft:glass")).findFirst().orElseThrow();
        assertTrue(glass.id().startsWith("slimefuntojei:sfm/electric_furnace/"), glass.id());
        assertEquals("Processed in the ELECTRIC_FURNACE / ELECTRIC_FURNACE_2 / ELECTRIC_FURNACE_3", glass.note().plain(),
                "merged machines in a stable order");
        // the hash is the content's, not the run's: the same pair alone gets the same id
        List<Recipe> alone = run(cfg(""), List.of(), List.of(machines.get(1)), new Collector());
        assertEquals(first.stream().filter(r -> r.result().item().equals("minecraft:birch_planks")).findFirst().orElseThrow().id(),
                alone.get(0).id());
    }

    @Test
    void recipeTypeNamesStripEnglish() throws Exception {
        assertEquals("增强型工作台", RecipeTypeNames.strip("&e增强型工作台 (Enhanced Crafting Table)"));
        assertEquals("Enhanced Crafting Table", RecipeTypeNames.strip("Enhanced Crafting Table"));
        assertEquals("(only)", RecipeTypeNames.strip("(only)"));
        Set<String> s = Set.of();
        assertTrue(s.isEmpty());
    }

    @Test
    void byProductsAreTranslatedItemNamesOrTheirOwnNames() throws Exception {
        Settings.Slimefun c = cfg("");
        Display brine = new Display("minecraft:potion", 1, Text.legacy("&bBrine"), false, List.of(), false, null, null,
                new Mark("sf:BRINE", "minecraft:potion", 1));
        List<SfMachineRecipe> machines = List.of(
                new SfMachineRecipe("CROP_GROWTH", "Crop Growth", "Slimefun", List.of(Display.plain("minecraft:wheat", 1)),
                        List.of(Display.plain("minecraft:wheat", 3), Display.plain("minecraft:wheat_seeds", 2),
                                brine, Display.plain("minecraft:pumpkin", 1)), SfMachineRecipe.Kind.CONTAINER, true));
        List<Recipe> out = new ArrayList<>();
        new SlimefunRecipeSource(c, TEXTS, PH, id -> id.equals("minecraft:pumpkin") ? "block.minecraft.pumpkin"
                : io.github.slimefuntojei.source.ItemConverter.fallbackTranslationKey(id))
                .collect(List.of(), machines, out, new HashSet<>(), new Collector());
        Text line = out.get(0).result().lore().get(0);
        assertEquals("Also produces: [item.minecraft.wheat_seeds] ×2, Brine, [block.minecraft.pumpkin]", line.plain());
        assertTrue(line.segs().stream().anyMatch(s -> "item.minecraft.wheat_seeds".equals(s.translate())));
        assertTrue(line.segs().stream().noneMatch(s -> s.text() != null && s.text().contains("minecraft:")), "no raw item ids");
        assertTrue(line.segs().stream().noneMatch(s -> "aqua".equals(s.color())), "the line's own style, not the name's colour");
        assertEquals("item.minecraft.bucket", io.github.slimefuntojei.source.ItemConverter.fallbackTranslationKey("minecraft:bucket"));
    }
}
