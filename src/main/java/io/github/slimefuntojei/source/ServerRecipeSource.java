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

/**
 * Every server recipe through Bukkit ({@code Bukkit.recipeIterator()}, main thread): shaped, shapeless, transmute (as
 * shapeless: shulker box and bundle dyeing, map cloning), the four cooking types, stonecutting and smithing-transform.
 * Skipped: special recipes without data ({@code crafting_special_*}: armour dyeing, firework rockets, banner patterns,
 * map extending, book cloning …; {@code crafting_dye}) and smithing trims (registry-bound patterns). Server recipes
 * keep their keys as ids.
 */
public final class ServerRecipeSource {

    private final Settings.ServerRecipes cfg;
    private final ItemConverter items;

    public ServerRecipeSource(Settings.ServerRecipes cfg, ItemConverter items) {
        this.cfg = cfg;
        this.items = items;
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
                Recipe m = convert(r, key, used);
                if (m != null) {
                    out.add(m);
                    stats.count(vanilla ? "vanilla" : "plugin");
                } else {
                    stats.count("skipped_server");
                }
            } catch (RuntimeException ex) {
                stats.problem(key + ": " + ex);
            }
        }
    }

    Recipe convert(org.bukkit.inventory.Recipe r, NamespacedKey key, Set<String> used) {
        switch (kind(r)) {
            case TRANSMUTE -> {
                return transmute(r, key, used);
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

    /** Paper 1.21.2+ {@code TransmuteRecipe} (absent from the 1.20.6 API): input + material → result, as shapeless. */
    private Recipe transmute(org.bukkit.inventory.Recipe r, NamespacedKey key, Set<String> used) {
        try {
            Ingr a = items.ingredient((RecipeChoice) call(r, "getInput"));
            Ingr b = items.ingredient((RecipeChoice) call(r, "getMaterial"));
            Display res = items.display((ItemStack) call(r, "getResult"));
            if (a == null || b == null || res == null) return null;
            String group = (String) call(r, "getGroup");
            Object cat = call(r, "getCategory");
            return new Shapeless(RecipeIds.unique(key.toString(), used), group, cat instanceof org.bukkit.inventory.recipe.CraftingBookCategory c
                    ? category(c) : Recipe.MISC, List.of(a, b), res, null, null, false, Origin.SERVER);
        } catch (ReflectiveOperationException | ClassCastException ex) {
            return null;
        }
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
