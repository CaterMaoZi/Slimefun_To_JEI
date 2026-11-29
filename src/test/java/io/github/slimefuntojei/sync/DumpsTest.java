// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.target.ClientTarget;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DumpsTest {

    @Test
    void sanitizedNamesAndSidecar(@TempDir Path tmp) throws Exception {
        assertEquals("fabric-jei-777-_.._etc_passwd", Dumps.sanitize("fabric-jei-777-/../etc/passwd"));
        assertEquals("_x", Dumps.sanitize("..x"));
        assertEquals("dump", Dumps.sanitize(""));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("target", "fabric-jei");
        meta.put("counts", Map.of("minecraft:crafting_shaped", 2));
        meta.put("list", List.of(1, "a\"b"));
        Dumps.Written w = Dumps.write(tmp, "fabric-jei-777-Steve", new ClientTarget.Dump("fabric:recipe_sync", new byte[]{1, 2, 3}, meta));
        assertEquals(3, w.bytes());
        assertEquals("039058c6f2c0cb492c533b0a4d14ef77cc0f78abccced5287d84a1a2011cfb81", w.sha256());
        assertTrue(w.file().getParent().equals(tmp));
        String json = Files.readString(Path.of(w.file().toString().replace(".bin", ".json")));
        assertTrue(json.contains("\"target\": \"fabric-jei\""), json);
        assertTrue(json.contains("[1, \"a\\\"b\"]"), json);
        assertTrue(json.contains("\"sha256\": \"039058c6"), json);
    }
}
