// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The result of one collection: unique recipe ids, statistics for the log and the first problems. */
public record RecipeSet(List<Recipe> recipes, Map<String, Integer> stats, List<String> problems) {

    public static final RecipeSet EMPTY = new RecipeSet(List.of(), Map.of(), List.of());

    public RecipeSet {
        recipes = List.copyOf(recipes);
        stats = Map.copyOf(stats);
        problems = List.copyOf(problems);
    }

    /** Every lock key used by a recipe of the set. */
    public Set<String> lockKeys() {
        Set<String> out = new LinkedHashSet<>();
        for (Recipe r : recipes) if (r.lockKey() != null) out.add(r.lockKey());
        return out;
    }
}
