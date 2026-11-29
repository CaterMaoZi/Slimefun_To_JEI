// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.LockKeys;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeIds;
import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.source.Collector;
import io.github.slimefuntojei.source.RecipeTexts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Slimefun views → recipes (pure; tested with a fake bridge).
 * <ol>
 *   <li>Item recipes: grid types → shaped 3×3; types with a machine → shapeless (≤ 9 ingredients) with the machine
 *   line; types without a machine (mob drop, GEO, …) → <i>Not craftable</i> entry with "Obtained by: &lt;type&gt;";
 *   grids with more than 9 filled cells → <i>Not craftable</i> with {@code recipe.grid-too-large}. Lock key
 *   {@code sf:<item id>}.</li>
 *   <li>Machine work: input → output pairs as optional shapeless recipes with "Processed in the &lt;machine&gt;"; pairs
 *   whose output is already an item recipe of that machine are dropped; extra outputs go into a lore line; lock key
 *   {@code sf:<machine id>}. Identical pairs of several machines (the tiers of one machine) become one recipe naming
 *   every machine, locked while all of them are ({@code merge-machine-recipes}). Pairs of
 *   {@code display-only-input-machines} become <i>Not craftable</i>.</li>
 * </ol>
 * Machine-work ids come from the content, not from the position in Slimefun's lists (Slimefun builds some of those
 * lists in a different order on every start): {@code slimefuntojei:sfm/<machine>/<hash>}, where the hash covers the
 * sorted machine ids, the layout and the items, amounts and Slimefun ids of the inputs and outputs (and
 * {@code _2}, {@code _3} … for equal hashes, numbered in a stable order of the full displays). Machine work is listed
 * sorted by id, so the same recipes give the same ids in the same order on every start (and the same payload bytes,
 * unless Slimefun renders an item differently: Slimefun 5 orders the enchantment lore of enchanted gear per start).
 * An item without a machine whose result a machine recipe shows gets no <i>Not craftable</i> entry: the machine recipe
 * already tells how it is made.
 */
public final class SlimefunRecipeSource {

    public static final String LOCK_PREFIX = "sf:";

    private final Settings.Slimefun cfg;
    private final RecipeTexts texts;
    private final Placeholders ph;
    private final java.util.function.Function<String, String> translationKey;

    /** Vanilla item names in recipe text use {@code item.<namespace>.<path>} keys (tests). */
    public SlimefunRecipeSource(Settings.Slimefun cfg, RecipeTexts texts, Placeholders ph) {
        this(cfg, texts, ph, io.github.slimefuntojei.source.ItemConverter::fallbackTranslationKey);
    }

    /** {@code translationKey}: client translation key of a vanilla item id (names it in each player's language). */
    public SlimefunRecipeSource(Settings.Slimefun cfg, RecipeTexts texts, Placeholders ph,
                                java.util.function.Function<String, String> translationKey) {
        this.cfg = cfg;
        this.texts = texts;
        this.ph = ph;
        this.translationKey = translationKey;
    }

