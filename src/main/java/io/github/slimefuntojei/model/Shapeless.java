// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.List;

/**
 * {@code minecraft:crafting_shapeless}. {@code optional}: dropped first when a payload would be too large (machine
 * work recipes).
 */
public record Shapeless(String id, String group, int category, List<Ingr> ingredients, Display result, Text note,
                        String lockKey, boolean optional, Origin origin) implements Recipe {
    public Shapeless {
        ingredients = List.copyOf(ingredients);
        if (origin == null) origin = Origin.SERVER;
    }

    @Override
    public String serializer() {
        return "minecraft:crafting_shapeless";
    }
}
