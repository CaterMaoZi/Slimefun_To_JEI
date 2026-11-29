// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;

/**
 * Detects that this server runs behind BungeeCord / Velocity ({@code spigot.yml settings.bungeecord}, Paper
 * {@code proxies.velocity.enabled}). With ViaVersion only on the proxy the backend sees its own protocol for every
 * client while custom payload bodies are not translated, so a newer client would get wrong ids.
 */
public final class ProxyMode {

    private ProxyMode() {
    }

    /** Null when no proxy mode is configured, else a short description. */
    public static String detect() {
        try {
            if (Bukkit.spigot().getConfig().getBoolean("settings.bungeecord", false)) return "BungeeCord (spigot.yml)";
        } catch (RuntimeException | LinkageError ignored) {
            // not available
        }
        try {
            if (Bukkit.spigot().getPaperConfig().getBoolean("proxies.velocity.enabled", false)) return "Velocity (Paper config)";
        } catch (RuntimeException | LinkageError ignored) {
            // read the file below
        }
        try {
            File f = new File("config", "paper-global.yml");
            if (f.isFile() && YamlConfiguration.loadConfiguration(f).getBoolean("proxies.velocity.enabled", false)) {
                return "Velocity (config/paper-global.yml)";
            }
        } catch (RuntimeException ignored) {
            // unreadable
        }
        return null;
    }
}
