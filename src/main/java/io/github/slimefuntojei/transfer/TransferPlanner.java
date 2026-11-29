// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import io.github.slimefuntojei.transfer.JeiTransferCodec.Op;
import io.github.slimefuntojei.transfer.JeiTransferCodec.Request;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Pure transfer planner: reproduces JEI's server algorithm ({@code BasicRecipeTransferHandlerServer}) on copies, but
 * never drops anything — if an item would not fit, the plan fails — skips pinned items and proves conservation (the
 * same total of every item before and after).
 */
public final class TransferPlanner {

    private TransferPlanner() {
    }

    /** JEI's slot layout of the two vanilla crafting menus (identical in every JEI version). */
    public enum Layout {
        /** InventoryMenu: grid 1..4, main inventory 9..35, hotbar 36..44 (armor 5..8 and offhand 45 excluded). */
        PLAYER(1, 4, 9, 36),
        /** CraftingMenu: grid 1..9, main inventory 10..36, hotbar 37..45. */
        WORKBENCH(1, 9, 10, 36);

        public final int gridStart, gridCount, invStart, invCount;

        Layout(int gridStart, int gridCount, int invStart, int invCount) {
            this.gridStart = gridStart;
            this.gridCount = gridCount;
            this.invStart = invStart;
            this.invCount = invCount;
        }

        boolean grid(int raw) {
            return raw >= gridStart && raw < gridStart + gridCount;
        }

        boolean inventory(int raw) {
            return raw >= invStart && raw < invStart + invCount;
        }

        /** By the {@code InventoryType} name of the top inventory. */
        public static Layout of(String topType) {
            if ("WORKBENCH".equals(topType)) return WORKBENCH;
            if ("CRAFTING".equals(topType)) return PLAYER;
            return null;
        }
    }

    /** Null when the request fits the menu's layout, else the reason. */
    public static String validate(Request r, Layout l) {
        if (l == null) return "menu";
        if (r.craftingSlots().size() != l.gridCount) return "crafting slot count " + r.craftingSlots().size();
        Set<Integer> grid = new HashSet<>();
        for (int s : r.craftingSlots()) {
            if (!l.grid(s) || !grid.add(s)) return "crafting slot " + s;
        }
        if (r.inventorySlots().isEmpty()) return "no inventory slots";
        Set<Integer> inv = new HashSet<>();
        for (int s : r.inventorySlots()) {
            if (!l.inventory(s) || !inv.add(s)) return "inventory slot " + s;
        }
        if (r.ops().isEmpty()) return "no operations";
        for (Op op : r.ops()) {
            if (!grid.contains(op.target())) return "target slot " + op.target();
            if (!grid.contains(op.source()) && !inv.contains(op.source())) return "source slot " + op.source();
        }
        return null;
    }

    /** How the planner compares and stacks items. */
    public interface Kind<T> {
        boolean same(T a, T b);

        int max(T item);
    }

    /** An item and its count (≥ 1); empty slots are null. */
    public record Stack<T>(T item, int count) {
    }

    /** Planned contents of every slot of the request (null = empty), or the reason nothing may change. */
    public record Plan<T>(Map<Integer, Stack<T>> after, String error) {
        static <T> Plan<T> fail(String why) {
            return new Plan<>(null, why);
        }

        public boolean ok() {
            return after != null;
        }
    }

    private record Req<T>(int target, int hint, T item, int count) {
    }

