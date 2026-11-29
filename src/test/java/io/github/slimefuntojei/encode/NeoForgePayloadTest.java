// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Text;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static io.github.slimefuntojei.encode.PayloadEncoderTest.PH;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.hex;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.ids;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.set;
import static io.github.slimefuntojei.encode.PayloadEncoderTest.stoneShapeless;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@code neoforge:recipe_content}: framing, numeric tables, plain ingredient dialect. The real proof is harness/neoforge. */
class NeoForgePayloadTest {

    static final PayloadFormat NF = PayloadFormat.NEOFORGE_RECIPE_CONTENT;

    @Test
    void protocolRange() {
        assertFalse(NF.supports(768));
        for (int p = 769; p <= 777; p++) assertTrue(NF.supports(p), "protocol " + p);
        assertFalse(NF.supports(778));
        assertEquals("neoforge:recipe_content", NF.channel());
    }

    @Test
    void tablesCoverEverySerializerTheEncoderWrites() {
        for (int p = 769; p <= 777; p++) {
            for (String s : PayloadFormat.SERIALIZERS) {
                assertTrue(NeoForgeTables.serializerId(p, s) >= 0, s + " on " + p);
                String type = NeoForgeTables.typeOf(s);
                assertTrue(NeoForgeTables.recipeTypeId(p, type) >= 0, type + " on " + p);
                assertTrue(NeoForgeTables.syncedTypes(p).contains(type), type + " synced on " + p);
            }
            assertFalse(NeoForgeTables.syncedTypes(p).isEmpty(), "never an empty type set (" + p + ")");
            assertEquals(Set.copyOf(NeoForgeTables.serializers(p)).size(), NeoForgeTables.serializers(p).size(), "unique (" + p + ")");
        }
        // the eight serializers we send have the same numbers on every version (research loaders-jei.md §7)
        for (int p = 769; p <= 777; p++) {
            assertEquals(0, NeoForgeTables.serializerId(p, "minecraft:crafting_shaped"));
            assertEquals(1, NeoForgeTables.serializerId(p, "minecraft:crafting_shapeless"));
            assertEquals(14, NeoForgeTables.serializerId(p, "minecraft:smelting"));
            assertEquals(17, NeoForgeTables.serializerId(p, "minecraft:campfire_cooking"));
            assertEquals(18, NeoForgeTables.serializerId(p, "minecraft:stonecutting"));
            assertEquals(19, NeoForgeTables.serializerId(p, "minecraft:smithing_transform"));
            assertEquals(6, NeoForgeTables.recipeTypeId(p, "minecraft:smithing"));
        }
        assertEquals(22, NeoForgeTables.serializers(774).size());
        assertEquals(21, NeoForgeTables.serializers(776).size());
        assertEquals(20, NeoForgeTables.serializerId(777, "minecraft:brewing"));
        assertEquals(21, NeoForgeTables.serializerId(777, "minecraft:smithing_trim"));
        assertEquals(20, NeoForgeTables.serializerId(776, "minecraft:smithing_trim"));
        assertEquals(7, NeoForgeTables.recipeTypeId(777, "minecraft:brewing"));
        assertEquals(-1, NeoForgeTables.recipeTypeId(776, "minecraft:brewing"));
        assertTrue(NeoForgeTables.serializers(768).isEmpty());
    }

    @Test
    void goldenShapeless777() {
        byte[] got = NF.compile(set(stoneShapeless()), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE);
        // 8 types 0..7, 1 recipe, "a:b", serializer 1 (crafting_shapeless), then the 26.x body as in fabric:recipe_sync
        byte[] want = hex("08 00 01 02 03 04 05 06 07" + "01 03 613a62 01" + "01 03 00 01 01 00 00 01 02 01");
        assertArrayEquals(want, got);
    }

    @Test
    void goldenShapeless774() {
        byte[] got = NF.compile(set(stoneShapeless()), ids(774), Detail.of(0), SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE);
        // 7 types 0..6 (no brewing before 26.3), 1.21.x body
        byte[] want = hex("07 00 01 02 03 04 05 06" + "01 03 613a62 01" + "00 03 01 01 00 00 01 02 01");
        assertArrayEquals(want, got);
    }

    @Test
    void bodiesAreTheFabricBodiesWhenNoIngredientIsNamed() {
        Shaped s = new Shaped("a:s", "g", Recipe.BUILDING, 2, 1, Arrays.asList(Items.of("minecraft:stone"), null),
                Display.plain("minecraft:paper", 3), Text.legacy("&eCrafted in X"), "sf:A", Origin.SLIMEFUN);
        for (int p : new int[]{774, 776, 777}) {
            CompiledPayload f = PayloadFormat.FABRIC_RECIPE_SYNC.compile(set(s), ids(p), Detail.of(0), SearchOptions.DEFAULT, PH, false);
            CompiledPayload n = NF.compile(set(s), ids(p), Detail.of(0), SearchOptions.DEFAULT, PH, false);
            assertArrayEquals(f.entries().get(0).open(), n.entries().get(0).open(), "open body " + p);
            // locked bodies differ only in the placeholder cells (plain wool) and the extra locked line under the result
            assertFalse(Arrays.equals(f.entries().get(0).locked(), n.entries().get(0).locked()));
        }
    }

