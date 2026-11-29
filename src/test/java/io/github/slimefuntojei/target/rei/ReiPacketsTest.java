// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.config.Settings.VanillaCopies;
import io.github.slimefuntojei.net.Loader;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReiPacketsTest {

    @Test
    void emptyDisplaySyncIsTheDocumentedTwelveBytes() {
        byte[] b = ReiPackets.emptyDisplaySync();
        assertArrayEquals(HexFormat.of().parseHex("0b030100000000000000" + "0000"), b);
        assertEquals(12, b.length);
        b[0] = 99;                                               // callers get a copy
        assertEquals(0x0b, ReiPackets.emptyDisplaySync()[0]);
    }

    /** Walks the body the way Architectury 12+ and REI's DisplaySyncPacket read it. */
    @Test
    void emptyDisplaySyncStructure() {
        ByteBuffer in = ByteBuffer.wrap(ReiPackets.emptyDisplaySync());
        int len = varInt(in);                                    // ByteBufCodecs.BYTE_ARRAY
        assertEquals(in.remaining(), len, "array length covers the rest exactly");
        assertEquals(ReiPackets.ONLY, (int) in.get());               // SplitPacketTransformer: unsplit
        assertEquals(ReiPackets.SET, varInt(in));                // SyncType SET (ordinal 1)
        assertEquals(0, varInt(in));                             // no displays
        assertEquals(0L, in.getLong());                          // version, big-endian int64
        assertFalse(in.hasRemaining());
    }

    private static int varInt(ByteBuffer in) {
        int v = 0, shift = 0;
        byte b;
        do {
            b = in.get();
            v |= (b & 0x7F) << shift;
            shift += 7;
        } while ((b & 0x80) != 0);
        return v;
    }

    @Test
    void channelDetection() {
        assertTrue(ReiPackets.announcesRei(Set.of("jei:recipe_transfer", "roughlyenoughitems:ci_msg")));
        assertTrue(ReiPackets.announcesRei(List.of("RoughlyEnoughItems:sync_displays")));
        assertFalse(ReiPackets.announcesRei(Set.of("jei:recipe_transfer", "fabric:recipe_sync")));
        assertFalse(ReiPackets.announcesRei(null));
        assertTrue(ReiPackets.announcesBookRei(Set.of("roughlyenoughitems:sync_displays")));
        assertFalse(ReiPackets.announcesBookRei(Set.of("roughlyenoughitems:ci_msg")));
    }

    @Test
    void serverChannelConflicts() {
        assertNull(ReiPackets.serverChannelProblem(Set.of("jei:recipe_transfer")));
        // REI only switches the book off when all three cheat channels are announced
        assertNull(ReiPackets.serverChannelProblem(Set.of("roughlyenoughitems:create_item", "roughlyenoughitems:delete_item")));
        String all = ReiPackets.serverChannelProblem(Set.copyOf(ReiPackets.CHEAT_CHANNELS));
        assertNotNull(all);
        assertTrue(all.contains("recipe book"), all);
        assertTrue(ReiPackets.serverChannelProblem(Set.of(ReiPackets.MOVE_ITEMS)).contains("move_items_new"));
    }

    @Test
    void verifiedListParsing() throws Exception {
        assertEquals(Set.of(769, 777), ReiCompat.parse("""
                format: 1
                fabric-jei: [775]
                rei-display-sync: [767, 769, "777", nonsense]
                """));
        assertEquals(Set.of(), ReiCompat.parse("format: 1\n"));
        assertThrows(Exception.class, () -> ReiCompat.parse("format: 2\nrei-display-sync: [777]\n"));
        for (int p : ReiCompat.load()) assertTrue(p >= ReiPackets.FIRST_BOOK_PROTOCOL, "shipped list: " + p);
    }

    @Test
    void displaySyncGoesOnlyToFabricAndNeoForgeOfAllowedProtocols() {
        Set<Integer> v = Set.of(769, 777);
        assertTrue(ReiTarget.displaySyncFor(Loader.FABRIC, 777, v, false));
        assertTrue(ReiTarget.displaySyncFor(Loader.NEOFORGE, 769, v, false));
        assertFalse(ReiTarget.displaySyncFor(Loader.FABRIC, 776, v, false), "not verified");
        assertTrue(ReiTarget.displaySyncFor(Loader.FABRIC, 776, v, true), "unsafe override");
        assertFalse(ReiTarget.displaySyncFor(Loader.FABRIC, 767, v, true), "REI <= 16 has no display sync");
        assertFalse(ReiTarget.displaySyncFor(Loader.FORGE, 777, v, true), "no REI on Forge 1.20.5+");
        assertFalse(ReiTarget.displaySyncFor(Loader.VANILLA, 777, v, true));
        assertFalse(ReiTarget.displaySyncFor(Loader.UNKNOWN, 777, v, true));
        assertFalse(ReiTarget.displaySyncFor(Loader.BEDROCK, 777, v, true));
    }

    @Test
    void vanillaCopyModes() {
        assertFalse(ReiTarget.vanillaCopiesFor(VanillaCopies.OFF, 763, true));
        assertTrue(ReiTarget.vanillaCopiesFor(VanillaCopies.LEGACY, 763, false));
        assertFalse(ReiTarget.vanillaCopiesFor(VanillaCopies.LEGACY, 777, true));
        assertTrue(ReiTarget.vanillaCopiesFor(VanillaCopies.AUTO, 767, false));
        assertTrue(ReiTarget.vanillaCopiesFor(VanillaCopies.AUTO, 777, true));
        assertFalse(ReiTarget.vanillaCopiesFor(VanillaCopies.AUTO, 777, false));
        assertTrue(ReiTarget.vanillaCopiesFor(VanillaCopies.ALL, 777, false));
        assertFalse(ReiTarget.vanillaCopiesFor(VanillaCopies.LEGACY, -1, false), "unknown protocol is not legacy");
    }

    @Test
    void searchCopyRules() {
        assertTrue(ReiTarget.searchCopiesFor(true, true, 777, true, null));
        assertFalse(ReiTarget.searchCopiesFor(true, true, 777, false, null), "1.21.2+ without REI: JEI uses its payload");
        assertTrue(ReiTarget.searchCopiesFor(true, true, 767, false, null), "1.21-1.21.1 behind ViaBackwards");
        assertFalse(ReiTarget.searchCopiesFor(true, true, 766, true, null), "no data-driven enchantments before 1.21");
        assertFalse(ReiTarget.searchCopiesFor(true, true, 777, true, "registry order changes"));
        assertFalse(ReiTarget.searchCopiesFor(true, false, 777, true, null));
        assertFalse(ReiTarget.searchCopiesFor(false, true, 777, true, null));
    }
}
