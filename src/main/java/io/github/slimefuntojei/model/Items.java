// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.List;

/** Any of these items (registry names such as {@code minecraft:iron_ingot}). */
public record Items(List<String> items) implements Ingr {
    public Items {
        items = List.copyOf(items);
    }

    public static Items of(String... items) {
        return new Items(List.of(items));
    }
}
