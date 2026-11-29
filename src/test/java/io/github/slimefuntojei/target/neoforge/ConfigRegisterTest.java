// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.neoforge;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigRegisterTest {

    @Test
    void onlyJeiChannelsSortedAndCapped() {
        List<String> got = ConfigRegister.jeiChannels(List.of("bungeecord:main", "jei:recipe_transfer", "JEI:delete_player_item",
                "jei_to_server:delete_item", "jei:", "worldedit:cui", "jeix:foo"));
        assertEquals(List.of("jei:delete_player_item", "jei:recipe_transfer", "jei_to_server:delete_item"), got);
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 200; i++) many.add("jei:c" + i);
        assertEquals(ConfigRegister.MAX_CHANNELS, ConfigRegister.jeiChannels(many).size());
        assertTrue(ConfigRegister.jeiChannels(null).isEmpty());
    }

    @Test
    void paperRegisterFormat() {
        assertNull(ConfigRegister.payload(List.of()));
        byte[] b = ConfigRegister.payload(List.of("jei:a", "jei:bc"));
        assertArrayEquals("jei:a\0jei:bc\0".getBytes(StandardCharsets.UTF_8), b);
    }
}
