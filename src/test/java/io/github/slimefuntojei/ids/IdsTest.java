// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import io.github.slimefuntojei.ids.via.ViaIds;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdsTest {

    @Test
    void verifiedParsesAndDefaultsToNothing() throws Exception {
        Verified v = Verified.parse("""
                format: 1
                fabric-jei: [774, "776", 777]
                neoforge-jei: []
                search-markers: [777]
                datapack-formats: [107]
                via-steps: ["776>777"]
                """);
        assertEquals(Set.of(774, 776, 777), v.fabricJei());
        assertEquals(Set.of(777), v.searchMarkers());
        assertEquals(Set.of("776>777"), v.viaSteps());
        assertEquals("776>774", Verified.step(776, 774));
        Verified shipped = Verified.load();
        assertTrue(shipped.fabricJei().stream().allMatch(p -> p >= 773 && p <= 777), "shipped list only names known protocols");
        assertThrows(Exception.class, () -> Verified.parse("format: 2\n"));
    }

    // ---- fake Via mapping data (same reflective shape as Via's MappingData / FullMappings)

    public static final class FakeFull {
        final Map<Integer, String> unmapped, mapped;
        final Map<Integer, Integer> map;

        FakeFull(Map<Integer, String> unmapped, Map<Integer, Integer> map, Map<Integer, String> mapped) {
            this.unmapped = unmapped;
            this.map = map;
            this.mapped = mapped;
        }

        public int getNewId(int id) {
            return map.getOrDefault(id, -1);
        }

        public String identifier(int id) {
            return unmapped.get(id);
        }

        public String mappedIdentifier(int id) {
            return mapped.get(id);
        }
    }

    public static final class FakeData {
        final FakeFull items, comps;

        FakeData(FakeFull items, FakeFull comps) {
            this.items = items;
            this.comps = comps;
        }

        public int getNewItemId(int id) {
            return items.getNewId(id);
        }

        public FakeFull getFullItemMappings() {
            return items;
        }

        public FakeFull getDataComponentSerializerMappings() {
            return comps;
        }
    }

    static MapIdTable server() {
        Map<String, Integer> items = new HashMap<>();
        String[] names = {"minecraft:air", "minecraft:iron_ingot", "minecraft:stripped_oak_log", "minecraft:barrier",
                "minecraft:player_head", "minecraft:diamond_sword", "minecraft:paper", "minecraft:new_thing", "minecraft:stone",
                "minecraft:dirt", "minecraft:sand", "minecraft:gravel", "minecraft:glass", "minecraft:oak_log", "minecraft:oak_planks",
                "minecraft:stick", "minecraft:coal", "minecraft:diamond", "minecraft:emerald", "minecraft:gold_ingot"};
        for (int i = 0; i < names.length; i++) items.put(names[i], i);
        return new MapIdTable(776, items, Map.of("minecraft:custom_name", 6, "minecraft:lore", 11, "minecraft:gone", 50), "server registry");
    }

    static FakeData step(MapIdTable from, Map<String, Integer> clientItems, Map<String, String> lookAlike) {
        Map<Integer, String> unmapped = new HashMap<>();
        Map<Integer, Integer> map = new HashMap<>();
        Map<Integer, String> mapped = new HashMap<>();
        for (Map.Entry<String, Integer> e : from.items().entrySet()) {
            unmapped.put(e.getValue(), e.getKey());
            String target = lookAlike.getOrDefault(e.getKey(), e.getKey());
            Integer cid = clientItems.get(target);
            if (cid != null) map.put(e.getValue(), cid);
        }
        for (Map.Entry<String, Integer> e : clientItems.entrySet()) mapped.put(e.getValue(), e.getKey());
        FakeFull comps = new FakeFull(Map.of(6, "custom_name", 11, "lore"), Map.of(6, 7, 11, 12),
                Map.of(7, "custom_name", 12, "lore"));
        return new FakeData(new FakeFull(unmapped, map, mapped), comps);
    }

    @Test
    void composeKeepsNamesDropsLookAlikesAndAir() throws Exception {
        MapIdTable nat = server();
        Map<String, Integer> client = new HashMap<>();
        for (Map.Entry<String, Integer> e : nat.items().entrySet()) {
            if (!e.getKey().equals("minecraft:new_thing")) client.put(e.getKey(), e.getValue() + 100);
        }
        client.put("minecraft:air", 0);
        // ViaBackwards maps an item the old client lacks to a look-alike: must be dropped, never sent as the look-alike
        FakeData d = step(nat, client, Map.of("minecraft:new_thing", "minecraft:paper"));
        MapIdTable t = ViaIds.compose(nat, 774, List.of(d), "Via 776>774");
        assertEquals(101, t.item("minecraft:iron_ingot"));
        assertEquals(-1, t.item("minecraft:new_thing"), "look-alike dropped");
        assertEquals(0, t.item("minecraft:air"));
        assertEquals(7, t.component("minecraft:custom_name"));
        assertEquals(-1, t.component("minecraft:gone"));
        assertTrue(t.source().contains("1 unmapped"));
    }

    @Test
    void composeRejectsWrongDirectionAndIncompleteMappings() {
        MapIdTable nat = server();
        Map<String, Integer> client = new HashMap<>();
        for (Map.Entry<String, Integer> e : nat.items().entrySet()) client.put(e.getKey(), e.getValue());
        FakeData good = step(nat, client, Map.of());
        // wrong direction: the unmapped side names do not match the server numbering
        FakeFull shifted = new FakeFull(Map.of(1, "minecraft:stone"), good.items.map, good.items.mapped);
        assertThrows(IllegalStateException.class, () -> ViaIds.compose(nat, 777, List.of(new FakeData(shifted, good.comps)), "x"));
        // fewer than 90 % of the items map
        FakeData sparse = step(nat, Map.of("minecraft:iron_ingot", 1, "minecraft:stripped_oak_log", 2, "minecraft:barrier", 3,
                "minecraft:player_head", 4, "minecraft:diamond_sword", 5), Map.of());
        assertThrows(IllegalStateException.class, () -> ViaIds.compose(nat, 777, List.of(sparse), "x"));
        // no lore mapping
        FakeData noLore = new FakeData(good.items, new FakeFull(Map.of(6, "custom_name"), Map.of(6, 6), Map.of(6, "custom_name")));
        assertThrows(IllegalStateException.class, () -> ViaIds.compose(nat, 777, List.of(noLore), "x"));
    }

    @Test
    void enchantmentOrderGuard() throws Exception {
        assertEquals("no Via steps", ViaIds.enchantmentOrderKept(List.of()));
        assertEquals(null, ViaIds.enchantmentOrderKept(List.of(new Object() {
            @SuppressWarnings("unused")
            public Object getRegistryDataRewriter() {
                return null;
            }
        })));
        String unknown = ViaIds.enchantmentOrderKept(List.of(new Object() {
            @SuppressWarnings("unused")
            public Object getRegistryDataRewriter() {
                return new Object();
            }
        }));
        assertTrue(unknown.contains("unknown registry rewriter"));
    }
}
