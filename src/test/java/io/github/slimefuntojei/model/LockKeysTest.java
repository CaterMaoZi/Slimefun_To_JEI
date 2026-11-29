// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LockKeysTest {

    @Test
    void compositeKeysAreLockedOnlyWhenEveryPartIs() {
        String k = LockKeys.anyOf(List.of("sf:B", "sf:A", "sf:B"));
        assertEquals("sf:A|sf:B", k, "sorted, no duplicates");
        assertEquals("sf:A", LockKeys.anyOf(List.of("sf:A")));
        assertNull(LockKeys.anyOf(List.of()));
        LockView onlyA = LockKeys.aware(LockView.of(Set.of("sf:A")));
        assertFalse(onlyA.locked(k), "B is unlocked");
        assertTrue(onlyA.locked("sf:A"));
        assertTrue(LockKeys.aware(LockView.of(Set.of("sf:A", "sf:B"))).locked(k));
        assertFalse(LockKeys.locked(LockView.NONE, null));
        LockView snap = LockKeys.aware(LockView.of(Set.of("sf:A", "sf:B"))).snapshot(List.of(k, "sf:C"));
        assertTrue(snap.locked(k), "snapshots keep composite keys");
        assertFalse(snap.locked("sf:C"));
    }
}
