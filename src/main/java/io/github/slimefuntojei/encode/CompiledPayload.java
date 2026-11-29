// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.model.LockView;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Encoded recipes for one (format, client protocol, detail level). Every recipe body is held once open and, where
 * lockable, once locked; {@link #assemble} concatenates the right variant per player, so a refresh never re-encodes.
 * Immutable and safe to share between threads.
 */
public final class CompiledPayload {

    /**
     * One encoded recipe: id + bodies (without id) and the lock key that selects the locked body. {@code optional}:
     * machine work (kept only as far as the payload limit allows); {@code marked}: the result is a search marker book.
     */
    public record Entry(String id, String serializer, byte[] open, byte[] locked, String lockKey, boolean optional,
                        boolean marked) {
        public Entry(String id, String serializer, byte[] open, byte[] locked, String lockKey) {
            this(id, serializer, open, locked, lockKey, false, false);
        }

        public boolean lockable() {
            return locked != null && lockKey != null;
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

    CompiledPayload(PayloadFormat format, int protocol, List<Entry> entries, int skipped, List<String> problems,
                    Detail detail, int markedResults, int markedIngredients, int optionalTotal) {
        this.format = format;
        this.protocol = protocol;
        this.entries = List.copyOf(entries);
        this.skipped = skipped;
        this.problems = List.copyOf(problems);
        this.detail = detail;
        this.markedResults = markedResults;
        this.markedIngredients = markedIngredients;
        this.optionalTotal = optionalTotal;
        this.worstCase = format.worstCaseSize(protocol, this.entries);
    }

    /**
     * Copy at detail {@code d} that keeps every non-optional recipe and, in order, as many optional ones (machine work)
     * as fit {@code limit} in the worst case.
     */
    CompiledPayload keepOptionalWithin(int limit, Detail d) {
        List<Entry> base = new java.util.ArrayList<>(), kept = new java.util.ArrayList<>();
        for (Entry e : entries) if (!e.optional()) base.add(e);
        int size = format.worstCaseSize(protocol, base);
        java.util.Set<String> groups = new java.util.HashSet<>();
        for (Entry e : base) groups.add(e.serializer());
        java.util.Set<Entry> keep = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (Entry e : entries) {
            if (!e.optional()) continue;
            int cost = format.entryWorstSize(e) + (groups.contains(e.serializer()) ? 0 : format.groupOverhead(e.serializer()));
            if (size + cost > limit) continue;
            size += cost;
            groups.add(e.serializer());
            keep.add(e);
        }
        int marked = 0;
        for (Entry e : entries) {
            if (!e.optional() || keep.contains(e)) {
                kept.add(e);
                if (e.marked()) marked++;
            }
        }
        return new CompiledPayload(format, protocol, kept, skipped, problems, d, marked, markedIngredients, optionalTotal);
    }

    /** Machine-work recipes this build had (before any was left out for size). */
    public int optionalTotal() {
        return optionalTotal;
    }

    /** Machine-work recipes in this payload. */
    public int optionalKept() {
        int n = 0;
        for (Entry e : entries) if (e.optional()) n++;
        return n;
    }

    /** Machine-work recipes left out because the payload limit was reached (0 = all of them are in). */
    public int optionalDropped() {
        return optionalTotal - optionalKept();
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

    /** Recipes per serializer. */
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
