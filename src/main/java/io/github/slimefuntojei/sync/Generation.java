// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.RecipeSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One build of the recipe data, shared by every target: the collected recipes, the server's own id table, the live
 * search markers, the lock view used before a player's Slimefun profile is known (snapshot) and the placeholder
 * texts. Targets prepare their own per-generation data from it ({@code ClientTarget.prepareMain / prepareAsync}) and
 * swap it in with {@code activate}. Immutable except for the log lines.
 */
public final class Generation {

    public final int id;
    public final RecipeSet set;
    public final IdTable nativeIds;
    public final Map<String, Integer> markers;
    /** The server's enchantment registry keys in network-id order when markers are live (dump sidecars), else empty. */
    public final List<String> enchantments;
    public final LockView login;
    public final Set<String> lockKeys;
    public final Placeholders placeholders;
    public final String reason;
    public final long startedNanos = System.nanoTime();
    private final List<String> lines = Collections.synchronizedList(new ArrayList<>());

    public Generation(int id, RecipeSet set, IdTable nativeIds, Map<String, Integer> markers, LockView login,
                      Placeholders placeholders, String reason) {
        this(id, set, nativeIds, markers, List.of(), login, placeholders, reason);
    }

    public Generation(int id, RecipeSet set, IdTable nativeIds, Map<String, Integer> markers, List<String> enchantments,
                      LockView login, Placeholders placeholders, String reason) {
        this.id = id;
        this.set = set;
        this.nativeIds = nativeIds;
        this.markers = Map.copyOf(markers);
        this.enchantments = markers.isEmpty() || enchantments == null ? List.of() : List.copyOf(enchantments);
        this.login = login;
        this.lockKeys = set.lockKeys();
        this.placeholders = placeholders;
        this.reason = reason;
    }

    /** Adds a line to the build summary (status command, log). */
    public void line(String s) {
        lines.add(s);
    }

    public List<String> lines() {
        synchronized (lines) {
            return List.copyOf(lines);
        }
    }
}
