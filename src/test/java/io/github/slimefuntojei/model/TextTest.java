// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextTest {

    @Test
    void legacyColourIsNotItalic() {
        Text t = Text.legacy("&9Copper Wire");
        assertEquals(1, t.segs().size());
        assertEquals("blue", t.segs().get(0).color());
        assertEquals(0, t.segs().get(0).italic());
        assertEquals("Copper Wire", t.plain());
    }

    @Test
    void legacyHexAndDecorations() {
        Text hex = Text.legacy("&x&f&f&0&0&a&a海&l盐");
        assertEquals(2, hex.segs().size());
        assertEquals("#FF00AA", hex.segs().get(0).color());
        assertEquals(1, hex.segs().get(1).bold());
        assertEquals("海盐", hex.plain());
    }

    @Test
    void resetAndTrailingAmpersand() {
        assertEquals("ab", Text.legacy("a&rb").plain());
        assertEquals("100&", Text.legacy("100&").plain());
        assertEquals("Enhanced Crafting Table", Text.stripLegacy("§eEnhanced Crafting Table "));
    }

    @Test
    void mergedJoinsSameStyle() {
        Text t = new Text(List.of(Seg.plain("ab", "red", (byte) 0), Seg.plain("cd", "red", (byte) 0), Seg.plain("e", "blue", (byte) 0)));
        Text m = t.merged();
        assertEquals(2, m.segs().size());
        assertEquals("abcd", m.segs().get(0).text());
    }

    @Test
    void segNeverHasBothTextAndTranslate() {
        Seg s = new Seg("x", "key", null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET);
        assertNull(s.translate());
        Seg empty = new Seg(null, null, null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET);
        assertEquals("", empty.text());
        assertTrue(new Text(List.of(empty)).isEmpty());
    }

    @Test
    void withNotePutsMachineLineFirst() {
        Display d = new Display("minecraft:paper", 2, Text.of("Name"), false, List.of(Text.of("own lore")), false, null, null, null);
        Display n = d.withNote(Text.of("Crafted in the Enhanced Crafting Table"));
        assertEquals(2, n.lore().size());
        assertEquals("Crafted in the Enhanced Crafting Table", n.lore().get(0).plain());
        assertEquals("own lore", n.lore().get(1).plain());
        assertEquals(d, d.withNote(null));
        assertEquals(99, d.withCount(500).count());
        assertEquals(1, d.withCount(0).count());
    }

    @Test
    void recipeIdsAreSanitisedAndUnique() {
        Set<String> used = new HashSet<>();
        assertEquals("slimefuntojei:sf/copper_wire", RecipeIds.unique("slimefuntojei:sf/COPPER_WIRE", used));
        assertEquals("slimefuntojei:sf/copper_wire_2", RecipeIds.unique("slimefuntojei:sf/copper_wire", used));
        assertEquals("slimefuntojei:a_b", RecipeIds.unique("a b", used));
        assertEquals("slimefuntojei:recipe", RecipeIds.unique(":", used));
        assertEquals("my_plugin:x_y/z", RecipeIds.sanitize("My Plugin:X Y/Z"));
    }

    @Test
    void placeholdersBuildUnsupportedGrid() {
        Placeholders ph = Placeholders.of(Text.of("Locked"), Text.of("hint"), Text.of("locked line"), Text.of("Not craftable"));
        assertEquals(List.of(Placeholders.LOCKED_ITEM), ph.locked().base());
        assertEquals("Locked", ph.locked().look().name().plain());
        Shaped s = ph.unsupportedRecipe("slimefuntojei:sfu/x", Display.plain("minecraft:stone", 1), Text.of("Obtained by: GEO"), null);
        assertEquals(9, s.cells().size());
        assertEquals(Origin.UNSUPPORTED, s.origin());
        assertNull(s.lockKey());
        Named cell = (Named) s.cells().get(0);
        assertEquals(List.of(Placeholders.UNSUPPORTED_ITEM), cell.base());
        assertEquals("Obtained by: GEO", cell.look().lore().get(0).plain());
    }

    @Test
    void grid3x3LayoutAndLockView() {
        Shapeless one = new Shapeless("a:b", "", Recipe.MISC, List.of(Items.of("minecraft:stone")), Display.plain("minecraft:stone", 1),
                null, null, false, Origin.SERVER);
        assertEquals(Items.of("minecraft:stone"), Recipes.grid3x3(one).get(4));
        Shaped two = new Shaped("a:c", "", 0, 2, 1, List.of(Items.of("minecraft:stone"), Items.of("minecraft:dirt")),
                Display.plain("minecraft:stone", 1), null, null, null);
        List<Ingr> g = Recipes.grid3x3(two);
        assertEquals(Items.of("minecraft:dirt"), g.get(1));
        assertNull(g.get(3));
        LockView v = LockView.of(Set.of("sf:A"));
        assertTrue(v.locked("sf:A"));
        LockView snap = (k -> k.startsWith("sf:"));
        assertEquals(Set.of(), Set.copyOf(new HashSet<>(List.of())));
        assertTrue(snap.snapshot(List.of("sf:X", "mc:y")).locked("sf:X"));
    }
}
