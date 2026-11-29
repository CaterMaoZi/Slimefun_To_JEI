// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.neoforge;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * The configuration-phase {@code minecraft:register} for NeoForge clients (docs/DESIGN.md §4.8.1). Paper announces the
 * server's plugin channels only in the play phase, right after the login packet; new JEI builds (N-2a/N-2b) decide at
 * {@code LoggingIn} whether "JEI is on the server" and therefore whether to wait for synced recipes. Announcing the JEI
 * channels this plugin really listens on just before {@code ClientboundFinishConfigurationPacket} lets JEI wait for our
 * {@code neoforge:recipe_content} instead of starting with its client fallback (one warning less per login).
 *
 * <p>Only JEI channel names are announced (not every plugin channel): NeoForge counts each announcement against its
 * ad-hoc channel limit before de-duplicating, and Paper announces the full list again in play.
 */
public final class ConfigRegister {

    /** Channel prefixes of JEI's serverbound packets (T1/T3 {@code jei:}, T2 {@code jei_to_server:}). */
    static final List<String> PREFIXES = List.of("jei:", "jei_to_server:");
    /** Never announce more than this many names in one packet. */
    static final int MAX_CHANNELS = 64;

    private ConfigRegister() {
    }

    /** JEI channels among {@code incoming} (sorted, at most {@link #MAX_CHANNELS}); empty when there are none. */
    public static List<String> jeiChannels(Collection<String> incoming) {
        TreeSet<String> out = new TreeSet<>();
        if (incoming == null) return List.of();
        for (String ch : incoming) {
            if (ch == null) continue;
            String c = ch.toLowerCase(Locale.ROOT);
            for (String p : PREFIXES) {
                if (c.startsWith(p) && c.length() > p.length()) {
                    out.add(c);
                    break;
                }
            }
            if (out.size() >= MAX_CHANNELS) break;
        }
        return List.copyOf(out);
    }

    /**
     * Payload body of {@code minecraft:register}: every channel name in UTF-8 followed by a NUL byte, exactly as Paper's
     * {@code CraftPlayer#sendSupportedChannels} writes it. Null when {@code channels} is empty.
     */
    public static byte[] payload(List<String> channels) {
        if (channels == null || channels.isEmpty()) return null;
        ByteArrayOutputStream out = new ByteArrayOutputStream(channels.size() * 24);
        for (String c : channels) {
            byte[] b = c.getBytes(StandardCharsets.UTF_8);
            out.write(b, 0, b.length);
            out.write(0);
        }
        return out.toByteArray();
    }
}
