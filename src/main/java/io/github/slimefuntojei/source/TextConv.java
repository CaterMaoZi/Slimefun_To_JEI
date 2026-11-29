// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Adventure components ↔ {@link Text}: flattened runs with their effective (inherited) style. */
public final class TextConv {

    private TextConv() {
    }

    public static Text of(Component c) {
        List<Seg> out = new ArrayList<>();
        flatten(c, null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, out);
        if (out.isEmpty()) out.add(new Seg("", null, null, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET, Seg.UNSET));
        return new Text(out).merged();
    }

    private static void flatten(Component c, String color, byte bold, byte italic, byte under, byte strike, byte obf,
                                List<Seg> out) {
        if (c == null || out.size() > 64) return;
        TextColor tc = c.color();
        if (tc != null) color = colorName(tc);
        bold = state(c, TextDecoration.BOLD, bold);
        italic = state(c, TextDecoration.ITALIC, italic);
        under = state(c, TextDecoration.UNDERLINED, under);
        strike = state(c, TextDecoration.STRIKETHROUGH, strike);
        obf = state(c, TextDecoration.OBFUSCATED, obf);
        if (c instanceof TextComponent t) {
            if (!t.content().isEmpty()) out.add(new Seg(t.content(), null, color, bold, italic, under, strike, obf));
        } else if (c instanceof TranslatableComponent t && t.arguments().isEmpty()) {
            out.add(new Seg(null, t.key(), color, bold, italic, under, strike, obf));
        } else {
            String plain = PlainTextComponentSerializer.plainText().serialize(c.children(List.of()));
            if (!plain.isEmpty()) out.add(new Seg(plain, null, color, bold, italic, under, strike, obf));
        }
        for (Component child : c.children()) flatten(child, color, bold, italic, under, strike, obf, out);
    }

    private static byte state(Component c, TextDecoration d, byte inherited) {
        return switch (c.decoration(d)) {
            case TRUE -> 1;
            case FALSE -> 0;
            default -> inherited;
        };
    }

    static String colorName(TextColor tc) {
        if (tc instanceof NamedTextColor n) {
            String k = NamedTextColor.NAMES.key(n);
            if (k != null) return k;
        }
        return tc.asHexString().toUpperCase(Locale.ROOT);
    }

    /** {@link Text} back to an Adventure component (one child per run, styles as stored). */
    public static Component component(Text t) {
        TextComponent.Builder root = Component.text();
        for (Seg seg : t.segs()) {
            Component c = seg.translate() != null ? Component.translatable(seg.translate()) : Component.text(seg.text());
            TextColor color = color(seg.color());
            if (color != null) c = c.color(color);
            c = deco(c, TextDecoration.BOLD, seg.bold());
            c = deco(c, TextDecoration.ITALIC, seg.italic());
            c = deco(c, TextDecoration.UNDERLINED, seg.underlined());
            c = deco(c, TextDecoration.STRIKETHROUGH, seg.strikethrough());
            c = deco(c, TextDecoration.OBFUSCATED, seg.obfuscated());
            root.append(c);
        }
        return root.build();
    }

    private static Component deco(Component c, TextDecoration d, byte state) {
        return state == Seg.UNSET ? c : c.decoration(d, state == 1);
    }

    private static TextColor color(String name) {
        if (name == null) return null;
        if (name.startsWith("#")) return TextColor.fromHexString(name);
        return NamedTextColor.NAMES.value(name);
    }
}
