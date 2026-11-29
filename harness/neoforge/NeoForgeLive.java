// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.enchantment.Enchantment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Live {@code neoforge:recipe_content} dumps from a 26.x server whose search index is active (the payload then contains
 * marker books): decoded with NeoForge's {@code RecipeContentPayload.STREAM_CODEC} on a client enchantment registry
 * that includes the server's marker pack ({@link LiveRegistry}), and every marker book is checked to carry its item's
 * name.
 *
 * <pre>NeoForgeLive --server &lt;server.jar&gt; --pack &lt;world/datapacks/slimefuntojei_index&gt; [--order &lt;file&gt;] &lt;payload.bin&gt;...</pre>
 */
public final class NeoForgeLive {

    public static void main(String[] args) throws Exception {
        NeoForgeDecode.boot();
        NeoForgeDecode.loadPayloadCodec();
        Path server = null, pack = null, order = null;
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--server" -> server = Path.of(args[++i]);
                case "--pack" -> pack = Path.of(args[++i]);
                case "--order" -> order = Path.of(args[++i]);
                default -> files.add(Path.of(args[i]));
            }
        }
        if (server == null || pack == null) throw new IllegalArgumentException("--server and --pack are required");
        for (Path f : files) {
            byte[] b = Files.readAllBytes(f);
            LiveRegistry.Live live = LiveRegistry.build(pack, order, f, server);
            NeoForgeDecode.access = live.access();
            NeoForgeDecode.OUT.println("### decode " + f + " (" + b.length + " bytes)");
            NeoForgeDecode.OUT.println("client enchantment registry: " + live.enchantments().size() + " entries, " + live.markers()
                    + " markers from the pack (" + live.orderSource() + ")");
            NeoForgeDecode.Decoded d = NeoForgeDecode.decode(b, null);
            d.print(10);
            int locked = 0, sfm = 0, search = 0, marked = 0, bad = 0;
            for (NeoForgeDecode.DecodedRecipe r : d.byId.values()) {
                if (r.ingredientItems.size() == 9 && r.ingredientItems.stream().allMatch("minecraft:black_wool"::equals)) locked++;
                if (r.id.startsWith("slimefuntojei:sfm/")) sfm++;
                if (r.id.startsWith("slimefuntojei:search/")) search++;
                var stored = r.result == null ? null : r.result.get(DataComponents.STORED_ENCHANTMENTS);
                if (stored == null || stored.isEmpty()) continue;
                marked++;
                for (var h : stored.keySet()) {
                    String desc = h.value().description().getString();
                    if (!desc.equals(r.resultName)) {
                        bad++;
                        if (bad <= 5) NeoForgeDecode.OUT.println("  MISMATCH " + h.unwrapKey().map(Object::toString).orElse("?")
                                + ": \"" + desc + "\" vs \"" + r.resultName + "\"");
                    }
                }
            }
            NeoForgeDecode.OUT.println("summary: " + d.total + " recipes, machine work " + sfm + ", search copies " + search
                    + ", locked grids " + locked + ", marker results " + marked + " (name mismatches " + bad + ")");
            NeoForgeDecode.check(bad == 0, "every marker book is named like its item");
        }
        NeoForgeDecode.OUT.println(NeoForgeDecode.failures == 0 ? "LIVE OK" : "LIVE FAILED: " + NeoForgeDecode.failures);
        System.exit(NeoForgeDecode.failures == 0 ? 0 : 1);
    }
}
