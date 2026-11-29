// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.book;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Recipes;
import io.github.slimefuntojei.net.ClientInfo;
import io.github.slimefuntojei.net.Loader;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.platform.Packets;
import io.github.slimefuntojei.sync.Generation;
import io.github.slimefuntojei.target.ClientTarget;
import io.github.slimefuntojei.target.Notes;
import io.github.slimefuntojei.target.Refresh;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Display-only entries in the vanilla recipe book (1.21.2+ servers): every viewer-only recipe (Slimefun, machine
 * work, <i>Not craftable</i>) as a 3×3 crafting-table entry with id ≥ 1 000 000, never craftable, no toast. Sent after
 * each full book the server sends (join, reload) and re-sent per entry when the player's lock state or the entry itself
 * changes (remove then add: REI does not de-duplicate by id); a rebuild that changes nothing sends nothing, and the
 * entries are removed again when the plugin is reloaded or disabled. A click is answered with the ghost recipe and
 * never reaches the server.
 * This is also the recipe source of REI on 1.21.2+ and — through ViaBackwards, which rebuilds the old full recipe
 * list from the player's book — of JEI / REI on 1.20–1.21.1 clients of every loader.
 *
 * <p>Extension points for the REI / legacy work: {@code vanilla-copies} and REI search copies add more recipes to the
 * prepared list (see {@link #entries}).
 */
public final class RecipeBookTarget implements ClientTarget {

    public static final String ID = "recipe-book";
    static final String STATE = "recipe-book";

    private static final class State {
        final AtomicInteger resets = new AtomicInteger();
        int handledResets = -1;
        int generation = -1;
        boolean[] locked = new boolean[0];
        /** What each entry on the client shows ({@code BookModel.Prepared.prints}). */
        Object[] prints = new Object[0];
        int sentSize;
        volatile Object[] ghosts = new Object[0];
        /** Entries the client holds (after the last successful send; -1 = unknown after a failed send). */
        volatile int held;
        volatile int heldLocked;
    }

    private final Settings.RecipeBook cfg;
    private final Logger log;
    private final BookNms nms;
    private final BookStacks stacks;
    private final String unavailable;
    private volatile BookModel.Prepared active = BookModel.Prepared.EMPTY;
    private volatile int generation = -1;
    private BookModel.Prepared pending;
    private volatile Msg status = Notes.NOT_BUILT;

    public RecipeBookTarget(Settings.RecipeBook cfg, Logger log) {
        this.cfg = cfg;
        this.log = log;
        BookNms n = null;
        BookStacks s = null;
        String why = null;
        if (cfg.enabled()) {
            try {
                n = new BookNms();
                s = new BookStacks();
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                why = Nms.describe(ex);
            }
        }
        nms = n;
        stacks = s;
        unavailable = why;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        return cfg.enabled() && nms != null;
    }

    @Override
    public Msg status() {
        if (!cfg.enabled()) return Notes.configOff("targets.recipe-book.enabled");
        if (nms == null) return Notes.needsServer(unavailable);
        return status;
    }

    @Override
    public Msg skipReason(ClientInfo c) {
        if (!enabled()) return Notes.TARGET_OFF;
        if (!c.syncAllowed) return Notes.NO_PERMISSION;
        if (c.bedrock() && cfg.skipBedrock()) return Notes.BEDROCK;
        if ((c.loader() == Loader.VANILLA || c.loader() == Loader.UNKNOWN) && !cfg.vanillaClients()) return Msg.of("reason.vanilla-client");
        return null;
    }

    /** The entries this client holds (and how many of them are locked); the build total is in {@link #status}. */
    @Override
    public Msg playerStatus(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        return playerText(st == null || generation < 0 ? 0 : st.held, st == null ? 0 : st.heldLocked);
    }

    /** The player line for {@code held} entries on the client ({@code -1}: unknown after a failed send). */
    static Msg playerText(int held, int locked) {
        if (held < 0) return Msg.of("detail.book-player-unknown");
        if (held == 0) return Msg.of("detail.book-player-none");
        return Msg.of("detail.book-player", "count", held, "locked", locked);
    }

    /** Recipes that get a book entry: everything that is not a real server recipe and fits a crafting grid. */
    static List<Recipe> entries(List<Recipe> all) {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : all) if (r.origin() != Origin.SERVER && Recipes.crafting(r)) out.add(r);
        return out;
    }

    @Override
    public void prepareMain(Generation g) throws Exception {
        if (!enabled()) return;
        BookModel.Prepared p = BookModel.prepare(entries(g.set.recipes()), g.placeholders, nms, stacks);
        synchronized (this) {
            pending = p;
        }
        String line = "recipe-book: " + p.size() + " display-only entries" + (p.skipped() > 0 ? ", " + p.skipped() + " skipped "
                + p.problems().subList(0, Math.min(3, p.problems().size())) : "");
        g.line(line);
        log.info(line);
    }

    @Override
    public void activate(Generation g) {
        synchronized (this) {
            if (pending != null) {
                active = pending;
                generation = g.id;
            }
            pending = null;
        }
        if (enabled()) status = Msg.of("detail.book-entries", "count", active.size());
    }

    @Override
    public void onBookReset(ClientInfo c) {
        State st = c.state(STATE, State::new);
        st.resets.incrementAndGet();
        st.held = 0;                                    // the client dropped every entry; the next refresh adds them
        st.heldLocked = 0;
    }

    @Override
    public Object placeRecipe(ClientInfo c, int containerId, int displayId) {
        State st = c.stateOrNull(STATE);
        if (st == null || nms == null) return null;
        Object[] ghosts = st.ghosts;
        int i = displayId - BookNms.BASE_ID;
        if (i < 0 || i >= ghosts.length || ghosts[i] == null) return null;
        try {
            return nms.ghostPacket(containerId, ghosts[i]);
        } catch (ReflectiveOperationException ex) {
            return null;
        }
    }

    @Override
    public Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force) {
        if (skipReason(c) != null) return Refresh.SKIPPED;
        BookModel.Prepared pr = active;
        int gen = generation;
        if (gen < 0) return Refresh.SKIPPED;
        State st = c.state(STATE, State::new);
        synchronized (st) {
            int resets = st.resets.get();                // a reset arriving later triggers another full send
            boolean cleared = resets != st.handledResets;
            boolean full = force || cleared;
            int n = pr.size();
            boolean[] now = new boolean[n];
            Object[] ghosts = new Object[n];
            for (int i = 0; i < n; i++) {
                now[i] = pr.locked()[i] != null && locks.locked(pr.lockKeys()[i]);
                ghosts[i] = now[i] ? pr.lockedDisplay()[i] : pr.openDisplay()[i];
            }
            Plan plan = plan(full, st.generation == gen, st.sentSize, st.prints, st.locked, pr.prints(), now);
            int nLocked = 0;
            for (boolean b : now) if (b) nLocked++;
            if (plan.empty()) {
                st.ghosts = ghosts;                      // same entries; the ghosts belong to the new build
                st.generation = gen;
                st.prints = pr.prints();
                st.locked = now;
                st.handledResets = resets;
                st.held = n;
                st.heldLocked = nLocked;
                return Refresh.UNCHANGED;
            }
            List<Integer> remove = new ArrayList<>(plan.remove().size());
            for (int i : plan.remove()) remove.add(BookNms.BASE_ID + i);
            List<Object> add = new ArrayList<>(plan.add().size());
            for (int i : plan.add()) add.add(now[i] ? pr.locked()[i] : pr.open()[i]);
            int chunk = c.protocol() > 0 && c.protocol() < 768 ? cfg.legacyChunkSize() : cfg.chunkSize();
            try {
                st.ghosts = ghosts;
                if (!remove.isEmpty()) Packets.send(p, nms.removePacket(remove));
                for (int i = 0; i < add.size(); i += chunk) Packets.send(p, nms.addPacket(add.subList(i, Math.min(add.size(), i + chunk))));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                log.warning("Recipe-book entries not sent to " + p.getName() + ": " + Nms.describe(ex));
                st.generation = -1;                      // unknown client state: everything again next time
                st.prints = new Object[0];
                st.sentSize = Math.max(st.sentSize, n);
                st.held = -1;
                return Refresh.FAILED;
            }
            st.handledResets = resets;
            st.generation = gen;
            st.locked = now;
            st.prints = pr.prints();
            st.sentSize = n;
            st.held = n;
            st.heldLocked = nLocked;
            return Refresh.SENT;
        }
    }

    /** Entry indices to remove and to add (both ascending). */
    record Plan(List<Integer> remove, List<Integer> add) {
        boolean empty() {
            return remove.isEmpty() && add.isEmpty();
        }
    }

    /**
     * What to send so the client shows {@code prints} / {@code locked} as entries 0 … n-1. {@code full}: the client may
     * hold anything up to {@code sentSize} (a reset, or a forced resend): remove all of those, add everything. Else only
     * the entries whose display or lock state changed are removed and added again (REI keeps duplicates), entries the
     * new build no longer has are removed, and a rebuild that changed nothing sends nothing. {@code sameBuild}: the
     * client's entries are of this build (equal prints are then assumed without comparing).
     */
    static Plan plan(boolean full, boolean sameBuild, int sentSize, Object[] sentPrints, boolean[] sentLocked,
                     Object[] prints, boolean[] locked) {
        int n = prints.length;
        List<Integer> remove = new ArrayList<>(), add = new ArrayList<>();
        if (full) {
            // Also after a reset: entries of an earlier refresh may have been queued behind the recipe update that
            // cleared REI and arrived after it; REI keeps duplicates, so they are removed by id first. Removing ids
            // the client does not have changes nothing.
            for (int i = 0; i < sentSize; i++) remove.add(i);
            for (int i = 0; i < n; i++) add.add(i);
            return new Plan(remove, add);
        }
        for (int i = 0; i < n; i++) {
            boolean there = i < sentSize && i < sentLocked.length;
            boolean same = there && (sameBuild || (i < sentPrints.length && Objects.equals(sentPrints[i], prints[i])))
                    && sentLocked[i] == locked[i];
            if (same) continue;
            if (there || i < sentSize) remove.add(i);
            add.add(i);
        }
        for (int i = n; i < sentSize; i++) remove.add(i);
        return new Plan(remove, add);
    }

    /** Removes every entry this target added (reload / disable while the player stays online). */
    @Override
    public void detach(Player p, ClientInfo c) {
        State st = c.stateOrNull(STATE);
        if (st == null || nms == null) return;
        synchronized (st) {
            int n = st.sentSize;
            st.sentSize = 0;
            st.generation = -1;
            st.prints = new Object[0];
            st.locked = new boolean[0];
            st.ghosts = new Object[0];
            st.held = 0;
            st.heldLocked = 0;
            if (n == 0) return;
            List<Integer> ids = new ArrayList<>(n);
            for (int i = 0; i < n; i++) ids.add(BookNms.BASE_ID + i);
            try {
                Packets.send(p, nms.removePacket(ids));
            } catch (ReflectiveOperationException | RuntimeException ex) {
                log.fine("Recipe-book entries of " + p.getName() + " not removed: " + Nms.describe(ex));
            }
        }
    }

    /** Entries currently on the client (0 = none / unknown). */
    public int sentEntries(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        return st == null ? 0 : st.sentSize;
    }
}
