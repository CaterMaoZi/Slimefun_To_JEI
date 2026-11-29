// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.Collection;
import java.util.TreeSet;

/**
 * Composite lock keys. A recipe that several machines make (identical machine work of the tiers of one machine) is
 * locked only while every one of them is locked for the player: its key is {@code anyOf(keys)}, the parts joined by
 * {@value #ANY}. Sources of lock views wrap their single-key view with {@link #aware} so composite keys resolve.
 */
public final class LockKeys {

    /** Separator of the parts of a composite key ("unlocked when any part is unlocked"). */
    public static final char ANY = '|';

    private LockKeys() {
    }

    /** The key that is locked only while every key of {@code keys} is locked (sorted, without duplicates); null when empty. */
    public static String anyOf(Collection<String> keys) {
        TreeSet<String> s = new TreeSet<>();
        for (String k : keys) if (k != null && !k.isEmpty()) s.add(k);
        if (s.isEmpty()) return null;
        return String.join(String.valueOf(ANY), s);
    }

    /** {@code key} locked in {@code base}; a composite key is locked when all its parts are. */
    public static boolean locked(LockView base, String key) {
        if (key == null) return false;
        if (key.indexOf(ANY) < 0) return base.locked(key);
        int from = 0;
        while (from <= key.length()) {
            int to = key.indexOf(ANY, from);
            if (to < 0) to = key.length();
            String part = key.substring(from, to);
            if (!part.isEmpty() && !base.locked(part)) return false;
            from = to + 1;
        }
        return true;
    }

    /** {@code base} extended to composite keys. */
    public static LockView aware(LockView base) {
        return k -> locked(base, k);
    }
}
