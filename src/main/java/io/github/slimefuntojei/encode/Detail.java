package io.github.slimefuntojei.encode;

/**
 * How much display detail to spend; higher levels give smaller payloads (the first level whose worst case fits
 * {@code payload.max-bytes} is used): ingredient lore lines, heads and glint on ingredients, result lore lines, heads
 * on results, the hint line of the Locked cell, and finally the optional machine-work recipes.
 */
public record Detail(int level, int ingredientLore, boolean ingredientProfile, boolean ingredientGlint,
                     int resultLore, boolean resultProfile, boolean lockedHint, boolean optionalRecipes) {

    public static final int MAX_LEVEL = 4;

    public static Detail of(int level) {
        return switch (Math.max(0, Math.min(MAX_LEVEL, level))) {
            case 0 -> new Detail(0, 8, true, true, 40, true, true, true);
            case 1 -> new Detail(1, 0, true, true, 40, true, true, true);
            case 2 -> new Detail(2, 0, false, false, 12, true, false, true);
            case 3 -> new Detail(3, 0, false, false, 12, true, false, false);
            default -> new Detail(4, 0, false, false, 0, false, false, false);
        };
    }
}
