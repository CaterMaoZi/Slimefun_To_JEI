// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/** smelting / blasting / smoking / campfire_cooking; {@code category}: food 0, blocks 1, misc 2. */
public record Cooking(String serializer, String id, String group, int category, Ingr input, Display result,
                      float experience, int time, Origin origin) implements Recipe {
    public Cooking {
        if (origin == null) origin = Origin.SERVER;
    }
}
