// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** {@code minecraft:crafting_shaped}; {@code cells} row-major, null = empty slot. */
public record Shaped(String id, String group, int category, int width, int height, List<Ingr> cells, Display result,
                     Text note, String lockKey, Origin origin) implements Recipe {
    public Shaped {
        cells = Collections.unmodifiableList(new ArrayList<>(cells));
        if (origin == null) origin = Origin.SERVER;
    }

    @Override
    public String serializer() {
        return "minecraft:crafting_shaped";
    }
}
