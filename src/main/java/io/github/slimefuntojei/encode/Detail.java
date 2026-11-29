// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

/**
 * How much display detail to spend; higher levels give smaller payloads (the first level whose worst case fits
 * {@code payload.max-bytes} is used). In this order: ingredient lore lines; heads and glint on ingredients, most
 * result lore lines and the hint line of the Locked cell; the Locked grid as one named cell and eight plain black wool
 * ({@code compactLock}); the rest of the result lore (the machine line always stays); heads on results; and only then
 * machine work: at the last level the search-marker copies of machine work go first, then the machine-work recipes
 * are kept only as far as they fit ({@code PayloadFormat.compileWithin}).
 */
public record Detail(int level, int ingredientLore, boolean ingredientProfile, boolean ingredientGlint,
                     int resultLore, boolean resultProfile, boolean lockedHint, boolean compactLock,
                     boolean optionalRecipes) {

    public static final int MAX_LEVEL = 6;

    public static Detail of(int level) {
        return switch (Math.max(0, Math.min(MAX_LEVEL, level))) {
            case 0 -> new Detail(0, 8, true, true, 40, true, true, false, true);
            case 1 -> new Detail(1, 0, true, true, 40, true, true, false, true);
            case 2 -> new Detail(2, 0, false, false, 12, true, false, false, true);
            case 3 -> new Detail(3, 0, false, false, 12, true, false, true, true);
            case 4 -> new Detail(4, 0, false, false, 0, true, false, true, true);
            case 5 -> new Detail(5, 0, false, false, 0, false, false, true, true);
            default -> new Detail(6, 0, false, false, 0, false, false, true, false);
        };
    }
}
