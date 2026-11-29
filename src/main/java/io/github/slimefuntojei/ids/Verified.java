// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The jar's {@code compat/verified.yml}: (target, client protocol) pairs, search marker protocols, data pack formats
 * and Via steps whose bytes passed the offline decoder for this build. Nothing outside this list gets a byte payload
 * unless {@code targets.allow-unverified-protocols} is on.
 */
public record Verified(Set<Integer> fabricJei, Set<Integer> neoforgeJei, Set<Integer> neoforgeNamedIngredients,
                       Set<Integer> searchMarkers, Set<Integer> datapackFormats, Set<String> viaSteps) {

    public static final String RESOURCE = "compat/verified.yml";
    public static final Verified NONE = new Verified(Set.of(), Set.of(), Set.of(), Set.of(), Set.of(), Set.of());

    public Verified {
        fabricJei = Set.copyOf(fabricJei);
        neoforgeJei = Set.copyOf(neoforgeJei);
        neoforgeNamedIngredients = Set.copyOf(neoforgeNamedIngredients);
        searchMarkers = Set.copyOf(searchMarkers);
        datapackFormats = Set.copyOf(datapackFormats);
        viaSteps = Set.copyOf(viaSteps);
    }

    /** From the jar; {@link #NONE} when the resource is missing or broken. */
    public static Verified load() {
        try (InputStream in = Verified.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) return NONE;
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException | InvalidConfigurationException ex) {
            return NONE;
        }
    }

    public static Verified parse(String yaml) throws InvalidConfigurationException {
        YamlConfiguration y = new YamlConfiguration();
        y.loadFromString(yaml);
        if (y.getInt("format", 0) != 1) throw new InvalidConfigurationException("unknown verified.yml format");
        return new Verified(ints(y, "fabric-jei"), ints(y, "neoforge-jei"), ints(y, "neoforge-named-ingredients"),
                ints(y, "search-markers"), ints(y, "datapack-formats"), strings(y, "via-steps"));
    }

    private static Set<Integer> ints(YamlConfiguration y, String key) {
        Set<Integer> out = new TreeSet<>();
        for (Object o : y.getList(key, List.of())) {
            if (o instanceof Number n) out.add(n.intValue());
            else if (o != null) {
                try {
                    out.add(Integer.parseInt(o.toString().trim()));
                } catch (NumberFormatException ignored) {
                    // entries that are not numbers are ignored
                }
            }
        }
        return out;
    }

    private static Set<String> strings(YamlConfiguration y, String key) {
        Set<String> out = new LinkedHashSet<>();
        for (Object o : y.getList(key, List.of())) if (o != null) out.add(o.toString().trim());
        return out;
    }

    /** {@code "<from>><to>"}: one Via step from the server-side protocol {@code from} to the client-side {@code to}. */
    public static String step(int from, int to) {
        return from + ">" + to;
    }
}
