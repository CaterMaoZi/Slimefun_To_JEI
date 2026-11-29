// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import io.github.slimefuntojei.encode.PayloadFormat;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;

/**
 * {@code config.yml} as immutable records (docs/DESIGN.md §5). {@link #load} clamps every number to its safe range
 * and logs keys it does not know (typos).
 */
public record Settings(int configVersion, Language language, Sources sources, Targets targets, Payload payload,
                       Network network, SearchIndex searchIndex, Transfer transfer, Hints hints, boolean debug) {

    public record Language(String defaultLanguage, boolean perPlayerMessages) {
    }

    public record Sources(ServerRecipes server, Slimefun slimefun) {
    }

    public record ServerRecipes(boolean vanilla, boolean pluginRecipes, Set<String> excludeNamespaces) {
    }

    public record Slimefun(boolean enabled, boolean itemRecipes, boolean machineRecipes, Set<String> gridRecipeTypes,
                           boolean unsupportedEntries, Set<String> displayOnlyInputMachines, List<String> excludeItems,
                           Set<String> excludeAddons, boolean lockUnresearched, boolean respectLockedItemGroups,
                           int buildDelayTicks, int registryCheckSeconds, boolean perPlayerLanguage,
                           boolean mergeMachineRecipes) {

        /** True when {@code id} matches an {@code exclude-items} entry ({@code *} = any run of characters). */
        public boolean excluded(String id) {
            if (id == null) return false;
            for (String p : excludeItems) if (wildcard(p, id)) return true;
            return false;
        }
    }

    /** {@code protocols} null = "default" (every verified protocol). */
    public record PayloadTarget(boolean enabled, List<String> brands, Set<Integer> protocols) {
        public boolean brandMatches(String brand) {
            if (brand == null) return false;
            String b = brand.toLowerCase(Locale.ROOT);
            for (String want : brands) if (b.contains(want)) return true;
            return false;
        }

        /** Configured protocols intersected with {@code allowed} ({@code allowed} itself for "default"). */
        public Set<Integer> select(Set<Integer> allowed) {
            if (protocols == null) return new TreeSet<>(allowed);
            Set<Integer> out = new TreeSet<>(protocols);
            out.retainAll(allowed);
            return out;
        }
    }

    public record NeoForgeJei(PayloadTarget target, boolean configPhaseRegister, boolean refreshProtocol770,
                              boolean namedIngredients) {
    }

    public enum VanillaCopies { OFF, LEGACY, AUTO, ALL }

    public record RecipeBook(boolean enabled, boolean vanillaClients, VanillaCopies vanillaCopies, int chunkSize,
                             int legacyChunkSize, boolean skipBedrock) {
    }

    public record Rei(boolean disableLocalFallback, boolean searchCopies) {
    }

    public record Targets(PayloadTarget fabricJei, NeoForgeJei neoforgeJei, RecipeBook recipeBook, Rei rei,
                          boolean allowUnverifiedProtocols) {
    }

    public record Payload(int maxBytes, int refreshCooldownSeconds) {
    }

    public record Network(boolean blockProxyWithoutBackendVia, int maxViaSteps) {
    }

    public record SearchIndex(boolean enabled, boolean realResults, boolean guardTalisman) {
    }

    public record Transfer(boolean enabled, int cooldownMs, Set<String> pinnedItems) {
    }

    public record Hints(boolean neoforgeSyncWarning) {
    }

    /** Default grid recipe types (shaped 3×3). */
    public static final List<String> DEFAULT_GRID_TYPES = List.of("slimefun:enhanced_crafting_table",
            "slimefun:magic_workbench", "slimefun:armor_forge", "slimefun:ancient_altar", "slimefun:multiblock");

    /** The shipped defaults. */
    public static Settings defaults() {
        return load(defaultConfig(), null);
    }

    /** The jar's {@code config.yml}. */
    public static YamlConfiguration defaultConfig() {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = Settings.class.getClassLoader().getResourceAsStream("config.yml")) {
            if (in != null) y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | InvalidConfigurationException ex) {
            // the record defaults below still apply
        }
        return y;
    }

    public static Settings load(ConfigurationSection root, Logger log) {
        ConfigurationSection s = root == null ? new YamlConfiguration() : root;
        if (log != null) {
            Set<String> known = defaultConfig().getKeys(true);
            List<String> unknown = new ArrayList<>();
            for (String k : s.getKeys(true)) if (!known.contains(k)) unknown.add(k);
            if (!unknown.isEmpty()) log.warning("config.yml: unknown keys ignored: " + unknown);
        }
        Language language = new Language(s.getString("language.default", "auto").trim().toLowerCase(Locale.ROOT),
                s.getBoolean("language.per-player-messages", true));
        ServerRecipes server = new ServerRecipes(s.getBoolean("sources.server-recipes.vanilla", true),
                s.getBoolean("sources.server-recipes.plugin-recipes", true),
                lowerSet(s.getStringList("sources.server-recipes.exclude-namespaces")));
        List<String> grid = s.isList("sources.slimefun.grid-recipe-types") ? s.getStringList("sources.slimefun.grid-recipe-types")
                : DEFAULT_GRID_TYPES;
        Slimefun sf = new Slimefun(s.getBoolean("sources.slimefun.enabled", true),
                s.getBoolean("sources.slimefun.item-recipes", true),
                s.getBoolean("sources.slimefun.machine-recipes", true),
                lowerSet(grid),
                s.getBoolean("sources.slimefun.unsupported-entries", true),
                upperSet(s.getStringList("sources.slimefun.display-only-input-machines")),
                List.copyOf(upperSet(s.getStringList("sources.slimefun.exclude-items"))),
                lowerSet(s.getStringList("sources.slimefun.exclude-addons")),
                s.getBoolean("sources.slimefun.lock-unresearched", true),
                s.getBoolean("sources.slimefun.respect-locked-item-groups", false),
                clamp(s.getInt("sources.slimefun.build-delay-ticks", 40), 1, 72000),
                clamp(s.getInt("sources.slimefun.registry-check-seconds", 30), 0, 86400),
                s.getBoolean("sources.slimefun.per-player-language", false),
                s.getBoolean("sources.slimefun.merge-machine-recipes", true));
        PayloadTarget fabric = payloadTarget(s, "targets.fabric-jei", "fabric");
        NeoForgeJei neo = new NeoForgeJei(payloadTarget(s, "targets.neoforge-jei", "neoforge"),
                s.getBoolean("targets.neoforge-jei.config-phase-register", true),
                s.getBoolean("targets.neoforge-jei.refresh-protocol-770", false),
                s.getBoolean("targets.neoforge-jei.named-ingredients", false));
        VanillaCopies copies;
        try {
            copies = VanillaCopies.valueOf(s.getString("targets.recipe-book.vanilla-copies", "auto").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            copies = VanillaCopies.AUTO;
        }
        RecipeBook book = new RecipeBook(s.getBoolean("targets.recipe-book.enabled", true),
                s.getBoolean("targets.recipe-book.vanilla-clients", true), copies,
                clamp(s.getInt("targets.recipe-book.chunk-size", 256), 16, 4096),
                clamp(s.getInt("targets.recipe-book.legacy-chunk-size", 2048), 16, 8192),
                s.getBoolean("targets.recipe-book.skip-bedrock", true));
        Rei rei = new Rei(s.getBoolean("targets.rei.disable-local-fallback", true), s.getBoolean("targets.rei.search-copies", true));
        Targets targets = new Targets(fabric, neo, book, rei, s.getBoolean("targets.allow-unverified-protocols", false));
        Payload payload = new Payload(clamp(s.getInt("payload.max-bytes", 1_000_000), 65_536, PayloadFormat.MAX_ALLOWED_BYTES),
                clamp(s.getInt("payload.refresh-cooldown-seconds", 5), 2, 3600));
        String proxy = s.getString("network.proxy-without-backend-via", "block").trim().toLowerCase(Locale.ROOT);
        Network network = new Network(!proxy.equals("allow"), clamp(s.getInt("network.max-via-steps", 8), 1, 16));
        SearchIndex search = new SearchIndex(s.getBoolean("search-index.enabled", true),
                s.getBoolean("search-index.real-results", true), s.getBoolean("search-index.guard-talisman", true));
        Transfer transfer = new Transfer(s.getBoolean("transfer.enabled", true),
                clamp(s.getInt("transfer.cooldown-ms", 150), 50, 10_000),
                upperSet(s.getStringList("transfer.pinned-items")));
        Hints hints = new Hints(s.getBoolean("hints.neoforge-sync-warning", true));
        return new Settings(s.getInt("config-version", 1), language, new Sources(server, sf), targets, payload, network,
                search, transfer, hints, s.getBoolean("debug", false));
    }

    private static PayloadTarget payloadTarget(ConfigurationSection s, String path, String defaultBrand) {
        List<String> brands = new ArrayList<>();
        for (String b : s.isList(path + ".brands") ? s.getStringList(path + ".brands") : List.of(defaultBrand)) {
            if (b != null && !b.isBlank()) brands.add(b.trim().toLowerCase(Locale.ROOT));
        }
        Set<Integer> protocols = null;
        if (s.isList(path + ".protocols")) {
            protocols = new TreeSet<>();
            for (Object o : s.getList(path + ".protocols", List.of())) {
                try {
                    protocols.add(o instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(o).trim()));
                } catch (NumberFormatException ignored) {
                    // not a protocol number
                }
            }
        }
        return new PayloadTarget(s.getBoolean(path + ".enabled", true), List.copyOf(brands),
                protocols == null ? null : Set.copyOf(protocols));
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private static Set<String> lowerSet(List<String> l) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : l) if (v != null && !v.isBlank()) out.add(v.trim().toLowerCase(Locale.ROOT));
        return Set.copyOf(out);
    }

    private static Set<String> upperSet(List<String> l) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : l) if (v != null && !v.isBlank()) out.add(v.trim().toUpperCase(Locale.ROOT));
        return Set.copyOf(out);
    }

    /** Case-insensitive match with {@code *} wildcards. */
    static boolean wildcard(String pattern, String s) {
        String p = pattern.toUpperCase(Locale.ROOT), v = s.toUpperCase(Locale.ROOT);
        String[] parts = p.split("\\*", -1);
        if (parts.length == 1) return p.equals(v);
        int pos = 0;
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (i == 0) {
                if (!v.startsWith(part)) return false;
                pos = part.length();
            } else if (i == parts.length - 1) {
                return v.length() - part.length() >= pos && v.endsWith(part);
            } else {
                int at = v.indexOf(part, pos);
                if (at < 0) return false;
                pos = at + part.length();
            }
        }
        return true;
    }
}
