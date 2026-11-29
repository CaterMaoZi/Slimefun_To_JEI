// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ComplexRecipe;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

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
}
