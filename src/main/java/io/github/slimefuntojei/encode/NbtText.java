// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Text;

import java.util.List;

/**
 * Text component as network NBT ({@code ComponentSerialization.STREAM_CODEC}): tag type + unnamed payload.
 * Compact form when possible: one string tag with legacy formatting codes, which the client applies while rendering
 * ({@code StringDecomposer.iterateFormatted}; a colour code also clears the default italic of names and lore). Text the
 * codes cannot express exactly (hex colours, translations, inherited italic) uses the structured compound form.
 */
public final class NbtText {

    static final int TAG_END = 0, TAG_BYTE = 1, TAG_STRING = 8, TAG_LIST = 9, TAG_COMPOUND = 10;
    /** Code that stands for "no colour" in an item name (white) and in lore (dark purple). */
    public static final char NAME_DEFAULT = 'f', LORE_DEFAULT = '5';

    private NbtText() {
    }

    public static byte[] encode(Text t, char defaultColor) {
        String legacy = legacy(t, defaultColor);
        if (legacy != null) {
            Out o = new Out();
            o.writeByte(TAG_STRING);
            o.writeNbtString(legacy);
            return o.toByteArray();
        }
        return structured(t);
    }

    /** Legacy-coded string for {@code t}, or null when it cannot be represented exactly. */
    static String legacy(Text t, char defaultColor) {
        StringBuilder b = new StringBuilder();
        for (Seg s : t.segs()) {
            if (s.translate() != null || s.text().indexOf('§') >= 0 || s.italic() < 0) return null;
            if (s.text().isEmpty()) continue;
            char code = defaultColor;
            if (s.color() != null) {
                int i = Text.COLOR_NAMES.indexOf(s.color());
                if (i < 0) return null;                    // hex colour
                code = Text.CODES.charAt(i);
            }
            b.append('§').append(code);                   // colour code: resets decorations and italic
            if (s.obfuscated() == 1) b.append("§k");
            if (s.bold() == 1) b.append("§l");
            if (s.strikethrough() == 1) b.append("§m");
            if (s.underlined() == 1) b.append("§n");
            if (s.italic() == 1) b.append("§o");
            b.append(s.text());
        }
        return b.length() == 0 ? null : b.toString();
    }

    static byte[] structured(Text t) {
        Out o = new Out();
        o.writeByte(TAG_COMPOUND);
        List<Seg> segs = t.segs();
        if (segs.size() == 1) {
            segBody(o, segs.get(0), false);
        } else {
            boolean allNotItalic = true;
            for (Seg s : segs) allNotItalic &= s.italic() == 0;
            stringField(o, "text", "");
            if (allNotItalic) byteField(o, "italic", 0);
            o.writeByte(TAG_LIST);
            o.writeNbtString("extra");
            o.writeByte(TAG_COMPOUND);
            o.writeInt(segs.size());
            for (Seg s : segs) segBody(o, s, allNotItalic);
            o.writeByte(TAG_END);
        }
        return o.toByteArray();
    }

    /** Compound payload (fields + end tag) of one segment. */
    private static void segBody(Out o, Seg s, boolean skipItalicFalse) {
        if (s.translate() != null) stringField(o, "translate", s.translate());
        else stringField(o, "text", s.text());
        if (s.color() != null) stringField(o, "color", s.color());
        if (s.bold() >= 0) byteField(o, "bold", s.bold());
        if (s.italic() >= 0 && !(skipItalicFalse && s.italic() == 0)) byteField(o, "italic", s.italic());
        if (s.underlined() >= 0) byteField(o, "underlined", s.underlined());
        if (s.strikethrough() >= 0) byteField(o, "strikethrough", s.strikethrough());
        if (s.obfuscated() >= 0) byteField(o, "obfuscated", s.obfuscated());
        o.writeByte(TAG_END);
    }

    private static void stringField(Out o, String key, String value) {
        o.writeByte(TAG_STRING);
        o.writeNbtString(key);
        o.writeNbtString(value);
    }

    private static void byteField(Out o, String key, int value) {
        o.writeByte(TAG_BYTE);
        o.writeNbtString(key);
        o.writeByte(value);
    }
}
