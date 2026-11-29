// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.List;

/** Shown as the {@code base} items carrying {@code look}'s components (name, lore ...). */
public record Named(List<String> base, Display look) implements Ingr {
    public Named {
        base = List.copyOf(base);
    }

    /** Ingredient showing exactly {@code d}: named when it is decorated, else a plain item list. */
    public static Ingr of(Display d) {
        if (d == null) return null;
        return d.decorated() ? new Named(List.of(d.item()), d) : new Items(List.of(d.item()));
    }
}
