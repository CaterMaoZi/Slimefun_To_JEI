// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.model.Display;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One Slimefun item with its recipe, as plain values. {@code grid} holds the recipe cells (null = empty; usually 9,
 * more for addon workbenches), {@code typeKey} the lower-case recipe type key ({@code slimefun:enhanced_crafting_table}),
 * {@code machineId}/{@code machineName} the machine of the type (null when no machine makes it) and
 * {@code machineListsPairs} whether that machine lists its own input → output pairs ("processed in" instead of
 * "crafted in").
 */
public record SfItemView(String id, String addon, Display result, String typeKey, String typeName, String machineId,
                         String machineName, boolean machineListsPairs, List<Display> grid) {
    public SfItemView {
        grid = grid == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(grid));
    }
}
