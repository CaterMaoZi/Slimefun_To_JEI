// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.ids.IdTables;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.net.Loader;
import io.github.slimefuntojei.net.NettyInstaller;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.platform.Packets;
import io.github.slimefuntojei.platform.Scheduler;
import io.github.slimefuntojei.platform.ServerShape;
import io.github.slimefuntojei.sync.Generation;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Notes;
import io.github.slimefuntojei.target.Refresh;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRecipeDiscoverEvent;
import org.bukkit.event.player.PlayerRegisterChannelEvent;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * REI (Roughly Enough Items) on every loader it exists for (docs/DESIGN.md §4.8.5, research {@code rei.md} §8). REI never
 * reads JEI's recipe payloads; it shows the vanilla recipe book (REI 17+, MC 1.21.2+, Fabric and NeoForge) or the full
 * recipe list that ViaBackwards rebuilds from the book for older clients (REI 12–16 on Fabric, Forge and NeoForge,
 * MC 1.20–1.21.1). The recipe-book target already sends the Slimefun entries; this target adds what REI needs on top:
 * <ol>
 *   <li><b>display sync switch</b>: an empty {@code roughlyenoughitems:sync_displays} immediately before every vanilla
 *   recipe update, for Fabric / NeoForge clients of verified protocols ≥ 768 ({@link ReiCompat}). REI 18.0.815,
 *   21.11.816 and 26.x otherwise load the client's own recipes after joining and then reload, which drops every
 *   recipe-book display (our entries and the unlocked vanilla recipes) a few seconds after join.</li>
 *   <li><b>vanilla copies</b> ({@code targets.recipe-book.vanilla-copies}): display-only copies of the server recipes the
 *   player has not discovered, so REI (and JEI / REI behind ViaBackwards) list every recipe, as they did with the local
 *   fallback. Removed when the player discovers the real recipe ({@link PlayerRecipeDiscoverEvent}); a 30 s check catches
 *   un-discovery.</li>
 *   <li><b>search copies</b> ({@code targets.rei.search-copies}): recipes whose result is the search marker book, so
 *   "show recipes" works on a book found by the item's name.</li>
 *   <li>after another target restarted the client's viewer with a recipe update (Fabric JEI refresh), REI has dropped
 *   every recipe-book display: the player's vanilla book is sent again, which resets the book entries of every target;
 *   the sync service does this before the recipe-book targets refresh, so they add their entries in the same refresh.</li>
 * </ol>
 * No {@code roughlyenoughitems:*} channel is ever registered (REI would then ignore the recipe book); REI's "+" uses the
 * vanilla place-recipe packet: real recipes are filled by the server, our entries answered with a ghost recipe.
 * Entry ids are {@link #BASE_ID} + index; changed entries are removed before they are added again (REI keeps duplicates).
 */
public final class ReiTarget implements ClientTarget, Listener {

    public static final String ID = "rei";
    /** Display ids of this target's entries (the recipe-book target uses 1 000 000 + n). */
    public static final int BASE_ID = NettyInstaller.DISPLAY_ID_BASE + 500_000;
    static final String STATE = "rei";
    /** Ticks between the checks for recipes a player lost (no event exists for that). */
    private static final long CHECK_TICKS = 600L;

    /** Per-connection bookkeeping. Written on the player's thread (under the lock), read by Netty. */
    private static final class State {
        final AtomicInteger resets = new AtomicInteger();
        int handledResets = -1;
        int generation = -1;
        byte[] sent = new byte[0];
        /** {@code Copy.print} of every index when it was sent (compared after a rebuild). */
        Object[] prints = new Object[0];
        volatile Object[] ghosts = new Object[0];
        volatile boolean scheduled;
        volatile String last = "nothing sent";
        /** Display-sync packets written to this connection. */
        final AtomicInteger syncs = new AtomicInteger();
        /** Copies the client holds after the last successful send (-1 = unknown after a failed send). */
        volatile int heldVanilla;
        volatile int heldSearch;
    }

    /** What one client gets from this target right now. */
    record Decision(boolean displaySync, boolean vanilla, boolean search, String why) {
    }

    private final Plugin plugin;
    private final Settings settings;
    private final Settings.Rei cfg;
    private final Settings.RecipeBook book;
    private final Logger log;
    private final boolean proxyBlocked;
    private final int serverProtocol;
    private final Function<Player, LockView> locks;
    private final Function<UUID, ClientInfo> clients;
    private final Set<Integer> verified;
    private final ReiNms nms;
    private final ReiStacks stacks;
    private final String unavailable;
    private final Scheduler scheduler;
    private final Map<Integer, Optional<String>> markerProblems = new ConcurrentHashMap<>();
    /** The entries of one build, swapped in as a whole (a refresh never pairs a list with another build's id). */
    private record Active(ReiBook.Prepared prepared, int generation, boolean markersLive) {
        static final Active NONE = new Active(ReiBook.Prepared.EMPTY, -1, false);
    }

    private volatile Active active = Active.NONE;
    private Active pending;
    private volatile Msg status = Notes.NOT_BUILT;
    private Scheduler.Task check;
    private boolean listening;
    private volatile boolean stopped;

    /**
     * {@code locks}: the player's current lock view (main thread; {@code SyncService::locksOf}); {@code clients}: the
     * connection of a player ({@code SyncService::client}); {@code proxyBlocked}: proxy mode without ViaVersion on this
     * server and {@code network.proxy-without-backend-via: block} (no byte payloads then).
     */
    public ReiTarget(Plugin plugin, Settings settings, Logger log, boolean proxyBlocked, int serverProtocol,
                     Function<Player, LockView> locks, Function<UUID, ClientInfo> clients) {
        this(plugin, settings, log, proxyBlocked, serverProtocol, locks, clients, ReiCompat.load());
    }

    ReiTarget(Plugin plugin, Settings settings, Logger log, boolean proxyBlocked, int serverProtocol,
              Function<Player, LockView> locks, Function<UUID, ClientInfo> clients, Set<Integer> verified) {
        this.plugin = plugin;
        this.settings = settings;
        this.cfg = settings.targets().rei();
        this.book = settings.targets().recipeBook();
        this.log = log;
        this.proxyBlocked = proxyBlocked;
        this.serverProtocol = serverProtocol;
        this.locks = locks;
        this.clients = clients;
        this.verified = Set.copyOf(verified);
        this.scheduler = plugin == null ? null : new Scheduler(plugin);
        ReiNms n = null;
        ReiStacks s = null;
        String why = null;
        if (book.enabled()) {
            try {
                n = new ReiNms();
                if (copiesConfigured()) s = new BukkitStacks();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                why = Nms.describe(ex);
                n = null;
            }
        }
        nms = n;
        stacks = s;
        unavailable = why;
    }

    private boolean copiesConfigured() {
        return book.vanillaCopies() != Settings.VanillaCopies.OFF || cfg.searchCopies();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return book.enabled() && nms != null && (cfg.disableLocalFallback() || copiesConfigured());
    }

    @Override
    public Msg status() {
        if (!book.enabled()) return Msg.of("detail.rei-book-off");
        if (nms == null) return Notes.needsServer(unavailable);
        if (!cfg.disableLocalFallback() && !copiesConfigured()) return Msg.of("detail.rei-all-off");
        return status;
    }

    // ------------------------------------------------------------------ client selection (pure rules)

    /** Loaders REI 17+ exists for (Fabric, Quilt via Fabric, NeoForge). */
    static boolean reiLoader(Loader l) {
        return l == Loader.FABRIC || l == Loader.NEOFORGE;
    }

    /** The empty display sync goes to Fabric / NeoForge clients of an allowed protocol ≥ 768. */
    static boolean displaySyncFor(Loader l, int protocol, Set<Integer> verified, boolean allowUnverified) {
        if (!reiLoader(l) || protocol < ReiPackets.FIRST_BOOK_PROTOCOL) return false;
        return allowUnverified || verified.contains(protocol);
    }

    /** {@code vanilla-copies}: legacy = clients older than 1.21.2 (ViaBackwards), auto = legacy + REI, all = everyone. */
    static boolean vanillaCopiesFor(Settings.VanillaCopies mode, int protocol, boolean rei) {
        boolean legacy = protocol > 0 && protocol < ReiPackets.FIRST_BOOK_PROTOCOL;
        return switch (mode) {
            case OFF -> false;
            case LEGACY -> legacy;
            case AUTO -> legacy || rei;
            case ALL -> true;
        };
    }

    /**
     * Search copies: REI clients (1.21.2+), and 1.21–1.21.1 clients behind ViaBackwards (their JEI / REI read the
     * rebuilt recipe list; data-driven enchantments exist from 1.21 on), when the markers keep their ids on the way to
     * the client ({@code orderProblem} null).
     */
    static boolean searchCopiesFor(boolean enabled, boolean markersLive, int protocol, boolean rei, String orderProblem) {
        if (!enabled || !markersLive || orderProblem != null) return false;
        if (protocol >= ReiPackets.FIRST_BOOK_PROTOCOL) return rei;
        return protocol == ReiPackets.FIRST_BOOK_PROTOCOL - 1;
    }

    private boolean displaySyncFor(ClientInfo c) {
        return cfg.disableLocalFallback() && !proxyBlocked
                && displaySyncFor(c.loader(), c.protocol(), verified, settings.targets().allowUnverifiedProtocols());
    }

    /** Whether this client could get copies at all (REI is detected later, from the channels it announces). */
    private boolean copiesPossible(ClientInfo c) {
        if (!copiesConfigured()) return false;
        boolean plain = c.loader() == Loader.VANILLA || c.loader() == Loader.UNKNOWN;
        if (plain && !book.vanillaClients()) return false;
        if (book.vanillaCopies() == Settings.VanillaCopies.ALL) return true;
        boolean legacy = c.protocol() > 0 && c.protocol() < ReiPackets.FIRST_BOOK_PROTOCOL;
        if (legacy) return book.vanillaCopies() != Settings.VanillaCopies.OFF || cfg.searchCopies();
        return reiLoader(c.loader()) && (book.vanillaCopies() == Settings.VanillaCopies.AUTO || cfg.searchCopies());
    }

    @Override
    public Msg skipReason(ClientInfo c) {
        if (!enabled()) return Notes.TARGET_OFF;
        if (!c.syncAllowed) return Notes.NO_PERMISSION;
        if (c.bedrock() && book.skipBedrock()) return Notes.BEDROCK;
        if (displaySyncFor(c) || copiesPossible(c)) return null;
        if (reiLoader(c.loader()) && c.protocol() >= ReiPackets.FIRST_BOOK_PROTOCOL && !verified.contains(c.protocol())
                && !settings.targets().allowUnverifiedProtocols()) {
            return Msg.of("reason.rei-not-verified", "protocol", c.protocol());
        }
        return Msg.of("reason.rei-impossible", "loader", Msg.of(c.loader().langKey()), "protocol", c.protocol());
    }

    /**
     * What this client got: whether the display sync goes to it (and how often it was written), the vanilla and search
     * copies it holds now, and whether it announced REI. The protocol list and the build totals are in {@link #status}.
     */
    @Override
    public Msg playerStatus(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        Boolean rei = null;
        Player p = c.player();
        if (p != null) {
            try {
                rei = ReiPackets.announcesRei(p.getListeningPluginChannels());
            } catch (RuntimeException ex) {
                rei = null;
            }
        }
        String order = active.markersLive() && cfg.searchCopies() ? markerProblem(c.protocol()) : null;
        return playerText(displaySyncFor(c), st == null ? 0 : st.syncs.get(), st == null ? 0 : st.heldVanilla,
                st == null ? 0 : st.heldSearch, rei, order);
    }

    /**
     * The player line: display sync for this client (and how often it was written), the copies it holds (-1 =
     * unknown), whether it announced REI (null = unknown) and why it gets no search copies ({@code markerProblem}).
     */
    static Msg playerText(boolean displaySync, int syncs, int vanilla, int search, Boolean reiAnnounced, String markerProblem) {
        List<Msg> parts = new ArrayList<>(4);
        if (!displaySync) parts.add(Msg.of("detail.rei-player-no-sync"));
        else parts.add(syncs > 0 ? Msg.of("detail.rei-player-sync", "count", syncs) : Msg.of("detail.rei-player-sync-none"));
        if (vanilla < 0 || search < 0) parts.add(Msg.of("detail.rei-player-copies-unknown"));
        else parts.add(Msg.of("detail.rei-player-copies", "vanilla", vanilla, "search", search));
        if (reiAnnounced != null) parts.add(Msg.of(reiAnnounced ? "detail.rei-announced" : "detail.rei-not-announced"));
        if (markerProblem != null) parts.add(Msg.of("detail.rei-marker-problem", "reason", Msg.raw(markerProblem)));
        return Msg.join(parts);
    }

    private Decision decide(Player p, ClientInfo c) {
        boolean rei = false;
        try {
            rei = ReiPackets.announcesRei(p.getListeningPluginChannels());
        } catch (RuntimeException ignored) {
            // unknown: no REI
        }
        int proto = c.protocol();
        boolean vanilla = copiesPossible(c) && vanillaCopiesFor(book.vanillaCopies(), proto, rei);
        boolean live = active.markersLive();
        String order = live && cfg.searchCopies() ? markerProblem(proto) : null;
        boolean search = copiesPossible(c) && searchCopiesFor(cfg.searchCopies(), live, proto, rei, order);
        String why = "REI " + (rei ? "announced" : "not announced") + (order != null ? ", markers: " + order : "");
        return new Decision(displaySyncFor(c), vanilla, search, why);
    }

    private String markerProblem(int protocol) {
        return markerProblems.computeIfAbsent(protocol, k -> {
            try {
                return Optional.ofNullable(IdTables.markerOrderProblem(serverProtocol, k));
            } catch (RuntimeException | LinkageError ex) {
                return Optional.of(ex.toString());
            }
        }).orElse(null);
    }

    // ------------------------------------------------------------------ build

    @Override
    public void prepareMain(Generation g) throws Exception {
        if (!enabled()) return;
        ReiBook.Prepared p = ReiBook.Prepared.EMPTY;
        if (stacks != null) {
            p = ReiBook.prepare(g.set.recipes(), g.markers, g.placeholders, nms, stacks,
                    book.vanillaCopies() != Settings.VanillaCopies.OFF, cfg.searchCopies(), BASE_ID);
        }
        synchronized (this) {
            pending = new Active(p, g.id, !g.markers.isEmpty());
        }
        String line = String.format(Locale.ROOT, "rei: %d vanilla copies, %d search copies%s", p.vanilla(), p.search(),
                p.skipped() > 0 ? ", " + p.skipped() + " skipped " + p.problems().subList(0, Math.min(3, p.problems().size())) : "");
        g.line(line);
        log.info(line);
    }

    @Override
    public void activate(Generation g) {
        synchronized (this) {
            if (pending != null && pending.generation() == g.id) {
                markerProblems.clear();
                active = pending;
            }
            pending = null;
        }
        if (!enabled()) return;
        startListening();
        List<Msg> parts = new ArrayList<>();
        if (cfg.disableLocalFallback()) {
            parts.add(proxyBlocked ? Msg.of("detail.rei-sync-proxy")
                    : settings.targets().allowUnverifiedProtocols() ? Msg.of("detail.rei-sync-unverified")
                    : verified.isEmpty() ? Msg.of("detail.rei-sync-none")
                    : Msg.of("detail.rei-sync", "protocols", List.copyOf(new TreeSet<>(verified))));
        }
        Active a = active;
        String mode = book.vanillaCopies().name().toLowerCase(Locale.ROOT);
        parts.add(Msg.of("detail.rei-vanilla", "mode", Msg.of("detail.copies-mode-" + mode), "count", a.prepared().vanilla()));
        parts.add(!cfg.searchCopies() ? Msg.of("detail.rei-search-off")
                : a.markersLive() ? Msg.of("detail.rei-search", "count", a.prepared().search())
                : Msg.of("detail.rei-search-no-markers"));
        String conflict = serverChannelProblem();
        if (conflict != null) {
            parts.add(Msg.of("detail.rei-conflict", "reason", Msg.raw(conflict)));
            log.warning("REI: " + conflict + ". Remove that plugin's REI channels for REI to show the recipe-book entries.");
        }
        status = Msg.join(parts);
    }

    private static String serverChannelProblem() {
        try {
            return ReiPackets.serverChannelProblem(Bukkit.getMessenger().getIncomingChannels());
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ netty

    @Override
    public List<Object> beforeRecipes(ClientInfo c, boolean first) {
        if (skipReason(c) != null || !displaySyncFor(c)) return List.of();
        try {
            List<Object> out = List.of(ServerShape.get().customPayload(ReiPackets.SYNC_DISPLAYS, ReiPackets.emptyDisplaySync()));
            c.state(STATE, State::new).syncs.incrementAndGet();
            return out;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return List.of();
        }
    }

    @Override
    public void onBookReset(ClientInfo c) {
        State st = c.state(STATE, State::new);
        st.resets.incrementAndGet();
        st.heldVanilla = 0;                             // the client dropped every entry; the next check adds them again
        st.heldSearch = 0;
    }

    @Override
    public Object placeRecipe(ClientInfo c, int containerId, int displayId) {
        State st = c.stateOrNull(STATE);
        if (st == null || nms == null) return null;
        Object[] ghosts = st.ghosts;
        int i = displayId - BASE_ID;
        if (i < 0 || i >= ghosts.length || ghosts[i] == null) return null;
        try {
            return nms.ghostPacket(containerId, ghosts[i]);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ refresh

    @Override
    public Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force) {
        if (skipReason(c) != null) return Refresh.SKIPPED;
        return sync(p, c, locks, force);
    }

    /** Brings this client's copies to {@code locks} and the player's discovered recipes (player's thread). */
    private Refresh sync(Player p, ClientInfo c, LockView locks, boolean force) {
        Active a = active;
        ReiBook.Prepared pr = a.prepared();
        int gen = a.generation();
        if (nms == null || gen < 0) return Refresh.SKIPPED;
        State st = c.state(STATE, State::new);
        synchronized (st) {
            Decision d = decide(p, c);
            int n = pr.size();
            byte[] want = new byte[n];
            Object[] ghosts = new Object[n];
            int nv = 0, ns = 0;
            if (d.vanilla() || d.search()) {
                Set<String> discovered = d.vanilla() ? discovered(p) : Set.of();
                for (int i = 0; i < n; i++) {
                    ReiBook.Copy cp = pr.copies().get(i);
                    if (cp.minProtocol() > c.protocol()) continue;
                    if (cp.kind() == ReiBook.Kind.VANILLA) {
                        if (!d.vanilla() || discovered.contains(cp.recipeKey())) continue;
                        want[i] = CopyPlan.OPEN;
                        nv++;
                    } else {
                        if (!d.search()) continue;
                        boolean lock = cp.lockKey() != null && cp.lockedEntry() != null && locks.locked(cp.lockKey());
                        want[i] = lock ? CopyPlan.LOCKED : CopyPlan.OPEN;
                        ns++;
                    }
                    ghosts[i] = want[i] == CopyPlan.LOCKED ? cp.lockedDisplay() : cp.openDisplay();
                }
            }
            int resets = st.resets.get();               // a reset arriving later triggers another full resend
            boolean full = force || resets != st.handledResets;
            boolean[] changed = null;
            Object[] prints = new Object[n];
            for (int i = 0; i < n; i++) prints[i] = pr.copies().get(i).print();
            if (!full && st.generation != gen) {          // a rebuild: only entries whose content changed are re-sent
                changed = new boolean[Math.max(n, st.sent.length)];
                for (int i = 0; i < changed.length; i++) {
                    changed[i] = i >= n || i >= st.prints.length || !java.util.Objects.equals(st.prints[i], prints[i]);
                }
            }
            CopyPlan.Plan plan = CopyPlan.plan(st.sent, want, full, changed);
            st.last = nv + " vanilla copies, " + ns + " search copies (" + d.why()
                    + (d.displaySync() ? ", display sync on" : "") + ")";
            if (plan.empty()) {
                st.handledResets = resets;
                st.generation = gen;
                st.sent = want;
                st.prints = prints;
                st.ghosts = ghosts;
                st.heldVanilla = nv;
                st.heldSearch = ns;
                return Refresh.UNCHANGED;
            }
            int chunk = c.protocol() > 0 && c.protocol() < ReiPackets.FIRST_BOOK_PROTOCOL ? book.legacyChunkSize() : book.chunkSize();
            try {
                st.ghosts = ghosts;
                if (plan.remove().length > 0) {
                    List<Integer> ids = new ArrayList<>(plan.remove().length);
                    for (int i : plan.remove()) ids.add(BASE_ID + i);
                    Packets.send(p, nms.removePacket(ids));
                }
                List<Object> add = new ArrayList<>(plan.add().length);
                for (int i : plan.add()) {
                    ReiBook.Copy cp = pr.copies().get(i);
                    add.add(want[i] == CopyPlan.LOCKED ? cp.lockedEntry() : cp.openEntry());
                }
                for (int i = 0; i < add.size(); i += chunk) {
                    Packets.send(p, nms.addPacket(add.subList(i, Math.min(add.size(), i + chunk))));
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                log.warning("REI recipe-book entries not sent to " + p.getName() + ": " + Nms.describe(ex));
                // unknown client state: next time remove every id that may be there, then add the list again
                byte[] maybe = new byte[Math.max(st.sent.length, n)];
                for (int i = 0; i < maybe.length; i++) {
                    byte was = i < st.sent.length ? st.sent[i] : CopyPlan.NONE;
                    maybe[i] = was != CopyPlan.NONE ? was : i < n ? want[i] : CopyPlan.NONE;
                }
                st.sent = maybe;
                st.prints = new Object[0];
                st.generation = -1;
                st.heldVanilla = -1;
                st.heldSearch = -1;
                return Refresh.FAILED;
            }
            st.sent = want;
            st.prints = prints;
            st.handledResets = resets;
            st.generation = gen;
            st.heldVanilla = nv;
            st.heldSearch = ns;
            if (settings.debug()) log.info("rei: " + p.getName() + " " + plan + " (" + st.last + ")");
            return Refresh.SENT;
        }
    }

    private static Set<String> discovered(Player p) {
        Set<String> out = new HashSet<>();
        try {
            for (NamespacedKey k : p.getDiscoveredRecipes()) out.add(k.toString());
        } catch (RuntimeException ignored) {
            // unknown: copies for everything
        }
        return out;
    }

    @Override
    public boolean onRecipesResent(Player p, ClientInfo c) {
        if (skipReason(c) != null || c.protocol() < ReiPackets.FIRST_BOOK_PROTOCOL) return false;
        boolean rei;
        try {
            rei = ReiPackets.announcesRei(p.getListeningPluginChannels());
        } catch (RuntimeException ex) {
            rei = false;
        }
        if (!rei) return false;
        c.expectOwnBookReset();                             // reported to every target by the sync service right now
        try {
            ReiNms.sendInitialRecipeBook(Nms.handle(p));
            if (settings.debug()) log.info("rei: recipe book sent again to " + p.getName() + " after a recipe update");
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            c.cancelOwnBookReset();
            log.warning("REI: could not resend the recipe book to " + p.getName() + ": " + Nms.describe(ex));
            return false;
        }
    }

    /** Removes every copy this target added (reload / disable while the player stays online). */
    @Override
    public void detach(Player p, ClientInfo c) {
        State st = c.stateOrNull(STATE);
        if (st == null || nms == null) return;
        synchronized (st) {
            List<Integer> ids = new ArrayList<>();
            for (int i = 0; i < st.sent.length; i++) if (st.sent[i] != CopyPlan.NONE) ids.add(BASE_ID + i);
            st.sent = new byte[0];
            st.ghosts = new Object[0];
            st.generation = -1;
            st.heldVanilla = 0;
            st.heldSearch = 0;
            if (ids.isEmpty()) return;
            try {
                Packets.send(p, nms.removePacket(ids));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                log.fine("REI copies of " + p.getName() + " not removed: " + Nms.describe(ex));
            }
        }
    }

    // ------------------------------------------------------------------ out-of-band triggers

    private synchronized void startListening() {
        if (stopped || listening || plugin == null || scheduler == null || !copiesConfigured()) return;
        listening = true;
        Bukkit.getPluginManager().registerEvents(this, plugin);
        check = scheduler.globalTimer(this::checkAll, CHECK_TICKS, CHECK_TICKS);
    }

    @Override
    public synchronized void stop() {
        stopped = true;                                     // a build finishing after this never registers again
        if (!listening) return;
        listening = false;
        HandlerList.unregisterAll(this);
        if (check != null) check.cancel();
        check = null;
    }

    /** The player discovered recipes: their copies go (the real entries arrive from the vanilla book). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDiscover(PlayerRecipeDiscoverEvent e) {
        if (book.vanillaCopies() != Settings.VanillaCopies.OFF) later(e.getPlayer());
    }

    /** REI announced its channels (Fabric does so about one round trip after login). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onRegister(PlayerRegisterChannelEvent e) {
        String ch = e.getChannel();
        if (ch != null && ch.toLowerCase(Locale.ROOT).startsWith(ReiPackets.NAMESPACE + ":")) later(e.getPlayer());
    }

    private void checkAll() {
        if (active.generation() < 0) return;
        for (Player p : Bukkit.getOnlinePlayers()) later(p);
    }

    /** Re-checks {@code p} on its own thread on the next tick (once, however many triggers arrive meanwhile). */
    private void later(Player p) {
        if (stopped || p == null || scheduler == null || active.generation() < 0) return;
        ClientInfo c = clients.apply(p.getUniqueId());
        if (c == null) return;
        State st = c.state(STATE, State::new);
        if (st.scheduled) return;
        st.scheduled = true;
        boolean ok;
        try {
            ok = scheduler.entity(p, () -> {
                st.scheduled = false;
                try {
                    if (!stopped && p.isOnline() && skipReason(c) == null) sync(p, c, locks.apply(p), false);
                } catch (RuntimeException ex) {
                    log.warning("REI: check for " + p.getName() + " failed: " + Nms.describe(ex));
                }
            }, () -> st.scheduled = false);                 // retired (player died before it ran)
        } catch (RuntimeException ex) {
            ok = false;
        }
        if (!ok) st.scheduled = false;
    }

    // ------------------------------------------------------------------ views

    @Override
    public Dump dump(int protocol, LockView locks) {
        if (protocol < ReiPackets.FIRST_BOOK_PROTOCOL) return null;
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("target", ID);
        meta.put("channel", ReiPackets.SYNC_DISPLAYS);
        meta.put("clientProtocol", protocol);
        meta.put("serverProtocol", serverProtocol);
        meta.put("verified", verified.contains(protocol));
        meta.put("framing", "Architectury BufCustomPacketPayload (VarInt length) + SplitPacketTransformer ONLY (3)");
        meta.put("body", "DisplaySyncPacket(SET, 0 displays, version 0)");
        ReiBook.Prepared a = active.prepared();
        meta.put("vanillaCopies", a.vanilla());
        meta.put("searchCopies", a.search());
        return new Dump(ReiPackets.SYNC_DISPLAYS, ReiPackets.emptyDisplaySync(), meta);
    }
}