    /**
     * Take the recipe's items (hint slot, then grid, then inventory), clear the grid, put the taken items in, stow the
     * cleared items and remainders into the inventory slots. {@code start} holds every crafting and inventory slot of
     * the request.
     */
    public static <T> Plan<T> plan(Request r, Map<Integer, Stack<T>> start, Kind<T> kind, Predicate<T> pinned) {
        Map<Integer, Stack<T>> s = new HashMap<>(start);
        List<Integer> grid = r.craftingSlots(), inv = r.inventorySlots();
        for (int slot : grid) if (!s.containsKey(slot)) return Plan.fail("missing slot " + slot);
        for (int slot : inv) if (!s.containsKey(slot)) return Plan.fail("missing slot " + slot);
        for (int slot : grid) {
            Stack<T> st = s.get(slot);
            if (st != null && pinned.test(st.item())) return Plan.fail("pinned item in the grid");
        }

        List<Req<T>> reqs = new ArrayList<>();
        Map<Integer, T> targets = new HashMap<>();
        for (Op op : r.ops()) {
            Stack<T> src = s.get(op.source());
            if (src == null) return Plan.fail("empty source " + op.source());
            T prev = targets.putIfAbsent(op.target(), src.item());
            if (prev != null && !kind.same(prev, src.item())) return Plan.fail("mixed items for slot " + op.target());
            reqs.add(new Req<>(op.target(), op.source(), src.item(), op.count()));
        }

        boolean completeSets = r.requireCompleteSets() || !r.maxTransfer();
        Map<Integer, Stack<T>> taken = new LinkedHashMap<>();
        if (!r.maxTransfer()) {
            taken.putAll(takeSet(reqs, s, grid, inv, completeSets, kind, pinned));
        } else {
            List<Req<T>> remaining = new ArrayList<>(reqs);
            for (int guard = 0; guard < 10_000; guard++) {
                removeFull(remaining, taken, kind);
                if (remaining.isEmpty()) break;
                Map<Integer, Stack<T>> found = takeSet(remaining, s, grid, inv, completeSets, kind, pinned);
                if (found.isEmpty()) break;
                found.forEach((slot, st) -> merge(taken, slot, st));
            }
        }
        if (taken.isEmpty()) return Plan.fail("nothing to take");

        List<Stack<T>> stow = new ArrayList<>();
        for (int g : grid) {
            Stack<T> left = s.get(g);
            if (left != null) stow.add(left);
            s.put(g, null);
        }
        int limit = Integer.MAX_VALUE;
        if (r.requireCompleteSets()) {
            for (Stack<T> t : taken.values()) limit = Math.min(limit, kind.max(t.item()));
        }
        List<Stack<T>> remainders = new ArrayList<>();
        for (Map.Entry<Integer, Stack<T>> e : taken.entrySet()) {
            Stack<T> t = e.getValue();
            int n = Math.min(t.count(), Math.min(limit, kind.max(t.item())));
            if (n < 1) return Plan.fail("slot limit");
            s.put(e.getKey(), new Stack<>(t.item(), n));
            if (t.count() > n) remainders.add(new Stack<>(t.item(), t.count() - n));
        }
        stow.addAll(remainders);
        for (Stack<T> st : stow) {
            if (!stow(st, s, inv, kind, pinned)) return Plan.fail("inventory full");
        }
        if (!conserved(start, s, kind)) return Plan.fail("item counts differ");
        return new Plan<>(s, null);
    }

    private static <T> Map<Integer, Stack<T>> takeSet(List<Req<T>> reqs, Map<Integer, Stack<T>> s, List<Integer> grid,
                                                     List<Integer> inv, boolean completeSet, Kind<T> kind, Predicate<T> pinned) {
        Map<Integer, Stack<T>> backup = new HashMap<>();
        Map<Integer, Stack<T>> found = new LinkedHashMap<>();
        for (Req<T> q : reqs) {
            Integer src = source(q, s, grid, inv, kind, pinned);
            if (src == null) {
                if (completeSet) {
                    s.putAll(backup);
                    return Map.of();
                }
                continue;
            }
            Stack<T> st = s.get(src);
            if (!backup.containsKey(src)) backup.put(src, st);
            int left = st.count() - q.count();
            s.put(src, left > 0 ? new Stack<>(st.item(), left) : null);
            merge(found, q.target(), new Stack<>(st.item(), q.count()));
        }
        return found;
    }

