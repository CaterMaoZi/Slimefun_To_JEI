// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import java.util.Arrays;

/**
 * What to remove and add so that one client's REI-target recipe-book entries go from {@code sent} to {@code want}
 * (pure). Each index {@code i} is the entry with display id {@code base + i}; a value is {@link #NONE}, {@link #OPEN} or
 * {@link #LOCKED} (the <i>Locked</i> grid variant).
 *
 * <p>REI does not de-duplicate recipe-book displays by id and a {@code replace} add does not clear anything there, so an
 * entry that changes is always removed before it is added again; after a rebuild only entries whose content changed are
 * re-sent. After a full recipe-book reset ({@code fullResend}) every entry sent before is removed by id and the wanted
 * list is added: after a reset the client
 * normally has none of them (REI reloaded on the recipe update before it; removing unknown ids does nothing), but a reset
 * that was still queued in the connection while the previous plan was computed lets entries of that plan arrive after
 * it, and the remove takes those out again.
 */
final class CopyPlan {

    static final byte NONE = 0, OPEN = 1, LOCKED = 2;

    /** Display-id offsets to remove (first) and to add (then), ascending. */
    record Plan(int[] remove, int[] add) {
        boolean empty() {
            return remove.length == 0 && add.length == 0;
        }

        @Override
        public String toString() {
            return "remove " + Arrays.toString(remove) + ", add " + Arrays.toString(add);
        }
    }

    private CopyPlan() {
    }

    static Plan plan(byte[] sent, byte[] want, boolean fullResend) {
        return plan(sent, want, fullResend, null);
    }

    /**
     * {@code changed} (may be null): entries whose content differs from what was sent under the same index (a rebuild);
     * they are removed and added again even when their state is the same.
     */
    static Plan plan(byte[] sent, byte[] want, boolean fullResend, boolean[] changed) {
        byte[] s = sent == null ? new byte[0] : sent;
        int n = Math.max(s.length, want.length);
        int[] remove = new int[n], add = new int[n];
        int nr = 0, na = 0;
        for (int i = 0; i < n; i++) {
            byte was = i < s.length ? s[i] : NONE;
            byte now = i < want.length ? want[i] : NONE;
            boolean differs = changed != null && i < changed.length && changed[i];
            if (!fullResend && was == now && !(differs && was != NONE)) continue;
            if (was != NONE) remove[nr++] = i;
            if (now != NONE) add[na++] = i;
        }
        return new Plan(Arrays.copyOf(remove, nr), Arrays.copyOf(add, na));
    }
}
