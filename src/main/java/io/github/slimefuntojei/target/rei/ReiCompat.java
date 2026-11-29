// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The {@code rei-display-sync} list of the jar's {@code compat/verified.yml}: client protocols for which the empty
 * {@code roughlyenoughitems:sync_displays} body ({@link ReiPackets#emptyDisplaySync()}) was decoded offline with that
 * version's real codecs ({@code harness/rei}). The display sync is a byte payload like the JEI ones, so it follows the
 * same rule: nothing outside this list unless {@code targets.allow-unverified-protocols} is on.
 */
public final class ReiCompat {

    public static final String RESOURCE = "compat/verified.yml";
    public static final String KEY = "rei-display-sync";

    private ReiCompat() {
    }

    /** From the jar; empty when the resource or key is missing or broken. */
    public static Set<Integer> load() {
        try (InputStream in = ReiCompat.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) return Set.of();
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException | InvalidConfigurationException ex) {
            return Set.of();
        }
    }

    static Set<Integer> parse(String yaml) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        if (y.getInt("format", 0) != 1) throw new InvalidConfigurationException("unknown verified.yml format");
        Set<Integer> out = new TreeSet<>();
        for (Object o : y.getList(KEY, List.of())) {
            if (o instanceof Number n) out.add(n.intValue());
            else if (o != null) {
                try {
                    out.add(Integer.parseInt(o.toString().trim()));
                } catch (NumberFormatException ignored) {
                    // not a protocol number
                }
            }
        }
        out.removeIf(p -> p < ReiPackets.FIRST_BOOK_PROTOCOL);
        return Set.copyOf(out);
    }
}
