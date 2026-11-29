package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.List;

/**
 * An item as the client should display it: item id, count and the display components we send ({@code custom_name}
 * or {@code item_name}, {@code lore}, {@code enchantment_glint_override}, {@code item_model}, {@code profile}). Never
 * carries custom data / PDC. {@code mark} names the custom item for the search index; null for vanilla items.
 */
public record Display(String item, int count, Text name, boolean itemName, List<Text> lore, boolean glint,
                      String model, Profile profile, Mark mark) {

    public Display {
        lore = lore == null ? List.of() : List.copyOf(lore);
        count = Math.max(1, Math.min(99, count));
    }

    public static Display plain(String item, int count) {
        return new Display(item, count, null, false, List.of(), false, null, null, null);
    }

    /** True when the display carries anything a plain item of the same type would not show. */
    public boolean decorated() {
        return name != null || !lore.isEmpty() || glint || model != null || profile != null;
    }

    public Display withCount(int n) {
        return new Display(item, n, name, itemName, lore, glint, model, profile, mark);
    }

    public Display withMark(Mark m) {
        return new Display(item, count, name, itemName, lore, glint, model, profile, m);
    }

    public Display withItem(String otherItem) {
        return new Display(otherItem, count, name, itemName, lore, glint, model, profile, mark);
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
        return new Display(item, count, name, itemName, l, glint, model, profile, mark);
    }

    /** Copy with {@code line} appended to the lore. */
    public Display withLoreLine(Text line) {
        if (line == null || line.isEmpty()) return this;
        List<Text> l = new ArrayList<>(lore.size() + 1);
        l.addAll(lore);
        l.add(line);
        return new Display(item, count, name, itemName, l, glint, model, profile, mark);
    }
}
