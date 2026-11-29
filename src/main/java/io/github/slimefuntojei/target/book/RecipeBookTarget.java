package io.github.slimefuntojei.target.book;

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
import io.github.slimefuntojei.target.Refresh;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Display-only entries in the vanilla recipe book (1.21.2+ servers): every viewer-only recipe (Slimefun, machine
 * work, <i>Not craftable</i>) as a 3×3 crafting-table entry with id ≥ 1 000 000, never craftable, no toast. Sent after
 * each full book the server sends (join, reload) and re-sent per entry when the player's lock state changes (remove
 * then add: REI does not de-duplicate by id). A click is answered with the ghost recipe and never reaches the server.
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
        int sentSize;
        volatile Object[] ghosts = new Object[0];
    }

    private final Settings.RecipeBook cfg;
    private final Logger log;
    private final BookNms nms;
    private final BookStacks stacks;
    private final String unavailable;
    private volatile BookModel.Prepared active = BookModel.Prepared.EMPTY;
    private volatile int generation = -1;
    private BookModel.Prepared pending;
    private volatile String status = "not built yet";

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
                why = "needs a 1.21.2+ server (" + Nms.describe(ex) + ")";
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
    public String status() {
        if (!cfg.enabled()) return "off: targets.recipe-book.enabled is false";
        if (nms == null) return "off: " + unavailable;
        return status;
    }

    @Override
    public String skipReason(ClientInfo c) {
        if (!enabled()) return "target off";
        if (!c.syncAllowed) return "no permission slimefuntojei.sync";
        if (c.bedrock() && cfg.skipBedrock()) return "Bedrock player";
        if ((c.loader() == Loader.VANILLA || c.loader() == Loader.UNKNOWN) && !cfg.vanillaClients()) return "vanilla client";
        return null;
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
        if (enabled()) status = "on: " + active.size() + " entries";
    }

    @Override
    public void onBookReset(ClientInfo c) {
        c.state(STATE, State::new).resets.incrementAndGet();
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
        int resets = st.resets.get();                    // a reset arriving later triggers another full send
        boolean cleared = resets != st.handledResets;
        boolean full = force || cleared || st.generation != gen;
        int n = pr.size();
        boolean[] now = new boolean[n];
        Object[] ghosts = new Object[n];
        for (int i = 0; i < n; i++) {
            now[i] = pr.locked()[i] != null && locks.locked(pr.lockKeys()[i]);
            ghosts[i] = now[i] ? pr.lockedDisplay()[i] : pr.openDisplay()[i];
        }
        List<Integer> remove = new ArrayList<>();
        List<Object> add = new ArrayList<>();
        if (full) {
            // Also after a reset: entries of an earlier refresh may have been queued behind the recipe update that
            // cleared REI (a Fabric JEI refresh in the same cycle) and arrived after it; REI keeps duplicates, so they
            // are removed by id first. Removing ids the client does not have changes nothing.
            for (int i = 0; i < st.sentSize; i++) remove.add(BookNms.BASE_ID + i);
            for (int i = 0; i < n; i++) add.add(now[i] ? pr.locked()[i] : pr.open()[i]);
        } else {
            for (int i = 0; i < n; i++) {
                if (i >= st.locked.length || now[i] != st.locked[i]) {
                    remove.add(BookNms.BASE_ID + i);
                    add.add(now[i] ? pr.locked()[i] : pr.open()[i]);
                }
            }
            if (add.isEmpty()) return Refresh.UNCHANGED;
        }
        int chunk = c.protocol() > 0 && c.protocol() < 768 ? cfg.legacyChunkSize() : cfg.chunkSize();
        try {
            st.ghosts = ghosts;
            if (!remove.isEmpty()) Packets.send(p, nms.removePacket(remove));
            for (int i = 0; i < add.size(); i += chunk) Packets.send(p, nms.addPacket(add.subList(i, Math.min(add.size(), i + chunk))));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            log.warning("Recipe-book entries not sent to " + p.getName() + ": " + Nms.describe(ex));
            return Refresh.FAILED;
        }
        st.handledResets = resets;
        st.generation = gen;
        st.locked = now;
        st.sentSize = n;
        return Refresh.SENT;
    }

    /** Entries currently on the client (0 = none / unknown). */
    public int sentEntries(ClientInfo c) {
        State st = c.stateOrNull(STATE);
        return st == null ? 0 : st.sentSize;
    }
}
