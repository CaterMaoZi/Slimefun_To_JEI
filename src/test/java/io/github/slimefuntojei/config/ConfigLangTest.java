// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import io.github.slimefuntojei.model.Placeholders;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigLangTest {

    @Test
    void defaultsMatchTheDesign() {
        Settings s = Settings.defaults();
        assertEquals("auto", s.language().defaultLanguage());
        assertTrue(s.sources().slimefun().lockUnresearched());
        assertEquals(Set.copyOf(Settings.DEFAULT_GRID_TYPES), s.sources().slimefun().gridRecipeTypes());
        assertEquals(List.of("fabric"), s.targets().fabricJei().brands());
        assertNull(s.targets().fabricJei().protocols(), "protocols: default");
        assertFalse(s.targets().allowUnverifiedProtocols());
        assertEquals(1_000_000, s.payload().maxBytes());
        assertEquals(5, s.payload().refreshCooldownSeconds());
        assertTrue(s.network().blockProxyWithoutBackendVia());
        assertEquals(Settings.VanillaCopies.AUTO, s.targets().recipeBook().vanillaCopies());
        assertTrue(s.transfer().enabled());
        assertEquals(150, s.transfer().cooldownMs());
    }

    @Test
    void clampsAndUnknownKeys() throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString("""
                payload:
                  max-bytes: 99999999
                  refresh-cooldown-seconds: 0
                targets:
                  fabric-jei:
                    brands: [Fabric, " quilt "]
                    protocols: [777, "776", nope]
                  recipe-book:
                    vanilla-copies: weird
                transfer:
                  pinned-items: [guide_book]
                typo-key: 1
                """);
        List<String> logged = new ArrayList<>();
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.addHandler(new Handler() {
            public void publish(LogRecord r) {
                logged.add(r.getMessage());
            }

            public void flush() {
            }

            public void close() {
            }
        });
        Settings s = Settings.load(y, log);
        assertEquals(1_040_000, s.payload().maxBytes());
        assertEquals(2, s.payload().refreshCooldownSeconds());
        assertEquals(List.of("fabric", "quilt"), s.targets().fabricJei().brands());
        assertEquals(Set.of(776, 777), s.targets().fabricJei().protocols());
        assertEquals(Set.of(777), s.targets().fabricJei().select(Set.of(774, 777)));
        assertTrue(s.targets().fabricJei().brandMatches("Fabric 0.17"));
        assertFalse(s.targets().fabricJei().brandMatches(null));
        assertEquals(Settings.VanillaCopies.AUTO, s.targets().recipeBook().vanillaCopies());
        assertEquals(Set.of("GUIDE_BOOK"), s.transfer().pinnedItems());
        assertTrue(logged.stream().anyMatch(m -> m.contains("typo-key")), logged.toString());
    }

    @Test
    void wildcards() {
        assertTrue(Settings.wildcard("CARGO_*", "cargo_node"));
        assertTrue(Settings.wildcard("*_NODE", "CARGO_NODE"));
        assertTrue(Settings.wildcard("A*B*C", "AxxBxxC"));
        assertFalse(Settings.wildcard("A*B*C", "AxxBxx"));
        assertTrue(Settings.wildcard("*", "anything"));
        assertFalse(Settings.wildcard("EXACT", "EXACTLY"));
    }

    @Test
    void languageFilesHaveIdenticalKeysAndValidMiniMessage() {
        YamlConfiguration en = Lang.jarFile("en_us"), zh = Lang.jarFile("zh_cn");
        Set<String> enKeys = Lang.keys(en), zhKeys = Lang.keys(zh);
        assertFalse(enKeys.isEmpty());
        assertEquals(enKeys, zhKeys);
        MiniMessage mm = MiniMessage.builder().strict(false).build();
        for (YamlConfiguration y : List.of(en, zh)) {
            for (String k : Lang.keys(y)) {
                Object v = y.get(k);
                List<?> values = v instanceof List<?> l ? l : List.of(String.valueOf(v));
                for (Object o : values) mm.deserialize(String.valueOf(o));
            }
        }
        // placeholders used in one language exist in the other
        for (String k : enKeys) {
            if (k.equals("command.help")) continue;        // usage lines: angle brackets there are literal text
            assertEquals(placeholders(String.valueOf(en.get(k))), placeholders(String.valueOf(zh.get(k))), k);
        }
    }

    private static Set<String> placeholders(String s) {
        Set<String> out = new java.util.TreeSet<>();
        var m = java.util.regex.Pattern.compile("<(machine|type|count|items|player|reason|value|targets|bytes|file|sha|recipes|ms"
                + "|version|server|protocol|slimefun|via|name|detail|summary|loader|brand|channels|signature)>").matcher(s);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    @Test
    void langTextsAndPlaceholders() {
        Lang en = Lang.of("en_us", Map.of(), false);
        assertEquals("Crafted in the Enhanced Crafting Table", en.craftedIn("Enhanced Crafting Table").plain());
        assertEquals(0, en.craftedIn("x").segs().get(0).italic(), "item text is not italic");
        assertEquals("yellow", en.craftedIn("x").segs().get(0).color());
        Placeholders ph = en.placeholders();
        assertEquals("Locked", ph.locked().look().name().plain());
        assertEquals("minecraft:black_wool", ph.locked().base().get(0));
        assertEquals("Not craftable", ph.unsupportedName().plain());
        assertEquals("Crafted in the <b>", en.craftedIn("<b>").plain(), "names are inserted unparsed");
        Lang zh = Lang.of("zh_cn", Map.of(), false);
        assertEquals("需在增强型工作台中制作", zh.craftedIn("增强型工作台").plain());
        assertEquals("未解锁", zh.placeholders().locked().look().name().plain());
        assertEquals("不支持合成", zh.placeholders().unsupportedName().plain());
        Lang custom = Lang.of("de_de", Map.of("de_de", "recipe:\n  locked-name: \"Gesperrt\"\n"), false);
        assertEquals("Gesperrt", custom.placeholders().locked().look().name().plain());
        assertEquals("Not craftable", custom.placeholders().unsupportedName().plain(), "missing keys fall back to en_us");
        assertEquals("zh_cn", Lang.fromSlimefun("zh-CN"));
        assertEquals("en_us", Lang.fromSlimefun("de"));
        assertEquals("en_us", Lang.fromSlimefun(null));
    }
}
