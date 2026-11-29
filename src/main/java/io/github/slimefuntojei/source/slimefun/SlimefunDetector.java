package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.config.Settings;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Logger;

/**
 * Finds the {@code Slimefun} plugin, picks the package layout from its main class (renamed forks: V5, V4, legacy in
 * that order, first that validates), resolves the reflective handles and logs one summary line.
 */
public final class SlimefunDetector {

    private SlimefunDetector() {
    }

    public static Optional<SlimefunBridge> detect(Logger log, Settings.Sources cfg) {
        if (!cfg.slimefun().enabled()) return Optional.empty();
        Plugin sf = Bukkit.getPluginManager().getPlugin("Slimefun");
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

    @SuppressWarnings("deprecation")
    static String version(Plugin p) {
        try {
            return p.getDescription().getVersion();
        } catch (RuntimeException ex) {
            return "?";
        }
    }
}
