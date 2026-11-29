// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.config.Msg;

/** Test access to the REI player line. */
public final class ReiTexts {
    private ReiTexts() {
    }

    public static Msg player(boolean sync, int syncs, int vanilla, int search, Boolean rei, String markerProblem) {
        return ReiTarget.playerText(sync, syncs, vanilla, search, rei, markerProblem);
    }
}
