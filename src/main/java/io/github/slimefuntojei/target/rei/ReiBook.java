// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.model.Cooking;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Recipes;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import io.github.slimefuntojei.search.MarkerKeys;
import io.github.slimefuntojei.target.rei.ReiNms.Category;
import io.github.slimefuntojei.target.rei.ReiNms.Station;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The REI target's display-only recipe-book entries for one build (main thread: builds server item stacks). Two kinds:
 * <ul>
 *   <li><b>vanilla copies</b>: every server recipe (vanilla and other plugins') with its own shape: shaped / shapeless
 *   crafting, smelting / blasting / smoking / campfire, stonecutting and smithing. Sent to a player only while the player
 *   has not discovered the real recipe (the real entry then comes from the vanilla book). REI on 1.21.2+ shows only
 *   recipe-book entries, and on clients older than 1.21.2 ViaBackwards rebuilds JEI's / REI's whole recipe list from the
 *   book, so without copies those viewers show only the vanilla recipes the player has unlocked.</li>
 *   <li><b>search copies</b>: each crafting recipe whose result has a live search marker, with the marker enchanted book
 *   (looking like the real item) as the result, laid out like the recipe-book target's entry (3×3, machine line first,
 *   <i>Locked</i> variant). REI compares enchanted books by their stored enchantments, so "show recipes" on a book found
 *   by searching the item name lists these.</li>
 * </ul>
 * Every ingredient is a full item stack with tags expanded ({@code ItemStackSlotDisplay}; several choices cycle through a
 * {@code Composite}), because ViaBackwards turns tag slots into empty slots and keeps only the first composite entry.
 * Ids are {@code baseId + index}, stable within one build.
 */
public final class ReiBook {

    /** Which list an entry belongs to. */
    public enum Kind { VANILLA, SEARCH }

    /**
     * One entry: {@code openEntry} / {@code lockedEntry} are {@code ClientboundRecipeBookAddPacket.Entry} objects with id
     * {@code baseId + index} ({@code lockedEntry} null when it never locks); the displays answer clicks (ghost recipe).
     * {@code recipeKey}: the server recipe a vanilla copy stands for. {@code minProtocol}: oldest client that shows it
     * (stonecutting / smithing: REI 26.1+, protocol 775; ViaBackwards drops both). {@code print}: what the entry shows
     * (value-comparable), so a rebuild that changes nothing re-sends nothing.
     */
    public record Copy(Kind kind, String recipeId, String recipeKey, String lockKey, int minProtocol, Object openEntry,
                       Object openDisplay, Object lockedEntry, Object lockedDisplay, Object print) {
    }

    /** One build's entries plus what could not be converted. */
    public record Prepared(List<Copy> copies, int baseId, int vanilla, int search, int skipped, List<String> problems) {
        public static final Prepared EMPTY = new Prepared(List.of(), 0, 0, 0, 0, List.of());

        public int size() {
            return copies.size();
        }
    }

    /** Clients from this protocol on run REI 26.1+, the first with stonecutter and smithing recipe-book displays. */
    public static final int STONECUTTER_SMITHING_PROTOCOL = 775;

    private final ReiNms nms;
    private final ReiStacks stacks;
    private final Map<Display, Object> stackMemo = new HashMap<>();
    private final Map<Ingr, Object> slotMemo = new HashMap<>();
    private final Map<Display, Object> bookMemo = new HashMap<>();

    private ReiBook(ReiNms nms, ReiStacks stacks) {
        this.nms = nms;
        this.stacks = stacks;
    }

    /**
     * Builds the entries. {@code markers}: live search markers (enchantment key → network id); only their keys are used.
     * {@code vanillaCopies} / {@code searchCopies}: which kinds to build at all.
     */
    public static Prepared prepare(List<Recipe> recipes, Map<String, Integer> markers, Placeholders ph, ReiNms nms,
                                   ReiStacks stacks, boolean vanillaCopies, boolean searchCopies, int baseId) throws Exception {
        return new ReiBook(nms, stacks).run(recipes, markers == null ? Map.of() : markers, ph, vanillaCopies, searchCopies, baseId);
    }

    private Prepared run(List<Recipe> recipes, Map<String, Integer> markers, Placeholders ph, boolean vanilla, boolean search,
                         int baseId) throws Exception {
        List<Copy> out = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        int skipped = 0, nVanilla = 0, nSearch = 0;
        if (vanilla) {
            for (Recipe r : recipes) {
                if (r.origin() != Origin.SERVER) continue;
                try {
                    Copy c = vanillaCopy(r, baseId + out.size());
                    out.add(c);
                    nVanilla++;
                } catch (Exception ex) {
                    skipped++;
                    if (problems.size() < 20) problems.add(r.id() + ": " + ex.getMessage());
                }
            }
        }
        if (search && !markers.isEmpty()) {
            Object lockedCell = null;
            for (Recipe r : recipes) {
                Display res = r.result();
                if (!Recipes.crafting(r) || res == null || res.mark() == null || res.mark().key() == null) continue;
                String marker = MarkerKeys.enchantmentKey(res.mark().key());
                if (!markers.containsKey(marker)) continue;
                try {
                    if (lockedCell == null && r.lockKey() != null) lockedCell = slot(ph.locked());
                    out.add(searchCopy(r, marker, lockedCell, ph.locked(), baseId + out.size()));
                    nSearch++;
                } catch (Exception ex) {
                    skipped++;
                    if (problems.size() < 20) problems.add("search " + r.id() + ": " + ex.getMessage());
                }
            }
        }
        return new Prepared(List.copyOf(out), baseId, nVanilla, nSearch, skipped, List.copyOf(problems));
    }

