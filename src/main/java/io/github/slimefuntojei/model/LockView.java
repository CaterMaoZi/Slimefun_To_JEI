// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/** Lock state of one player at one moment: true when the recipes with {@code lockKey} must show the Locked grid. */
@FunctionalInterface
public interface LockView {

    LockView NONE = k -> false;

    boolean locked(String lockKey);

    /** Snapshot of this view over {@code keys} (safe to use on another thread). */
    default LockView snapshot(Iterable<String> keys) {
        java.util.Set<String> locked = new java.util.HashSet<>();
        for (String k : keys) if (k != null && locked(k)) locked.add(k);
        return of(locked);
    }

    static LockView of(java.util.Set<String> lockedKeys) {
        java.util.Set<String> copy = java.util.Set.copyOf(lockedKeys);
        return copy::contains;
    }
}
