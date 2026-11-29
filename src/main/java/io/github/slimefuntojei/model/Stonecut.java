// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/** {@code minecraft:stonecutting}. */
public record Stonecut(String id, Ingr input, Display result, Origin origin) implements Recipe {
    public Stonecut {
        if (origin == null) origin = Origin.SERVER;
    }

    @Override
    public String serializer() {
        return "minecraft:stonecutting";
    }
}
