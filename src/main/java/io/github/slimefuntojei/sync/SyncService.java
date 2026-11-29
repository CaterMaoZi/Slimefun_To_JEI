package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.config.Lang;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.ids.IdTables;
import io.github.slimefuntojei.ids.Verified;
import io.github.slimefuntojei.ids.via.ViaPlayers;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.net.NettyInstaller;
import io.github.slimefuntojei.net.TapCallbacks;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.platform.ProxyMode;
import io.github.slimefuntojei.platform.Scheduler;
import io.github.slimefuntojei.search.SearchIndexService;
import io.github.slimefuntojei.source.RecipeCollector;
import io.github.slimefuntojei.source.slimefun.ProfileView;
import io.github.slimefuntojei.source.slimefun.SlimefunBridge;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Refresh;
import io.github.slimefuntojei.target.book.RecipeBookTarget;
import io.github.slimefuntojei.target.fabric.FabricJeiTarget;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The build pipeline and per-player refresh (docs/DESIGN.md §4.4):
 * <ol>
 *   <li>snapshot on the main / global thread: collect recipes, update the search index, server id table, the
 *   "before profile" lock view, then {@code prepareMain} of every target (NMS objects);</li>
 *   <li>{@code prepareAsync} of every target on the async scheduler (payload encoding per client protocol);</li>
 *   <li>swap: every target {@code activate}s the new generation, every player is marked dirty;</li>
 *   <li>per player (every 2 s, on research hints, permission polls and book resets): snapshot the lock view and let
 *   each applicable target refresh (it sends only when the bytes / entries differ), with a per-player cooldown.</li>
 * </ol>
 * Also the {@link TapCallbacks} of the Netty handlers: login packets around the first recipe update, later recipe
 * updates, recipe-book resets and clicks on display-only entries.
 */
public final class SyncService implements TapCallbacks, Listener {

    private final Plugin plugin;
    private final Settings settings;
    private final Lang lang;
    private final Verified verified;
    private final Optional<SlimefunBridge> sf;
    private final Logger log;
    private final Scheduler scheduler;
    private final List<ClientTarget> targets = new CopyOnWriteArrayList<>();
    private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final AtomicInteger generations = new AtomicInteger();
    private final int serverProtocol;
    private final String proxy;
    private final boolean proxyBlocked;
    private FabricJeiTarget fabric;
    private RecipeBookTarget book;
    private NettyInstaller netty;
    private String nettyProblem;
    private SearchIndexService search;
    private volatile String searchSummary = "search index: not built yet";
    private volatile Generation current;
    private volatile boolean building, rebuildAgain;
    private volatile boolean externalPending;
    private Scheduler.Task pendingBuild, poll, registryCheck, permissionPoll, fallbackBuild;
    private int lastRegistrySize = -1;
    private volatile long lastBuildMs;
    private volatile int lastBuildRecipes;

    public SyncService(Plugin plugin, Settings settings, Lang lang, Verified verified, Optional<SlimefunBridge> sf) {
        this.plugin = plugin;
        this.settings = settings;
        this.lang = lang;
        this.verified = verified;
        this.sf = sf == null ? Optional.empty() : sf;
        this.log = plugin.getLogger();
        this.scheduler = new Scheduler(plugin);
        this.serverProtocol = IdTables.serverProtocol();
        this.proxy = ProxyMode.detect();
        this.proxyBlocked = proxy != null && !IdTables.viaPresent() && settings.network().blockProxyWithoutBackendVia();
    }

    /** Extension point: adds a target (NeoForge JEI, REI, …) before {@link #start}. */
    public void addTarget(ClientTarget t) {
        targets.add(t);
    }

