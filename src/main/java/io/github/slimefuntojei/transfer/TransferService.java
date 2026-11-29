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
 * JEI's "+" button (recipe transfer) without JEI on the server, T3 family (JEI 18.x+ on Fabric / NeoForge).
 * Registering JEI's serverbound channels makes JEI believe the server has JEI; transfers are then decoded strictly,
 * checked ({@code slimefuntojei.transfer}, cooldown, {@link RecipeTransferEvent}) and applied conservingly on the
 * player's thread. Cheat packets (give, delete, set hotbar, cheat mode) are never acted upon — also not for operators —
 * and are answered with "no cheat permission" plus an inventory resync.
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
        for (String ch : JeiChannels.T3_INCOMING) m.registerIncomingPluginChannel(plugin, ch, this);
        for (String ch : JeiChannels.T3_OUTGOING) m.registerOutgoingPluginChannel(plugin, ch);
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
        for (String ch : JeiChannels.T3_INCOMING) m.unregisterIncomingPluginChannel(plugin, ch, this);
        for (String ch : JeiChannels.T3_OUTGOING) m.unregisterOutgoingPluginChannel(plugin, ch);
        HandlerList.unregisterAll(this);
        lastTransfer.clear();
        lastDenied.clear();
    }

    public String summary() {
        if (!cfg.enabled()) return "off: transfer.enabled is false";
        return running ? "on (JEI 18.x+ channels; " + transfers + " transfers, " + refused + " refused)" : "off";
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
            if (JeiChannels.isTransfer(channel)) {
                transfer(channel, player, message);
            } else if (JeiChannels.isCheat(channel)) {
                // Never give, delete or set items. Resync whatever the client predicted and switch its cheat mode off.
                if (allow(lastDenied, player, 1000L)) {
                    if (!JeiChannels.CHEAT_REQUEST.equals(channel)) player.updateInventory();
                    out.send(player, JeiChannels.OUT_CHEAT_PERMISSION, JeiTransferCodec.cheatDenied());
                }
            }
        } catch (RuntimeException ex) {
            warnOnce("handle:" + channel, channel + " from " + player.getName() + " failed: " + ex);
        }
    }

    private void transfer(String channel, Player p, byte[] data) {
        Request r;
        try {
            r = JeiTransferCodec.decode(channel, data);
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
            if (r.withResult()) out.send(p, JeiChannels.OUT_TRANSFER_RESULT, JeiTransferCodec.resultPayload(r.transferId(), ok));
        }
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
