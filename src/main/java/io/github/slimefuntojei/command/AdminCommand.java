// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.command;

import io.github.slimefuntojei.SlimeFunToJEI;
import io.github.slimefuntojei.config.Lang;
import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.ids.IdTables;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.platform.Scheduler;
import io.github.slimefuntojei.sync.Dumps;
import io.github.slimefuntojei.sync.Generation;
import io.github.slimefuntojei.sync.SyncService;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Refresh;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** {@code /slimefuntojei} (aliases {@code /sf2jei}, {@code /sfjei}): status, player, reload, rebuild, refresh, dump. */
public final class AdminCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("help", "status", "player", "reload", "rebuild", "refresh", "dump");

    private final SlimeFunToJEI plugin;

    public AdminCommand(SlimeFunToJEI plugin) {
        this.plugin = plugin;
    }

    private Lang lang() {
        return plugin.lang();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> {
                if (check(sender, "slimefuntojei.command")) help(sender);
            }
            case "status" -> {
                if (check(sender, "slimefuntojei.command.status")) status(sender);
            }
            case "player" -> {
                if (check(sender, "slimefuntojei.command.player")) player(sender, args);
            }
            case "reload" -> {
                if (check(sender, "slimefuntojei.command.reload")) {
                    plugin.reloadAll();
                    lang().send(sender, "command.reloaded");
                }
            }
            case "rebuild" -> {
                if (check(sender, "slimefuntojei.command.reload")) rebuild(sender);
            }
            case "refresh" -> {
                if (check(sender, "slimefuntojei.command.refresh")) refresh(sender, args);
            }
            case "dump" -> {
                if (check(sender, "slimefuntojei.command.dump")) dump(sender, args);
            }
            default -> lang().send(sender, "command.unknown-subcommand");
        }
        return true;
    }

    private boolean check(CommandSender s, String perm) {
        if (s.hasPermission(perm) || s.hasPermission("slimefuntojei.admin")) return true;
        lang().send(s, "command.no-permission");
        return false;
    }

    private void help(CommandSender s) {
        for (var line : lang().lines(s, "command.help", Lang.arg("version", plugin.version()))) s.sendMessage(line);
    }

    private SyncService sync(CommandSender s) {
        SyncService sync = plugin.sync();
        if (sync == null) lang().send(s, "command.unavailable", Lang.arg("reason", plugin.serverProblem() == null ? "?" : plugin.serverProblem()));
        return sync;
    }

    // ------------------------------------------------------------------ status

    private void status(CommandSender s) {
        Lang l = lang();
        l.sendPlain(s, "status.header", Lang.arg("version", plugin.version()));
        l.sendPlain(s, "status.server", Lang.arg("server", Bukkit.getName() + " " + Bukkit.getBukkitVersion()),
                Lang.arg("protocol", IdTables.serverProtocol()));
        SyncService sync = plugin.sync();
        if (sync == null) {
            l.sendPlain(s, "status.feature-off", Lang.arg("name", "SlimeFunToJEI"), Lang.arg("reason", String.valueOf(plugin.serverProblem())));
            return;
        }
        if (sync.slimefun().isPresent()) l.sendPlain(s, "status.slimefun", Lang.arg("slimefun", sync.slimefun().get().describe()));
        else l.sendPlain(s, "status.slimefun-missing");
        var via = Bukkit.getPluginManager().getPlugin("ViaVersion");
        if (via != null && via.isEnabled()) l.sendPlain(s, "status.via", Lang.arg("via", via.getName() + " " + version(via)));
        else l.sendPlain(s, "status.via-missing");
        if (sync.proxyBlocked()) l.sendPlain(s, "status.proxy-warning");
        if (!sync.hooked()) {
            l.sendPlain(s, "status.feature-off", Lang.arg("name", "Netty"), Lang.arg("reason", String.valueOf(sync.hookProblem())));
        }
        for (ClientTarget t : sync.targets()) feature(s, l.message(s, "feature." + t.id()), t.enabled(), t.status());
        feature(s, l.message(s, "feature.search-index"), plugin.settings().searchIndex().enabled(), sync.searchStatus());
        feature(s, l.message(s, "feature.transfer"), plugin.transfer() != null && plugin.settings().transfer().enabled(),
                plugin.transfer() == null ? Msg.of("detail.transfer-not-running") : plugin.transfer().summary());
        Generation g = sync.current();
        if (g == null) {
            l.sendPlain(s, "status.build-none");
        } else {
            String reasonKey = "build-reason." + g.reason.toLowerCase(Locale.ROOT).replace(' ', '-');
            l.sendPlain(s, "status.build", Lang.arg("generation", g.id),
                    Lang.arg("reason", l.has(reasonKey) ? l.message(s, reasonKey) : Component.text(g.reason)),
                    Lang.arg("recipes", g.set.recipes().size()), Lang.arg("ms", sync.lastBuildMs()),
                    Lang.arg("stats", g.set.stats()));
            l.sendPlain(s, "status.build-log");
            for (String line : g.lines()) s.sendMessage(net.kyori.adventure.text.Component.text("  " + line,
                    net.kyori.adventure.text.format.NamedTextColor.DARK_GRAY));
        }
        List<? extends Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        l.sendPlain(s, "status.players", Lang.arg("count", online.size()));
        for (Player p : online) {
            ClientInfo c = sync.client(p.getUniqueId());
            List<String> on = new ArrayList<>();
            if (c != null) for (ClientTarget t : sync.targets()) if (t.skipReason(c) == null) on.add(t.id());
            l.sendPlain(s, "status.player-line", Lang.arg("player", p.getName()),
                    Lang.arg("loader", c == null ? Component.text("?") : l.message(s, c.loader().langKey())),
                    Lang.arg("version", c == null ? "?" : ProtocolNames.name(c.protocol())),
                    Lang.arg("protocol", c == null ? "?" : String.valueOf(c.protocol())),
                    Lang.arg("targets", String.join(", ", on)));
        }
    }

    private void feature(CommandSender s, Component name, boolean on, Msg detail) {
        String text = lang().render(s, detail);
        if (on) lang().sendPlain(s, "status.feature-on", Lang.arg("name", name), Lang.arg("detail", text));
        else lang().sendPlain(s, "status.feature-off", Lang.arg("name", name), Lang.arg("reason", text));
    }

    @SuppressWarnings("deprecation")
    private static String version(org.bukkit.plugin.Plugin p) {
        return p.getDescription().getVersion();
    }

    // ------------------------------------------------------------------ player

    private void player(CommandSender s, String[] args) {
        SyncService sync = sync(s);
        if (sync == null) return;
        Player p = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : s instanceof Player self ? self : null;
        if (p == null) {
            lang().send(s, "command.player-not-found", Lang.arg("player", args.length > 1 ? args[1] : "?"));
            return;
        }
        Lang l = lang();
        ClientInfo c = sync.client(p.getUniqueId());
        l.sendPlain(s, "player.header", Lang.arg("player", p.getName()));
        String brand = c == null ? p.getClientBrandName() : c.brand();
        if (brand == null || brand.isBlank()) l.sendPlain(s, "player.brand-none");
        else l.sendPlain(s, "player.brand", Lang.arg("brand", brand));
        if (c != null) {
            l.sendPlain(s, "player.loader", Lang.arg("loader", l.message(s, c.loader().langKey())));
            l.sendPlain(s, "player.protocol", Lang.arg("version", ProtocolNames.name(c.protocol())), Lang.arg("protocol", c.protocol()));
        }
        l.sendPlain(s, "player.channels", Lang.arg("channels", String.join(", ", new TreeSet<>(p.getListeningPluginChannels()))));
        for (ClientTarget t : sync.targets()) {
            Msg why = c == null ? Msg.of("reason.no-hook") : t.skipReason(c);
            Component name = l.message(s, "feature." + t.id());
            if (why == null) l.sendPlain(s, "player.target-on", Lang.arg("name", name), Lang.arg("detail", l.render(s, t.playerStatus(c))));
            else l.sendPlain(s, "player.target-off", Lang.arg("name", name), Lang.arg("reason", l.render(s, why)));
        }
        Integer sig = sync.signatureOf(p);
        l.sendPlain(s, "player.research", Lang.arg("signature", sig == null ? "-" : Integer.toHexString(sig)));
    }

    // ------------------------------------------------------------------ rebuild / refresh

    private void rebuild(CommandSender s) {
        SyncService sync = sync(s);
        if (sync == null) return;
        lang().send(s, "command.rebuild-started");
        Generation before = sync.current();
        sync.build("command");
        Scheduler sched = new Scheduler(plugin);
        long started = System.currentTimeMillis();
        Scheduler.Task[] task = new Scheduler.Task[1];
        task[0] = sched.globalTimer(() -> {
            Generation g = sync.current();
            if (g != null && g != before && !sync.building()) {
                lang().send(s, "command.rebuild-done", Lang.arg("recipes", g.set.recipes().size()), Lang.arg("ms", sync.lastBuildMs()));
                task[0].cancel();
            } else if (System.currentTimeMillis() - started > 60_000) {
                lang().send(s, "command.rebuild-failed");
                task[0].cancel();
            }
        }, 10L, 10L);
    }

    private void refresh(CommandSender s, String[] args) {
        SyncService sync = sync(s);
        if (sync == null) return;
        if (args.length < 2) {
            lang().send(s, "command.player-not-found", Lang.arg("player", "?"));
            return;
        }
        Scheduler sched = new Scheduler(plugin);
        if (args[1].equals("*")) {
            int n = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                ClientInfo c = sync.client(p.getUniqueId());
                if (c == null) continue;
                sched.entity(p, () -> sync.refreshPlayer(p, c, true));
                n++;
            }
            lang().send(s, "command.refresh-all", Lang.arg("count", n));
            return;
        }
        Player p = Bukkit.getPlayerExact(args[1]);
        ClientInfo c = p == null ? null : sync.client(p.getUniqueId());
        if (p == null || c == null) {
            lang().send(s, "command.player-not-found", Lang.arg("player", args[1]));
            return;
        }
        sched.entity(p, () -> {
            Refresh r = sync.refreshPlayer(p, c, true);
            if (r == Refresh.SENT) lang().send(s, "command.refresh-sent", Lang.arg("player", p.getName()));
            else lang().send(s, "command.refresh-skipped", Lang.arg("player", p.getName()),
                    Lang.arg("reason", lang().message(s, "refresh." + r.name().toLowerCase(Locale.ROOT))));
        });
    }

    // ------------------------------------------------------------------ dump

    private void dump(CommandSender s, String[] args) {
        SyncService sync = sync(s);
        if (sync == null) return;
        if (args.length < 3) {
            lang().send(s, "command.dump-usage");
            return;
        }
        ClientTarget t = sync.target(args[1]);
        if (t == null) {
            List<String> ids = new ArrayList<>();
            for (ClientTarget x : sync.targets()) ids.add(x.id());
            lang().send(s, "command.bad-target", Lang.arg("value", args[1]), Lang.arg("targets", String.join(", ", ids)));
            return;
        }
        int protocol;
        LockView locks;
        String label;
        Player p = Bukkit.getPlayerExact(args[2]);
        if (p != null) {
            ClientInfo c = sync.client(p.getUniqueId());
            if (c == null) {
                lang().send(s, "command.dump-none", Lang.arg("reason", lang().message(s, "reason.no-hook")));
                return;
            }
            protocol = c.protocol();
            locks = sync.locksOf(p);
            label = t.id() + "-" + protocol + "-" + p.getName();
        } else {
            try {
                protocol = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                lang().send(s, "command.bad-number", Lang.arg("value", args[2]));
                return;
            }
            Generation g = sync.current();
            locks = g == null ? LockView.NONE : g.login;
            label = t.id() + "-" + protocol;
        }
        ClientTarget.Dump d = t.dump(protocol, locks);
        if (d == null) {
            lang().send(s, "command.dump-none", Lang.arg("reason", lang().message(s, "command.dump-no-payload",
                    Lang.arg("target", t.id()), Lang.arg("protocol", protocol))));
            return;
        }
        try {
            Dumps.Written w = Dumps.write(Path.of(plugin.getDataFolder().getPath(), "dumps"), label, d);
            lang().send(s, "command.dump-written", Lang.arg("bytes", w.bytes()), Lang.arg("file", w.file().toString()),
                    Lang.arg("sha", w.sha256().substring(0, 12)));
        } catch (Exception ex) {
            lang().send(s, "command.dump-none", Lang.arg("reason", ex.toString()));
        }
    }

    // ------------------------------------------------------------------ completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            for (String s : SUBS) if (s.startsWith(args[0].toLowerCase(Locale.ROOT))) out.add(s);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("player") || sub.equals("refresh")) {
                if (sub.equals("refresh")) out.add("*");
                for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            } else if (sub.equals("dump") && plugin.sync() != null) {
                for (ClientTarget t : plugin.sync().targets()) out.add(t.id());
            }
            out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT)));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("dump")) {
            out.add(String.valueOf(IdTables.serverProtocol()));
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            out.removeIf(s -> !s.toLowerCase(Locale.ROOT).startsWith(args[2].toLowerCase(Locale.ROOT)));
        }
        return out;
    }

    /** Version names of client protocols (for messages only). */
    static final class ProtocolNames {
        private ProtocolNames() {
        }

        static String name(int p) {
            return switch (p) {
                case 763 -> "1.20.1";
                case 764 -> "1.20.2";
                case 765 -> "1.20.4";
                case 766 -> "1.20.6";
                case 767 -> "1.21.1";
                case 768 -> "1.21.3";
                case 769 -> "1.21.4";
                case 770 -> "1.21.5";
                case 771 -> "1.21.6";
                case 772 -> "1.21.8";
                case 773 -> "1.21.10";
                case 774 -> "1.21.11";
                case 775 -> "26.1";
                case 776 -> "26.2";
                case 777 -> "26.3";
                default -> "?";
            };
        }
    }

    @SuppressWarnings("unused")
    private static TagResolver none() {
        return TagResolver.empty();
    }
}