    public void start() {
        fabric = new FabricJeiTarget(settings, verified, log, proxyBlocked, serverProtocol);
        book = new RecipeBookTarget(settings.targets().recipeBook(), log);
        targets.add(0, book);
        targets.add(0, fabric);
        if (proxyBlocked) {
            log.warning("Proxy mode (" + proxy + ") without ViaVersion on this server: JEI payloads are OFF, because the real "
                    + "client version cannot be known. Install ViaVersion (and ViaBackwards) on this server, or set "
                    + "network.proxy-without-backend-via: allow if every client runs this server's version.");
        }
        try {
            netty = new NettyInstaller(this, serverProtocol);
            netty.install(uuid -> IdTables.viaPresent() ? ViaPlayers.protocol(uuid) : -1);
        } catch (Throwable t) {
            if (netty != null) netty.uninstall();
            netty = null;
            nettyProblem = Nms.describe(t);
            log.log(Level.WARNING, "Connection hook unavailable on this server build; nothing is sent to clients", t);
        }
        if (settings.searchIndex().enabled()) {
            search = new SearchIndexService(log, verified, settings.targets().allowUnverifiedProtocols(),
                    settings.searchIndex().guardTalisman() && sf.isPresent() ? sf.get()::disableTalismanEnchantments : null);
        } else {
            searchSummary = "search index: off (search-index.enabled is false)";
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) players.put(p.getUniqueId(), new PlayerState());
        int delay = settings.sources().slimefun().buildDelayTicks();
        if (sf.isPresent()) {
            SlimefunBridge b = sf.get();
            try {
                b.onResearchHint(plugin, uuid -> scheduler.globalLater(() -> markDirty(uuid), 120));
            } catch (RuntimeException | LinkageError ex) {
                log.warning("Research events unavailable (polling only): " + ex);
            }
            try {
                if (b.onRegistryFinalized(plugin, () -> scheduleBuild(delay, "Slimefun registry finalized"))) {
                    if (settings.debug()) log.info("Waiting for SlimefunItemRegistryFinalizedEvent");
                }
            } catch (RuntimeException | LinkageError ex) {
                log.fine("Registry event unavailable: " + ex);
            }
            int every = settings.sources().slimefun().registryCheckSeconds();
            if (every > 0) registryCheck = scheduler.globalTimer(this::checkRegistry, every * 20L, every * 20L);
        }
        // Tasks run from the first server tick on: after Slimefun's startup task. Without the registry event (or when the
        // plugin is enabled later) this builds once.
        fallbackBuild = scheduler.globalLater(() -> {
            if (current == null && !building && pendingBuild == null) build("startup");
        }, 100L + delay);
        poll = scheduler.globalTimer(this::poll, 60L, 40L);
        permissionPoll = scheduler.globalTimer(() -> {
            for (PlayerState st : players.values()) st.recheck = true;
        }, 600L, 600L);
    }

    public void stop() {
        for (Scheduler.Task t : new Scheduler.Task[]{pendingBuild, poll, registryCheck, permissionPoll, fallbackBuild}) {
            if (t != null) t.cancel();
        }
        HandlerList.unregisterAll(this);
        for (ClientTarget t : targets) {
            try {
                t.stop();
            } catch (RuntimeException ex) {
                log.warning(t.id() + ": stop failed: " + ex);
            }
        }
        if (netty != null) netty.uninstall();
        netty = null;
        current = null;
        players.clear();
    }

    // ------------------------------------------------------------------ building

    /** Debounced build after {@code delayTicks}. Main thread. */
    public void scheduleBuild(long delayTicks, String reason) {
        if (pendingBuild != null) return;
        pendingBuild = scheduler.globalLater(() -> {
            pendingBuild = null;
            build(reason);
        }, delayTicks);
    }

    private void checkRegistry() {
        if (sf.isEmpty()) return;
        int n = sf.get().registrySize();
        if (lastRegistrySize >= 0 && n != lastRegistrySize && current != null) scheduleBuild(40, "Slimefun registry changed");
        lastRegistrySize = n;
    }

