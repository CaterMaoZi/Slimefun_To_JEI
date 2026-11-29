// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.ids.MapIdTable;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Mark;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.search.MarkerKeys;
import io.github.slimefuntojei.target.fabric.PayloadNotes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static io.github.slimefuntojei.encode.PayloadEncoderTest.COMPS;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.PH;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Payload size budget: what each detail level gives up, and that machine work goes last and only partly. */
class PayloadBudgetTest {

    static Display named(String name, int loreLines) {
        List<Text> lore = new ArrayList<>();
        for (int i = 0; i < loreLines; i++) lore.add(Text.legacy("&7a fairly long description line number " + i + " of " + name));
        return new Display("minecraft:paper", 1, Text.legacy("&6" + name), false, lore, false, null, null, null);
    }

    static Shaped item(int i) {
        return new Shaped("slimefuntojei:sf/item_" + i, "", Recipe.MISC, 3, 3,
                Collections.nCopies(9, Named.of(named("Part " + i, 0))), named("Item " + i, 6),
                Text.legacy("&eCrafted in the Table"), "sf:ITEM_" + i, Origin.SLIMEFUN);
    }

    static Shapeless work(int i) {
        return new Shapeless("slimefuntojei:sfm/machine/" + i, "", Recipe.MISC, List.of(Named.of(named("Input " + i, 0))),
                named("Output " + i, 6), Text.legacy("&eProcessed in the Machine"), "sf:MACHINE", true, Origin.MACHINE);
    }

    static RecipeSet set(int items, int works) {
        List<Recipe> r = new ArrayList<>();
        for (int i = 0; i < items; i++) r.add(item(i));
        for (int i = 0; i < works; i++) r.add(work(i));
        return new RecipeSet(r, Map.of(), List.of());
    }

