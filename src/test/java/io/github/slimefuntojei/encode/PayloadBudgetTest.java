// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.ids.MapIdTable;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Text;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static io.github.slimefuntojei.encode.PayloadEncoderTest.COMPS;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.PH;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.ids;
import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