    /** Starts a build now (main / global thread); the result is swapped in asynchronously. */
    public void build(String reason) {
        if (building) {
            rebuildAgain = true;
            return;
        }
        building = true;
        externalPending = false;
        long t0 = System.nanoTime();
        Generation g;
        try {
            RecipeSet set = new RecipeCollector(settings.sources(), lang, lang.placeholders(), sf, log).collect();
            IdTable nat = IdTables.nativeTable();
            Map<String, Integer> markers = Map.of();
            if (search != null) {
                SearchIndexService.Result r = search.update(set, new SearchIndexService.Texts(lang.plain("search.pack-description"),
                        lang.plain("search.pack-readme")));
                markers = r.liveMarkers();
                searchSummary = r.summary();
                log.info(searchSummary);
                if (r.packChanged()) notifyAdmins("notify.index-updated", Lang.arg("count", r.entries()));
            }
            LockView login = settings.sources().slimefun().lockUnresearched() && sf.isPresent()
                    ? sf.get().beforeProfile().snapshot(set.lockKeys()) : LockView.NONE;
            g = new Generation(generations.incrementAndGet(), set, nat, markers, login, lang.placeholders(), reason);
            for (ClientTarget t : targets) {
                try {
                    t.prepareMain(g);
                } catch (Throwable ex) {
                    log.log(Level.WARNING, t.id() + ": build failed", ex);
                }
            }
            lastRegistrySize = sf.map(SlimefunBridge::registrySize).orElse(-1);
            log.info("Collected " + set.recipes().size() + " recipes (" + reason + ") " + set.stats()
                    + (set.problems().isEmpty() ? "" : ", problems: " + set.problems().subList(0, Math.min(5, set.problems().size()))));
        } catch (Throwable ex) {
            building = false;
            log.log(Level.WARNING, "Could not collect recipes; nothing new is sent", ex);
            return;
        }
        Generation gen = g;
        scheduler.async(() -> {
            for (ClientTarget t : targets) {
                try {
                    t.prepareAsync(gen);
                } catch (Throwable ex) {
                    log.log(Level.WARNING, t.id() + ": encoding failed", ex);
                }
            }
            scheduler.global(() -> activate(gen, t0));
        });
    }

    private void activate(Generation g, long t0) {
        try {
            for (ClientTarget t : targets) {
                try {
                    t.activate(g);
                } catch (Throwable ex) {
                    log.log(Level.WARNING, t.id() + ": activation failed", ex);
                }
            }
            current = g;
            lastBuildMs = (System.nanoTime() - t0) / 1_000_000;
            lastBuildRecipes = g.set.recipes().size();
            log.info("Recipe data built (" + g.reason + ") in " + lastBuildMs + " ms: generation " + g.id);
            for (PlayerState st : players.values()) st.dirty = true;
        } finally {
            building = false;
        }
        if (rebuildAgain) {
            rebuildAgain = false;
            scheduleBuild(20, "queued rebuild");
        }
    }

