// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.Cooking;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeIds;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.BlastingRecipe;
import org.bukkit.inventory.CampfireRecipe;
import org.bukkit.inventory.ComplexRecipe;
import org.bukkit.inventory.CookingRecipe;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmithingTransformRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.StonecuttingRecipe;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Every server recipe through Bukkit ({@code Bukkit.recipeIterator()}, main thread): shaped, shapeless, transmute (as
 * shapeless: shulker box and bundle dyeing, map cloning; one recipe per material count like the vanilla recipe book,
 * see {@link #transmuteRecipes}), the four cooking types, stonecutting and smithing-transform.
 * Skipped: special recipes without data ({@code crafting_special_*}: armour dyeing, firework rockets, banner patterns,
 * map extending, book cloning …; {@code crafting_dye}) and smithing trims (registry-bound patterns). Server recipes
 * keep their keys as ids.
 */
public final class ServerRecipeSource {

    private final Settings.ServerRecipes cfg;
    private final ItemConverter items;
    private final Function<String, TransmuteCounts> transmuteCounts;

    public ServerRecipeSource(Settings.ServerRecipes cfg, ItemConverter items) {
        this(cfg, items, new TransmuteCounts.FromServer());
    }

    /** {@code transmuteCounts}: material counts of a transmute recipe by key (null = one material, result as is). */
    ServerRecipeSource(Settings.ServerRecipes cfg, ItemConverter items, Function<String, TransmuteCounts> transmuteCounts) {
        this.cfg = cfg;
        this.items = items;
        this.transmuteCounts = transmuteCounts;
    }

    /** Adds the converted recipes to {@code out}; counts go to {@code stats}. */
    public void collect(List<Recipe> out, Set<String> used, Collector stats) {
        if (!cfg.vanilla() && !cfg.pluginRecipes()) return;
        Iterator<org.bukkit.inventory.Recipe> it = Bukkit.recipeIterator();
        while (it.hasNext()) {
            org.bukkit.inventory.Recipe r;
            try {
                r = it.next();
            } catch (Throwable t) {
                stats.problem("recipe iterator: " + t);
                continue;
            }
            if (!(r instanceof Keyed keyed)) continue;
            NamespacedKey key = keyed.getKey();
            boolean vanilla = NamespacedKey.MINECRAFT.equals(key.getNamespace());
            if (vanilla ? !cfg.vanilla() : !cfg.pluginRecipes()) continue;
            if (cfg.excludeNamespaces().contains(key.getNamespace())) continue;
            try {
                List<Recipe> m = kind(r) == Kind.TRANSMUTE ? transmute(r, key, used) : single(convert(r, key, used));
                if (!m.isEmpty()) {
                    out.addAll(m);
                    stats.count(vanilla ? "vanilla" : "plugin");
                    if (m.size() > 1) stats.count("transmute_counts", m.size() - 1);
                } else {
                    stats.count("skipped_server");
                }
            } catch (RuntimeException ex) {
                stats.problem(key + ": " + ex);
            }
        }
    }

    private static List<Recipe> single(Recipe r) {
        return r == null ? List.of() : List.of(r);
    }

    /** One recipe of every kind but transmute ({@link #transmute}); null when it is not shown. */
    Recipe convert(org.bukkit.inventory.Recipe r, NamespacedKey key, Set<String> used) {
        switch (kind(r)) {
            case TRANSMUTE -> {
                List<Recipe> t = transmute(r, key, used);
                return t.isEmpty() ? null : t.get(0);
            }
            case SPECIAL -> {
                return null;                              // special recipes (dyeing, map extending ...): no data to show
            }
            default -> {
                // below
            }
        }
        if (r instanceof ShapedRecipe s) {
            String[] shape = s.getShape();
            int h = shape.length, w = 0;
            for (String row : shape) w = Math.max(w, row.length());
            if (h < 1 || h > 3 || w < 1 || w > 3) return null;
            Map<Character, RecipeChoice> map = s.getChoiceMap();
            List<Ingr> cells = new ArrayList<>(w * h);
            for (String row : shape) {
                for (int x = 0; x < w; x++) {
                    RecipeChoice c = x < row.length() ? map.get(row.charAt(x)) : null;
                    cells.add(items.ingredient(c));
                }
            }
            Display res = items.display(s.getResult());
            if (res == null) return null;
            return new Shaped(RecipeIds.unique(key.toString(), used), s.getGroup(), category(s.getCategory()), w, h,
                    cells, res, null, null, Origin.SERVER);
        }
        if (r instanceof ShapelessRecipe s) {
            List<Ingr> list = new ArrayList<>();
            for (RecipeChoice c : s.getChoiceList()) {
                Ingr i = items.ingredient(c);
                if (i != null) list.add(i);
            }
            Display res = items.display(s.getResult());
            if (res == null || list.isEmpty()) return null;
            return new Shapeless(RecipeIds.unique(key.toString(), used), s.getGroup(), category(s.getCategory()), list,
                    res, null, null, false, Origin.SERVER);
        }
        if (r instanceof CookingRecipe<?> c) {
            String ser = c instanceof FurnaceRecipe ? "minecraft:smelting" : c instanceof BlastingRecipe ? "minecraft:blasting"
                    : c instanceof SmokingRecipe ? "minecraft:smoking" : c instanceof CampfireRecipe ? "minecraft:campfire_cooking" : null;
            Ingr in = items.ingredient(c.getInputChoice());
            Display res = items.display(c.getResult());
            if (ser == null || in == null || res == null) return null;
            int cat = switch (c.getCategory()) {
                case FOOD -> 0;
                case BLOCKS -> 1;
                default -> 2;
            };
            return new Cooking(ser, RecipeIds.unique(key.toString(), used), c.getGroup(), cat, in, res, c.getExperience(),
                    c.getCookingTime(), Origin.SERVER);
        }
        if (r instanceof StonecuttingRecipe s) {
            Ingr in = items.ingredient(s.getInputChoice());
            Display res = items.display(s.getResult());
            return in == null || res == null ? null : new Stonecut(RecipeIds.unique(key.toString(), used), in, res, Origin.SERVER);
        }
        if (r instanceof SmithingTransformRecipe s) {
            Ingr base = items.ingredient(s.getBase());
            Display res = items.display(s.getResult());
            if (base == null || res == null) return null;
            return new Smithing(RecipeIds.unique(key.toString(), used), items.ingredient(s.getTemplate()), base,
                    items.ingredient(s.getAddition()), res, Origin.SERVER);
        }
        return null;                                      // smithing trim (registry-bound pattern) and unknown types
    }

    /** How {@link #convert} treats a Bukkit recipe before looking at its concrete type. */
    enum Kind { TRANSMUTE, SPECIAL, OTHER }

    /**
     * Paper's {@code TransmuteRecipe} (shulker box / bundle dyeing, map cloning) also implements {@code ComplexRecipe};
     * it is recognised first, so only the special recipes without data are left out.
     */
    static Kind kind(org.bukkit.inventory.Recipe r) {
        if (r.getClass().getName().endsWith("TransmuteRecipe") || implementsNamed(r.getClass(), "org.bukkit.inventory.TransmuteRecipe")) {
            return Kind.TRANSMUTE;
        }
        return r instanceof ComplexRecipe ? Kind.SPECIAL : Kind.OTHER;
    }

    /**
     * Paper 1.21.2+ {@code TransmuteRecipe} (absent from the 1.20.6 API): input + material → result, as shapeless. The
     * Bukkit API has no material count, so it is read from the server's own recipe ({@link TransmuteCounts}).
     */
    private List<Recipe> transmute(org.bukkit.inventory.Recipe r, NamespacedKey key, Set<String> used) {
        try {
            Ingr a = items.ingredient((RecipeChoice) call(r, "getInput"));
            Ingr b = items.ingredient((RecipeChoice) call(r, "getMaterial"));
            Display res = items.display((ItemStack) call(r, "getResult"));
            if (a == null || b == null || res == null) return List.of();
            String group = (String) call(r, "getGroup");
            Object cat = call(r, "getCategory");
            TransmuteCounts counts = null;
            try {
                counts = transmuteCounts == null ? null : transmuteCounts.apply(key.toString());
            } catch (RuntimeException | LinkageError ignored) {
                // unknown: one material
            }
            return transmuteRecipes(key.toString(), group, cat instanceof org.bukkit.inventory.recipe.CraftingBookCategory c
                    ? category(c) : Recipe.MISC, a, b, res, counts, used);
        } catch (ReflectiveOperationException | ClassCastException ex) {
            return List.of();
        }
    }

    /**
     * The recipes of one transmute recipe, as the vanilla recipe book shows it ({@code TransmuteRecipe.display()}): one
     * shapeless recipe per material count from the minimum to the maximum, the input plus that many materials, and the
     * result count grown by the material count when the recipe adds it ({@code add_material_count_to_result}, map
     * cloning: a filled map and 1 to 8 maps give 2 to 9 filled maps). The minimum count keeps the recipe key as id, the
     * others get {@code <key>/materials_<n>} ({@link RecipeIds#transmuteVariant}). {@code counts} null: one material.
     */
    static List<Recipe> transmuteRecipes(String key, String group, int category, Ingr input, Ingr material, Display result,
                                         TransmuteCounts counts, Set<String> used) {
        TransmuteCounts c = counts == null ? TransmuteCounts.ONE : counts;
        List<Recipe> out = new ArrayList<>(c.max() - c.min() + 1);
        for (int n = c.min(); n <= c.max(); n++) {
            List<Ingr> in = new ArrayList<>(n + 1);
            in.add(input);
            for (int i = 0; i < n; i++) in.add(material);
            Display res = c.addToResult() ? result.withCount(result.count() + n) : result;
            String id = n == c.min() ? key : RecipeIds.transmuteVariant(key, n);
            out.add(new Shapeless(RecipeIds.unique(id, used), group, category, in, res, null, null, false, Origin.SERVER));
        }
        return out;
    }

    private static boolean implementsNamed(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) if (k.getName().equals(name)) return true;
        return false;
    }

    private static Object call(Object o, String name) throws ReflectiveOperationException {
        Method m = o.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(o);
    }

    static int category(org.bukkit.inventory.recipe.CraftingBookCategory c) {
        if (c == null) return Recipe.MISC;
        return switch (c) {
            case BUILDING -> Recipe.BUILDING;
            case REDSTONE -> Recipe.REDSTONE;
            case EQUIPMENT -> Recipe.EQUIPMENT;
            default -> Recipe.MISC;
        };
    }
}
