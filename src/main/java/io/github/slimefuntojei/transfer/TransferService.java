// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import io.github.slimefuntojei.api.RecipeTransferEvent;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.platform.RawPayloads;
import io.github.slimefuntojei.platform.Scheduler;
import io.github.slimefuntojei.source.slimefun.SlimefunBridge;
import io.github.slimefuntojei.transfer.JeiTransferCodec.Request;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * JEI's "+" button (recipe transfer) without JEI on the server, for every JEI channel family ({@link JeiChannels}):
 * T1 ({@code jei:channel} + ordinal: JEI 15.x Fabric 1.20.1, JEI 17.x Forge 1.20.4), T2 ({@code jei_to_server:*}: JEI
 * 17.x NeoForge 1.20.4), T3 ({@code jei:*}: JEI 18.x+ on Fabric / NeoForge) and T3-Forge (JEI 19.x Forge 1.21.1, all ten
 * ids announced). Registering JEI's serverbound channels makes JEI believe the server has JEI; transfers are then
 * decoded strictly, checked ({@code slimefuntojei.transfer}, cooldown, {@link RecipeTransferEvent}) and applied
 * conservingly on the player's thread. Every with-result packet is answered in its family's format. Cheat packets
 * (give, delete, set hotbar, cheat mode) are never acted upon — also not for operators — and are answered with "no
 * cheat permission" (in the family's format) plus an inventory resync.
 */
public final class TransferService implements PluginMessageListener, Listener {

    private final Plugin plugin;
    private final Settings.Transfer cfg;
    private final RawPayloads out;
    private final Optional<SlimefunBridge> sf;
    private final Logger log;
    private final Scheduler scheduler;
    private final InventoryApplier applier;
    private final Map<UUID, Long> lastTransfer = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastDenied = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private volatile boolean running;
    private volatile int transfers, refused;

    public TransferService(Plugin plugin, Settings.Transfer cfg, RawPayloads out, Optional<SlimefunBridge> sf, Logger log) {
        this.plugin = plugin;
        this.cfg = cfg;
        this.out = out;
        this.sf = sf == null ? Optional.empty() : sf;
        this.log = log;
        this.scheduler = new Scheduler(plugin);
        this.applier = new InventoryApplier(log);
    }

