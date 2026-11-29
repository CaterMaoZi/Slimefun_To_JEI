// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.Locale;
import java.util.Set;

/** Recipe identifiers: {@code namespace:path}, lower case {@code [a-z0-9_.-]}, path may use '/', unique per set. */
public final class RecipeIds {

    public static final String NAMESPACE = "slimefuntojei";

    private RecipeIds() {
    }

    /**
     * Valid identifier for {@code raw} that is not in {@code used} yet (then added to it): characters outside the
     * allowed set become {@code _}, duplicates get {@code _2}, {@code _3}, ….
     */
    public static String unique(String raw, Set<String> used) {
        String id = sanitize(raw);
        if (used.add(id)) return id;
        for (int n = 2; ; n++) {
            String alt = id + "_" + n;
            if (used.add(alt)) return alt;
        }
    }

    /** {@code raw} as a valid identifier (no uniqueness). Missing namespace = {@link #NAMESPACE}. */
    public static String sanitize(String raw) {
        String s = raw == null ? "" : raw.toLowerCase(Locale.ROOT);
        int colon = s.indexOf(':');
        String ns = colon < 0 ? NAMESPACE : s.substring(0, colon);
        String path = colon < 0 ? s : s.substring(colon + 1);
        ns = clean(ns, false);
        path = clean(path, true);
        if (ns.isEmpty()) ns = NAMESPACE;
        if (path.isEmpty()) path = "recipe";
        return ns + ":" + path;
    }

    private static String clean(String s, boolean path) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.'
                    || (path && c == '/');
            b.append(ok ? c : '_');
        }
        return b.toString();
    }
}