    public void collect(List<SfItemView> items, List<SfMachineRecipe> machines, List<Recipe> out, Set<String> used,
                        Collector stats) {
        Set<String> madeBy = new HashSet<>();
        if (items != null) {
            for (SfItemView v : items) {
                if (excluded(v.id(), v.addon())) continue;
                if (v.machineId() != null && v.result() != null && v.result().mark() != null) {
                    madeBy.add(v.machineId() + "|" + v.result().mark().key());
                }
            }
        }
        List<Recipe> machineOut = new ArrayList<>();
        Set<String> producedByMachines = new HashSet<>();
        if (machines != null) {
            Map<List<Object>, List<Work>> groups = new LinkedHashMap<>();
            List<Pending> pending = new ArrayList<>();         // Work groups and Not craftable entries, before ids
            for (SfMachineRecipe m : machines) {
                try {
                    if (excluded(m.machineId(), m.addon())) continue;
                    Object r = machineRecipe(m, madeBy, stats);
                    if (r instanceof Work w) {
                        List<Object> key = cfg.mergeMachineRecipes() ? w.key() : List.of(w);
                        List<Work> g = groups.get(key);
                        if (g == null) {
                            g = new ArrayList<>();
                            groups.put(key, g);
                        }
                        if (g.stream().noneMatch(x -> java.util.Objects.equals(x.machineId(), w.machineId()))) g.add(w);
                    } else if (r instanceof Unsupported u) {
                        pending.add(new Pending(base(List.of(u.machineId()), "unsupported|" + u.content()), u.detail(), u));
                    }
                } catch (RuntimeException ex) {
                    stats.problem("sf machine " + m.machineId() + ": " + ex);
                }
            }
            for (List<Work> g : groups.values()) {
                g.sort(java.util.Comparator.comparing(w -> String.valueOf(w.machineId())));
                List<String> ids = new ArrayList<>(g.size());
                for (Work w : g) ids.add(String.valueOf(w.machineId()));
                pending.add(new Pending(base(ids, g.get(0).content()), g.get(0).detail(), g));
            }
            // equal bases (same items, other names or lore) are numbered in the order of their full displays
            pending.sort(java.util.Comparator.comparing(Pending::base).thenComparing(Pending::detail));
            for (Pending n : pending) {
                String id = RecipeIds.unique(n.base(), used);
                if (n.source() instanceof Unsupported u) {
                    stats.count("unsupported");
                    machineOut.add(ph.unsupportedRecipe(id, u.result(), texts.obtainedBy(u.machineName()), Origin.UNSUPPORTED));
                    continue;
                }
                @SuppressWarnings("unchecked") List<Work> g = (List<Work>) n.source();
                Recipe r = merged(g, id, stats);
                machineOut.add(r);
                if (r.result() != null && r.result().mark() != null) producedByMachines.add(r.result().mark().key());
            }
            machineOut.sort(java.util.Comparator.comparing(Recipe::id));
        }
        if (items != null) {
            for (SfItemView v : items) {
                try {
                    if (excluded(v.id(), v.addon())) continue;
                    Recipe r = itemRecipe(v, used, stats, producedByMachines);
                    if (r != null) out.add(r);
                } catch (RuntimeException ex) {
                    stats.problem("sf " + v.id() + ": " + ex);
                }
            }
        }
        out.addAll(machineOut);
    }

    private boolean excluded(String id, String addon) {
        return cfg.excluded(id) || (addon != null && cfg.excludeAddons().contains(addon.toLowerCase(java.util.Locale.ROOT)));
    }

    private String lockKey(String id) {
        return cfg.lockUnresearched() && id != null ? LOCK_PREFIX + id : null;
    }

    Recipe itemRecipe(SfItemView v, Set<String> used, Collector stats) {
        return itemRecipe(v, used, stats, Set.of());
    }

