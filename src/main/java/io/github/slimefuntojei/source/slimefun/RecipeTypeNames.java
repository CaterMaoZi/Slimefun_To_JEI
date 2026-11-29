// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.model.Text;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Recipe type names in Slimefun's language: {@code languages/<lang>/recipes.yml} (v4 / v5) or
 * {@code languages/recipes_<lang>.yml} (legacy) inside the Slimefun jar, key {@code <namespace>.<key>.name}. Chinese
 * files write names as {@code 增强型工作台 (Enhanced Crafting Table)}; the trailing English part is stripped.
 */
public final class RecipeTypeNames {

    private final List<YamlConfiguration> files = new ArrayList<>();

    public RecipeTypeNames(Plugin slimefun, String language) {
        List<String> langs = new ArrayList<>();
        if (language != null && !language.isBlank()) langs.add(language);
        if (!langs.contains("en")) langs.add("en");
        for (String l : langs) {
            for (String path : List.of("languages/" + l + "/recipes.yml", "languages/recipes_" + l + ".yml")) {
                YamlConfiguration y = read(slimefun, path);
                if (y != null) files.add(y);
            }
        }
    }

    RecipeTypeNames(List<YamlConfiguration> files) {
        this.files.addAll(files);
    }

    private static YamlConfiguration read(Plugin p, String path) {
        try (InputStream in = p.getResource(path)) {
            if (in == null) return null;
            YamlConfiguration y = new YamlConfiguration();
            y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            return y;
        } catch (Exception ex) {
            return null;
        }
    }

    /** Plain name of the recipe type {@code namespace:key}, or null. */
    public String name(String typeKey) {
        if (typeKey == null) return null;
        int c = typeKey.indexOf(':');
        if (c <= 0) return null;
        String path = typeKey.substring(0, c) + "." + typeKey.substring(c + 1) + ".name";
        for (YamlConfiguration y : files) {
            String n = y.getString(path);
            if (n != null && !n.isBlank()) {
                String s = strip(n);
                if (!s.isBlank()) return s;
            }
        }
        return null;
    }

    /** Colour codes removed and a trailing {@code (English name)} cut. */
    public static String strip(String raw) {
        String s = Text.stripLegacy(raw == null ? "" : raw);
        String cut = s.replaceAll("\\s*\\([\\x20-\\x7E]*\\)\\s*$", "").strip();
        return cut.isEmpty() ? s : cut;
    }
}
