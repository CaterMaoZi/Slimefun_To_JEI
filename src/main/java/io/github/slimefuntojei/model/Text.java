// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Styled text (an item name or one lore line): a flat list of {@link Seg runs}. */
public record Text(List<Seg> segs) {

    /** Vanilla colour codes {@code 0-9a-f} in order. */
    public static final String CODES = "0123456789abcdef";
    /** Vanilla colour names in code order. */
    public static final List<String> COLOR_NAMES = List.of("black", "dark_blue", "dark_green", "dark_aqua", "dark_red",
            "dark_purple", "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white");

    public Text {
        segs = List.copyOf(segs);
    }

    /** Unstyled, non-italic text. */
    public static Text of(String plain) {
        return new Text(List.of(Seg.plain(plain == null ? "" : plain, null, (byte) 0)));
    }

    /** Plain content without styles, for logs, search descriptions and tests. */
    public String plain() {
        StringBuilder b = new StringBuilder();
        for (Seg s : segs) b.append(s.text() != null ? s.text() : "[" + s.translate() + "]");
        return b.toString();
    }

    public boolean isEmpty() {
        for (Seg s : segs) if (s.translate() != null || !s.text().isEmpty()) return false;
        return true;
    }

    /** Copy whose runs without an explicit italic state get {@code italic}. */
    public Text withDefaultItalic(byte italic) {
        List<Seg> out = new ArrayList<>(segs.size());
        for (Seg s : segs) out.add(s.withDefaultItalic(italic));
        return new Text(out);
    }

    /**
     * Legacy formatted text ({@code &} or {@code §} codes, {@code &x&R&R&G&G&B&B} hex). Like Bukkit's legacy
     * conversion the result is never italic unless {@code &o} asks for it; a colour code resets decorations.
     */
    public static Text legacy(String s) {
        List<Seg> out = new ArrayList<>();
        if (s == null) s = "";
        String color = null;
        byte bold = Seg.UNSET, italic = 0, under = Seg.UNSET, strike = Seg.UNSET, obf = Seg.UNSET;
        StringBuilder run = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < s.length()) {
                char k = Character.toLowerCase(s.charAt(i + 1));
                String hex = k == 'x' ? hexAt(s, i + 2) : null;
                String named = CODES.indexOf(k) >= 0 ? COLOR_NAMES.get(CODES.indexOf(k)) : null;
                boolean deco = "klmnor".indexOf(k) >= 0;
                if (hex != null || named != null || deco) {
                    if (run.length() > 0) {
                        out.add(new Seg(run.toString(), null, color, bold, italic, under, strike, obf));
                        run.setLength(0);
                    }
                    if (hex != null || named != null) {
                        color = hex != null ? hex : named;
                        bold = Seg.UNSET;
                        italic = 0;
                        under = Seg.UNSET;
                        strike = Seg.UNSET;
                        obf = Seg.UNSET;
                        i += hex != null ? 13 : 1;
                    } else {
                        switch (k) {
                            case 'k' -> obf = 1;
                            case 'l' -> bold = 1;
                            case 'm' -> strike = 1;
                            case 'n' -> under = 1;
                            case 'o' -> italic = 1;
                            default -> {
                                color = null;
                                bold = Seg.UNSET;
                                italic = 0;
                                under = Seg.UNSET;
                                strike = Seg.UNSET;
                                obf = Seg.UNSET;
                            }
                        }
                        i += 1;
                    }
                    continue;
                }
            }
            run.append(c);
        }
        if (run.length() > 0 || out.isEmpty()) out.add(new Seg(run.toString(), null, color, bold, italic, under, strike, obf));
        return new Text(out);
    }

    /** Plain text of a legacy string with every colour / format code removed. */
    public static String stripLegacy(String s) {
        return legacy(s).plain().strip();
    }

    private static String hexAt(String s, int from) {
        if (from + 12 > s.length()) return null;
        StringBuilder hex = new StringBuilder("#");
        for (int j = 0; j < 6; j++) {
            char m = s.charAt(from + j * 2);
            char d = Character.toLowerCase(s.charAt(from + j * 2 + 1));
            if ((m != '&' && m != '§') || Character.digit(d, 16) < 0) return null;
            hex.append(d);
        }
        return hex.toString().toUpperCase(Locale.ROOT);
    }

    /** Joins neighbouring runs with the same style (legacy conversions split text a lot). */
    public Text merged() {
        List<Seg> out = new ArrayList<>(segs.size());
        for (Seg s : segs) {
            if (!out.isEmpty()) {
                Seg p = out.get(out.size() - 1);
                if (p.translate() == null && s.translate() == null && p.sameStyle(s)) {
                    out.set(out.size() - 1, new Seg(p.text() + s.text(), null, p.color(), p.bold(), p.italic(),
                            p.underlined(), p.strikethrough(), p.obfuscated()));
                    continue;
                }
            }
            out.add(s);
        }
        return new Text(out);
    }
}
