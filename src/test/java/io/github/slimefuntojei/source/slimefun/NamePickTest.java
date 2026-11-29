// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** R-F3: machine names on Slimefun 5.3.0.x (no getNameForLanguage; getItemName() returns the id). */
class NamePickTest {

    @Test
    void renderedNameBeforeTheItemName() {
        // 5.3.0.x: no getNameForLanguage, renderForPacket gives the translated name, getItemName() the canonical id
        assertEquals("增强型工作台", ReflectiveSlimefun.pickName(() -> null, () -> "§e增强型工作台",
                () -> "ENHANCED_CRAFTING_TABLE", "ENHANCED_CRAFTING_TABLE"));
        // 5.3.3+: getNameForLanguage first
        assertEquals("Enhanced Crafting Table", ReflectiveSlimefun.pickName(() -> "&eEnhanced Crafting Table", () -> "other",
                () -> "ENHANCED_CRAFTING_TABLE", "ENHANCED_CRAFTING_TABLE"));
        // Slimefun 4: only getItemName()
        assertEquals("Ore Crusher", ReflectiveSlimefun.pickName(null, null, () -> "§bOre Crusher", "ORE_CRUSHER"));
        // failures and blanks fall through to the id
        assertEquals("ORE_CRUSHER", ReflectiveSlimefun.pickName(() -> {
            throw new ReflectiveOperationException("x");
        }, () -> " ", () -> "§r", "ORE_CRUSHER"));
    }
}
