// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import java.util.List;

/**
 * Class names of one Slimefun package layout. Detected from the main class of the {@code Slimefun} plugin:
 * {@code …slimefun5.implementation.Slimefun} → {@link #V5}, {@code …slimefun4.implementation.Slimefun} → {@link #V4},
 * {@code …slimefun4.implementation.SlimefunPlugin} → {@link #LEGACY}. Slimefun 5 still ships a
 * {@code slimefun4.api.items.SlimefunItem} shim that is not a superclass of anything, so the presence of
 * {@code slimefun4} classes never means "Slimefun 4".
 */
public record Layout(String name, String main, String item, String group, String recipeType, String research,
                     String profile, String recipeDisplayItem, String multiBlockMachine, String lockedGroup,
                     String researchUnlockEvent, String registryFinalizedEvent, String magicianTalisman,
                     String talismanEnchantment, String itemTranslationService, String translationConfig) {

    public static final String ACONTAINER = "me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.AContainer";
    public static final String MACHINE_RECIPE = "me.mrCookieSlime.Slimefun.Objects.SlimefunItem.abstractItems.MachineRecipe";

    static Layout modern(String name, String root) {
        return new Layout(name, root + ".implementation.Slimefun", root + ".api.items.SlimefunItem",
                root + ".api.items.ItemGroup", root + ".api.recipes.RecipeType", root + ".api.researches.Research",
                root + ".api.player.PlayerProfile", root + ".core.attributes.RecipeDisplayItem",
                root + ".core.multiblocks.MultiBlockMachine", root + ".api.items.groups.LockedItemGroup",
                root + ".api.events.ResearchUnlockEvent", root + ".api.events.SlimefunItemRegistryFinalizedEvent",
                root + ".implementation.items.magical.talismans.MagicianTalisman",
                root + ".implementation.settings.TalismanEnchantment",
                root + ".core.services.localization.ItemTranslationService",
                root + ".core.services.localization.TranslationConfig");
    }

    public static final Layout V5 = modern("v5", "io.github.thebusybiscuit.slimefun5");
    public static final Layout V4 = modern("v4", "io.github.thebusybiscuit.slimefun4");
    public static final Layout LEGACY = new Layout("legacy", "io.github.thebusybiscuit.slimefun4.implementation.SlimefunPlugin",
            "me.mrCookieSlime.Slimefun.Objects.SlimefunItem.SlimefunItem", "me.mrCookieSlime.Slimefun.Objects.Category",
            "me.mrCookieSlime.Slimefun.Lists.RecipeType", "io.github.thebusybiscuit.slimefun4.core.researching.Research",
            "io.github.thebusybiscuit.slimefun4.api.player.PlayerProfile",
            "io.github.thebusybiscuit.slimefun4.core.attributes.RecipeDisplayItem",
            "io.github.thebusybiscuit.slimefun4.core.multiblocks.MultiBlockMachine",
            "io.github.thebusybiscuit.slimefun4.core.categories.LockedCategory",
            "io.github.thebusybiscuit.slimefun4.api.events.ResearchUnlockEvent",
            "io.github.thebusybiscuit.slimefun4.api.events.SlimefunItemRegistryFinalizedEvent",
            "io.github.thebusybiscuit.slimefun4.implementation.items.magical.talismans.MagicianTalisman",
            "io.github.thebusybiscuit.slimefun4.implementation.settings.TalismanEnchantment",
            "io.github.thebusybiscuit.slimefun4.core.services.localization.ItemTranslationService",
            "io.github.thebusybiscuit.slimefun4.core.services.localization.TranslationConfig");

    public static final List<Layout> ALL = List.of(V5, V4, LEGACY);

    /** The layout whose main class is {@code mainClass}, or null (renamed fork: try {@link #ALL} in order). */
    public static Layout byMainClass(String mainClass) {
        for (Layout l : ALL) if (l.main.equals(mainClass)) return l;
        return null;
    }

    /** Classes every supported Slimefun must have in this layout (the signature test checks them in each jar). */
    public List<String> requiredClasses() {
        return List.of(main, item, recipeType, research, profile, recipeDisplayItem, multiBlockMachine, ACONTAINER,
                MACHINE_RECIPE);
    }
}