    // ------------------------------------------------------------------ players

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        players.put(e.getPlayer().getUniqueId(), new PlayerState());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        players.remove(id);
        ClientInfo c = netty == null ? null : netty.client(id);
        if (c != null) {
            for (ClientTarget t : targets) {
                try {
                    t.quit(c);
                } catch (RuntimeException ignored) {
                    // nothing to clean up
                }
            }
            netty.forget(id);
        }
    }

    private void markDirty(UUID id) {
        PlayerState st = players.get(id);
        if (st != null) st.dirty = true;
    }

    /** Every 2 s on the global thread: schedules a refresh check for every online player on its own thread. */
    private void poll() {
        if (current == null || netty == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerState st = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
            ClientInfo c = netty.client(p.getUniqueId());
            if (c == null || st.scheduled) continue;
            st.scheduled = true;
            if (!scheduler.entity(p, () -> {
                st.scheduled = false;
                refreshPlayer(p, c, st, false);
            })) st.scheduled = false;
        }
    }

    /** Refresh of one player (player's thread). {@code force}: resend even when unchanged (cooldown floor 1 s). */
    public Refresh refreshPlayer(Player p, ClientInfo c, boolean force) {
        PlayerState st = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
        return refreshPlayer(p, c, st, force);
    }

    private Refresh refreshPlayer(Player p, ClientInfo c, PlayerState st, boolean force) {
        Generation g = current;
        if (g == null || !p.isOnline()) return Refresh.SKIPPED;
        long now = System.currentTimeMillis();
        try {
            boolean lockable = sf.isPresent() && settings.sources().slimefun().lockUnresearched();
            Optional<ProfileView> prof = lockable ? sf.get().profile(p) : Optional.empty();
            if (lockable && prof.isEmpty()) return Refresh.SKIPPED;      // loading: the login data already shows it locked
            int sig = prof.map(ProfileView::signature).orElse(0);
            boolean changed = st.dirty || sig != st.signature || st.generation != g.id;
            if (!force && !changed && !st.recheck) return Refresh.UNCHANGED;
            long cooldown = force ? 1000L : settings.payload().refreshCooldownSeconds() * 1000L;
            if (now - st.lastRefresh < cooldown) return Refresh.SKIPPED;     // stays pending until the cooldown ends
            c.syncAllowed = p.hasPermission("slimefuntojei.sync");
            Set<String> locked = prof.isPresent() ? lockedSet(prof.get().locks(p), g.lockKeys) : Set.of();
            st.recheck = false;
            if (!force && !changed && locked.equals(st.lastLocked)) return Refresh.UNCHANGED;
            LockView locks = LockView.of(locked);
            Refresh result = Refresh.UNCHANGED;
            boolean resent = false;
            for (ClientTarget t : targets) {
                if (t.skipReason(c) != null) continue;
                Refresh r = t.refresh(p, c, locks, force);
                if (r == Refresh.SENT) {
                    result = Refresh.SENT;
                    if (t == fabric) resent = true;
                } else if (r == Refresh.FAILED && result != Refresh.SENT) {
                    result = Refresh.FAILED;
                }
            }
            if (resent) for (ClientTarget t : targets) if (t != fabric) t.onRecipesResent(p, c);
            st.signature = sig;
            st.dirty = false;
            st.generation = g.id;
            st.lastLocked = locked;
            if (result == Refresh.SENT) {
                st.lastRefresh = now;
                if (settings.debug()) log.info("Refreshed " + p.getName() + " (" + c + ")");
            }
            return result;
        } catch (Throwable t) {
            warnOnce("refresh", "Refresh failed: " + t, t);
            st.dirty = false;
            return Refresh.FAILED;
        }
    }

    private static Set<String> lockedSet(LockView v, Set<String> keys) {
        Set<String> out = new java.util.HashSet<>();
        for (String k : keys) if (v.locked(k)) out.add(k);
        return Set.copyOf(out);
    }

    // ------------------------------------------------------------------ netty callbacks

    @Override
    public List<Object> configEnd(ClientInfo c) {
        List<Object> out = new ArrayList<>();
        for (ClientTarget t : targets) {
            try {
                out.addAll(t.configEnd(c));
            } catch (Throwable ex) {
                warnOnce("config-" + t.id(), t.id() + ": configuration packets skipped: " + ex, ex);
            }
        }
        return out;
    }

    @Override
    public void identified(ClientInfo c) {
        try {
            Player p = c.player();
            c.syncAllowed = p == null || p.hasPermission("slimefuntojei.sync");
        } catch (RuntimeException ex) {
            c.syncAllowed = true;
        }
        if (settings.debug()) {
            StringBuilder b = new StringBuilder("Client ").append(c).append(':');
            for (ClientTarget t : targets) {
                String why = t.skipReason(c);
                b.append(' ').append(t.id()).append('=').append(why == null ? "yes" : "no (" + why + ")");
            }
            log.info(b.toString());
        }
    }

    @Override
    public List<Object> beforeRecipes(ClientInfo c, boolean first) {
        return collect(c, first, true);
    }

    @Override
    public List<Object> afterRecipes(ClientInfo c, boolean first) {
        return collect(c, first, false);
    }

    private List<Object> collect(ClientInfo c, boolean first, boolean before) {
        List<Object> out = new ArrayList<>();
        for (ClientTarget t : targets) {
            try {
                if (t.skipReason(c) != null) continue;
                out.addAll(before ? t.beforeRecipes(c, first) : t.afterRecipes(c, first));
            } catch (Throwable ex) {
                warnOnce("tap-" + t.id(), t.id() + ": recipe packets skipped: " + ex, ex);
            }
        }
        return out;
    }

    @Override
    public void externalRecipeUpdate() {
        if (externalPending) return;
        externalPending = true;
        try {
            scheduler.global(() -> scheduleBuild(100L, "server recipes reloaded"));
        } catch (RuntimeException ignored) {
            // plugin disabled
        }
    }

    @Override
    public void bookReset(ClientInfo c) {
        for (ClientTarget t : targets) {
            try {
                t.onBookReset(c);
            } catch (Throwable ex) {
                warnOnce("reset-" + t.id(), t.id() + ": book reset not handled: " + ex, ex);
            }
        }
        UUID id = c.uuid();
        if (id != null) markDirty(id);
    }

    @Override
    public Object placeRecipe(ClientInfo c, int containerId, int displayId) {
        for (ClientTarget t : targets) {
            Object o = t.placeRecipe(c, containerId, displayId);
            if (o != null) return o;
        }
        return null;
    }

    @Override
    public void warnOnce(String key, String message, Throwable t) {
        if (!warned.add(key)) return;
        if (t != null && settings.debug()) log.log(Level.WARNING, message, t);
        else log.warning(message);
    }

    private void notifyAdmins(String key, net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... args) {
        for (Player p : Bukkit.getOnlinePlayers()) if (p.hasPermission("slimefuntojei.notify")) lang.send(p, key, args);
        lang.send(Bukkit.getConsoleSender(), key, args);
    }

    // ------------------------------------------------------------------ views for the command

    public Generation current() {
        return current;
    }

    public List<ClientTarget> targets() {
        return List.copyOf(targets);
    }

    public ClientTarget target(String id) {
        for (ClientTarget t : targets) if (t.id().equalsIgnoreCase(id)) return t;
        return null;
    }

    public ClientInfo client(UUID id) {
        return netty == null ? null : netty.client(id);
    }

    public boolean hooked() {
        return netty != null;
    }

    public String hookProblem() {
        return nettyProblem;
    }

    public String searchSummary() {
        return searchSummary;
    }

    public int serverProtocol() {
        return serverProtocol;
    }

    public String proxy() {
        return proxy;
    }

    public boolean proxyBlocked() {
        return proxyBlocked;
    }

    public boolean building() {
        return building;
    }

    public long lastBuildMs() {
        return lastBuildMs;
    }

    public int lastBuildRecipes() {
        return lastBuildRecipes;
    }

    public Optional<SlimefunBridge> slimefun() {
        return sf;
    }

    /** Lock view of {@code p} now (main thread): the profile's, or the "before profile" view while it loads. */
    public LockView locksOf(Player p) {
        Generation g = current;
        if (g == null) return LockView.NONE;
        if (sf.isEmpty() || !settings.sources().slimefun().lockUnresearched()) return LockView.NONE;
        Optional<ProfileView> prof = sf.get().profile(p);
        return prof.isPresent() ? prof.get().locks(p).snapshot(g.lockKeys) : g.login;
    }

    /** Research signature of {@code p} (null while the profile loads or without Slimefun). */
    public Integer signatureOf(Player p) {
        if (sf.isEmpty()) return null;
        return sf.get().profile(p).map(ProfileView::signature).orElse(null);
    }
}
