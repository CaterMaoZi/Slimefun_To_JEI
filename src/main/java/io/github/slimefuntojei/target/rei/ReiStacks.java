// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.model.Display;

/**
 * {@link Display} → server item stack for the REI target's recipe-book entries. Production: {@link BukkitStacks}
 * (Bukkit item meta, converted with {@code CraftItemStack.asNMSCopy}); the offline harness supplies one built on the
 * official server classes. Main thread.
 */
public interface ReiStacks {

    /** Server {@code ItemStack} showing exactly {@code d} (name, lore, glint, item model, head), or null for an unknown item. */
    Object stack(Display d) throws Exception;

    /**
     * Enchanted book carrying the search marker {@code enchantmentKey} at level 1 (its only stored enchantment, shown in the
     * tooltip, so it is the same stack the creative tab lists) that otherwise looks like {@code d}: name, lore, item model
     * ({@code d}'s model, else the marked item), rarity, glint, and a stack size of {@code d}'s count. Null when the
     * marker is not in the server registry.
     */
    Object markerBook(Display d, String enchantmentKey) throws Exception;
}