    @Test
    void plainDialectLockedGrid() throws IOException {
        Named wire = new Named(List.of("minecraft:paper"), new Display("minecraft:paper", 1, Text.legacy("&6Wire"), false,
                List.of(), false, null, null, null));
        Shapeless s = new Shapeless("x:locked", "", Recipe.MISC, List.of(wire), Display.plain("minecraft:stone", 1),
                Text.legacy("&eCrafted in X"), "sf:L", false, Origin.SLIMEFUN);
        CompiledPayload c = NF.compile(set(s), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertEquals(0, c.skipped(), String.valueOf(c.problems()));
        byte[] open = c.entries().get(0).open();
        byte[] locked = c.entries().get(0).locked();
        // named ingredient written as a plain holder set: no custom-ingredient marker anywhere
        assertFalse(HexFormat.of().formatHex(open).contains("ffffffff0f"), "no fabric marker");
        assertFalse(HexFormat.of().formatHex(open).contains("98f8ffff0f"), "no NeoForge -1000 marker");
        // open: notify, cat 3, group "", template(stone 1, 1 lore line), 1 × {paper 10}
        In in = new In(open);
        assertEquals(1, in.u8());
        assertEquals(3, in.varInt());
        assertEquals("", in.utf());
        assertEquals(1, in.varInt());                     // item stone
        assertEquals(1, in.varInt());                     // count
        List<String> lore = lore(in);
        assertEquals(List.of("§eCrafted in X"), lore);
        assertEquals(1, in.varInt());
        assertEquals(2, in.varInt());
        assertEquals(10, in.varInt());
        assertEquals(0, in.available());
        // locked: machine line first, then the locked line; 9 × {black wool 20}
        in = new In(locked);
        in.u8();
        in.varInt();
        in.utf();
        in.varInt();
        in.varInt();
        assertEquals(List.of("§eCrafted in X", "§cRecipe locked"), lore(in));
        assertEquals(9, in.varInt());
        for (int k = 0; k < 9; k++) {
            assertEquals(2, in.varInt());
            assertEquals(20, in.varInt());
        }
        assertEquals(0, in.available());
    }

    @Test
    void smithingSkippedOnly769AndWorstCaseBound() {
        Smithing sm = new Smithing("a:sm", Items.of("minecraft:netherite_upgrade_smithing_template"), Items.of("minecraft:diamond_sword"),
                Items.of("minecraft:netherite_ingot"), Display.plain("minecraft:netherite_sword", 1), Origin.SERVER);
        CompiledPayload c769 = NF.compile(set(sm, stoneShapeless()), ids(769), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertEquals(1, c769.skipped());
        assertEquals(1, c769.recipes());
        CompiledPayload c770 = NF.compile(set(sm, stoneShapeless()), ids(770), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertEquals(0, c770.skipped());
        Shaped locked = new Shaped("a:l", "", Recipe.MISC, 1, 1, List.of(Items.of("minecraft:stone")), Display.plain("minecraft:paper", 1),
                null, "sf:K", Origin.SLIMEFUN);
        CompiledPayload c = NF.compile(set(sm, stoneShapeless(), locked), ids(777), Detail.of(0), SearchOptions.DEFAULT, PH, false);
        assertTrue(c.worstCaseSize() >= c.assemble(LockView.NONE).length);
        assertTrue(c.worstCaseSize() >= c.assemble(k -> true).length);
        // locked view switches only the lockable recipe
        assertTrue(c.assemble(k -> true).length > c.assemble(LockView.NONE).length);
    }

    @Test
    void entryOrderAndSerializerIds() throws IOException {
        Smithing sm = new Smithing("a:sm", Items.of("minecraft:netherite_upgrade_smithing_template"), Items.of("minecraft:diamond_sword"),
                Items.of("minecraft:netherite_ingot"), Display.plain("minecraft:netherite_sword", 1), Origin.SERVER);
        byte[] b = NF.compile(set(sm, stoneShapeless()), ids(776), Detail.of(0), SearchOptions.DEFAULT, PH, false).assemble(LockView.NONE);
        In in = new In(b);
        int types = in.varInt();
        for (int i = 0; i < types; i++) in.varInt();
        assertEquals(2, in.varInt());
        assertEquals("a:b", in.utf());                     // grouped in PayloadFormat.SERIALIZERS order: shapeless first
        assertEquals(1, in.varInt());
    }

    // ------------------------------------------------------------------ tiny reader

    static List<String> lore(In in) throws IOException {
        int added = in.varInt(), removed = in.varInt();
        assertEquals(0, removed);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < added; i++) {
            int type = in.varInt();
            assertEquals(11, type, "only lore expected");
            int n = in.varInt();
            for (int k = 0; k < n; k++) {
                assertEquals(8, in.u8(), "string tag");
                int len = in.data.readUnsignedShort();
                byte[] s = in.data.readNBytes(len);
                out.add(new String(s, StandardCharsets.UTF_8));
            }
        }
        return out;
    }

    static final class In {
        final DataInputStream data;

        In(byte[] b) {
            data = new DataInputStream(new ByteArrayInputStream(b));
        }

        int u8() throws IOException {
            return data.readUnsignedByte();
        }

        int varInt() throws IOException {
            int v = 0;
            for (int i = 0; i < 5; i++) {
                int b = data.readUnsignedByte();
                v |= (b & 0x7F) << (7 * i);
                if ((b & 0x80) == 0) return v;
            }
            throw new IOException("varint too long");
        }

        String utf() throws IOException {
            return new String(data.readNBytes(varInt()), StandardCharsets.UTF_8);
        }

        int available() throws IOException {
            return data.available();
        }
    }
}
