// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.ids.IdTable;

/**
 * Which item components exist for a client protocol, their numeric ids in that client's numbering (-1 = do not
 * send) and how the version-dependent ones are written.
 *
 * <ul>
 *   <li>{@code custom_name}, {@code item_name}, {@code lore}, {@code enchantment_glint_override}, {@code rarity},
 *   {@code max_stack_size}, {@code stored_enchantments}: 1.20.5+ (766).</li>
 *   <li>{@code item_model}: 1.21.2+ (768).</li>
 *   <li>{@code tooltip_display}: 1.21.5+ (770); before that {@code stored_enchantments} carries {@code show_in_tooltip}.
 *   The core only uses search markers where {@code tooltip_display} exists.</li>
 *   <li>{@code profile}: the {@code Either<full, partial>} + skin patch layout of 1.21.9+ (773, decoded offline for
 *   774–777); older clients get no head textures (the item stays a plain head).</li>
 * </ul>
 */
public final class ComponentDialect {

    public final int protocol;
    public final int customName, itemName, lore, glint, itemModel, profile, storedEnchantments, tooltipDisplay, rarity,
            maxStackSize, customModelData;

    public ComponentDialect(IdTable ids) {
        this.protocol = ids.protocol();
        customName = ids.component("minecraft:custom_name");
        itemName = ids.component("minecraft:item_name");
        lore = ids.component("minecraft:lore");
        glint = ids.component("minecraft:enchantment_glint_override");
        customModelData = ids.component("minecraft:custom_model_data");
        itemModel = protocol >= 768 ? ids.component("minecraft:item_model") : -1;
        profile = protocol >= 773 ? ids.component("minecraft:profile") : -1;
        storedEnchantments = ids.component("minecraft:stored_enchantments");
        tooltipDisplay = protocol >= 770 ? ids.component("minecraft:tooltip_display") : -1;
        rarity = ids.component("minecraft:rarity");
        maxStackSize = ids.component("minecraft:max_stack_size");
    }

    /** All components a marker book needs are known for this client. */
    public boolean markers() {
        return storedEnchantments >= 0 && tooltipDisplay >= 0 && glint >= 0 && itemModel >= 0;
    }
}
