// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

/**
 * One run of styled text with its effective style. Exactly one of {@code text} / {@code translate} is non-null.
 * Style flags are tri-state: {@link #UNSET} (inherit / client default), 0 (false) or 1 (true). {@code color} is a
 * vanilla colour name ({@code gold}) or {@code #RRGGBB}, null for "no colour".
 */
public record Seg(String text, String translate, String color, byte bold, byte italic, byte underlined,
                  byte strikethrough, byte obfuscated) {

    public static final byte UNSET = -1;

    public Seg {
        if (text == null && translate == null) text = "";
        if (text != null && translate != null) translate = null;
    }

    /** Plain text with a colour and an explicit italic state, every other flag unset. */
    public static Seg plain(String text, String color, byte italic) {
        return new Seg(text, null, color, UNSET, italic, UNSET, UNSET, UNSET);
    }

    /** Same text and translation key with {@code italic} where it was unset. */
    public Seg withDefaultItalic(byte italic) {
        return this.italic != UNSET ? this : new Seg(text, translate, color, bold, italic, underlined, strikethrough, obfuscated);
    }

    boolean sameStyle(Seg o) {
        return java.util.Objects.equals(color, o.color) && bold == o.bold && italic == o.italic
                && underlined == o.underlined && strikethrough == o.strikethrough && obfuscated == o.obfuscated;
    }
}
