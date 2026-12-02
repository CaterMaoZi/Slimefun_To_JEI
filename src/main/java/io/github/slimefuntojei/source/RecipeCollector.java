// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.source.slimefun.SfItemView;
import io.github.slimefuntojei.source.slimefun.SfMachineRecipe;
import io.github.slimefuntojei.source.slimefun.SlimefunBridge;
import io.github.slimefuntojei.source.slimefun.SlimefunRecipeSource;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Reads every recipe the viewers should show (main / global region thread only): all server recipes through Bukkit,
 * every enabled, visible Slimefun item recipe and the work of Slimefun machines. Ids are unique within the set.
 */
public final class RecipeCollector {

    private final Settings.Sources cfg;
    private final RecipeTexts texts;
    private final Placeholders ph;
    private final Optional<SlimefunBridge> sf;
    private final Logger log;

    public RecipeCollector(Settings.Sources cfg, RecipeTexts texts, Placeholders ph, Optional<SlimefunBridge> sf, Logger log) {
        this.cfg = cfg;
        this.texts = texts;
        this.ph = ph;
        this.sf = sf == null ? Optional.empty() : sf;
        this.log = log;
    }

    public RecipeSet collect() {
        List<Recipe> out = new ArrayList<>();
        Set<String> used = new HashSet<>();
        Collector stats = new Collector();
        ItemConverter items = new ItemConverter(sf.isPresent() ? sf.get()::idOf : null);
        try {
            new ServerRecipeSource(cfg.server(), items).collect(out, used, stats);
        } catch (Throwable t) {
            stats.problem("server recipes: " + t);
        }
        var policy = org.bukkit.Bukkit.getServicesManager().load(io.github.slimefuntojei.api.RecipeVisibility.class);
        java.util.function.Predicate<String> allowed = id -> id == null || policy == null || policy.visible(id);
        java.util.function.Predicate<io.github.slimefuntojei.model.Display> show = display -> display == null
                || display.mark() == null || !display.mark().key().startsWith("sf:")
                || allowed.test(display.mark().key().substring(3));
        if (policy != null) out.removeIf(recipe -> !show.test(recipe.result()));
        if (sf.isPresent() && cfg.slimefun().enabled()) {
            SlimefunBridge b = sf.get();
            try {
                List<SfItemView> views = cfg.slimefun().itemRecipes() ? b.items(items::display) : List.of();
                List<SfMachineRecipe> machines = cfg.slimefun().machineRecipes() ? b.machineRecipes(items::display) : List.of();
                if (policy != null) {
                    views = views.stream().filter(v -> allowed.test(v.id()) && allowed.test(v.machineId())
                            && v.grid().stream().allMatch(show)).toList();
                    machines = machines.stream().filter(m -> allowed.test(m.machineId())
                            && m.inputs().stream().allMatch(show) && m.outputs().stream().allMatch(show)).toList();
                }
                new SlimefunRecipeSource(cfg.slimefun(), texts, ph, ItemConverter::translationKey).collect(views, machines, out, used, stats);
            } catch (Throwable t) {
                stats.problem("slimefun: " + t);
                if (log != null) log.warning("Reading Slimefun recipes failed: " + t);
            }
        }
        return new RecipeSet(out, stats.stats(), stats.problems());
    }
}
