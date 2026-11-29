// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.platform.Nms;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * How many materials a transmute recipe takes and whether they add to the result count (26.1+ data:
 * {@code material_count} and {@code add_material_count_to_result}; map cloning is {@code 1..8, true}). Paper's Bukkit
 * {@code TransmuteRecipe} only has the input, the material and the result, so the counts are read from the server's
 * own recipe ({@code net.minecraft.world.item.crafting.TransmuteRecipe}, Mojang names at runtime). Before 26.1 a
 * transmute recipe always takes one material ({@link #ONE}).
 */
public record TransmuteCounts(int min, int max, boolean addToResult) {

    /** Vanilla's limits ({@code TransmuteRecipe.MIN_MATERIAL_COUNT} / {@code MAX_MATERIAL_COUNT}). */
    public static final int MIN = 1, MAX = 8;
    public static final TransmuteCounts ONE = new TransmuteCounts(1, 1, false);

    public TransmuteCounts {
        min = Math.max(MIN, Math.min(MAX, min));
        max = Math.max(min, Math.min(MAX, max));
    }

    /**
     * The counts of a server {@code TransmuteRecipe} object: its {@code materialCount} bounds ({@code min()} /
     * {@code max()}, open ends = 1 / 8 like vanilla) and {@code addMaterialCountToResult}; {@link #ONE} when the recipe
     * has no material count (1.21.2 - 1.21.11).
     */
    public static TransmuteCounts read(Object recipe) throws ReflectiveOperationException {
        Field f = Nms.field(recipe.getClass(), "materialCount");
        if (f == null) return ONE;
        Object bounds = f.get(recipe);
        if (bounds == null) return ONE;
        int min = bound(bounds, "min", MIN);
        int max = bound(bounds, "max", MAX);
        Field add = Nms.field(recipe.getClass(), "addMaterialCountToResult");
        boolean grows = add != null && add.getBoolean(recipe);
        return new TransmuteCounts(min, max, grows);
    }

    private static int bound(Object bounds, String name, int open) throws ReflectiveOperationException {
        Method m = Nms.method(bounds.getClass(), name);
        Object v = m.invoke(bounds);
        if (v instanceof Optional<?> o) v = o.orElse(null);
        return v instanceof Number n ? n.intValue() : open;
    }

    /**
     * Counts of the running server's transmute recipes by recipe key ({@code RecipeManager.getRecipes()}, read once per
     * collection on the main thread). Recipes with one material are left out; any failure gives an empty map (every
     * transmute recipe is then shown with one material, as before).
     */
    static final class FromServer implements Function<String, TransmuteCounts> {
        private Map<String, TransmuteCounts> byKey;

        @Override
        public TransmuteCounts apply(String key) {
            if (byKey == null) byKey = load();
            return byKey.get(key);
        }

        private static Map<String, TransmuteCounts> load() {
            Map<String, TransmuteCounts> out = new HashMap<>();
            try {
                Object server = Nms.minecraftServer();
                Object rm = Nms.method(server.getClass(), "getRecipeManager").invoke(server);
                Collection<?> all = (Collection<?>) Nms.method(rm.getClass(), "getRecipes").invoke(rm);
                for (Object holder : all) {
                    Object value = Nms.call(holder, "value");
                    if (value == null || !isTransmute(value.getClass())) continue;
                    TransmuteCounts c = read(value);
                    if (c.equals(ONE)) continue;
                    String key = keyOf(Nms.call(holder, "id"));
                    if (key != null) out.put(key, c);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                out.clear();
            }
            return out;
        }

        private static boolean isTransmute(Class<?> c) {
            for (Class<?> k = c; k != null; k = k.getSuperclass()) {
                if (k.getName().equals("net.minecraft.world.item.crafting.TransmuteRecipe")) return true;
            }
            return false;
        }

        /** {@code ResourceKey.identifier()} (26.x) or {@code location()} (1.21.x) as {@code namespace:path}. */
        private static String keyOf(Object resourceKey) throws ReflectiveOperationException {
            if (resourceKey == null) return null;
            Method m = Nms.methodOrNull(resourceKey.getClass(), "identifier");
            if (m == null) m = Nms.methodOrNull(resourceKey.getClass(), "location");
            return m == null ? null : String.valueOf(m.invoke(resourceKey));
        }
    }
}
