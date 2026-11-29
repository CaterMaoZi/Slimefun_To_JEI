// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

/**
 * Search index use: a recipe whose result is a custom item with a live marker enchantment is encoded with the marker
 * book as its result (it looks like the real item; "show recipes" on the book found by name lists it).
 * {@code realResults}: also keep the recipe with the real result item, so "show recipes" on the real item keeps
 * working. Custom-item ingredients always offer the real item and the marker book.
 */
public record SearchOptions(boolean realResults) {
    public static final SearchOptions DEFAULT = new SearchOptions(true);
}
