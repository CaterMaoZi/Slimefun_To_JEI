// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** B-F9: machine names ending (or starting) in Latin letters or digits next to Han text get a space. */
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
}
