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

    /** Path suffix of the extra material counts of a transmute recipe ({@link #transmuteVariant}). */
    private static final java.util.regex.Pattern TRANSMUTE_SUFFIX = java.util.regex.Pattern.compile("/materials_[0-9]+$");

    /**
     * Id of the {@code n}-material display of transmute recipe {@code key} (the minimum count keeps {@code key}):
     * {@code <key>/materials_<n>}, e.g. {@code minecraft:map_cloning/materials_3}.
     */
    public static String transmuteVariant(String key, int n) {
        return key + "/materials_" + n;
    }

    /**
     * The server recipe a server-recipe id stands for: {@code id} itself, or the transmute recipe key of a
     * {@link #transmuteVariant} id (the recipe book discovers the key, not the variant).
     */
    public static String serverKey(String id) {
        return id == null ? null : TRANSMUTE_SUFFIX.matcher(id).replaceFirst("");
    }

    /**
     * Short, stable fingerprint of {@code content} for content-derived ids: the first 8 hex digits of its SHA-256.
     * The same content gives the same id on every server start, whatever order it was collected in.
     */
    public static String contentHash(String content) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(content.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder(8);
            for (int i = 0; i < 4; i++) b.append(String.format(Locale.ROOT, "%02x", d[i] & 0xff));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);                 // every JVM has SHA-256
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
