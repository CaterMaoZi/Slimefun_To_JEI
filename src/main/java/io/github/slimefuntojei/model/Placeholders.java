// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.List;

/**
 * The texts every target uses for placeholder grids, built from the language file ({@code Lang.placeholders()}):
 * {@code locked} is the cell shown in all nine slots of a recipe the player has not unlocked (black wool named
 * <i>Locked</i>), {@code lockedResultLine} the line added under the result name where a grid cannot carry names, and
 * {@code unsupportedName} the name of the barrier cell of items that cannot be crafted.
 */
public record Placeholders(Named locked, Text lockedResultLine, Text unsupportedName) {

    public static final String LOCKED_ITEM = "minecraft:black_wool";
    public static final String UNSUPPORTED_ITEM = "minecraft:barrier";
    /** Number of placeholder slots a locked or unsupported grid shows (always a full 3×3 grid). */
    public static final int SLOTS = 9;

    /** Placeholders from plain texts (tests, fallback). */
    public static Placeholders of(Text lockedName, Text lockedHint, Text lockedResultLine, Text unsupportedName) {
        List<Text> lore = lockedHint == null || lockedHint.isEmpty() ? List.of() : List.of(lockedHint);
        Named locked = new Named(List.of(LOCKED_ITEM), new Display(LOCKED_ITEM, 1, lockedName, false, lore, false,
                null, null, null));
        return new Placeholders(locked, lockedResultLine, unsupportedName);
    }

    /** Barrier cell named <i>Not craftable</i> whose lore says how the item is obtained ({@code note}). */
    public Named unsupported(Text note) {
        List<Text> lore = note == null || note.isEmpty() ? List.of() : List.of(note);
        return new Named(List.of(UNSUPPORTED_ITEM), new Display(UNSUPPORTED_ITEM, 1, unsupportedName, false, lore,
                false, null, null, null));
    }

    /**
     * Display-only "recipe" of an item that cannot be crafted: a 3×3 grid of {@link #unsupported} cells and the real
     * result (still found by searching its name); never locked.
     */
    public Shaped unsupportedRecipe(String id, Display result, Text note, Origin origin) {
        Named cell = unsupported(note);
        List<Ingr> cells = new ArrayList<>(SLOTS);
        for (int i = 0; i < SLOTS; i++) cells.add(cell);
        return new Shaped(id, "", Recipe.MISC, 3, 3, cells, result, note, null, origin == null ? Origin.UNSUPPORTED : origin);
    }
}
