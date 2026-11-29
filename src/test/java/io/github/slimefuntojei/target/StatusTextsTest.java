// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target;

import io.github.slimefuntojei.config.Lang;
import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.target.book.BookTexts;
import io.github.slimefuntojei.target.rei.ReiTexts;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * R2B-N3 / R2A-N1 / R2B-N4: the texts of /slimefuntojei status and player come from the language files, the per-player
 * lines show what that player holds (never the target-wide totals), and the Chinese lines have no English details, no
 * "on:" and no nested brackets.
 */
class StatusTextsTest {

    static final Lang EN = Lang.of("en_us", Map.of(), false);
    static final Lang ZH = Lang.of("zh_cn", Map.of(), false);

    /** Every literal {@code Msg.of("…")} key of the main sources (plus the computed ones) exists in both shipped files. */
    @Test
    void everyStatusKeyIsInBothLanguageFiles() throws IOException {
        Set<String> keys = new TreeSet<>();
        Pattern lit = Pattern.compile("Msg\\.of\\(\"([a-z0-9.-]+)\"");
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                Matcher m = lit.matcher(Files.readString(f));
                while (m.find()) if (!m.group(1).endsWith("-") && !m.group(1).endsWith(".")) keys.add(m.group(1));  // prefixes: below
            }
        }
        assertTrue(keys.size() > 60, "found " + keys.size());
        for (String mode : List.of("off", "legacy", "auto", "all")) keys.add("detail.copies-mode-" + mode);
        for (String r : List.of("sent", "stored", "pending", "unchanged", "skipped", "failed")) keys.add("refresh." + r);
        for (String r : List.of("startup", "command", "slimefun-registry-finalized", "slimefun-registry-changed", "queued-rebuild",
                "server-recipes-reloaded")) keys.add("build-reason." + r);
        keys.addAll(List.of("detail.separator", "detail.list-separator", "command.dump-no-payload", "status.build-log"));
        for (String code : Lang.SHIPPED) {
            YamlConfiguration y = Lang.jarFile(code);
            for (String k : keys) assertTrue(y.contains(k) && !y.isConfigurationSection(k), code + ".yml lacks " + k);
        }
    }

    @Test
    void reiPlayerLineIsThePlayersOwn() {
        String en = EN.render(ReiTexts.player(true, 2, 1562, 158, true, null));
        assertEquals("display sync sent 2 times; 1562 vanilla copies and 158 search copies sent; the client announced REI", en);
        String plain = ZH.render(ReiTexts.player(true, 1, 0, 0, false, null));
        assertEquals("已发送显示同步 1 次；已发送原版配方副本 0 条、搜索副本 0 条；客户端未声明 REI", plain);
        assertFalse(plain.contains("768") || plain.contains("auto") || plain.contains("1570"), "no protocol list, no build totals");
        assertEquals("该客户端不发送显示同步；副本状态未知：上次发送失败", ZH.render(ReiTexts.player(false, 0, -1, -1, null, null)));
    }

    @Test
    void bookPlayerLineIsThePlayersOwn() {
        assertEquals("已发送 1155 条只读条目，其中 1007 条未解锁", ZH.render(BookTexts.player(1155, 1007)));
        assertEquals("no entries sent yet", EN.render(BookTexts.player(0, 0)));
        assertEquals("状态未知：上次发送失败，下次刷新时全部重新发送", ZH.render(BookTexts.player(-1, 0)));
    }

    @Test
    void chineseStatusTextsHaveNoEnglishPrefixOrNestedBrackets() {
        Msg fabric = Msg.join(Notes.protocols(List.of(774, 775, 776, 777)),
                Msg.of("detail.machine-cut", "protocols", new java.util.TreeMap<>(Map.of(775, "585/596", 776, "590/596"))));
        String zh = ZH.render(fabric);
        assertEquals("协议 774、775、776、777；警告：数据包超出大小上限，机器加工配方未全部发送（协议 保留/总数）：775 585/596、776 590/596", zh);
        String reason = ZH.render(Msg.of("reason.rei-impossible", "loader", Msg.of("loader.unknown"), "protocol", 775));
        assertEquals("该客户端无法使用 REI（加载器：未知，协议 775）", reason);
        assertEquals("客户端未报告标识", ZH.render(Notes.brand(null)), "no \"null\" for a client without a brand");
        assertEquals("client brand fabric", EN.render(Notes.brand("fabric")));
        for (String code : Lang.SHIPPED) {
            YamlConfiguration y = Lang.jarFile(code);
            String on = y.getString("status.feature-on"), sent = y.getString("player.target-on"), off = y.getString("player.target-off");
            assertFalse(on.contains("on:") || sent.contains("sent</green>"), code + ": the state is said once");
            assertFalse(off.matches(".*[（(]<reason>[）)].*"), code + ": the reason is not wrapped in brackets (it may have its own)");
        }
        for (String k : Lang.keys(Lang.jarFile("zh_cn"))) {
            if (!k.startsWith("detail.") && !k.startsWith("reason.")) continue;
            String v = Lang.jarFile("zh_cn").getString(k);
            int depth = 0, max = 0;
            for (char ch : v.toCharArray()) {
                if (ch == '（' || ch == '(') max = Math.max(max, ++depth);
                if (ch == '）' || ch == ')') depth--;
            }
            assertTrue(max <= 1, k + " nests brackets: " + v);
            assertFalse(v.contains("(") || v.contains(")"), k + " uses half-width brackets: " + v);
        }
    }

    @Test
    void fabricPlayerNoteWithoutJeiChannels() {
        io.github.slimefuntojei.net.ClientInfo c = io.github.slimefuntojei.net.TestClients.fabric(775);
        assertEquals("客户端未注册任何 JEI 通道，可能没有安装 JEI",
                ZH.render(Msg.join(io.github.slimefuntojei.target.fabric.FabricTexts.pending(c, false))));
        assertTrue(io.github.slimefuntojei.target.fabric.FabricTexts.pending(c, true).isEmpty(), "nothing pending");
    }
}
