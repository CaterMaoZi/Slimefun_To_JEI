// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CopyPlanTest {

    private static final byte N = CopyPlan.NONE, O = CopyPlan.OPEN, L = CopyPlan.LOCKED;

    @Test
    void changedEntriesAreRemovedBeforeTheyAreAddedAgain() {
        CopyPlan.Plan p = CopyPlan.plan(new byte[]{O, O, L, N}, new byte[]{O, L, N, O}, false);
        assertArrayEquals(new int[]{1, 2}, p.remove());
        assertArrayEquals(new int[]{1, 3}, p.add());
        assertTrue(CopyPlan.plan(new byte[]{O, L}, new byte[]{O, L}, false).empty());
    }

    @Test
    void aRebuildResendsOnlyEntriesWhoseContentChanged() {
        boolean[] changed = {false, true, false, true};
        CopyPlan.Plan p = CopyPlan.plan(new byte[]{O, O, L, N}, new byte[]{O, O, L, O}, false, changed);
        assertArrayEquals(new int[]{1}, p.remove(), "changed and on the client: removed first");
        assertArrayEquals(new int[]{1, 3}, p.add());
        assertTrue(CopyPlan.plan(new byte[]{O, L}, new byte[]{O, L}, false, new boolean[]{false, false}).empty(),
                "an unchanged rebuild sends nothing");
    }

    @Test
    void aFullResendRemovesEverythingSentBefore() {
        CopyPlan.Plan p = CopyPlan.plan(new byte[]{O, N, L, O}, new byte[]{O, O}, true);
        assertArrayEquals(new int[]{0, 2, 3}, p.remove());
        assertArrayEquals(new int[]{0, 1}, p.add());
        CopyPlan.Plan first = CopyPlan.plan(null, new byte[]{N, L}, true);
        assertArrayEquals(new int[0], first.remove());
        assertArrayEquals(new int[]{1}, first.add());
    }

    /**
     * Random sessions against a model of REI's display registry (one display per add, no de-duplication by id, remove
     * drops every display with that id, a recipe update clears everything) and of the vanilla client book (map by id).
     * A reset (recipe update + full book) may become visible to the planner only one plan later, as happens when the
     * main thread queued it on the connection while the planner read the reset counter: entries are then missing for
     * one step, but the client never shows an entry twice or in a stale variant, and after the reset is handled it shows
     * exactly the wanted entries.
     */
    @Test
    void reiNeverSeesDuplicatesOrStaleVariants() {
        Random rnd = new Random(42);
        for (int session = 0; session < 400; session++) {
            Map<Integer, Map<Byte, Integer>> rei = new HashMap<>();      // id -> variant -> number of displays
            Map<Integer, Byte> book = new HashMap<>();
            byte[] sent = null;
            int generation = 0, handledGeneration = -1;
            int resets = 0, handledResets = -1, hiddenReset = 0;
            int size = 1 + rnd.nextInt(12);
            for (int step = 0; step < 50; step++) {
                switch (rnd.nextInt(10)) {
                    case 0 -> {                                           // recipe update + full book (join, reload, JEI refresh)
                        rei.clear();
                        book.clear();
                        if (rnd.nextBoolean()) resets++;                  // counter already incremented by the Netty tap
                        else hiddenReset++;                               // still queued: the planner sees it next time
                    }
                    case 1 -> {                                           // rebuild: a new list, maybe of another size
                        generation++;
                        size = 1 + rnd.nextInt(12);
                    }
                    default -> {
                    }
                }
                byte[] want = new byte[size];
                for (int i = 0; i < size; i++) want[i] = (byte) rnd.nextInt(3);
                boolean full = resets != handledResets || handledGeneration != generation;
                CopyPlan.Plan plan = CopyPlan.plan(sent, want, full);
                for (int i : plan.remove()) {
                    rei.remove(i);
                    book.remove(i);
                }
                for (int i : plan.add()) {
                    rei.computeIfAbsent(i, k -> new HashMap<>()).merge(want[i], 1, Integer::sum);
                    book.put(i, want[i]);
                }
                sent = want;
                handledResets = resets;
                handledGeneration = generation;
                String at = "session " + session + " step " + step;
                for (Map.Entry<Integer, Map<Byte, Integer>> e : rei.entrySet()) {
                    int id = e.getKey();
                    assertTrue(id < size && want[id] != N && e.getValue().equals(Map.of(want[id], 1)),
                            at + " id " + id + ": " + e.getValue() + " but want " + (id < size ? want[id] : "nothing"));
                    assertEquals(want[id], book.get(id), at);
                }
                if (hiddenReset > 0) {                                    // the tap reports it now: next plan is full
                    resets += hiddenReset;
                    hiddenReset = 0;
                    continue;
                }
                Set<Integer> expected = new HashSet<>();
                for (int i = 0; i < size; i++) if (want[i] != N) expected.add(i);
                assertEquals(expected, rei.keySet(), at + ": exactly the wanted entries");
                assertEquals(expected, book.keySet(), at);
            }
        }
    }
}
