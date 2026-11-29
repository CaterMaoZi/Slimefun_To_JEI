// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.book;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Recipes;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Recipe-book version of the viewer-only recipes (Slimefun item recipes, machine work, <i>Not craftable</i>): every
 * recipe becomes a display-only 3×3 crafting-table entry with the same items the payloads show (real ingredients, or
 * the nine <i>Locked</i> wool / <i>Not craftable</i> barriers). Ids are {@link BookNms#BASE_ID} + index, stable within
 * one generation. Main thread (builds server item stacks).
 */
final class BookModel {

    /**
     * {@code open[i]} / {@code locked[i]}: {@code ClientboundRecipeBookAddPacket.Entry} objects with id base + i
     * ({@code locked[i]} null when the recipe never locks); the matching displays are the ghost recipes for clicks.
     * {@code prints[i]}: what entry i shows (the recipe model, value-comparable), so a rebuild that changes nothing
     * re-sends nothing.
     */
    record Prepared(Object[] open, Object[] locked, Object[] openDisplay, Object[] lockedDisplay, String[] lockKeys,
                    Object[] prints, int skipped, List<String> problems) {
        int size() {
            return open.length;
        }

        static final Prepared EMPTY = new Prepared(new Object[0], new Object[0], new Object[0], new Object[0], new String[0],
                new Object[0], 0, List.of());
    }

    private final BookNms nms;
    private final BookStacks stacks;
    private final Map<Display, Object> stackMemo = new HashMap<>();
    private final Map<Ingr, Object> slotMemo = new HashMap<>();

    private BookModel(BookNms nms, BookStacks stacks) {
        this.nms = nms;
        this.stacks = stacks;
    }

    static Prepared prepare(List<Recipe> recipes, Placeholders ph, BookNms nms, BookStacks stacks) throws Exception {
        return new BookModel(nms, stacks).run(recipes, ph);
    }

    private Prepared run(List<Recipe> recipes, Placeholders ph) throws Exception {
        Object table = stack(Display.plain("minecraft:crafting_table", 1));
        if (table == null) throw new IllegalStateException("no crafting table item");
        Object station = nms.slot(table);
        Object lockedCell = slot(ph.locked());
        List<Object> open = new ArrayList<>(), locked = new ArrayList<>(), openD = new ArrayList<>(), lockedD = new ArrayList<>();
        List<String> keys = new ArrayList<>(), problems = new ArrayList<>();
        List<Object> prints = new ArrayList<>();
        int skipped = 0;
        for (Recipe r : recipes) {
            try {
                List<Ingr> cells = Recipes.grid3x3(r);
                Display res = r.result();
                Object resultStack = stack(res == null ? null : res.withNote(r.note()));   // machine line first
                if (resultStack == null) throw new IllegalArgumentException("unknown result " + (res == null ? null : res.item()));
                Object result = nms.slot(resultStack);
                List<Object> slots = new ArrayList<>(9);
                boolean any = false;
                for (Ingr in : cells) {
                    Object s = in == null ? nms.empty() : slot(in);
                    any |= s != nms.empty();
                    slots.add(s);
                }
                if (!any) throw new IllegalArgumentException("no known ingredient");
                int id = BookNms.BASE_ID + open.size();
                int category = Recipes.category(r);
                Object display = nms.grid(slots, result, station);
                Object lockedDisplay = null, lockedEntry = null;
                if (r.lockKey() != null) {
                    lockedDisplay = nms.grid(Collections.nCopies(9, lockedCell), result, station);
                    lockedEntry = nms.entry(id, lockedDisplay, category);
                }
                open.add(nms.entry(id, display, category));
                openD.add(display);
                locked.add(lockedEntry);
                lockedD.add(lockedDisplay);
                keys.add(r.lockKey());
                prints.add(r.lockKey() == null ? r : List.of(r, ph.locked()));   // the Locked grid shows the placeholder
            } catch (Exception ex) {
                skipped++;
                if (problems.size() < 20) problems.add(r.id() + ": " + ex);
            }
        }
        return new Prepared(open.toArray(), locked.toArray(), openD.toArray(), lockedD.toArray(), keys.toArray(new String[0]),
                prints.toArray(), skipped, List.copyOf(problems));
    }

    /** Slot display of an ingredient: each allowed item (with the ingredient's look), cycling when there are several. */
    private Object slot(Ingr in) throws Exception {
        Object cached = slotMemo.get(in);
        if (cached != null) return cached;
        List<Object> slots = new ArrayList<>();
        switch (in) {
            case Items it -> {
                for (String k : it.items()) {
                    Object s = stack(Display.plain(k, 1));
                    if (s != null) slots.add(nms.slot(s));
                }
            }
            case Named n -> {
                for (String k : n.base()) {
                    Object s = stack(n.look().withItem(k));
                    if (s != null) slots.add(nms.slot(s));
                }
            }
        }
        Object out = nms.anyOf(slots);
        slotMemo.put(in, out);
        return out;
    }

    private Object stack(Display d) throws Exception {
        if (d == null || d.item() == null) return null;
        if (stackMemo.containsKey(d)) return stackMemo.get(d);
        Object s = stacks.nms(d);
        stackMemo.put(d, s);
        return s;
    }
}
