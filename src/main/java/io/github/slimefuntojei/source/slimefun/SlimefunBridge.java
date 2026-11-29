// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.LockView;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Neutral view of an installed Slimefun (any line: Slimefun 4 official / Gugu, Slimefun 5). The rest of the plugin
 * only sees this interface (Bukkit + JDK types), so it can be unit-tested with a fake. Implemented reflectively by
 * {@link ReflectiveSlimefun}; detected by {@link SlimefunDetector}. Every method is called on the main / global region
 * thread unless noted and never throws for a single bad item (problems are counted instead).
 */
public interface SlimefunBridge {

    /** One line for logs and {@code /slimefuntojei status}. */
    String describe();

    /** Detected package layout: {@code v4}, {@code v5} or {@code legacy}. */
    String layout();

    /** Number of registered items (all states), for late-addon detection. */
    int registrySize();

    /** Slimefun's default server language id ({@code zh-CN}, {@code en}, …). */
    String defaultLanguage();

    /**
     * Every enabled item that is not hidden in the guide, with its recipe. {@code convert} turns a (plain, already
     * translated) stack into a display.
     */
    List<SfItemView> items(Function<ItemStack, Display> convert);

    /** Input → output work of every machine (AContainer, multiblocks, other recipe display items). */
    List<SfMachineRecipe> machineRecipes(Function<ItemStack, Display> convert);

    /** Slimefun id of a stack, null when it is not a Slimefun item. */
    String idOf(ItemStack stack);

    /** Loaded profile of {@code p}; empty while it loads (this call starts loading it). */
    Optional<ProfileView> profile(Player p);

    /** Lock view before the profile is known: every item with an enabled research counts as locked. */
    LockView beforeProfile();

    /** Registers {@code ResearchUnlockEvent} as a hint (the event fires before storing and may be async). */
    void onResearchHint(Plugin plugin, Consumer<UUID> hint);

    /** Runs {@code r} on {@code SlimefunItemRegistryFinalizedEvent}; false when this Slimefun has no such event. */
    boolean onRegistryFinalized(Plugin plugin, Runnable r);

    /**
     * Turns off (in memory, {@code Items.yml} untouched) every Magician Talisman setting whose enchantment key matches
     * {@code enchantmentKey}; returns how many.
     */
    int disableTalismanEnchantments(Predicate<String> enchantmentKey);
}
