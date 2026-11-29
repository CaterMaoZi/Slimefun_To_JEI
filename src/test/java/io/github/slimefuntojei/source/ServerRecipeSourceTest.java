// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeIds;
import io.github.slimefuntojei.model.Shapeless;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ComplexRecipe;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A-F3: Paper's {@code TransmuteRecipe} also implements {@code ComplexRecipe}; it must be converted (shulker box and
 * bundle dyeing, map cloning) while the special recipes without data stay out. (The conversion itself needs a server
 * registry for {@code Material}; the live check counts the vanilla recipes.)
 */
class ServerRecipeSourceTest {

    /** Same shape as Paper's {@code org.bukkit.inventory.TransmuteRecipe} (1.21.2+, absent from the 1.20.6 API). */
    public static final class TransmuteRecipe implements ComplexRecipe {
        public NamespacedKey getKey() {
            return NamespacedKey.minecraft("blue_shulker_box");
        }

        public ItemStack getResult() {
            throw new UnsupportedOperationException("not needed");
        }
    }

    /** A special recipe without data (armour dyeing). */
    public static final class ArmorDye implements ComplexRecipe {
        public NamespacedKey getKey() {
            return NamespacedKey.minecraft("armor_dye");
        }

        public ItemStack getResult() {
            throw new UnsupportedOperationException("not needed");
        }
    }

    @Test
    void transmuteIsRecognisedBeforeComplexRecipe() {
        assertEquals(ServerRecipeSource.Kind.TRANSMUTE, ServerRecipeSource.kind(new TransmuteRecipe()));
        assertEquals(ServerRecipeSource.Kind.SPECIAL, ServerRecipeSource.kind(new ArmorDye()));
    }

    // ------------------------------------------------------------------ R2A-N2: material counts (map cloning)

    /** Shape of 26.x {@code MinMaxBounds.Ints}: {@code min()} / {@code max()} are interface defaults returning Optional. */
    public interface Bounds {
        Optional<Integer> lo();

        Optional<Integer> hi();

        default Optional<Integer> min() {
            return lo();
        }

        default Optional<Integer> max() {
            return hi();
        }
    }

    public record Ints(Optional<Integer> lo, Optional<Integer> hi) implements Bounds {
    }

    /** Same fields as the server's {@code net.minecraft.world.item.crafting.TransmuteRecipe} (26.1+). */
    static final class NmsTransmute {
        private final Ints materialCount;
        private final boolean addMaterialCountToResult;

        NmsTransmute(Ints materialCount, boolean add) {
            this.materialCount = materialCount;
            this.addMaterialCountToResult = add;
        }
    }

    /** 1.21.2 - 1.21.11: no material count at all. */
    static final class OldTransmute {
        @SuppressWarnings("unused")
        private final Object result = null;
    }

    @Test
    void transmuteCountsAreReadFromTheServerRecipe() throws Exception {
        TransmuteCounts map = TransmuteCounts.read(new NmsTransmute(new Ints(Optional.of(1), Optional.of(8)), true));
        assertEquals(new TransmuteCounts(1, 8, true), map, "map_cloning: material_count 1..8, add_material_count_to_result");
        assertEquals(new TransmuteCounts(1, 1, false), TransmuteCounts.read(new NmsTransmute(new Ints(Optional.of(1), Optional.of(1)), false)),
                "shulker box dyeing: the default exactly(1)");
        assertEquals(new TransmuteCounts(2, 8, false), TransmuteCounts.read(new NmsTransmute(new Ints(Optional.of(2), Optional.empty()), false)),
                "an open end means vanilla's limit");
        assertEquals(TransmuteCounts.ONE, TransmuteCounts.read(new OldTransmute()));
        assertEquals(new TransmuteCounts(1, 8, false), new TransmuteCounts(0, 20, false), "clamped to 1..8");
    }

    @Test
    void mapCloningGetsOneRecipePerMaterialCountWithTheGrownResult() {
        Ingr filled = Items.of("minecraft:filled_map"), empty = Items.of("minecraft:map");
        Display result = Display.plain("minecraft:filled_map", 1).withStackLimit(64);
        Set<String> used = new HashSet<>();
        List<Recipe> out = ServerRecipeSource.transmuteRecipes("minecraft:map_cloning", "map_cloning", Recipe.MISC, filled, empty,
                result, new TransmuteCounts(1, 8, true), used);
        assertEquals(8, out.size(), "like TransmuteRecipe.display(): one per material count");
        for (int n = 1; n <= 8; n++) {
            Shapeless r = (Shapeless) out.get(n - 1);
            assertEquals(n == 1 ? "minecraft:map_cloning" : "minecraft:map_cloning/materials_" + n, r.id());
            assertEquals(1 + n, r.ingredients().size());
            assertEquals(filled, r.ingredients().get(0));
            assertEquals(Collections.nCopies(n, empty), r.ingredients().subList(1, n + 1));
            assertEquals(n + 1, r.result().count(), "a filled map and " + n + " maps give " + (n + 1) + " filled maps");
            assertEquals("minecraft:map_cloning", RecipeIds.serverKey(r.id()), "the recipe book knows the key only");
        }
        // without add_material_count_to_result and with one material: one recipe, the result as it is
        List<Recipe> dye = ServerRecipeSource.transmuteRecipes("minecraft:blue_shulker_box", "", Recipe.MISC,
                Items.of("minecraft:shulker_box"), Items.of("minecraft:blue_dye"), Display.plain("minecraft:blue_shulker_box", 1),
                null, new HashSet<>());
        assertEquals(1, dye.size());
        assertEquals("minecraft:blue_shulker_box", dye.get(0).id());
        assertEquals(1, dye.get(0).result().count());
        assertEquals("minecraft:stone/materials_x", RecipeIds.serverKey("minecraft:stone/materials_x"), "only the variant suffix");
    }
}