    @Test
    void compactLockedGridNamesOnlyTheCentreCell() throws Exception {
        RecipeSet s = set(1, 0);
        for (int level = 0; level <= Detail.MAX_LEVEL; level++) {
            CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids(777), Detail.of(level), SearchOptions.DEFAULT, PH, false);
            PayloadWalker w = PayloadWalker.walk(c.assemble(k -> true), Wire.V26, COMPS, 20);
            boolean compact = Detail.of(level).compactLock();
            assertEquals(compact ? 1 : 9, w.placeholderSlots, "named Locked cells at level " + level);
            assertEquals(compact ? 8 : 0, w.plainPlaceholderSlots, "plain black wool cells at level " + level);
            assertEquals(compact ? 1 : 9, w.names.stream().filter("Locked"::equals).count());
            assertTrue(w.lore.contains("Crafted in the Table"), "machine line kept at level " + level);
        }
        assertTrue(Detail.of(3).compactLock() && !Detail.of(2).compactLock());
    }

    @Test
    void resultLoreGoesBeforeMachineWork() {
        // fits only once the result lore is gone (levels 4+), with every machine-work recipe
        RecipeSet s = set(20, 40);
        MapIdTable ids = ids(777);
        int level4 = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(4), SearchOptions.DEFAULT, PH, false).worstCaseSize();
        int level3 = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(3), SearchOptions.DEFAULT, PH, false).worstCaseSize();
        assertTrue(level4 < level3);
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(s, ids, SearchOptions.DEFAULT, PH, false, level4);
        assertEquals(4, c.detail().level());
        assertEquals(40, c.optionalKept());
        assertEquals(0, c.optionalDropped());
    }

    @Test
    void machineWorkIsCutOnlyAsFarAsNeeded() throws Exception {
        RecipeSet s = set(20, 40);
        MapIdTable ids = ids(777);
        CompiledPayload none = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(Detail.MAX_LEVEL), SearchOptions.DEFAULT, PH, false);
        CompiledPayload all = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(Detail.MAX_LEVEL - 1), SearchOptions.DEFAULT, PH, false);
        assertEquals(0, none.optionalKept());
        assertEquals(40, all.optionalKept());
        int limit = (none.worstCaseSize() + all.worstCaseSize()) / 2;
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(s, ids, SearchOptions.DEFAULT, PH, false, limit);
        assertEquals(Detail.MAX_LEVEL, c.detail().level());
        assertTrue(c.worstCaseSize() <= limit, c.worstCaseSize() + " > " + limit);
        assertTrue(c.optionalKept() > 10 && c.optionalKept() < 40, "kept " + c.optionalKept());
        assertEquals(40, c.optionalTotal());
        assertEquals(40 - c.optionalKept(), c.optionalDropped());
        assertEquals(20 + c.optionalKept(), c.recipes(), "every item recipe stays");
        PayloadWalker w = PayloadWalker.walk(c.assemble(LockView.NONE), Wire.V26, COMPS, 20);
        assertEquals(c.recipes(), w.recipes.size());
        assertTrue(w.recipes.contains("minecraft:crafting_shapeless|slimefuntojei:sfm/machine/0"), "kept in collection order");
        // NeoForge framing too
        CompiledPayload n = PayloadFormat.NEOFORGE_RECIPE_CONTENT.compileWithin(s, ids, SearchOptions.DEFAULT, PH, false, limit);
        assertTrue(n.worstCaseSize() <= limit);
        assertTrue(n.assemble(k -> true).length <= limit && n.assemble(LockView.NONE).length <= limit);
    }

    @Test
    void resultAboveTheItemStackSizeCarriesMaxStackSize() throws Exception {
        Display potion = Display.plain("minecraft:paper", 4).withStackLimit(1);       // e.g. a potion ×4
        Shapeless r = new Shapeless("slimefuntojei:sf/milk", "", Recipe.MISC, List.of(Items.of("minecraft:stone")), potion,
                null, null, false, Origin.SLIMEFUN);
        for (int protocol : List.of(774, 777)) {
            Wire wire = Wire.forProtocol(protocol);
            CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compile(PayloadEncoderTest.set(r), ids(protocol), Detail.of(0),
                    SearchOptions.DEFAULT, PH, false);
            PayloadWalker w = PayloadWalker.walk(c.assemble(LockView.NONE), wire, COMPS, 20);
            assertEquals(List.of(4), w.resultCounts);
            assertEquals(List.of(4), w.maxStacks, "max_stack_size lets the client hold the stack");
        }
        // within the stack size: nothing added
        Shapeless fine = new Shapeless("slimefuntojei:sf/paper", "", Recipe.MISC, List.of(Items.of("minecraft:stone")),
                Display.plain("minecraft:paper", 4).withStackLimit(64), null, null, false, Origin.SLIMEFUN);
        PayloadWalker w = PayloadWalker.walk(PayloadFormat.FABRIC_RECIPE_SYNC.compile(PayloadEncoderTest.set(fine), ids(777),
                Detail.of(0), SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE), Wire.V26, COMPS, 20);
        assertTrue(w.maxStacks.isEmpty());
        // a client without the component: the count is clamped instead of shown as an empty slot
        Map<String, Integer> noMax = new HashMap<>(COMPS);
        noMax.remove("minecraft:max_stack_size");
        MapIdTable old = new MapIdTable(777, PayloadEncoderTest.ITEMS, noMax, "test");
        PayloadWalker wo = PayloadWalker.walk(PayloadFormat.FABRIC_RECIPE_SYNC.compile(PayloadEncoderTest.set(r), old, Detail.of(0),
                SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE), Wire.V26, noMax, 20);
        assertEquals(List.of(1), wo.resultCounts);
    }

    // ------------------------------------------------------------------ R1A-N1 / R1B-N1 / R1B-N2

    /** Machine work whose result is a custom item with a live search marker (real result + marker copy). */
    static Shapeless markedWork(int i) {
        Display d = named("Output " + i, 6).withMark(new Mark("sf:OUT_" + i, "minecraft:paper", 1));
        return new Shapeless("slimefuntojei:sfm/machine/" + i, "", Recipe.MISC, List.of(Named.of(named("Input " + i, 0))),
                d, Text.legacy("&eProcessed in the Machine"), "sf:MACHINE", true, Origin.MACHINE);
    }

    static RecipeSet markedSet(int items, int works) {
        List<Recipe> r = new ArrayList<>();
        for (int i = 0; i < items; i++) r.add(item(i));
        for (int i = 0; i < works; i++) r.add(markedWork(i));
        return new RecipeSet(r, Map.of(), List.of());
    }

    static MapIdTable markerIds(int works) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < works; i++) m.put(MarkerKeys.enchantmentKey("sf:OUT_" + i), 45 + i);
        return ids(777).withEnchantments(m);
    }

    /** Payload entries per source recipe of the machine work in {@code c}. */
    static Map<String, Integer> machineEntries(CompiledPayload c) {
        Map<String, Integer> n = new LinkedHashMap<>();
        for (CompiledPayload.Entry e : c.entries()) if (e.optional()) n.merge(e.recipe(), 1, Integer::sum);
        return n;
    }

    @Test
    void searchMarkerCopiesDoNotCountAsMachineWork() {
        CompiledPayload all = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(markedSet(20, 40), markerIds(40),
                SearchOptions.DEFAULT, PH, false, PayloadFormat.MAX_ALLOWED_BYTES);
        assertEquals(20 + 80, all.recipes(), "every machine recipe twice: real result and marker copy");
        assertEquals(40, all.optionalTotal());
        assertEquals(40, all.optionalKept(), "recipes, not entries");
        assertEquals(40, all.optionalMarkerCopies());
        assertEquals(0, all.optionalDropped());
        assertNull(PayloadNotes.machineWorkCut("fabric-jei", 777, all));
        assertEquals("", PayloadNotes.machineWorkStatus(Map.of(777, all)));
        Map<String, Object> meta = new LinkedHashMap<>();
        PayloadNotes.dumpMeta(meta, all);
        assertEquals("40/40", meta.get("machineWork"), "the sidecar counts recipes (was \"80/40\")");
        assertEquals(40, meta.get("machineWorkMarkerCopies"));
        assertEquals(0, meta.get("machineWorkCut"));
    }

    @Test
    void aSmallCutWithMarkersIsReportedPerRecipe() throws Exception {
        RecipeSet s = markedSet(20, 40);
        MapIdTable ids = markerIds(40);
        int full = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(Detail.MAX_LEVEL - 1), SearchOptions.DEFAULT, PH, false)
                .worstCaseSize();
        // one byte short: exactly one recipe (both of its entries) has to go, far fewer than the 40 marker copies
        CompiledPayload one = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(s, ids, SearchOptions.DEFAULT, PH, false, full - 1);
        assertEquals(Detail.MAX_LEVEL, one.detail().level());
        assertEquals(39, one.optionalKept());
        assertEquals(1, one.optionalDropped());
        assertEquals(20 + 78, one.recipes(), "the dropped recipe's real entry and marker copy went together");
        machineEntries(one).forEach((id, n) -> assertEquals(2, n, id + " kept with both entries"));
        String warn = PayloadNotes.machineWorkCut("fabric-jei", 777, one);
        assertNotNull(warn, "a cut smaller than the number of marker copies still warns");
        assertTrue(warn.contains("1 of 40 machine-work recipes are not sent"), warn);
        assertTrue(PayloadNotes.machineWorkStatus(Map.of(777, one)).contains("{777=39/40}"));
        Map<String, Object> meta = new LinkedHashMap<>();
        PayloadNotes.dumpMeta(meta, one);
        assertEquals("39/40", meta.get("machineWork"));
        assertEquals(1, meta.get("machineWorkCut"));
        // a larger cut: about a quarter of the machine work
        int perRecipe = (full - PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids, Detail.of(Detail.MAX_LEVEL), SearchOptions.DEFAULT,
                PH, false).worstCaseSize()) / 40;
        CompiledPayload more = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(s, ids, SearchOptions.DEFAULT, PH, false,
                full - 10 * perRecipe);
        assertTrue(more.optionalDropped() >= 9 && more.optionalDropped() <= 11, "dropped " + more.optionalDropped());
        assertEquals(40 - more.optionalDropped(), more.optionalKept());
        assertEquals(more.optionalKept(), more.optionalMarkerCopies());
        assertEquals(20 + 2 * more.optionalKept(), more.recipes());
        assertTrue(PayloadNotes.machineWorkCut("fabric-jei", 777, more).contains(more.optionalDropped() + " of 40 "));
        PayloadWalker w = PayloadWalker.walk(more.assemble(LockView.NONE), Wire.V26, COMPS, 20);
        assertEquals(more.recipes(), w.recipes.size(), "the trimmed payload decodes completely");
    }

    @Test
    void machineWorkAnOlderClientCannotShowIsNotASizeCut() {
        List<Recipe> r = new ArrayList<>();
        for (int i = 0; i < 5; i++) r.add(item(i));
        for (int i = 0; i < 10; i++) r.add(work(i));
        for (int i = 0; i < 3; i++) {                     // an item this client version does not have
            r.add(new Shapeless("slimefuntojei:sfm/new_machine/" + i, "", Recipe.MISC, List.of(Items.of("minecraft:cinnabar")),
                    named("New " + i, 0), Text.legacy("&eProcessed in the New Machine"), "sf:NEW", true, Origin.MACHINE));
        }
        RecipeSet s = new RecipeSet(r, Map.of(), List.of());
        for (PayloadFormat f : PayloadFormat.values()) {
            CompiledPayload c = f.compileWithin(s, ids(777), SearchOptions.DEFAULT, PH, false, PayloadFormat.MAX_ALLOWED_BYTES);
            assertEquals(0, c.detail().level());
            assertEquals(10, c.optionalTotal(), f + ": only machine work this client can be sent");
            assertEquals(3, c.optionalUnencodable());
            assertEquals(0, c.optionalDropped());
            assertEquals(3, c.skipped());
            assertNull(PayloadNotes.machineWorkCut(f.name(), 777, c), "no payload.max-bytes WARNING");
            String info = PayloadNotes.machineWorkUnencodable(f.name(), 777, c);
            assertNotNull(info);
            assertTrue(info.contains("3 machine-work recipes use items or data this client version does not have"), info);
            assertTrue(info.contains("slimefuntojei:sfm/new_machine/0"), info);
            String status = PayloadNotes.machineWorkStatus(Map.of(777, c));
            assertFalse(status.contains("WARNING"), status);
            assertTrue(status.contains("{777=3}"), status);
        }
        // a level that leaves machine work out counts it the same way (all of it cut by that level)
        CompiledPayload none = PayloadFormat.FABRIC_RECIPE_SYNC.compile(s, ids(777), Detail.of(Detail.MAX_LEVEL), SearchOptions.DEFAULT,
                PH, false);
        assertEquals(10, none.optionalTotal());
        assertEquals(3, none.optionalUnencodable());
        assertEquals(10, none.optionalDropped());
    }

    @Test
    void playerLineShowsOnlyThatProtocol() {
        CompiledPayload c = PayloadFormat.FABRIC_RECIPE_SYNC.compileWithin(markedSet(2, 3), markerIds(3), SearchOptions.DEFAULT,
                PH, false, PayloadFormat.MAX_ALLOWED_BYTES);
        String line = PayloadNotes.player(774, c, "on", 1234, "");
        assertEquals("protocol 774, detail 0, 1234 bytes sent, markers on, machine work 3/3 (+3 marker copies)", line);
        assertEquals("protocol 774, detail 0, nothing sent yet, markers on, machine work 3/3 (+3 marker copies); login only",
                PayloadNotes.player(774, c, "on", 0, "login only"));
    }
}
