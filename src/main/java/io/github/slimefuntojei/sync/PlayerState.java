package io.github.slimefuntojei.sync;

/** Refresh bookkeeping of one online player (no persistence; dropped at quit). */
final class PlayerState {
    volatile boolean dirty = true;
    volatile int signature = Integer.MIN_VALUE;
    volatile int generation = -1;
    volatile long lastRefresh;
    volatile boolean scheduled;
    /** Set by the periodic permission poll: re-check the locked set, but only send when it changed. */
    volatile boolean recheck;
    volatile java.util.Set<String> lastLocked;
}
