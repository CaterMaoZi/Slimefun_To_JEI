// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.model.Display;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One input → output pair of a machine. {@code inputs} may contain nulls: for multiblock crafting tables they are the
 * 3×3 grid positions. {@code listsPairs}: the machine processes items ("processed in") rather than crafting them on a
 * grid ("crafted in").
 */
public record SfMachineRecipe(String machineId, String machineName, String addon, List<Display> inputs,
                              List<Display> outputs, Kind kind, boolean listsPairs) {

    public enum Kind {
        /** {@code AContainer.getMachineRecipes()}. */
        CONTAINER,
        /** {@code MultiBlockMachine.getRecipes()} / display pairs. */
        MULTIBLOCK,
        /** Another {@code RecipeDisplayItem}'s input → output list (machine or gold-pan label). */
        DISPLAY
    }

    public SfMachineRecipe {
        inputs = Collections.unmodifiableList(new ArrayList<>(inputs));
        outputs = Collections.unmodifiableList(new ArrayList<>(outputs));
    }
}
