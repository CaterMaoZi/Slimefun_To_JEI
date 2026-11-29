// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

/** How an ingredient that must show a name / lore ({@code Named}) is written. */
public enum IngredientDialect {
    /**
     * Fabric API custom ingredient {@code fabric:components}: {@code VarInt -1, utf "fabric:components", holder set,
     * DataComponentPatch} (patch must not be empty). Always decodable on Fabric API clients.
     */
    FABRIC_COMPONENTS,
    /**
     * NeoForge custom ingredient ({@code VarInt -1000, VarInt ingredientTypeId, NBT}). Extension point for the NeoForge
     * target: not implemented by the core encoder (a recipe that needs it is skipped and reported).
     */
    NEOFORGE_COMPONENTS,
    /**
     * Holder set of the base items only. Locked recipes then show plain black wool and the result gets
     * {@code Placeholders.lockedResultLine()}.
     */
    PLAIN
}
