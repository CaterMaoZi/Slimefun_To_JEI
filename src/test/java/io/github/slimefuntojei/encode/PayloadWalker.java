// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Structural reader of a {@code fabric:recipe_sync} payload in the client's decode order (entries, recipe ids,
 * Fabric custom ingredients, DataComponentPatch, network NBT), for both wire layouts. The real proof is the offline
 * harness with the client's own codecs (tools/harness); this keeps the byte layout honest in CI.
 */
final class PayloadWalker {

    final List<String> recipes = new ArrayList<>();
    final List<String> names = new ArrayList<>();
    final List<String> lore = new ArrayList<>();
    final List<Integer> resultItems = new ArrayList<>();
    final List<Integer> storedEnchantments = new ArrayList<>();
    final List<Integer> resultCounts = new ArrayList<>();
    final List<Integer> maxStacks = new ArrayList<>();
    /** placeholderSlots: Locked cells with a name (custom ingredient); plainPlaceholderSlots: plain holder sets of it. */
    int custom, placeholderSlots, plainPlaceholderSlots, profiles, glints, models;

    private final Wire wire;
    private final Map<String, Integer> comps;
    private final int placeholderItem;
    private final In in;

    private PayloadWalker(byte[] payload, Wire wire, Map<String, Integer> comps, int placeholderItem) {
        this.wire = wire;
        this.comps = comps;
        this.placeholderItem = placeholderItem;
        this.in = new In(payload);
    }

    static PayloadWalker walk(byte[] payload, Wire wire, Map<String, Integer> comps, int placeholderItem) throws IOException {
        PayloadWalker w = new PayloadWalker(payload, wire, comps, placeholderItem);
        w.run();
        return w;
    }

    private void run() throws IOException {
        int entries = in.varInt();
        for (int e = 0; e < entries; e++) {
            String ser = in.utf();
            int n = in.varInt();
            assertTrue(n > 0, "empty group " + ser);
            for (int r = 0; r < n; r++) {
                String id = in.utf();
                recipes.add(ser + "|" + id);
                switch (ser) {
                    case "minecraft:crafting_shaped" -> {
                        header();
                        int width = in.varInt(), height = in.varInt(), cells = in.varInt();
                        assertEquals(width * height, cells, "cells");
                        for (int k = 0; k < cells; k++) ingredient(true);
                        result(wire == Wire.L1_21);
                        if (wire == Wire.L1_21) assertEquals(1, in.u8(), "showNotification");
                    }
                    case "minecraft:crafting_shapeless" -> {
                        header();
                        result(wire == Wire.L1_21);
                        int k = in.varInt();
                        assertTrue(k >= 1 && k <= 9, "ingredient count " + k);
                        for (int j = 0; j < k; j++) ingredient(false);
                    }
                    case "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking" -> {
                        header();
                        ingredient(false);
                        result(wire == Wire.L1_21);
                        in.skip(8);
                    }
                    case "minecraft:stonecutting" -> {
                        if (wire == Wire.L1_21) in.utf();
                        else assertEquals(1, in.u8());
                        ingredient(false);
                        result(wire == Wire.L1_21);
                    }
                    case "minecraft:smithing_transform" -> {
                        if (wire == Wire.V26) assertEquals(1, in.u8());
                        ingredient(true);
                        ingredient(false);
                        ingredient(true);
                        result(false);
                    }
                    default -> fail(ser);
                }
            }
        }
        assertEquals(in.b.length, in.i, "payload fully consumed");
    }

    private void header() throws IOException {
        if (wire == Wire.L1_21) {
            in.utf();
            int cat = in.varInt();
            assertTrue(cat >= 0 && cat <= 3);
        } else {
            assertEquals(1, in.u8(), "CommonInfo.showNotification");
            int cat = in.varInt();
            assertTrue(cat >= 0 && cat <= 3);
            in.utf();
        }
    }

