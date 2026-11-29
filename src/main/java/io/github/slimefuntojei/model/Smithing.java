// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/** {@code minecraft:smithing_transform}; template / addition may be null. */
public record Smithing(String id, Ingr template, Ingr base, Ingr addition, Display result, Origin origin) implements Recipe {
    public Smithing {
        if (origin == null) origin = Origin.SERVER;
    }

    @Override
    public String serializer() {
        return "minecraft:smithing_transform";
    }
}