    private Copy vanillaCopy(Recipe r, int id) throws Exception {
        Object result = result(r.result());
        Object display;
        Category cat;
        int min = 0;
        switch (r) {
            case Shaped s -> {
                if (s.width() > 3 || s.height() > 3) throw new IllegalArgumentException("grid larger than 3x3");
                List<Object> cells = new ArrayList<>(s.cells().size());
                boolean any = false;
                for (Ingr in : s.cells()) {
                    Object slot = in == null ? nms.empty() : required(in);
                    any |= in != null;
                    cells.add(slot);
                }
                if (!any) throw new IllegalArgumentException("no ingredient");
                display = nms.shaped(s.width(), s.height(), cells, result, Station.CRAFTING_TABLE);
                cat = craftingCategory(s.category());
            }
            case Shapeless s -> {
                if (s.ingredients().size() > 9) throw new IllegalArgumentException("more than 9 ingredients");
                List<Object> in = new ArrayList<>(s.ingredients().size());
                for (Ingr i : s.ingredients()) in.add(required(i));
                display = nms.shapeless(in, result, Station.CRAFTING_TABLE);
                cat = craftingCategory(s.category());
            }
            case Cooking c -> {
                Station st;
                switch (c.serializer()) {
                    case "minecraft:blasting" -> {
                        st = Station.BLAST_FURNACE;
                        cat = c.category() == 1 ? Category.BLAST_FURNACE_BLOCKS : Category.BLAST_FURNACE_MISC;
                    }
                    case "minecraft:smoking" -> {
                        st = Station.SMOKER;
                        cat = Category.SMOKER_FOOD;
                    }
                    case "minecraft:campfire_cooking" -> {
                        st = Station.CAMPFIRE;
                        cat = Category.CAMPFIRE;
                    }
                    default -> {
                        st = Station.FURNACE;
                        cat = c.category() == 0 ? Category.FURNACE_FOOD : c.category() == 1 ? Category.FURNACE_BLOCKS
                                : Category.FURNACE_MISC;
                    }
                }
                display = nms.furnace(required(c.input()), result, st, Math.max(1, c.time()), c.experience());
            }
            case Stonecut s -> {
                display = nms.stonecutter(required(s.input()), result);
                cat = Category.STONECUTTER;
                min = STONECUTTER_SMITHING_PROTOCOL;
            }
            case Smithing s -> {
                Object base = required(s.base());
                display = nms.smithing(s.template() == null ? nms.empty() : slot(s.template()), base,
                        s.addition() == null ? nms.empty() : slot(s.addition()), result);
                cat = Category.SMITHING;
                min = STONECUTTER_SMITHING_PROTOCOL;
            }
        }
        return new Copy(Kind.VANILLA, r.id(), io.github.slimefuntojei.model.RecipeIds.serverKey(r.id()), null, min,
                nms.entry(id, display, cat), display, null, null, r);
    }

    private Copy searchCopy(Recipe r, String marker, Object lockedCell, Object lockedPrint, int id) throws Exception {
        Display res = r.result().withNote(r.note());                 // machine line first, like the book entry
        Object book = bookMemo.containsKey(res) ? bookMemo.get(res) : stacks.markerBook(res, marker);
        bookMemo.put(res, book);
        if (book == null) throw new IllegalArgumentException("marker " + marker + " not in the server registry");
        Object result = nms.slot(book);
        List<Ingr> grid = Recipes.grid3x3(r);
        List<Object> cells = new ArrayList<>(9);
        boolean any = false;
        for (Ingr in : grid) {
            Object slot = in == null ? nms.empty() : slot(in);
            any |= slot != nms.empty();
            cells.add(slot);
        }
        if (!any) throw new IllegalArgumentException("no known ingredient");
        Category cat = craftingCategory(Recipes.category(r));
        Object open = nms.shaped(3, 3, cells, result, Station.CRAFTING_TABLE);
        Object locked = null, lockedEntry = null;
        if (r.lockKey() != null && lockedCell != null && lockedCell != nms.empty()) {
            locked = nms.shaped(3, 3, Collections.nCopies(9, lockedCell), result, Station.CRAFTING_TABLE);
            lockedEntry = nms.entry(id, locked, cat);
        }
        return new Copy(Kind.SEARCH, r.id(), null, r.lockKey(), 0, nms.entry(id, open, cat), open, lockedEntry, locked,
                r.lockKey() == null ? List.of(Kind.SEARCH, r, marker) : List.of(Kind.SEARCH, r, marker, lockedPrint));
    }

    private static Category craftingCategory(int c) {
        return switch (c) {
            case Recipe.BUILDING -> Category.CRAFTING_BUILDING_BLOCKS;
            case Recipe.REDSTONE -> Category.CRAFTING_REDSTONE;
            case Recipe.EQUIPMENT -> Category.CRAFTING_EQUIPMENT;
            default -> Category.CRAFTING_MISC;
        };
    }

    private Object result(Display d) throws Exception {
        Object s = stack(d);
        if (s == null) throw new IllegalArgumentException("unknown result " + (d == null ? null : d.item()));
        return nms.slot(s);
    }

    /** Slot of an ingredient that must show something. */
    private Object required(Ingr in) throws Exception {
        Object s = in == null ? nms.empty() : slot(in);
        if (s == nms.empty()) throw new IllegalArgumentException("no known ingredient");
        return s;
    }

    /** Each allowed item (with the ingredient's look), cycling when there are several; unknown items are left out. */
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
        Object s = stacks.stack(d);
        stackMemo.put(d, s);
        return s;
    }
}