    private void ingredient(boolean optional) throws IOException {
        int v = in.varInt();
        if (v == -1) {
            assertEquals("fabric:components", in.utf(), "custom type");
            custom++;
            int count = in.varInt() - 1;
            assertTrue(count >= 1, "base items");
            for (int k = 0; k < count; k++) if (in.varInt() == placeholderItem) placeholderSlots++;
            assertTrue(patch() > 0, "non-empty patch");
            return;
        }
        int count = v - 1;
        assertTrue(optional ? count >= 0 : count >= 1, "holder set size");
        for (int k = 0; k < count; k++) {
            int id = in.varInt();
            assertTrue(id > 0, "item id");
            if (id == placeholderItem && count == 1) plainPlaceholderSlots++;
        }
    }

    private void result(boolean countFirst) throws IOException {
        int a = in.varInt(), b = in.varInt();
        int item = countFirst ? b : a, count = countFirst ? a : b;
        assertTrue(item > 0 && count > 0, "item + count");
        resultItems.add(item);
        resultCounts.add(count);
        patch();
    }

    private int c(String k) {
        return comps.getOrDefault("minecraft:" + k, -100);
    }

    private int patch() throws IOException {
        int added = in.varInt();
        assertEquals(0, in.varInt(), "no removed components");
        for (int k = 0; k < added; k++) {
            int type = in.varInt();
            if (type == c("custom_name") || type == c("item_name")) {
                names.add(nbtText());
            } else if (type == c("lore")) {
                int lines = in.varInt();
                for (int j = 0; j < lines; j++) lore.add(nbtText());
            } else if (type == c("enchantment_glint_override")) {
                if (in.u8() == 1) glints++;
            } else if (type == c("item_model")) {
                assertTrue(in.utf().contains(":"), "model id");
                models++;
            } else if (type == c("profile")) {
                profiles++;
                assertEquals(0, in.u8(), "partial profile");
                assertEquals(0, in.u8(), "no name");
                if (in.u8() == 1) in.skip(16);
                assertEquals(1, in.varInt());
                assertEquals("textures", in.utf());
                in.utf();
                if (in.u8() == 1) in.utf();
                in.skip(4);
            } else if (type == c("stored_enchantments")) {
                int n = in.varInt();
                for (int j = 0; j < n; j++) {
                    storedEnchantments.add(in.varInt());
                    assertEquals(1, in.varInt(), "level");
                }
            } else if (type == c("tooltip_display")) {
                in.u8();
                int n = in.varInt();
                for (int j = 0; j < n; j++) in.varInt();
            } else if (type == c("max_stack_size")) {
                maxStacks.add(in.varInt());
            } else if (type == c("rarity")) {
                in.varInt();
            } else {
                fail("component " + type);
            }
        }
        return added;
    }

    /** Network NBT text: plain text (text fields concatenated). */
    private String nbtText() throws IOException {
        int type = in.u8();
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(in.b, in.i, in.b.length - in.i));
        int before = d.available();
        String out;
        if (type == 8) {
            out = d.readUTF().replaceAll("§.", "");
        } else {
            assertEquals(10, type, "compound");
            StringBuilder b = new StringBuilder();
            compound(d, b);
            out = b.toString();
        }
        in.i += before - d.available();
        return out;
    }

    private static void compound(DataInputStream d, StringBuilder out) throws IOException {
        while (true) {
            int t = d.readUnsignedByte();
            if (t == 0) return;
            String key = d.readUTF();
            payload(d, t, key, out);
        }
    }

    private static void payload(DataInputStream d, int t, String key, StringBuilder out) throws IOException {
        switch (t) {
            case 1 -> d.readByte();
            case 8 -> {
                String v = d.readUTF();
                if (key.equals("text")) out.append(v);
            }
            case 9 -> {
                int et = d.readUnsignedByte();
                int n = d.readInt();
                for (int k = 0; k < n; k++) payload(d, et, "", out);
            }
            case 10 -> compound(d, out);
            default -> fail("nbt type " + t);
        }
    }

    static final class In {
        final byte[] b;
        int i;

        In(byte[] b) {
            this.b = b;
        }

        int u8() {
            return b[i++] & 0xFF;
        }

        int varInt() {
            int v = 0, s = 0, x;
            do {
                x = u8();
                v |= (x & 0x7F) << s;
                s += 7;
            } while ((x & 0x80) != 0);
            return v;
        }

        String utf() {
            int n = varInt();
            String s = new String(b, i, n, StandardCharsets.UTF_8);
            i += n;
            return s;
        }

        void skip(int n) {
            i += n;
        }
    }
}
