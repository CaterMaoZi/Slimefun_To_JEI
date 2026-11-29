// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.config.Lang;
import io.github.slimefuntojei.config.Msg;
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
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 *   <li>per player (every 2 s, on research hints, permission re-checks, book resets, respawn and when the client
 *   registers its JEI channels): snapshot the lock view and let each applicable target refresh (it sends only when the
 *   bytes / entries differ), with a per-player cooldown. A target that could not deliver yet because the viewer had
 *   not announced its channels ({@link Refresh#PENDING}) is retried for {@value #PENDING_RETRY_MS} ms and again when
 *   the channels arrive.</li>
 * </ol>
 * After {@link #stop} nothing of this instance runs again: a build still encoding is dropped, and no timer, listener or
 * queued rebuild comes back.
 * Also the {@link TapCallbacks} of the Netty handlers: login packets around the first recipe update, later recipe
 * updates, recipe-book resets and clicks on display-only entries.
 */
public final class SyncService implements TapCallbacks, Listener {

    /** How long a {@link Refresh#PENDING} target is retried on every poll. */
    static final long PENDING_RETRY_MS = 30_000L;
    /** A queued refresh check that has not run after this long is considered lost and queued again. */
    static final long STALE_SCHEDULE_MS = 10_000L;
    /** Polls (2 s each) per permission re-check round: each player is re-checked once per round, in its own poll. */
    static final int RECHECK_BUCKETS = 15;
    /** Ticks between a JEI channel registration and the refresh it triggers (all channels arrive in one packet). */
    static final long CHANNEL_DELAY_TICKS = 5L;
    /** Upper bound of remembered {@code slimefuntojei.sync} results (used at the next login, before the first refresh). */
    static final int MAX_REMEMBERED_PERMISSIONS = 10_000;

    private final Plugin plugin;
    private final Settings settings;
    private final Lang lang;
    private final Verified verified;
    private final Optional<SlimefunBridge> sf;
    private final Logger log;
    private final Scheduler scheduler;
    private final List<ClientTarget> targets = new CopyOnWriteArrayList<>();
    private final Map<UUID, PlayerState> players = new ConcurrentHashMap<>();
    /** Last {@code slimefuntojei.sync} result per player, written on the player's thread, read by Netty at login. */
    private final Map<UUID, Boolean> syncPermission = new ConcurrentHashMap<>();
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
    private volatile Msg searchStatus = io.github.slimefuntojei.target.Notes.NOT_BUILT;
    private volatile Generation current;
    private volatile boolean building, rebuildAgain;
    private volatile boolean externalPending;
    private volatile boolean stopped;
    private Scheduler.Task pendingBuild, poll, registryCheck, fallbackBuild;
    private long polls;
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
            searchStatus = io.github.slimefuntojei.target.Notes.configOff("search-index.enabled");
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) players.put(p.getUniqueId(), new PlayerState());
        int delay = settings.sources().slimefun().buildDelayTicks();
        if (sf.isPresent()) {
            SlimefunBridge b = sf.get();
            try {
                b.onResearchHint(plugin, uuid -> {
                    if (!stopped) scheduler.globalLater(() -> markDirty(uuid), 120);
                });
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
    }

    /**
     * Stops this instance for good (plugin disable, {@code /slimefuntojei reload}). Recipe-book entries the targets
     * added are removed from the players who stay online, so a reload does not leave stale or duplicate entries
     * behind (the next instance starts with empty per-connection state and adds everything again).
     */
    public void stop() {
        stopped = true;
        for (Scheduler.Task t : new Scheduler.Task[]{pendingBuild, poll, registryCheck, fallbackBuild}) {
            if (t != null) t.cancel();
        }
        pendingBuild = null;
        HandlerList.unregisterAll(this);
        detachAll();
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

    /** Removes what the targets added to the clients of the players who stay online (not while the server stops). */
    private void detachAll() {
        if (netty == null || serverStopping()) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            ClientInfo c = netty.client(p.getUniqueId());
            if (c == null) continue;
            for (ClientTarget t : targets) {
                try {
                    t.detach(p, c);
                } catch (RuntimeException ex) {
                    log.fine(t.id() + ": entries of " + p.getName() + " not removed: " + ex);
                }
            }
        }
    }

    private static boolean serverStopping() {
        try {
            return Bukkit.isStopping();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** True once {@link #stop} ran. */
    public boolean stopped() {
        return stopped;
    }

    // ------------------------------------------------------------------ building

    /** Debounced build after {@code delayTicks}. Main thread. */
    public void scheduleBuild(long delayTicks, String reason) {
        if (stopped || pendingBuild != null) return;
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
        if (stopped) return;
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
            List<String> enchantments = List.of();
            if (search != null) {
                SearchIndexService.Result r = search.update(set, new SearchIndexService.Texts(lang.plain("search.pack-description"),
                        lang.plain("search.pack-readme")));
                markers = r.liveMarkers();
                enchantments = r.enchantmentOrder();
                searchStatus = r.status();
                log.info(r.summary());
                if (r.packChanged()) notifyAdmins("notify.index-updated", Lang.arg("count", r.entries()));
            }
            LockView login = settings.sources().slimefun().lockUnresearched() && sf.isPresent()
                    ? sf.get().beforeProfile().snapshot(set.lockKeys()) : LockView.NONE;
            g = new Generation(generations.incrementAndGet(), set, nat, markers, enchantments, login, lang.placeholders(), reason);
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
                if (stopped) break;
                try {
                    t.prepareAsync(gen);
                } catch (Throwable ex) {
                    log.log(Level.WARNING, t.id() + ": encoding failed", ex);
                }
            }
            if (stopped) {
                building = false;
                return;
            }
            try {
                scheduler.global(() -> activate(gen, t0));
            } catch (RuntimeException | LinkageError ex) {
                building = false;                         // plugin disabled meanwhile
            }
        });
    }

    private void activate(Generation g, long t0) {
        if (stopped) {                                    // reload / disable while encoding: drop this build
            building = false;
            rebuildAgain = false;
            return;
        }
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
        if (rebuildAgain && !stopped) {
            rebuildAgain = false;
            scheduleBuild(20, "queued rebuild");
        }
    }

    // ------------------------------------------------------------------ players

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
        ClientInfo c = netty == null ? null : netty.client(p.getUniqueId());
        if (c != null) c.syncAllowed = syncAllowed(p);
    }

    /** Respawned: entity tasks queued while the player was dead were retired; check again. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        PlayerState st = players.get(e.getPlayer().getUniqueId());
        if (st == null) return;
        st.dirty = true;
        st.scheduled = false;
    }

    /**
     * The client announced a JEI play channel. Fabric (and NeoForge clients that register in play) do so a moment
     * after login, possibly after the first refresh already found the Slimefun profile and had to keep the real view
     * ({@link Refresh#PENDING}): refresh now, on the player's thread, a few ticks later (one refresh per packet).
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegisterChannel(PlayerRegisterChannelEvent e) {
        String ch = e.getChannel();
        if (stopped || ch == null || !ch.toLowerCase(Locale.ROOT).startsWith("jei:")) return;
        Player p = e.getPlayer();
        PlayerState st = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
        st.dirty = true;
        if (st.channelScheduled || current == null || netty == null) return;
        ClientInfo c = netty.client(p.getUniqueId());
        if (c == null) return;
        st.channelScheduled = true;
        boolean queued;
        try {
            queued = scheduler.entityLater(p, () -> {
                st.channelScheduled = false;
                refreshPlayer(p, c, st, false, true);
            }, () -> st.channelScheduled = false, CHANNEL_DELAY_TICKS);
        } catch (RuntimeException ex) {
            queued = false;
        }
        if (!queued) st.channelScheduled = false;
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

    /**
     * Every 2 s on the global thread: schedules a refresh check for every online player on its own thread, and flags
     * one bucket of players (by UUID) for the permission re-check, so every player is re-checked every 30 s without
     * re-checking everyone in the same tick.
     */
    private void poll() {
        if (stopped || current == null || netty == null) return;
        long now = System.currentTimeMillis();
        int bucket = (int) (polls++ % RECHECK_BUCKETS);
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerState st = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
            if (recheckBucket(p.getUniqueId()) == bucket) st.recheck = true;
            ClientInfo c = netty.client(p.getUniqueId());
            if (c == null) continue;
            queueCheck(st, now, p.isDead(), (task, retired) -> scheduler.entity(p, task, retired),
                    () -> refreshPlayer(p, c, st, false, false));
        }
    }

    /** Runs a task on a player's thread: true when queued; {@code retired} runs instead when the task is dropped. */
    @FunctionalInterface
    interface EntityRunner {
        boolean run(Runnable task, Runnable retired);
    }

    /**
     * Queues one refresh check for a player, unless one is queued already (and not lost: queued less than
     * {@link #STALE_SCHEDULE_MS} ago) or the player is dead (Paper retires the entity tasks of a dead player; the check
     * comes after respawn). The flag is cleared when the task runs, is retired or cannot be queued, so a death never
     * stops the checks for the rest of the session.
     */
    static boolean queueCheck(PlayerState st, long now, boolean dead, EntityRunner runner, Runnable check) {
        if (st.scheduled && now - st.scheduledAt < STALE_SCHEDULE_MS) return false;
        if (dead) return false;
        st.scheduled = true;
        st.scheduledAt = now;
        boolean queued;
        try {
            queued = runner.run(() -> {
                st.scheduled = false;
                check.run();
            }, () -> st.scheduled = false);
        } catch (RuntimeException ex) {
            queued = false;
        }
        if (!queued) st.scheduled = false;
        return queued;
    }

    /**
     * A target still holds data the client could not take ({@code pendingSince} ≠ 0): retried on every poll for
     * {@link #PENDING_RETRY_MS}, and whenever the client registers its channels ({@code channels}).
     */
    static boolean retryPending(long pendingSince, long now, boolean channels) {
        return pendingSince != 0 && (channels || now - pendingSince < PENDING_RETRY_MS);
    }

    /** The refresh the channel registration triggers for pending data does not wait for the cooldown. */
    static boolean bypassCooldown(long pendingSince, boolean channels) {
        return channels && pendingSince != 0;
    }

    /** {@code pendingSince} after a refresh in which some target returned PENDING ({@code waiting}) or none did. */
    static long nextPendingSince(long before, boolean waiting, long now) {
        if (!waiting) return 0;
        return before == 0 ? now : before;
    }

    /** Permission re-check bucket of a player (0 … {@link #RECHECK_BUCKETS} - 1). */
    static int recheckBucket(UUID id) {
        return Math.floorMod(id.hashCode(), RECHECK_BUCKETS);
    }

    /** Refresh of one player (player's thread). {@code force}: resend even when unchanged (cooldown floor 1 s). */
    public Refresh refreshPlayer(Player p, ClientInfo c, boolean force) {
        PlayerState st = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerState());
        return refreshPlayer(p, c, st, force, false);
    }

    /**
     * {@code channels}: triggered by the client's JEI channel registration. Data a target is still holding for exactly
     * that moment is sent without waiting for the cooldown (no viewer was restarted for it yet).
     */
    private Refresh refreshPlayer(Player p, ClientInfo c, PlayerState st, boolean force, boolean channels) {
        Generation g = current;
        if (stopped || g == null || !p.isOnline()) return Refresh.SKIPPED;
        long now = System.currentTimeMillis();
        try {
            boolean lockable = sf.isPresent() && settings.sources().slimefun().lockUnresearched();
            Optional<ProfileView> prof = lockable ? sf.get().profile(p) : Optional.empty();
            if (lockable && prof.isEmpty()) return Refresh.SKIPPED;      // loading: the login data already shows it locked
            int sig = prof.map(ProfileView::signature).orElse(0);
            boolean retry = retryPending(st.pendingSince, now, channels);
            boolean changed = st.dirty || sig != st.signature || st.generation != g.id || retry;
            if (!force && !changed && !st.recheck) return Refresh.UNCHANGED;
            long cooldown = force ? 1000L : settings.payload().refreshCooldownSeconds() * 1000L;
            boolean bypass = bypassCooldown(st.pendingSince, channels);
            if (!bypass && now - st.lastRefresh < cooldown) return Refresh.SKIPPED;   // stays dirty until the cooldown ends
            c.syncAllowed = syncAllowed(p);
            Set<String> locked = prof.isPresent() ? lockedSet(prof.get().locks(p), g.lockKeys) : Set.of();
            st.recheck = false;
            if (!force && !changed && locked.equals(st.lastLocked)) return Refresh.UNCHANGED;
            LockView locks = LockView.of(locked);
            Refresh result = Refresh.UNCHANGED;
            boolean waiting = false;
            // 1. Fabric JEI first: its refresh restarts the client's recipe viewers with a recipe update ...
            if (fabric.skipReason(c) == null) {
                Refresh r = fabric.refresh(p, c, locks, force);
                result = merge(result, r);
                waiting = r == Refresh.PENDING;
                if (r == Refresh.SENT) {
                    // 2. ... which REI answers by resending the full recipe book. That happens now, before the recipe-book
                    // targets refresh, so they add their entries again in this refresh (not one cooldown later).
                    boolean reset = false;
                    for (ClientTarget t : targets) {
                        if (t == fabric || t.skipReason(c) != null) continue;
                        try {
                            reset |= t.onRecipesResent(p, c);
                        } catch (RuntimeException ex) {
                            warnOnce("resent-" + t.id(), t.id() + ": recipe update follow-up failed: " + ex, ex);
                        }
                    }
                    if (reset) for (ClientTarget t : targets) t.onBookReset(c);
                }
            }
            // 3. every other target
            for (ClientTarget t : targets) {
                if (t == fabric || t.skipReason(c) != null) continue;
                Refresh r = t.refresh(p, c, locks, force);
                result = merge(result, r);
                waiting |= r == Refresh.PENDING;
            }
            st.signature = sig;
            st.dirty = false;
            st.generation = g.id;
            st.lastLocked = locked;
            st.pendingSince = nextPendingSince(st.pendingSince, waiting, now);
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

    /** Overall result of one refresh: SENT over FAILED over PENDING over STORED over the rest. */
    static Refresh merge(Refresh a, Refresh b) {
        return rank(b) > rank(a) ? b : a;
    }

    private static int rank(Refresh r) {
        return switch (r) {
            case SENT -> 5;
            case FAILED -> 4;
            case PENDING -> 3;
            case STORED -> 2;
            case UNCHANGED -> 1;
            case SKIPPED -> 0;
        };
    }

    /** {@code slimefuntojei.sync} of {@code p} (player's / main thread), remembered for the Netty check at the next login. */
    private boolean syncAllowed(Player p) {
        boolean allowed = p.hasPermission("slimefuntojei.sync");
        if (syncPermission.size() >= MAX_REMEMBERED_PERMISSIONS && !syncPermission.containsKey(p.getUniqueId())) syncPermission.clear();
        syncPermission.put(p.getUniqueId(), allowed);
        return allowed;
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

    /**
     * Netty thread, first recipe update of a connection: no Bukkit API here (permissions are not thread-safe and may
     * still be set up). The player's {@code slimefuntojei.sync} from the previous session decides the login data;
     * unknown = allowed. The join event and every refresh (player's thread) set the real value.
     */
    @Override
    public void identified(ClientInfo c) {
        UUID id = c.uuid();
        Boolean known = id == null ? null : syncPermission.get(id);
        c.syncAllowed = known == null || known;
        if (settings.debug()) {
            StringBuilder b = new StringBuilder("Client ").append(c).append(':');
            for (ClientTarget t : targets) {
                Msg why = t.skipReason(c);
                b.append(' ').append(t.id()).append('=').append(why == null ? "yes" : "no (" + lang.render(why) + ")");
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
        if (stopped || externalPending) return;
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

    /** Oldest client protocol that can show a ghost recipe for one of our entries (1.21.2, recipe displays). */
    static final int GHOST_PROTOCOL = 768;

    @Override
    public Object placeRecipe(ClientInfo c, int containerId, int displayId) {
        // Clients older than 1.21.2 (ViaBackwards): the click is mapped back to our display id, but ViaBackwards drops
        // every ghost-recipe packet for them (a 1.21.2 recipe display has no legacy recipe id), so nothing is sent.
        // The click is still swallowed: the server knows no such recipe.
        if (c.protocol() > 0 && c.protocol() < GHOST_PROTOCOL) return null;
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

    /** The search-index line of {@code /slimefuntojei status}. */
    public Msg searchStatus() {
        return searchStatus;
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
