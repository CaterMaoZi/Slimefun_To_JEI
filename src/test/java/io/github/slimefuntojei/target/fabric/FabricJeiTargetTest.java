// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.target.Refresh;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** What the Fabric target keeps and sends around the client's channel registration (A-F1). */
class FabricJeiTargetTest {

    static final byte[] LOGIN = {1, 2, 3};          // every researchable recipe locked
    static final byte[] REAL = {1, 2, 4};           // the player's own view

    @Test
    void refreshBeforeTheChannelsIsRetriedUntilJeiIsThere() {
        FabricJeiTarget.State st = new FabricJeiTarget.State();
        assertSame(LOGIN, FabricJeiTarget.forRecipeUpdate(st, LOGIN), "login: the before-profile view");
        // profile loaded, client has not registered jei:* yet
        assertEquals(Refresh.PENDING, FabricJeiTarget.decide(st, REAL, false, false));
        assertArrayEquals(REAL, st.bytes, "kept for the next recipe update");
        assertArrayEquals(LOGIN, st.delivered, "the client still has the login view");
        // a later poll, still no channels: still pending (not "unchanged")
        assertEquals(Refresh.PENDING, FabricJeiTarget.decide(st, REAL, false, false));
        // the channels arrived: the real view is sent
        assertEquals(Refresh.SENT, FabricJeiTarget.decide(st, REAL, false, true));
    }

    @Test
    void aRecipeUpdateInBetweenDeliversTheStoredView() {
        FabricJeiTarget.State st = new FabricJeiTarget.State();
        FabricJeiTarget.forRecipeUpdate(st, LOGIN);
        assertEquals(Refresh.PENDING, FabricJeiTarget.decide(st, REAL, false, false));
        assertSame(REAL, FabricJeiTarget.forRecipeUpdate(st, LOGIN), "e.g. /minecraft:reload: carries the stored view");
        assertEquals(Refresh.UNCHANGED, FabricJeiTarget.decide(st, REAL, false, true), "nothing to resend");
        assertEquals(Refresh.SENT, FabricJeiTarget.decide(st, REAL, true, false), "forced");
    }
}
