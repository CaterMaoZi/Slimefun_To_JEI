// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.List;

/**
 * An item as the client should display it: item id, count and the display components we send ({@code custom_name}
 * or {@code item_name}, {@code lore}, {@code enchantment_glint_override}, {@code item_model}, {@code custom_model_data}, {@code profile}). Never
 * carries custom data / PDC. {@code mark} names the custom item for the search index; null for vanilla items.
 * {@code stackLimit}: the base item's own maximum stack size on the server (0 = unknown); a result whose count is
 * above it needs a {@code max_stack_size} component on the client, or the client shows an empty slot.
 */
public record Display(String item, int count, Text name, boolean itemName, List<Text> lore, boolean glint,
                      String model, Profile profile, Mark mark, int stackLimit, Integer customModelData) {

    public Display {
        lore = lore == null ? List.of() : List.copyOf(lore);
        count = Math.max(1, Math.min(99, count));
        stackLimit = Math.max(0, Math.min(99, stackLimit));
    }

    /** Existing callers without a resource-pack model number. */
    public Display(String item, int count, Text name, boolean itemName, List<Text> lore, boolean glint,
                   String model, Profile profile, Mark mark, int stackLimit) {
        this(item, count, name, itemName, lore, glint, model, profile, mark, stackLimit, null);
    }

    /** Display with an unknown stack limit (vanilla items in tests and samples, placeholders). */
    public Display(String item, int count, Text name, boolean itemName, List<Text> lore, boolean glint,
                   String model, Profile profile, Mark mark) {
        this(item, count, name, itemName, lore, glint, model, profile, mark, 0);
    }

    public static Display plain(String item, int count) {
        return new Display(item, count, null, false, List.of(), false, null, null, null, 0);
    }

    /** True when the display carries anything a plain item of the same type would not show. */
    public boolean decorated() {
        return name != null || !lore.isEmpty() || glint || model != null || profile != null || customModelData != null;
    }

    /** True when {@link #count} is above the base item's known maximum stack size. */
    public boolean overStacked() {
        return stackLimit > 0 && count > stackLimit;
    }

    public Display withCount(int n) {
        return new Display(item, n, name, itemName, lore, glint, model, profile, mark, stackLimit, customModelData);
    }

    public Display withMark(Mark m) {
        return new Display(item, count, name, itemName, lore, glint, model, profile, m, stackLimit, customModelData);
    }

    public Display withStackLimit(int limit) {
        return new Display(item, count, name, itemName, lore, glint, model, profile, mark, limit, customModelData);
    }

    /** Slimefun uses the legacy integer model number (the first float on 1.21.4+). */
    public Display withCustomModelData(Integer data) {
        return new Display(item, count, name, itemName, lore, glint, model, profile, mark, stackLimit, data);
    }

    /** Copy showing another item; its stack limit is unknown then. */
    public Display withItem(String otherItem) {
        return new Display(otherItem, count, name, itemName, lore, glint, model, profile, mark, otherItem.equals(item) ? stackLimit : 0, customModelData);
    }

    /**
     * Copy with a recipe note (where / how the item is made) as the FIRST lore line, right under the name, so the
     * machine a recipe needs is the first thing the tooltip shows; the name itself is unchanged.
     */
    public Display withNote(Text note) {
        if (note == null || note.isEmpty()) return this;
        List<Text> l = new ArrayList<>(lore.size() + 1);
        l.add(note);
        l.addAll(lore);
        return new Display(item, count, name, itemName, l, glint, model, profile, mark, stackLimit, customModelData);
    }

    /** Copy with {@code line} appended to the lore. */
    public Display withLoreLine(Text line) {
        if (line == null || line.isEmpty()) return this;
        List<Text> l = new ArrayList<>(lore.size() + 1);
        l.addAll(lore);
        l.add(line);
        return new Display(item, count, name, itemName, l, glint, model, profile, mark, stackLimit, customModelData);
    }
}