    public void start() {
        if (!cfg.enabled()) return;
        Messenger m = Bukkit.getMessenger();
        for (String ch : JeiChannels.allIncoming()) {
            try {
                m.registerIncomingPluginChannel(plugin, ch, this);
            } catch (RuntimeException ex) {
                warnOnce("register:" + ch, "Could not listen on " + ch + ": " + ex);
            }
        }
        for (String ch : JeiChannels.allOutgoing()) {
            try {
                m.registerOutgoingPluginChannel(plugin, ch);
            } catch (RuntimeException ex) {
                warnOnce("register-out:" + ch, "Could not send on " + ch + ": " + ex);
            }
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        running = true;
        // Players already online (plugin enabled later) learn the new channels now; new players get them at join.
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                p.getClass().getMethod("sendSupportedChannels").invoke(p);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                warnOnce("announce", "Could not announce the JEI channels to online players (they see them after rejoining): " + ex);
                break;
            }
        }
    }

    public void stop() {
        if (!running) return;
        running = false;
        Messenger m = Bukkit.getMessenger();
        for (String ch : JeiChannels.allIncoming()) {
            try {
                m.unregisterIncomingPluginChannel(plugin, ch, this);
            } catch (RuntimeException ignored) {
                // was not registered
            }
        }
        for (String ch : JeiChannels.allOutgoing()) {
            try {
                m.unregisterOutgoingPluginChannel(plugin, ch);
            } catch (RuntimeException ignored) {
                // was not registered
            }
        }
        HandlerList.unregisterAll(this);
        lastTransfer.clear();
        lastDenied.clear();
    }

    /** Detail of the transfer line of {@code /slimefuntojei status}. */
    public io.github.slimefuntojei.config.Msg summary() {
        if (!cfg.enabled()) return io.github.slimefuntojei.target.Notes.configOff("transfer.enabled");
        return running ? io.github.slimefuntojei.config.Msg.of("detail.transfer-on", "transfers", transfers, "refused", refused)
                : io.github.slimefuntojei.config.Msg.of("detail.transfer-not-running");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastTransfer.remove(e.getPlayer().getUniqueId());
        lastDenied.remove(e.getPlayer().getUniqueId());
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        if (!running || player == null) return;
        // Bukkit delivers plugin messages on the main thread; on Folia hop onto the player's thread.
        if (!Scheduler.onGlobalThread() || Scheduler.isFolia()) {
            scheduler.entity(player, () -> handle(channel, player, message));
            return;
        }
        handle(channel, player, message);
    }

    private void handle(String channel, Player player, byte[] message) {
        try {
            if (!running || !player.isOnline()) return;
            JeiChannels.Family family = JeiChannels.family(channel);
            if (family == JeiChannels.Family.T1) {
                t1(channel, player, message);
            } else if (family == JeiChannels.Family.T2) {
                if (JeiChannels.T2_TRANSFER.equals(channel)) {
                    transfer(channel, player, () -> JeiTransferCodec.decodeT2(channel, message), null);
                } else {
                    denyCheat(player, !JeiChannels.T2_CHEAT_REQUEST.equals(channel), JeiChannels.T2_OUT_CHEAT_PERMISSION,
                            JeiTransferCodec.t2CheatDenied());
                }
            } else if (JeiChannels.isTransfer(channel)) {
                transfer(channel, player, () -> JeiTransferCodec.decode(channel, message), JeiChannels.OUT_TRANSFER_RESULT);
            } else if (JeiChannels.isCheat(channel)) {
                denyCheat(player, !JeiChannels.CHEAT_REQUEST.equals(channel), JeiChannels.OUT_CHEAT_PERMISSION,
                        JeiTransferCodec.cheatDenied());
            }
            // T3-Forge: the clientbound ids are only registered so Forge sees all ten; nothing to do with them.
        } catch (RuntimeException ex) {
            warnOnce("handle:" + channel, channel + " from " + player.getName() + " failed: " + ex);
        }
    }

    /** T1: ordinal byte first; transfers on either channel, results answered on the result channel. */
    private void t1(String channel, Player p, byte[] data) {
        JeiTransferCodec.T1Packet pk;
        try {
            pk = JeiTransferCodec.decodeT1(data);
        } catch (IllegalArgumentException ex) {
            warnOnce("decode-t1", "Malformed " + channel + " from " + p.getName() + ": " + ex.getMessage());
            return;
        }
        if (pk.cheat()) {
            denyCheat(p, pk.ordinal() != JeiChannels.T1_CHEAT_REQUEST, JeiChannels.T1_CHANNEL, JeiTransferCodec.t1CheatDenied());
            return;
        }
        Request r = pk.request();
        transfer(channel, p, () -> r, r.withResult() ? JeiChannels.T1_RESULT_CHANNEL : null);
    }

    /**
     * Decodes ({@code decoder} throws {@link IllegalArgumentException} on malformed input), checks and applies one
     * transfer; a with-result request is always answered on {@code resultChannel} in its family's format.
     */
    private void transfer(String channel, Player p, java.util.function.Supplier<Request> decoder, String resultChannel) {
        Request r;
        try {
            r = decoder.get();
        } catch (IllegalArgumentException ex) {
            warnOnce("decode", "Malformed " + channel + " from " + p.getName() + ": " + ex.getMessage());
            return;
        }
        boolean ok = false;
        try {
            ok = p.hasPermission("slimefuntojei.transfer") && allow(lastTransfer, p, cfg.cooldownMs()) && permitted(p, r)
                    && applier.apply(p, r, this::pinned);
        } finally {
            if (ok) transfers++;
            else refused++;
            if (r.withResult() && resultChannel != null) {
                byte[] answer = JeiChannels.T1_RESULT_CHANNEL.equals(resultChannel)
                        ? JeiTransferCodec.t1ResultPayload(r.transferId(), ok)
                        : JeiTransferCodec.resultPayload(r.transferId(), ok);
                out.send(p, resultChannel, answer);
            }
        }
    }

    /**
     * Never give, delete or set items. Resync whatever the client predicted ({@code resync}: not for a mere cheat-mode
     * request) and switch its cheat mode off, at most once per second.
     */
    private void denyCheat(Player p, boolean resync, String channel, byte[] answer) {
        if (!allow(lastDenied, p, 1000L)) return;
        if (resync) p.updateInventory();
        out.send(p, channel, answer);
    }

    private boolean permitted(Player p, Request r) {
        String menu = InventoryApplier.menu(p);
        if (menu == null) return false;
        RecipeTransferEvent e = new RecipeTransferEvent(p, menu, r.ops().size(), r.maxTransfer());
        Bukkit.getPluginManager().callEvent(e);
        return !e.isCancelled();
    }

    private boolean pinned(ItemStack it) {
        if (cfg.pinnedItems().isEmpty() || sf.isEmpty() || it == null) return false;
        String id = sf.get().idOf(it);
        return id != null && cfg.pinnedItems().contains(id.toUpperCase(java.util.Locale.ROOT));
    }

    private static boolean allow(Map<UUID, Long> last, Player p, long gapMs) {
        long now = System.currentTimeMillis();
        Long prev = last.get(p.getUniqueId());
        if (prev != null && now - prev < gapMs) return false;
        last.put(p.getUniqueId(), now);
        return true;
    }

    private void warnOnce(String key, String message) {
        if (warned.add(key)) log.warning(message);
    }
}
