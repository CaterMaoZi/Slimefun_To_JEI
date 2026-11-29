// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei;

import io.github.slimefuntojei.command.AdminCommand;
import io.github.slimefuntojei.config.Lang;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.ids.Verified;
import io.github.slimefuntojei.platform.NmsRawPayloads;
import io.github.slimefuntojei.platform.ServerShape;
import io.github.slimefuntojei.source.slimefun.SlimefunBridge;
import io.github.slimefuntojei.source.slimefun.SlimefunDetector;
import io.github.slimefuntojei.sync.SyncService;
import io.github.slimefuntojei.target.forge.ForgeJeiTarget;
import io.github.slimefuntojei.target.neoforge.NeoForgeJeiTarget;
import io.github.slimefuntojei.target.rei.ReiTarget;
import io.github.slimefuntojei.transfer.TransferService;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Optional;

/**
 * SlimeFunToJEI: shows Slimefun (and all server) recipes in JEI, REI and the vanilla recipe book without a server-side
 * mod. This class only wires the services together (enable → config, language, Slimefun detection, sync service,
 * transfer; disable in reverse order). Nothing here throws out of {@code onEnable}: a feature whose probe fails is
 * switched off with one log line.
 */
public final class SlimeFunToJEI extends JavaPlugin {

    private Settings settings;
    private Lang lang;
    private Verified verified;
    private Optional<SlimefunBridge> slimefun = Optional.empty();
    private SyncService sync;
    private TransferService transfer;
    private String serverProblem;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        startAll();
        PluginCommand cmd = getCommand("slimefuntojei");
        if (cmd != null) {
            AdminCommand handler = new AdminCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }
        // A Slimefun fork with another plugin name is not ordered before this plugin by softdepend; once every plugin
        // is enabled (first server tick), look again and restart with it.
        if (slimefun.isEmpty() && settings.sources().slimefun().enabled()) {
            try {
                getServer().getGlobalRegionScheduler().runDelayed(this, t -> {
                    if (isEnabled() && slimefun.isEmpty() && SlimefunDetector.available()) {
                        getLogger().info("Slimefun found after startup (a renamed fork?); restarting the recipe sync with it");
                        reloadAll();
                    }
                }, 1L);
            } catch (RuntimeException | LinkageError ex) {
                getLogger().fine("No late Slimefun check: " + ex);
            }
        }
    }

    @Override
    public void onDisable() {
        stopAll();
    }

    /** {@code /slimefuntojei reload}: config and language files again, services restarted, recipes rebuilt. */
    public void reloadAll() {
        stopAll();
        startAll();
    }

    private void startAll() {
        reloadConfig();
        settings = Settings.load(getConfig(), getLogger());
        verified = Verified.load();
        serverProblem = null;
        try {
            ServerShape shape = ServerShape.get();
            if (!shape.recipeDisplays) {
                serverProblem = "this server sends full recipe lists (Minecraft 1.20.5 - 1.21.1); support for it is planned for v1.1";
            } else {
                getLogger().info("Server shape: " + shape.describe());
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            serverProblem = "unsupported server (needs Paper or a fork with Mojang-mapped internals, 1.21.2+): " + ex;
        }
        try {
            slimefun = SlimefunDetector.detect(getLogger(), settings.sources());
        } catch (RuntimeException | LinkageError ex) {
            getLogger().warning("Slimefun detection failed: " + ex);
            slimefun = Optional.empty();
        }
        lang = Lang.load(this, settings.language(), () -> slimefun.map(SlimefunBridge::defaultLanguage).orElse(null));
        if (serverProblem != null) {
            getLogger().warning("Recipe sync is off: " + serverProblem);
            return;
        }
        sync = new SyncService(this, settings, lang, verified, slimefun);
        sync.addTarget(new NeoForgeJeiTarget(settings, verified, lang, getLogger(), sync.proxyBlocked(), sync.serverProtocol()));
        sync.addTarget(new ForgeJeiTarget(settings, sync.serverProtocol(),
                () -> getServer().getPluginManager().isPluginEnabled("ViaBackwards")));
        sync.addTarget(new ReiTarget(this, settings, getLogger(), sync.proxyBlocked(), sync.serverProtocol(),
                sync::locksOf, sync::client));
        sync.start();
        transfer = new TransferService(this, settings.transfer(), new NmsRawPayloads(this), slimefun, getLogger());
        try {
            transfer.start();
        } catch (RuntimeException | LinkageError ex) {
            getLogger().warning("JEI recipe transfer unavailable: " + ex);
            transfer = null;
        }
        if (verified.fabricJei().isEmpty() && verified.neoforgeJei().isEmpty() && !settings.targets().allowUnverifiedProtocols()) {
            getLogger().info("This build has no verified JEI payload protocols (compat/verified.yml); JEI payloads stay off "
                    + "until the offline decoder verified them. Recipe-book entries are not affected.");
        }
    }

    private void stopAll() {
        if (transfer != null) {
            try {
                transfer.stop();
            } catch (RuntimeException ex) {
                getLogger().warning("Stopping the transfer service failed: " + ex);
            }
        }
        transfer = null;
        if (sync != null) {
            try {
                sync.stop();
            } catch (RuntimeException ex) {
                getLogger().warning("Stopping the sync service failed: " + ex);
            }
        }
        sync = null;
    }

    public Settings settings() {
        return settings;
    }

    public Lang lang() {
        return lang;
    }

    public SyncService sync() {
        return sync;
    }

    public TransferService transfer() {
        return transfer;
    }

    public String serverProblem() {
        return serverProblem;
    }

    @SuppressWarnings("deprecation")
    public String version() {
        return getDescription().getVersion();
    }
}
