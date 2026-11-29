// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import io.github.slimefuntojei.transfer.JeiTransferCodec.Op;
import io.github.slimefuntojei.transfer.JeiTransferCodec.Request;
import io.github.slimefuntojei.transfer.TransferPlanner.Kind;
import io.github.slimefuntojei.transfer.TransferPlanner.Layout;
import io.github.slimefuntojei.transfer.TransferPlanner.Plan;
import io.github.slimefuntojei.transfer.TransferPlanner.Stack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TransferTest {

    /** Items are strings; "egg" stacks to 16, "sword" to 1, everything else to 64. */
    static final Kind<String> KIND = new Kind<>() {
        public boolean same(String a, String b) {
            return a.equals(b);
        }

        public int max(String item) {
            return item.equals("egg") ? 16 : item.equals("sword") ? 1 : 64;
        }
    };

    static List<Integer> range(int from, int n) {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(from + i);
        return l;
    }

    static Request workbench(List<Op> ops, boolean max, boolean complete) {
        return new Request(ops, range(1, 9), range(10, 36), max, complete, false, 0);
    }

    static Map<Integer, Stack<String>> slots(Request r) {
        Map<Integer, Stack<String>> m = new HashMap<>();
        for (int s : r.craftingSlots()) m.put(s, null);
        for (int s : r.inventorySlots()) m.put(s, null);
        return m;
    }

    @Test
    void codecRoundTripAndStrictness() {
        Request r = new Request(List.of(new Op(12, 1, 2), new Op(13, 5, 1)), range(1, 9), range(10, 36), true, false, true, 300);
        for (boolean counted : new boolean[]{true, false}) {
            byte[] b = JeiTransferCodec.encode(r, counted);
            Request back = JeiTransferCodec.decode(b, counted, true);
            assertEquals(r.craftingSlots(), back.craftingSlots());
            assertEquals(300, back.transferId());
            assertEquals(counted ? 2 : 1, back.ops().get(0).count());
            byte[] trailing = java.util.Arrays.copyOf(b, b.length + 1);
            assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(trailing, counted, true));
            assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(java.util.Arrays.copyOf(b, b.length - 1), counted, true));
        }
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(new byte[5000], false, false), "size limit");
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(new byte[]{65}, false, false), "op limit");
        byte[] badBool = JeiTransferCodec.encode(new Request(List.of(), List.of(), List.of(), false, false, false, 0), false);
        badBool[badBool.length - 1] = 2;
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(badBool, false, false));
        byte[] zeroCount = JeiTransferCodec.encode(new Request(List.of(new Op(10, 1, 0)), List.of(), List.of(), false, false, false, 0), true);
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode(zeroCount, true, false));
        assertArrayEquals(new byte[]{(byte) 0xac, 0x02, 1}, JeiTransferCodec.resultPayload(300, true));
        assertArrayEquals(new byte[]{0, 0}, JeiTransferCodec.cheatDenied());
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decode("jei:delete_player_item", new byte[0]));
        assertTrue(JeiChannels.isCheat(JeiChannels.GIVE_ITEM));
        assertTrue(JeiChannels.T3_INCOMING.contains(JeiChannels.DELETE_ITEM), "the channel JEI checks for '+'");
    }

    @Test
    void layoutValidation() {
        Request ok = workbench(List.of(new Op(10, 1, 1)), false, false);
        assertNull(TransferPlanner.validate(ok, Layout.WORKBENCH));
        assertEquals("menu", TransferPlanner.validate(ok, Layout.of("CHEST")));
        assertTrue(TransferPlanner.validate(ok, Layout.PLAYER).startsWith("crafting slot count"));
        Request armor = new Request(List.of(new Op(5, 1, 1)), range(1, 4), range(9, 36), false, false, false, 0);
        assertTrue(TransferPlanner.validate(armor, Layout.PLAYER).startsWith("source slot"), "armor slots are never a source");
        Request target = workbench(List.of(new Op(10, 20, 1)), false, false);
        assertTrue(TransferPlanner.validate(target, Layout.WORKBENCH).startsWith("target slot"));
        Request dup = new Request(List.of(new Op(10, 1, 1)), List.of(1, 1, 2, 3, 4, 5, 6, 7, 8), range(10, 36), false, false, false, 0);
        assertTrue(TransferPlanner.validate(dup, Layout.WORKBENCH).startsWith("crafting slot"));
    }

    @Test
    void singleTransferMovesAndStowsGrid() {
        Request r = workbench(List.of(new Op(10, 1, 1), new Op(11, 2, 1)), false, false);
        Map<Integer, Stack<String>> s = slots(r);
        s.put(10, new Stack<>("planks", 5));
        s.put(11, new Stack<>("stick", 3));
        s.put(5, new Stack<>("dirt", 2));                 // left in the grid: stowed into the inventory
        Plan<String> p = TransferPlanner.plan(r, s, KIND, x -> false);
        assertTrue(p.ok(), p.error());
        assertEquals(new Stack<>("planks", 1), p.after().get(1));
        assertEquals(new Stack<>("stick", 1), p.after().get(2));
        assertNull(p.after().get(5));
        assertEquals(new Stack<>("planks", 4), p.after().get(10));
        assertTrue(p.after().values().stream().anyMatch(x -> x != null && x.item().equals("dirt") && x.count() == 2));
    }

    @Test
    void failsInsteadOfDroppingAndRespectsPinned() {
        Request r = workbench(List.of(new Op(10, 1, 1)), false, false);
        Map<Integer, Stack<String>> s = slots(r);
        for (int i : r.inventorySlots()) s.put(i, new Stack<>("sword", 1));
        s.put(10, new Stack<>("planks", 2));
        s.put(3, new Stack<>("stone", 1));                // grid item with nowhere to go
        assertEquals("inventory full", TransferPlanner.plan(r, s, KIND, x -> false).error());
        Map<Integer, Stack<String>> t = slots(r);
        t.put(10, new Stack<>("guide", 1));
        assertFalse(TransferPlanner.plan(r, t, KIND, "guide"::equals).ok(), "pinned items never move");
        t.put(10, null);
        t.put(2, new Stack<>("guide", 1));
        Request r2 = workbench(List.of(new Op(11, 1, 1)), false, false);
        t.put(11, new Stack<>("planks", 1));
        assertEquals("pinned item in the grid", TransferPlanner.plan(r2, t, KIND, "guide"::equals).error());
    }

    @Test
    void randomInventoriesAlwaysConserve() {
        Random rnd = new Random(42);
        String[] kinds = {"planks", "stick", "egg", "sword", "stone"};
        int ok = 0;
        for (int round = 0; round < 2000; round++) {
            boolean player = rnd.nextBoolean();
            Request base = player
                    ? new Request(List.of(), range(1, 4), range(9, 36), false, false, false, 0)
                    : workbench(List.of(), false, false);
            Map<Integer, Stack<String>> s = slots(base);
            for (int slot : s.keySet()) {
                if (rnd.nextInt(3) == 0) {
                    String k = kinds[rnd.nextInt(kinds.length)];
                    s.put(slot, new Stack<>(k, 1 + rnd.nextInt(KIND.max(k))));
                }
            }
            List<Op> ops = new ArrayList<>();
            int n = 1 + rnd.nextInt(base.craftingSlots().size());
            List<Integer> sources = new ArrayList<>(base.inventorySlots());
            sources.addAll(base.craftingSlots());
            for (int i = 0; i < n; i++) {
                int src = sources.get(rnd.nextInt(sources.size()));
                ops.add(new Op(src, base.craftingSlots().get(i), 1 + rnd.nextInt(2)));
            }
            Request r = new Request(ops, base.craftingSlots(), base.inventorySlots(), rnd.nextBoolean(), rnd.nextBoolean(), false, 0);
            Plan<String> p = TransferPlanner.plan(r, s, KIND, x -> x.equals("stone") && rnd.nextBoolean());
            if (!p.ok()) continue;
            ok++;
            assertTrue(TransferPlanner.conserved(s, p.after(), KIND), "conservation");
            for (Stack<String> st : p.after().values()) if (st != null) assertTrue(st.count() >= 1 && st.count() <= KIND.max(st.item()));
        }
        assertTrue(ok > 100, "enough successful plans: " + ok);
    }

    @Test
    void conservedDetectsChanges() {
        Map<Integer, Stack<String>> a = new HashMap<>(Map.of(1, new Stack<>("x", 2)));
        Map<Integer, Stack<String>> b = new HashMap<>(Map.of(1, new Stack<>("x", 3)));
        assertFalse(TransferPlanner.conserved(a, b, KIND));
        Map<Integer, Stack<String>> c = new HashMap<>(Map.of(1, new Stack<>("y", 2)));
        assertFalse(TransferPlanner.conserved(a, c, KIND));
        Map<Integer, Stack<String>> d = new HashMap<>(Map.of(2, new Stack<>("x", 2)));
        assertFalse(TransferPlanner.conserved(a, d, KIND), "slot set changed");
    }
}
