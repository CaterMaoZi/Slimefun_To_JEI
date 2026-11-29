// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * A text of the admin commands that is rendered in the reader's language ({@link Lang#render}): a language key with
 * named arguments, several parts joined with the language's separator, or a raw technical text (exception messages,
 * client brands, recipe ids). Argument values may be other {@code Msg}s, collections (joined with the language's list
 * separator), maps or plain values. Immutable; built on any thread.
 */
public final class Msg {

    private final String key;
    private final Object[] args;
    private final List<Msg> parts;
    private final String raw;

    private Msg(String key, Object[] args, List<Msg> parts, String raw) {
        this.key = key;
        this.args = args;
        this.parts = parts;
        this.raw = raw;
    }

    /** Language key {@code key} with arguments given as name, value, name, value … */
    public static Msg of(String key, Object... nameValue) {
        if (nameValue.length % 2 != 0) throw new IllegalArgumentException("arguments come in name/value pairs");
        return new Msg(Objects.requireNonNull(key), nameValue.clone(), null, null);
    }

    /** Technical text shown as it is in every language. */
    public static Msg raw(String text) {
        return new Msg(null, null, null, text == null ? "" : text);
    }

    /** The non-null parts joined with {@code detail.separator} ("; " / "；"). */
    public static Msg join(Collection<Msg> parts) {
        List<Msg> out = new ArrayList<>(parts.size());
        for (Msg m : parts) if (m != null) out.add(m);
        return new Msg(null, null, List.copyOf(out), null);
    }

    public static Msg join(Msg... parts) {
        return join(Arrays.asList(parts));
    }

    /** Language key, or null for raw text and joined parts. */
    public String key() {
        return key;
    }

    /** Argument value of {@code name}, or null. */
    public Object arg(String name) {
        if (args == null) return null;
        for (int i = 0; i + 1 < args.length; i += 2) if (name.equals(args[i])) return args[i + 1];
        return null;
    }

    Object[] args() {
        return args;
    }

    List<Msg> parts() {
        return parts;
    }

    String rawText() {
        return raw;
    }

    /** Every language key used by this text and its arguments (tests: every key exists in every shipped file). */
    public List<String> keys() {
        List<String> out = new ArrayList<>();
        collectKeys(this, out);
        return out;
    }

    private static void collectKeys(Object o, List<String> out) {
        if (o instanceof Msg m) {
            if (m.key != null) out.add(m.key);
            if (m.args != null) for (int i = 1; i < m.args.length; i += 2) collectKeys(m.args[i], out);
            if (m.parts != null) for (Msg p : m.parts) collectKeys(p, out);
        } else if (o instanceof Collection<?> c) {
            for (Object x : c) collectKeys(x, out);
        }
    }

    /** Debug form (key and arguments); readers get {@link Lang#render}. */
    @Override
    public String toString() {
        if (raw != null) return raw;
        if (parts != null) return parts.toString();
        return key + Arrays.toString(args);
    }
}
