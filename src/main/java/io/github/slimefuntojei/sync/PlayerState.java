// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

/** Refresh bookkeeping of one online player (no persistence; dropped at quit). */
final class PlayerState {
    volatile boolean dirty = true;
    volatile int signature = Integer.MIN_VALUE;
    volatile int generation = -1;
    volatile long lastRefresh;
    /** A refresh check is queued on the player's thread (since {@link #scheduledAt}). */
    volatile boolean scheduled;
    volatile long scheduledAt;
    /** A refresh triggered by the client's channel registration is queued. */
    volatile boolean channelScheduled;
    /** Set by the periodic permission check: re-check the locked set, but only send when it changed. */
    volatile boolean recheck;
    volatile java.util.Set<String> lastLocked;
    /**
     * Since when a target holds data the client could not take yet ({@code Refresh.PENDING}: the viewer had not
     * announced its channels); 0 = nothing pending.
     */
    volatile long pendingSince;
}
