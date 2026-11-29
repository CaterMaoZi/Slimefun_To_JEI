// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.search;

import java.util.Locale;

/**
 * Registry keys of the search marker enchantments: {@code slimefuntojei:zz_sf2jei/<kind>/<id>} for a mark
 * {@code <kind>:<id>} (Slimefun items: {@code sf:<ID>}). Registries load entries sorted by file id and the
 * {@code zz_} prefix sorts after every vanilla enchantment path, so markers are appended after the vanilla
 * enchantments and the vanilla network ids stay what they were.
 */
public final class MarkerKeys {

    public static final String NAMESPACE = "slimefuntojei";
    /** Path prefix of every marker enchantment. */
    public static final String PREFIX = "zz_sf2jei/";

    private MarkerKeys() {
    }

    /** {@code slimefuntojei:zz_sf2jei/sf/copper_wire} for {@code sf:COPPER_WIRE}. */
    public static String enchantmentKey(String mark) {
        return NAMESPACE + ":" + enchantmentPath(mark);
    }

    /**
     * Stable registry path of the marker of {@code mark}: kind and id lowercased, characters outside
     * {@code [a-z0-9_.-]} replaced by {@code _}. When that could merge distinct ids (replaced characters, a Slimefun id
     * that is not upper case), the id's {@code String.hashCode} (specified by the JLS, so stable across restarts) is
     * appended.
     */
    public static String enchantmentPath(String mark) {
        String m = mark == null ? "" : mark;
        int c = m.indexOf(':');
        String kind = clean(c < 0 ? "x" : m.substring(0, c).toLowerCase(Locale.ROOT));
        if (kind.isEmpty()) kind = "x";
        String id = c < 0 ? m : m.substring(c + 1);
        String lower = id.toLowerCase(Locale.ROOT);
        String cleaned = clean(lower);
        boolean caseOk = kind.equals("sf") ? id.equals(id.toUpperCase(Locale.ROOT)) : id.equals(lower);
        boolean exact = caseOk && cleaned.equals(lower) && !cleaned.isEmpty() && !cleaned.startsWith(".") && cleaned.length() <= 100;
        String p;
        if (exact) {
            p = cleaned;
        } else {
            String base = cleaned.isEmpty() || cleaned.startsWith(".") ? "id" + cleaned : cleaned;
            if (base.length() > 90) base = base.substring(0, 90);
            p = base + "_" + String.format(Locale.ROOT, "%08x", id.hashCode());
        }
        return PREFIX + kind + "/" + p;
    }

    private static String clean(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            boolean ok = (ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9') || ch == '_' || ch == '-' || ch == '.';
            b.append(ok ? ch : '_');
        }
        return b.toString();
    }

    /** True for a marker enchantment ({@code namespace}, {@code path}); such enchantments must never be handed out. */
    public static boolean isMarker(String namespace, String path) {
        return NAMESPACE.equals(namespace) && path != null && path.startsWith(PREFIX);
    }

    /** {@link #isMarker} for a {@code namespace:path} string. */
    public static boolean isMarker(String key) {
        if (key == null) return false;
        int c = key.indexOf(':');
        return c > 0 && isMarker(key.substring(0, c), key.substring(c + 1));
    }
}
