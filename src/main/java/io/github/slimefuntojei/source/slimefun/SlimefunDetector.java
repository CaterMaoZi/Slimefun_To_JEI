// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Finds Slimefun: the plugin named {@code Slimefun}, else any enabled plugin whose main class is one of the known
 * Slimefun main classes (a fork renamed in {@code plugin.yml}). Picks the package layout from the main class (forks
 * with another main class: V5, V4, legacy in that order, first that validates), resolves the reflective handles and
 * logs one summary line.
 */
public final class SlimefunDetector {

    private SlimefunDetector() {
    }

    public static Optional<SlimefunBridge> detect(Logger log, Settings.Sources cfg) {
        if (!cfg.slimefun().enabled()) return Optional.empty();
        Plugin sf = Bukkit.getPluginManager().getPlugin("Slimefun");
        if (sf == null || !sf.isEnabled()) sf = byMainClass(Bukkit.getPluginManager().getPlugins());
        if (sf == null || !sf.isEnabled()) return Optional.empty();
        String main = sf.getClass().getName();
        Layout exact = Layout.byMainClass(main);
        List<Layout> candidates = exact != null ? List.of(exact) : Layout.ALL;
        List<String> failures = new ArrayList<>();
        for (Layout l : candidates) {
            try {
                ReflectiveSlimefun bridge = new ReflectiveSlimefun(sf, l, cfg.slimefun(), log);
                log.info("Slimefun detected: " + bridge.describe());
                return Optional.of(bridge);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                failures.add(l.name() + ": " + ex.getMessage());
            }
        }
        log.warning("Slimefun " + version(sf) + " (main class " + main + ") is not supported; only server recipes are synced. "
                + failures);
        return Optional.empty();
    }

    /**
     * True when a Slimefun plugin (by name or main class) is enabled now. Used once after startup: a fork renamed in
     * {@code plugin.yml} is not covered by {@code softdepend: [Slimefun]} and may be enabled after this plugin.
     */
    public static boolean available() {
        Plugin sf = Bukkit.getPluginManager().getPlugin("Slimefun");
        if (sf != null && sf.isEnabled()) return true;
        return byMainClass(Bukkit.getPluginManager().getPlugins()) != null;
    }

    /** The first enabled plugin whose main class is a known Slimefun main class, or null. */
    static Plugin byMainClass(Plugin[] plugins) {
        if (plugins == null) return null;
        for (Plugin p : plugins) {
            if (p != null && p.isEnabled() && Layout.byMainClass(p.getClass().getName()) != null) return p;
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    static String version(Plugin p) {
        try {
            return p.getDescription().getVersion();
        } catch (RuntimeException ex) {
            return "?";
        }
    }
}
