// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.net.ClientInfo;

import java.util.List;

/** Test access to the Fabric JEI pending note. */
public final class FabricTexts {
    private FabricTexts() {
    }

    public static List<Msg> pending(ClientInfo c, boolean jeiPresent) {
        return FabricJeiTarget.pendingNote(c, jeiPresent);
    }
}
