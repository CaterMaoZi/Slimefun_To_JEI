// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Text;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * B-F9: machine names ending (or starting) in Latin letters or digits next to Han text get a space. R1A-N2: the
 * "Also produces" line joins items with the language's separator and names vanilla items by translation key.
 */
class LangSpacingTest {

    @Test
    void spacesBetweenHanAndLatin() {
        assertEquals("电力压制机 II ", Lang.spaced("<yellow>需在<machine>中加工", "machine", "电力压制机 II"));
        assertEquals("电力熔炉", Lang.spaced("<yellow>需在<machine>中加工", "machine", "电力熔炉"));
        assertEquals(" GPS 发射器", Lang.spaced("需在<machine>中加工", "machine", "GPS 发射器"));
        assertEquals("Ore Crusher", Lang.spaced("<yellow>Processed in the <machine>", "machine", "Ore Crusher"));
        assertEquals(" X II ", Lang.spaced("在<white><machine></white>中", "machine", "X II"), "tags around the placeholder");
        assertEquals("", Lang.spaced("需在<machine>中", "machine", null));
    }

    @Test
    void shippedChineseMachineLines() {
        Lang zh = Lang.of("zh_cn", Map.of(), false);
        assertEquals("需在电力压制机 II 中加工", zh.processedIn("电力压制机 II").plain());
        assertEquals("需在增强型工作台中制作", zh.craftedIn("增强型工作台").plain());
        assertEquals("需在电力熔炉、电力熔炉 II、电力熔炉 III 中加工",
                zh.processedIn(zh.machineList(List.of("电力熔炉", "电力熔炉 II", "电力熔炉 III"))).plain());
        Lang en = Lang.of("en_us", Map.of(), false);
        assertEquals("Processed in the Electric Furnace / Electric Furnace II",
                en.processedIn(en.machineList(List.of("Electric Furnace", "Electric Furnace II"))).plain());
    }

    @Test
    void byProductLineUsesTheLanguageSeparatorAndClientItemNames() {
        Text seeds = new Text(List.of(new Seg(null, "item.minecraft.wheat_seeds", null, Seg.UNSET, Seg.UNSET, Seg.UNSET,
                Seg.UNSET, Seg.UNSET), Seg.plain(" ×2", null, Seg.UNSET)));
        Text brine = Text.of("卤水");
        Text bucket = new Text(List.of(new Seg(null, "item.minecraft.bucket", null, Seg.UNSET, Seg.UNSET, Seg.UNSET,
                Seg.UNSET, Seg.UNSET)));
        Lang zh = Lang.of("zh_cn", Map.of(), false);
        Text line = zh.extraOutputs(List.of(brine, bucket));
        assertEquals("同时产出：卤水、[item.minecraft.bucket]", line.plain());
        assertTrue(line.segs().stream().anyMatch(x -> "item.minecraft.bucket".equals(x.translate())),
                "the client names the bucket in its own language");
        assertTrue(line.segs().stream().allMatch(x -> "gray".equals(x.color()) && x.italic() == 0), "one gray, upright line");
        assertEquals("同时产出：[item.minecraft.wheat_seeds] ×2", zh.extraOutputs(List.of(seeds)).plain());
        Lang en = Lang.of("en_us", Map.of(), false);
        assertEquals("Also produces: 卤水, [item.minecraft.bucket]", en.extraOutputs(List.of(brine, bucket)).plain());
    }
}