    private static <T> Integer source(Req<T> q, Map<Integer, Stack<T>> s, List<Integer> grid, List<Integer> inv,
                                      Kind<T> kind, Predicate<T> pinned) {
        if (matches(s.get(q.hint()), q, kind, pinned)) return q.hint();
        for (int g : grid) if (matches(s.get(g), q, kind, pinned)) return g;
        for (int i : inv) if (matches(s.get(i), q, kind, pinned)) return i;
        return null;
    }

    private static <T> boolean matches(Stack<T> st, Req<T> q, Kind<T> kind, Predicate<T> pinned) {
        return st != null && st.count() >= q.count() && kind.same(st.item(), q.item()) && !pinned.test(st.item());
    }

    private static <T> void merge(Map<Integer, Stack<T>> into, int slot, Stack<T> add) {
        Stack<T> cur = into.get(slot);
        into.put(slot, cur == null ? add : new Stack<>(cur.item(), cur.count() + add.count()));
    }

    private static <T> void removeFull(List<Req<T>> remaining, Map<Integer, Stack<T>> taken, Kind<T> kind) {
        Set<Integer> full = new HashSet<>();
        for (Req<T> q : remaining) {
            Stack<T> have = taken.get(q.target());
            if (have == null) continue;
            int need = 0;
            for (Req<T> o : remaining) if (o.target() == q.target()) need += o.count();
            if (have.count() + need > kind.max(have.item())) full.add(q.target());
        }
        remaining.removeIf(q -> full.contains(q.target()));
    }

    /** Stackable matching stacks first, then empty slots (JEI's stowItem). */
    private static <T> boolean stow(Stack<T> st, Map<Integer, Stack<T>> s, List<Integer> inv, Kind<T> kind,
                                    Predicate<T> pinned) {
        int left = st.count();
        int max = kind.max(st.item());
        for (int slot : inv) {
            if (left == 0) break;
            Stack<T> cur = s.get(slot);
            if (cur == null || max <= 1 || !kind.same(cur.item(), st.item()) || cur.count() >= max || pinned.test(cur.item())) continue;
            int n = Math.min(left, max - cur.count());
            s.put(slot, new Stack<>(cur.item(), cur.count() + n));
            left -= n;
        }
        for (int slot : inv) {
            if (left == 0) break;
            if (s.get(slot) != null) continue;
            int n = Math.min(left, max);
            s.put(slot, new Stack<>(st.item(), n));
            left -= n;
        }
        return left == 0;
    }

    /** Same total count of every kind of item before and after (nothing created, nothing lost). */
    public static <T> boolean conserved(Map<Integer, Stack<T>> before, Map<Integer, Stack<T>> after, Kind<T> kind) {
        if (!before.keySet().equals(after.keySet())) return false;
        List<Stack<T>> a = totals(before, kind), b = totals(after, kind);
        if (a.size() != b.size()) return false;
        for (Stack<T> x : a) {
            boolean hit = false;
            for (Stack<T> y : b) {
                if (kind.same(x.item(), y.item())) {
                    if (x.count() != y.count()) return false;
                    hit = true;
                    break;
                }
            }
            if (!hit) return false;
        }
        for (Stack<T> y : after.values()) if (y != null && (y.count() < 1 || y.count() > kind.max(y.item()))) return false;
        return true;
    }

    private static <T> List<Stack<T>> totals(Map<Integer, Stack<T>> m, Kind<T> kind) {
        List<Stack<T>> out = new ArrayList<>();
        for (Stack<T> st : m.values()) {
            if (st == null) continue;
            if (st.count() < 1) return List.of(new Stack<>(st.item(), -1));
            boolean hit = false;
            for (int i = 0; i < out.size(); i++) {
                if (kind.same(out.get(i).item(), st.item())) {
                    out.set(i, new Stack<>(out.get(i).item(), out.get(i).count() + st.count()));
                    hit = true;
                    break;
                }
            }
            if (!hit) out.add(st);
        }
        return out;
    }
}
