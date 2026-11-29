// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Small helpers over {@link Recipe}s shared by the encoders, the search index and the recipe book. */
public final class Recipes {

    private Recipes() {
    }

    /** Every ingredient of {@code r} (nulls included for empty slots / missing smithing parts). */
    public static List<Ingr> ingredients(Recipe r) {
        List<Ingr> out = new ArrayList<>();
        switch (r) {
            case Shaped x -> out.addAll(x.cells());
            case Shapeless x -> out.addAll(x.ingredients());
            case Cooking x -> out.add(x.input());
            case Stonecut x -> out.add(x.input());
            case Smithing x -> {
                out.add(x.template());
                out.add(x.base());
                out.add(x.addition());
            }
        }
        return out;
    }

    /** True for crafting-table recipes (shaped / shapeless). */
    public static boolean crafting(Recipe r) {
        return r instanceof Shaped || r instanceof Shapeless;
    }

    public static int category(Recipe r) {
        return switch (r) {
            case Shaped s -> s.category();
            case Shapeless s -> s.category();
            default -> Recipe.MISC;
        };
    }

    /**
     * The 3×3 grid of a crafting recipe, row-major: shaped recipes keep their layout (top left), shapeless ones are
     * laid out in order (a single ingredient in the centre).
     */
    public static List<Ingr> grid3x3(Recipe r) {
        Ingr[] grid = new Ingr[9];
        if (r instanceof Shaped s) {
            if (s.width() < 1 || s.height() < 1 || s.width() > 3 || s.height() > 3 || s.cells().size() != s.width() * s.height()) {
                throw new IllegalArgumentException("bad shape");
            }
            for (int y = 0; y < s.height(); y++) {
                for (int x = 0; x < s.width(); x++) grid[y * 3 + x] = s.cells().get(y * s.width() + x);
            }
        } else if (r instanceof Shapeless s) {
            List<Ingr> in = s.ingredients();
            if (in.isEmpty() || in.size() > 9) throw new IllegalArgumentException("bad ingredient count");
            if (in.size() == 1) grid[4] = in.get(0);
            else for (int i = 0; i < in.size(); i++) grid[i] = in.get(i);
        } else {
            throw new IllegalArgumentException("not a crafting recipe");
        }
        return Arrays.asList(grid);
    }
}