    /** {@code producedByMachines}: mark keys of items a machine recipe shows as its result (no "Not craftable" for them). */
    Recipe itemRecipe(SfItemView v, Set<String> used, Collector stats, Set<String> producedByMachines) {
        String type = v.typeKey() == null ? "" : v.typeKey();
        if (type.isEmpty() || type.endsWith(":null") || v.result() == null) return null;
        boolean grid = cfg.gridRecipeTypes().contains(type);
        boolean machine = v.machineId() != null;
        List<Display> cells = v.grid();
        int filled = 0, lastFilled = -1;
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i) != null) {
                filled++;
                lastFilled = i;
            }
        }
        if (!grid && !machine) {
            if (!cfg.unsupportedEntries()) return null;
            if (v.result().mark() != null && producedByMachines.contains(v.result().mark().key())) {
                stats.count("unsupported_made_by_machine");  // a machine recipe already shows how it is made
                return null;
            }
            String typeName = v.typeName() == null || v.typeName().isBlank() ? texts.defaultTypeName() : v.typeName();
            stats.count("unsupported");
            return ph.unsupportedRecipe(RecipeIds.unique("slimefuntojei:sfu/" + v.id(), used), v.result(),
                    texts.obtainedBy(typeName), Origin.UNSUPPORTED);
        }
        if (filled == 0) return null;
        Text note = machine
                ? (v.machineListsPairs() ? texts.processedIn(v.machineName()) : texts.craftedIn(v.machineName()))
                : texts.obtainedBy(v.typeName() == null || v.typeName().isBlank() ? texts.defaultTypeName() : v.typeName());
        if (lastFilled >= 9 || (!grid && filled > 9)) {
            if (!cfg.unsupportedEntries()) return null;
            stats.count("too_large");
            return ph.unsupportedRecipe(RecipeIds.unique("slimefuntojei:sfu/" + v.id(), used), v.result().withNote(note),
                    texts.gridTooLarge(), Origin.UNSUPPORTED);
        }
        String id = RecipeIds.unique("slimefuntojei:sf/" + v.id(), used);
        stats.count("slimefun");
        if (grid) {
            List<Ingr> in = new ArrayList<>(9);
            for (int i = 0; i < 9; i++) in.add(ingredient(i < cells.size() ? cells.get(i) : null));
            return new Shaped(id, "", Recipe.MISC, 3, 3, in, v.result(), note, lockKey(v.id()), Origin.SLIMEFUN);
        }
        List<Ingr> in = new ArrayList<>();
        for (Display d : cells) {
            Ingr i = ingredient(d);
            if (i != null) in.add(i);
        }
        return new Shapeless(id, "", Recipe.MISC, in, v.result(), note, lockKey(v.id()), false, Origin.SLIMEFUN);
    }

    /** Machine work before its id is known: the id base, the full displays (tie-break) and the work itself. */
    private record Pending(String base, String detail, Object source) {
    }

    /** {@code slimefuntojei:sfm/<first machine>/<hash of the machines and the content>} (machine ids sorted). */
    static String base(List<String> machineIds, String content) {
        List<String> sorted = new ArrayList<>(machineIds);
        java.util.Collections.sort(sorted);
        return "slimefuntojei:sfm/" + sorted.get(0) + "/" + RecipeIds.contentHash(String.join(",", sorted) + "|" + content);
    }

    /**
     * What identifies a machine recipe whatever order Slimefun lists it in: the layout and, per input cell and per
     * output, the item, amount and Slimefun id ({@code -} for an empty cell).
     */
    static String content(SfMachineRecipe m, boolean shaped) {
        StringBuilder b = new StringBuilder();
        b.append(m.listsPairs() ? 'P' : 'C').append(shaped ? 'S' : 'L').append('|');
        for (Display d : m.inputs()) b.append(cell(d)).append(';');
        b.append("->");
        for (Display d : m.outputs()) if (d != null) b.append(cell(d)).append(';');
        return b.toString();
    }

    private static String cell(Display d) {
        if (d == null || d.item() == null || d.item().equals("minecraft:air")) return "-";
        return d.item() + "*" + d.count() + (d.mark() != null && d.mark().key() != null ? "@" + d.mark().key() : "");
    }

    /** The full displays of a machine recipe (names, lore ...): orders recipes whose {@link #content} is equal. */
    static String detail(SfMachineRecipe m) {
        return m.inputs() + "->" + m.outputs();
    }

    /** A <i>Not craftable</i> pair of a {@code display-only-input-machines} machine, before its id is known. */
    record Unsupported(String machineId, String machineName, Display result, String content, String detail) {
    }

    /** A {@link Work} pair, an {@link Unsupported} pair ({@code display-only-input-machines}) or null. */
    Object machineRecipe(SfMachineRecipe m, Set<String> madeBy, Collector stats) {
        List<Display> outputs = new ArrayList<>();
        for (Display d : m.outputs()) if (d != null) outputs.add(d);
        if (outputs.isEmpty()) return null;
        Display result = outputs.get(0);
        if (cfg.displayOnlyInputMachines().contains(m.machineId())) {
            if (!cfg.unsupportedEntries()) return null;
            return new Unsupported(m.machineId(), m.machineName(), result, content(m, false), detail(m));
        }
        if (outputs.size() == 1 && result.mark() != null && madeBy.contains(m.machineId() + "|" + result.mark().key())) {
            return null;                                  // already shown as that item's own recipe
        }
        List<Ingr> in = new ArrayList<>();
        int lastFilled = -1;
        for (int k = 0; k < m.inputs().size(); k++) {
            Ingr i = ingredient(m.inputs().get(k));
            if (i != null) {
                in.add(i);
                lastFilled = k;
            }
        }
        if (in.isEmpty()) return null;
        if (in.size() > 9) {
            stats.count("machine_too_large");
            return null;
        }
        boolean shaped = !m.listsPairs() && lastFilled < 9 && m.machineId() != null
                && cfg.gridRecipeTypes().contains("slimefun:" + m.machineId().toLowerCase(java.util.Locale.ROOT));
        if (outputs.size() > 1) {
            List<Text> names = new ArrayList<>();
            for (Display d : outputs.subList(1, outputs.size())) names.add(outputName(d));
            result = result.withLoreLine(texts.extraOutputs(names));
        }
        if (shaped) {                                     // a crafting table: keep the grid positions
            List<Ingr> cells = new ArrayList<>(9);
            for (int k = 0; k < 9; k++) cells.add(k < m.inputs().size() ? ingredient(m.inputs().get(k)) : null);
            in = cells;
        }
        return new Work(m.machineId(), m.machineName(), m.listsPairs(), shaped,
                java.util.Collections.unmodifiableList(new ArrayList<>(in)), result, content(m, shaped), detail(m));
    }

    /**
     * An extra output for the "Also produces" line: its own name (without its colours), or for a vanilla item without
     * one the client's translated item name; " ×n" for amounts above one.
     */
    Text outputName(Display d) {
        List<Seg> segs = new ArrayList<>(2);
        if (d.name() != null && !d.name().isEmpty()) {             // the line's own style: the name's text only
            for (Seg x : d.name().segs()) {
                if (x.translate() != null || !x.text().isEmpty()) {
                    segs.add(new Seg(x.text(), x.translate(), null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET));
                }
            }
        } else {
            String key = null;
            try {
                key = translationKey.apply(d.item());
            } catch (RuntimeException ignored) {
                // fall back to the key form
            }
            if (key == null || key.isBlank()) key = io.github.slimefuntojei.source.ItemConverter.fallbackTranslationKey(d.item());
            segs.add(new Seg(null, key, null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET));
        }
        if (d.count() > 1) segs.add(Seg.plain(" ×" + d.count(), null, Seg.UNSET));
        return new Text(segs);
    }

    /**
     * One machine's input → output pair before identical pairs of several machines are merged. {@code content} /
     * {@code detail}: see {@link #content} and {@link #detail} (equal for equal work of any machine).
     */
    record Work(String machineId, String machineName, boolean listsPairs, boolean shaped, List<Ingr> in, Display result,
                String content, String detail) {
        /** Equal for identical work (same layout, ingredients and result), whichever machine does it. */
        List<Object> key() {
            return java.util.Arrays.asList(listsPairs, shaped, in, result);
        }
    }

    /**
     * The recipe {@code id} of identical work of one or more machines ({@code g}, sorted by machine id): the machine
     * line names all of them, and it is locked only while every one of those machines is locked.
     */
    Recipe merged(List<Work> g, String id, Collector stats) {
        Work w = g.get(0);
        stats.count("machine");
        if (g.size() > 1) stats.count("machine_merged", g.size() - 1);
        List<String> names = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        for (Work x : g) {
            String n = x.machineName() == null || x.machineName().isBlank() ? x.machineId() : x.machineName();
            if (!names.contains(n)) names.add(n);
            keys.add(lockKey(x.machineId()));
        }
        String machines = names.size() == 1 ? names.get(0) : texts.machineList(names);
        Text note = w.listsPairs() ? texts.processedIn(machines) : texts.craftedIn(machines);
        String lock = !cfg.lockUnresearched() ? null : g.size() == 1 ? lockKey(w.machineId()) : LockKeys.anyOf(keys);
        if (w.shaped()) return new Shaped(id, "", Recipe.MISC, 3, 3, w.in(), w.result(), note, lock, Origin.MACHINE);
        return new Shapeless(id, "", Recipe.MISC, w.in(), w.result(), note, lock, true, Origin.MACHINE);
    }

    /** One cell: the exact item, named when it carries a look; amounts above one get the amount line. */
    Ingr ingredient(Display d) {
        if (d == null || d.item() == null || d.item().equals("minecraft:air")) return null;
        Display look = d.count() > 1 ? d.withLoreLine(texts.amount(d.count())) : d;
        return Named.of(look);
    }
}
