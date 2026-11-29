// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/**
 * A recipe as the viewers show it. {@code lockKey} names the unlock that hides its ingredients (null: always visible;
 * Slimefun recipes use {@code sf:<ID>}).
 */
public sealed interface Recipe permits Shaped, Shapeless, Cooking, Stonecut, Smithing {

    /** Vanilla crafting book categories (network ids). */
    int BUILDING = 0, REDSTONE = 1, EQUIPMENT = 2, MISC = 3;

    String id();

    String serializer();

    Origin origin();

    default String lockKey() {
        return null;
    }

    Display result();

    /** First lore line under the result name (machine line, "Obtained by …"); null for none. */
    default Text note() {
        return null;
    }
}
