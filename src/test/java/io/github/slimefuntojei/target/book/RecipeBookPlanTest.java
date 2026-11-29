// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.book;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which recipe-book entries a refresh removes and adds (B-F6: a rebuild that changes nothing sends nothing). */
class RecipeBookPlanTest {

    static final Object[] A = {"a", "b", "c"};
    static final boolean[] OPEN3 = {false, false, false};

    @Test
    void anUnchangedRebuildSendsNothing() {
        Object[] rebuilt = {new String("a"), new String("b"), new String("c")};   // equal, not the same objects
        assertTrue(RecipeBookTarget.plan(false, false, 3, A, OPEN3, rebuilt, OPEN3).empty());
    }

    @Test
    void aRebuildResendsOnlyWhatChanged() {
        Object[] rebuilt = {"a", "B", "c", "d"};
        RecipeBookTarget.Plan p = RecipeBookTarget.plan(false, false, 3, A, OPEN3, rebuilt, new boolean[]{false, false, true, false});
        assertEquals(List.of(1, 2), p.remove(), "changed entry and the one whose lock state changed");
        assertEquals(List.of(1, 2, 3), p.add(), "plus the new entry");
        RecipeBookTarget.Plan shrink = RecipeBookTarget.plan(false, false, 3, A, OPEN3, new Object[]{"a"}, new boolean[]{false});
        assertEquals(List.of(1, 2), shrink.remove(), "entries the new build no longer has");
        assertTrue(shrink.add().isEmpty());
    }

    @Test
    void sameBuildComparesOnlyLockStates() {
        RecipeBookTarget.Plan p = RecipeBookTarget.plan(false, true, 3, A, OPEN3, A, new boolean[]{true, false, false});
        assertEquals(List.of(0), p.remove());
        assertEquals(List.of(0), p.add());
    }

    @Test
    void aResetOrForceSendsEverything() {
        RecipeBookTarget.Plan p = RecipeBookTarget.plan(true, true, 5, A, OPEN3, A, OPEN3);
        assertEquals(List.of(0, 1, 2, 3, 4), p.remove(), "everything that may be on the client");
        assertEquals(List.of(0, 1, 2), p.add());
        RecipeBookTarget.Plan first = RecipeBookTarget.plan(true, false, 0, new Object[0], new boolean[0], A, OPEN3);
        assertTrue(first.remove().isEmpty());
        assertEquals(List.of(0, 1, 2), first.add());
    }
}
