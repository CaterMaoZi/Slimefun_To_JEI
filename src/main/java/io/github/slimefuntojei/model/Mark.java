// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/**
 * Which custom item a display shows, for the search index: {@code key} is {@code sf:<Slimefun id>}; {@code model} the
 * item model the real stack renders with (its {@code item_model} or the base item's default); {@code rarity} the real
 * stack's rarity (0 common … 3 epic, -1 unknown). The marker book copies these so it looks like the real item.
 */
public record Mark(String key, String model, int rarity) {
}
