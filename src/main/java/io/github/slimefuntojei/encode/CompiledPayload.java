// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.model.LockView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Encoded recipes for one (format, client protocol, detail level). Every recipe body is held once open and, where
 * lockable, once locked; {@link #assemble} concatenates the right variant per player, so a refresh never re-encodes.
 * Immutable and safe to share between threads.
 */
public final class CompiledPayload {

    /**
     * One encoded recipe: id + bodies (without id) and the lock key that selects the locked body. {@code optional}:
     * machine work (kept only as far as the payload limit allows); {@code marked}: the result is a search marker book;
     * {@code recipe}: id of the source recipe. With search markers one source recipe can become two entries (the real
     * result under its own id and the marker copy under {@code slimefuntojei:search/…}); both carry the same
     * {@code recipe}, so machine work is counted, kept and dropped per recipe, not per entry.
     */
    public record Entry(String id, String serializer, byte[] open, byte[] locked, String lockKey, boolean optional,
                        boolean marked, String recipe) {
        public Entry {
            if (recipe == null) recipe = id;
        }

        public Entry(String id, String serializer, byte[] open, byte[] locked, String lockKey) {
            this(id, serializer, open, locked, lockKey, false, false, id);
        }

        public boolean lockable() {
            return locked != null && lockKey != null;
        }

        /** The marker copy of a recipe that is also sent with its real result (not the recipe's own entry). */
        public boolean markerCopy() {
            return marked && !id.equals(recipe);
        }
    }

    private final PayloadFormat format;
    private final int protocol;
    private final List<Entry> entries;
    private final int skipped;
    private final List<String> problems;
    private final Detail detail;
    private final int markedResults;
    private final int markedIngredients;
    private final int worstCase;
    private final int optionalTotal;
    private final int optionalUnencodable;
    private final String firstOptionalProblem;
    private final int optionalMarkerCopiesTotal;

    CompiledPayload(PayloadFormat format, int protocol, List<Entry> entries, int skipped, List<String> problems,
                    Detail detail, int markedResults, int markedIngredients, int optionalTotal, int optionalUnencodable,
                    String firstOptionalProblem) {
        this(format, protocol, entries, skipped, problems, detail, markedResults, markedIngredients, optionalTotal,
                optionalUnencodable, firstOptionalProblem, -1);
    }

    /** {@code optionalMarkerCopiesTotal}: marker copies of machine work before any was left out (-1 = count them here). */
    private CompiledPayload(PayloadFormat format, int protocol, List<Entry> entries, int skipped, List<String> problems,
                            Detail detail, int markedResults, int markedIngredients, int optionalTotal,
                            int optionalUnencodable, String firstOptionalProblem, int optionalMarkerCopiesTotal) {
        this.format = format;
        this.protocol = protocol;
        this.entries = List.copyOf(entries);
        this.skipped = skipped;
        this.problems = List.copyOf(problems);
        this.detail = detail;
        this.markedResults = markedResults;
        this.markedIngredients = markedIngredients;
        this.optionalTotal = optionalTotal;
        this.optionalUnencodable = optionalUnencodable;
        this.firstOptionalProblem = firstOptionalProblem;
        this.worstCase = format.worstCaseSize(protocol, this.entries);
        int copies = 0;
        for (Entry e : this.entries) if (e.optional() && e.markerCopy()) copies++;
        this.optionalMarkerCopiesTotal = optionalMarkerCopiesTotal < 0 ? copies : optionalMarkerCopiesTotal;
    }

    /**
     * Copy at detail {@code d} that keeps every non-optional entry and as much machine work (optional recipes) as fits
     * {@code limit} in the worst case. The search-marker copies of machine work go first: the real entries of the
     * machine-work recipes are kept in order as far as they fit, and only the space left after that takes marker
     * copies (in order, for kept recipes only). So a machine recipe is left out only when even its real entry no
     * longer fits, and a recipe and its copy are never split the other way round. Marker copies of other recipes are
     * part of the non-optional entries and always stay.
     */
    CompiledPayload keepOptionalWithin(int limit, Detail d) {
        List<Entry> base = new ArrayList<>();
        Map<String, List<Entry>> optional = new LinkedHashMap<>();
        for (Entry e : entries) {
            if (e.optional()) optional.computeIfAbsent(e.recipe(), k -> new ArrayList<>(2)).add(e);
            else base.add(e);
        }
        int[] size = {format.worstCaseSize(protocol, base)};
        Set<String> groups = new HashSet<>();
        for (Entry e : base) groups.add(e.serializer());
        Set<Entry> keep = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> keptRecipes = new HashSet<>();
        for (Map.Entry<String, List<Entry>> recipe : optional.entrySet()) {
            List<Entry> real = new ArrayList<>(1);
            for (Entry e : recipe.getValue()) if (!e.markerCopy()) real.add(e);
            if (real.isEmpty()) real.addAll(recipe.getValue());      // only a copy left (cannot happen; keep the rule simple)
            if (fit(real, limit, size, groups, keep)) keptRecipes.add(recipe.getKey());
        }
        for (Map.Entry<String, List<Entry>> recipe : optional.entrySet()) {
            if (!keptRecipes.contains(recipe.getKey())) continue;
            for (Entry e : recipe.getValue()) if (e.markerCopy() && !keep.contains(e)) fit(List.of(e), limit, size, groups, keep);
        }
        List<Entry> kept = new ArrayList<>();
        int marked = 0;
        for (Entry e : entries) {
            if (!e.optional() || keep.contains(e)) {
                kept.add(e);
                if (e.marked()) marked++;
            }
        }
        return new CompiledPayload(format, protocol, kept, skipped, problems, d, marked, markedIngredients, optionalTotal,
                optionalUnencodable, firstOptionalProblem, optionalMarkerCopiesTotal);
    }

    /** Adds {@code add} to {@code keep} when it fits {@code limit} (worst case incl. new serializer groups). */
    private boolean fit(List<Entry> add, int limit, int[] size, Set<String> groups, Set<Entry> keep) {
        int cost = 0;
        Set<String> added = new HashSet<>();
        for (Entry e : add) {
            cost += format.entryWorstSize(e);
            if (!groups.contains(e.serializer()) && added.add(e.serializer())) cost += format.groupOverhead(e.serializer());
        }
        if (size[0] + cost > limit) return false;
        size[0] += cost;
        groups.addAll(added);
        keep.addAll(add);
        return true;
    }

    /** Machine-work recipes this client version can be sent (before any was left out for size). */
    public int optionalTotal() {
        return optionalTotal;
    }

    /** Machine-work recipes in this payload (recipes, not entries: a marker copy does not count again). */
    public int optionalKept() {
        Set<String> ids = new HashSet<>();
        for (Entry e : entries) if (e.optional()) ids.add(e.recipe());
        return ids.size();
    }

    /** Machine-work recipes left out because the payload limit was reached (0 = all of them are in). */
    public int optionalDropped() {
        return Math.max(0, optionalTotal - optionalKept());
    }

    /** Search-marker copies of machine-work recipes in this payload (extra entries on top of {@link #optionalKept}). */
    public int optionalMarkerCopies() {
        int n = 0;
        for (Entry e : entries) if (e.optional() && e.markerCopy()) n++;
        return n;
    }

    /**
     * Search-marker copies of machine-work recipes left out because the payload limit was reached (they go before any
     * machine-work recipe; the copies of recipes left out are counted too). Not part of {@link #optionalDropped}.
     */
    public int optionalMarkerCopiesDropped() {
        return Math.max(0, optionalMarkerCopiesTotal - optionalMarkerCopies());
    }

    /** Search-marker copies of machine work before any was left out for size. */
    public int optionalMarkerCopiesTotal() {
        return optionalMarkerCopiesTotal;
    }

    /**
     * Machine-work recipes that cannot be sent to this client version at all (they use items or data it does not
     * have); not counted in {@link #optionalTotal} and unrelated to the payload limit.
     */
    public int optionalUnencodable() {
        return optionalUnencodable;
    }

    /** Why the first of {@link #optionalUnencodable} could not be encoded ({@code id: reason}), or null. */
    public String firstOptionalProblem() {
        return firstOptionalProblem;
    }

    /** Payload bytes with every recipe whose lock key is locked in {@code locked} replaced by its locked variant. */
    public byte[] assemble(LockView locked) {
        return format.frame(protocol, entries, locked == null ? LockView.NONE : locked);
    }

    /** Upper bound of {@link #assemble} for any lock view (each lockable recipe at its larger variant). */
    public int worstCaseSize() {
        return worstCase;
    }

    public PayloadFormat format() {
        return format;
    }

    public int protocol() {
        return protocol;
    }

    public List<Entry> entries() {
        return entries;
    }

    public int recipes() {
        return entries.size();
    }

    public int skipped() {
        return skipped;
    }

    public List<String> problems() {
        return problems;
    }

    public Detail detail() {
        return detail;
    }

    /** Payload entries (JEI recipes) per serializer; a recipe with a search-marker copy counts twice. */
    public Map<String, Integer> counts() {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (Entry e : entries) m.merge(e.serializer(), 1, Integer::sum);
        return m;
    }

    /** Recipes whose result is shown as a search-index marker book. */
    public int markedResults() {
        return markedResults;
    }

    /** Ingredients that also offer a search-index marker book. */
    public int markedIngredients() {
        return markedIngredients;
    }
}
