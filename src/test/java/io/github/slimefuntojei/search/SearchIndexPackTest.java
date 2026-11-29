// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.search;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Mark;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SearchIndexPackTest {

    static Display sf(String id, String name) {
        return new Display("minecraft:paper", 1, Text.legacy(name), false, List.of(), false, null, null,
                new Mark("sf:" + id, "minecraft:paper", 1));
    }

    @Test
    void markerKeys() {
        assertEquals("slimefuntojei:zz_sf2jei/sf/copper_wire", MarkerKeys.enchantmentKey("sf:COPPER_WIRE"));
        assertTrue(MarkerKeys.enchantmentPath("sf:lower_case").matches("zz_sf2jei/sf/lower_case_[0-9a-f]{8}"), "case collision guard");
        assertTrue(MarkerKeys.enchantmentPath("sf:A B").matches("zz_sf2jei/sf/a_b_[0-9a-f]{8}"));
        assertTrue(MarkerKeys.isMarker("slimefuntojei:zz_sf2jei/sf/x"));
        assertFalse(MarkerKeys.isMarker("minecraft:sharpness"));
        assertFalse(MarkerKeys.isMarker("slimefuntojei:other"));
        assertTrue("zz_sf2jei/".compareTo("wind_burst") > 0, "sorts after every vanilla enchantment path");
    }

    @Test
    void entriesFromResultsAndIngredients() {
        Recipe r = new Shapeless("a:b", "", 3, List.of(new Named(List.of("minecraft:paper"), sf("WIRE", "&6Wire")), Items.of("minecraft:stone")),
                sf("MAGNET", "&cMagnet"), null, null, false, Origin.SLIMEFUN);
        List<SearchIndexPack.Entry> e = SearchIndexPack.entries(List.of(r));
        assertEquals(List.of("sf:MAGNET", "sf:WIRE"), e.stream().map(SearchIndexPack.Entry::mark).toList());
    }

    @Test
    void packFilesAndJson() {
        SearchIndexPack.Pack p = SearchIndexPack.files(List.of(new SearchIndexPack.Entry("sf:WIRE", Text.legacy("&6铜线")),
                new SearchIndexPack.Entry("sf:BAD", Text.legacy("&k???")),
                new SearchIndexPack.Entry("sf:WIRE", Text.legacy("dup"))), 107, "desc", "readme");
        assertEquals(1, p.entries());
        assertEquals(1, p.skipped().size());
        String json = new String(p.files().get("data/slimefuntojei/enchantment/zz_sf2jei/sf/wire.json"), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"description\": {\"color\": \"gold\", \"text\": \"\\u94dc\\u7ebf\"}"), json);
        assertTrue(json.contains("\"supported_items\": []"));
        assertTrue(json.chars().allMatch(c -> c < 0x80), "ASCII only");
        String meta = new String(p.files().get("pack.mcmeta"), StandardCharsets.UTF_8);
        assertTrue(meta.contains("\"min_format\": 107") && meta.contains("\"max_format\": 107"));
        String old = SearchIndexPack.packMcmeta(48, "d");
        assertTrue(old.contains("\"pack_format\": 48"));
        assertNull(SearchIndexPack.descriptionJson(new Text(List.of(new Seg(null, "item.minecraft.stone", null, Seg.UNSET,
                Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET)))));
        assertEquals("{\"extra\": [{\"color\": \"red\", \"text\": \"a\"}, {\"text\": \"b\"}], \"text\": \"\"}",
                SearchIndexPack.descriptionJson(Text.legacy("&ca&rb")));
    }

    @Test
    void writeIsIdempotentAndOnlyTouchesItsFolder(@TempDir Path tmp) throws Exception {
        Path dir = tmp.resolve("slimefuntojei_index");
        Path other = tmp.resolve("other_pack.json");
        Files.writeString(other, "keep");
        SearchIndexPack.Pack p = SearchIndexPack.files(List.of(new SearchIndexPack.Entry("sf:A", Text.of("A")),
                new SearchIndexPack.Entry("sf:B", Text.of("B"))), 107, "d", "r");
        SearchIndexPack.Written w1 = SearchIndexPack.write(dir, p.files());
        assertEquals(4, w1.written());
        assertFalse(SearchIndexPack.write(dir, p.files()).changed(), "unchanged content is not rewritten");
        SearchIndexPack.Pack q = SearchIndexPack.files(List.of(new SearchIndexPack.Entry("sf:A", Text.of("A"))), 107, "d", "r");
        SearchIndexPack.Written w2 = SearchIndexPack.write(dir, q.files());
        assertEquals(1, w2.deleted());
        assertFalse(Files.exists(dir.resolve("data/slimefuntojei/enchantment/zz_sf2jei/sf/b.json")));
        assertEquals("keep", Files.readString(other));
        try (var s = Files.walk(dir)) {
            assertTrue(s.noneMatch(f -> f.toString().endsWith(".tmp")));
        }
        SortedMap<String, byte[]> evil = new TreeMap<>(q.files());
        evil.put("../escape.json", new byte[]{1});
        assertThrows(java.io.IOException.class, () -> SearchIndexPack.write(dir, evil));
        assertFalse(Files.exists(tmp.resolve("escape.json")));
    }
}
