// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.config;

import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.source.RecipeTexts;
import io.github.slimefuntojei.source.TextConv;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Language files ({@code plugins/SlimeFunToJEI/lang/*.yml}, MiniMessage). Shipped files are copied on first start and
 * never overwritten; a key missing in a file falls back to the jar's file of the same language, then to
 * {@code en_us}. Placeholders are inserted unparsed (names cannot inject tags). {@code recipe.*} texts become item
 * text in one language (the default); command messages use the sender's client language when a file exists.
 */
public final class Lang implements RecipeTexts {

    public static final List<String> SHIPPED = List.of("en_us", "zh_cn");
    public static final String FALLBACK = "en_us";

    private static final MiniMessage MM = MiniMessage.miniMessage();

    /** One language: the file chain to look keys up in (admin file, jar file of that language, jar en_us). */
    private record Chain(List<YamlConfiguration> files) {
        Object get(String key) {
            for (YamlConfiguration y : files) {
                Object v = y.get(key);
                if (v != null && !(v instanceof org.bukkit.configuration.ConfigurationSection)) return v;
            }
            return null;
        }
    }

    private final String code;
    private final Map<String, Chain> chains;
    private final boolean perPlayer;

    private Lang(String code, Map<String, Chain> chains, boolean perPlayer) {
        this.code = code;
        this.chains = chains;
        this.perPlayer = perPlayer;
    }

    /** Loads every language file; {@code slimefunLang} gives Slimefun's default language for {@code auto}. */
    public static Lang load(Plugin plugin, Settings.Language cfg, Supplier<String> slimefunLang) {
        Logger log = plugin.getLogger();
        File dir = new File(plugin.getDataFolder(), "lang");
        for (String s : SHIPPED) {
            File f = new File(dir, s + ".yml");
            if (!f.exists()) {
                try {
                    plugin.saveResource("lang/" + s + ".yml", false);
                } catch (RuntimeException ex) {
                    log.warning("Could not copy lang/" + s + ".yml: " + ex.getMessage());
                }
            }
        }
        Map<String, YamlConfiguration> jar = new LinkedHashMap<>();
        for (String s : SHIPPED) jar.put(s, jarFile(s));
        Map<String, YamlConfiguration> admin = new LinkedHashMap<>();
        File[] files = dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String c = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
                YamlConfiguration y = new YamlConfiguration();
                try {
                    y.load(f);
                    admin.put(c, y);
                } catch (Exception ex) {
                    log.warning("Language file " + f.getName() + " is not valid YAML and was ignored: " + ex.getMessage());
                }
            }
        }
        String want = cfg.defaultLanguage();
        if (want == null || want.isBlank() || want.equals("auto")) want = fromSlimefun(slimefunLang == null ? null : slimefunLang.get());
        Map<String, Chain> chains = chains(admin, jar);
        if (!chains.containsKey(want)) {
            log.warning("language.default: no language file " + want + ".yml; using " + FALLBACK);
            want = FALLBACK;
        }
        return new Lang(want, chains, cfg.perPlayerMessages());
    }

    /** For tests: languages from YAML texts ({@code code → yaml}), jar files as fallback. */
    public static Lang of(String code, Map<String, String> yaml, boolean perPlayer) {
        Map<String, YamlConfiguration> admin = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : yaml.entrySet()) {
            YamlConfiguration y = new YamlConfiguration();
            try {
                y.loadFromString(e.getValue());
            } catch (Exception ex) {
                throw new IllegalArgumentException(ex);
            }
            admin.put(e.getKey(), y);
        }
        Map<String, YamlConfiguration> jar = new LinkedHashMap<>();
        for (String s : SHIPPED) jar.put(s, jarFile(s));
        return new Lang(code, chains(admin, jar), perPlayer);
    }

    private static Map<String, Chain> chains(Map<String, YamlConfiguration> admin, Map<String, YamlConfiguration> jar) {
        Map<String, Chain> out = new LinkedHashMap<>();
        java.util.Set<String> codes = new java.util.LinkedHashSet<>(jar.keySet());
        codes.addAll(admin.keySet());
        for (String c : codes) {
            List<YamlConfiguration> l = new ArrayList<>(3);
            if (admin.containsKey(c)) l.add(admin.get(c));
            if (jar.containsKey(c)) l.add(jar.get(c));
            if (!c.equals(FALLBACK) && jar.containsKey(FALLBACK)) l.add(jar.get(FALLBACK));
            out.put(c, new Chain(l));
        }
        return out;
    }

    /** The jar's {@code lang/<code>.yml} (empty when absent). */
    public static YamlConfiguration jarFile(String code) {
        YamlConfiguration y = new YamlConfiguration();
        try (InputStream in = Lang.class.getClassLoader().getResourceAsStream("lang/" + code + ".yml")) {
            if (in != null) y.loadFromString(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception ex) {
            // empty
        }
        return y;
    }

    /** {@code zh-*} → {@code zh_cn}, everything else → {@code en_us}. */
    static String fromSlimefun(String sfLang) {
        if (sfLang != null && sfLang.toLowerCase(Locale.ROOT).startsWith("zh")) return "zh_cn";
        return FALLBACK;
    }

    /** Code of the default language (used for every recipe text). */
    public String code() {
        return code;
    }

    /** Language for messages to {@code to}: its client locale when a file exists and per-player messages are on. */
    public String codeFor(CommandSender to) {
        if (!perPlayer || !(to instanceof Player p)) return code;
        try {
            Locale l = p.locale();
            String exact = l.toString().toLowerCase(Locale.ROOT);
            if (chains.containsKey(exact)) return exact;
            String prefix = l.getLanguage().toLowerCase(Locale.ROOT) + "_";
            for (String c : chains.keySet()) if (c.startsWith(prefix)) return c;
        } catch (RuntimeException | LinkageError ignored) {
            // older API: default language
        }
        return code;
    }

    private String raw(String lang, String key) {
        Chain c = chains.getOrDefault(lang, chains.get(code));
        Object v = c == null ? null : c.get(key);
        if (v instanceof List<?> l) return String.join("\n", l.stream().map(String::valueOf).toList());
        return v == null ? key : v.toString();
    }

    private List<String> rawLines(String lang, String key) {
        Chain c = chains.getOrDefault(lang, chains.get(code));
        Object v = c == null ? null : c.get(key);
        if (v instanceof List<?> l) return l.stream().map(String::valueOf).toList();
        return List.of(v == null ? key : v.toString());
    }

    /** Message {@code key} for {@code to}, without prefix. */
    public Component message(CommandSender to, String key, TagResolver... args) {
        return MM.deserialize(raw(codeFor(to), key), TagResolver.resolver(args));
    }

    /** Every line of a list key (e.g. {@code command.help}). */
    public List<Component> lines(CommandSender to, String key, TagResolver... args) {
        List<Component> out = new ArrayList<>();
        for (String s : rawLines(codeFor(to), key)) out.add(MM.deserialize(s, TagResolver.resolver(args)));
        return out;
    }

    /** Sends {@code command.prefix} + message. */
    public void send(CommandSender to, String key, TagResolver... args) {
        Component prefix = MM.deserialize(raw(codeFor(to), "command.prefix"));
        to.sendMessage(prefix.append(message(to, key, args)));
    }

    /** Sends a message without prefix. */
    public void sendPlain(CommandSender to, String key, TagResolver... args) {
        to.sendMessage(message(to, key, args));
    }

    /** {@code key} in the default language as item text: non-italic unless the file says {@code <italic>}. */
    public Text text(String key, TagResolver... args) {
        Component c = Component.text().decoration(TextDecoration.ITALIC, false)
                .append(MM.deserialize(raw(code, key), TagResolver.resolver(args))).build();
        return TextConv.of(c);
    }

    /** {@code key} in the default language as plain text. */
    public String plain(String key, TagResolver... args) {
        return PlainTextComponentSerializer.plainText().serialize(MM.deserialize(raw(code, key), TagResolver.resolver(args)));
    }

    /** {@code m} as plain text in the language of {@code to}. */
    public String render(CommandSender to, Msg m) {
        return render(codeFor(to), m);
    }

    /** {@code m} as plain text in the default language (console log lines). */
    public String render(Msg m) {
        return render(code, m);
    }

    /** {@code m} in language {@code lang} (tests). */
    public String renderIn(String lang, Msg m) {
        return render(lang, m);
    }

    private String render(String lang, Msg m) {
        if (m == null) return "";
        if (m.rawText() != null) return m.rawText();
        if (m.parts() != null) {
            String sep = raw(lang, "detail.separator");
            StringBuilder b = new StringBuilder();
            for (Msg p : m.parts()) {
                String s = render(lang, p);
                if (s.isEmpty()) continue;
                if (!b.isEmpty()) b.append(sep);
                b.append(s);
            }
            return b.toString();
        }
        Object[] a = m.args();
        TagResolver[] r = new TagResolver[a.length / 2];
        for (int i = 0; i + 1 < a.length; i += 2) r[i / 2] = Placeholder.unparsed(String.valueOf(a[i]), value(lang, a[i + 1]));
        return PlainTextComponentSerializer.plainText().serialize(MM.deserialize(raw(lang, m.key()), TagResolver.resolver(r)));
    }

    private String value(String lang, Object v) {
        if (v instanceof Msg m) return render(lang, m);
        if (v instanceof java.util.Collection<?> c) {
            String sep = raw(lang, "detail.list-separator");
            StringBuilder b = new StringBuilder();
            for (Object x : c) {
                if (!b.isEmpty()) b.append(sep);
                b.append(value(lang, x));
            }
            return b.toString();
        }
        if (v instanceof Map<?, ?> map) {
            String sep = raw(lang, "detail.list-separator");
            StringBuilder b = new StringBuilder();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (!b.isEmpty()) b.append(sep);
                b.append(value(lang, e.getKey())).append(' ').append(value(lang, e.getValue()));
            }
            return b.toString();
        }
        return String.valueOf(v);
    }

    /** True when {@code key} exists in the default language chain (tests). */
    public boolean has(String key) {
        Chain c = chains.get(code);
        return c != null && c.get(key) != null;
    }

    /** Every key of a language (tests: identical key sets). */
    public static java.util.Set<String> keys(YamlConfiguration y) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (String k : y.getKeys(true)) if (!y.isConfigurationSection(k)) out.add(k);
        return out;
    }

    public static TagResolver arg(String name, Object value) {
        return Placeholder.unparsed(name, String.valueOf(value));
    }

    public static TagResolver arg(String name, Component value) {
        return Placeholder.component(name, value);
    }

    // ------------------------------------------------------------------ recipe texts

    public Placeholders placeholders() {
        return Placeholders.of(text("recipe.locked-name"), text("recipe.locked-hint"), text("recipe.locked-result-line"),
                text("recipe.unsupported-name"));
    }

    @Override
    public Text craftedIn(String machine) {
        return text("recipe.crafted-in", arg("machine", spaced(raw(code, "recipe.crafted-in"), "machine", machine)));
    }

    @Override
    public Text processedIn(String machine) {
        return text("recipe.processed-in", arg("machine", spaced(raw(code, "recipe.processed-in"), "machine", machine)));
    }

    @Override
    public String machineList(List<String> machines) {
        return String.join(plain("recipe.machine-separator"), machines);
    }

    /**
     * {@code value} for {@code <name>} in {@code template}, with a space added on each side where Han text of the
     * template meets a Latin letter or digit of the value ("需在电力压制机 II 中加工", not "…II中加工").
     */
    static String spaced(String template, String name, String value) {
        if (value == null || value.isEmpty()) return "";
        String tag = "<" + name + ">";
        int at = template == null ? -1 : template.indexOf(tag);
        if (at < 0) return value;
        int before = visibleBefore(template, at), after = visibleAfter(template, at + tag.length());
        StringBuilder b = new StringBuilder(value.length() + 2);
        if (han(before) && latin(value.codePointAt(0))) b.append(' ');
        b.append(value);
        if (han(after) && latin(value.codePointBefore(value.length()))) b.append(' ');
        return b.toString();
    }

    /** Code point of the visible character before {@code end} (MiniMessage tags skipped), or -1. */
    private static int visibleBefore(String s, int end) {
        int i = end;
        while (i > 0) {
            char c = s.charAt(i - 1);
            if (c == '>') {
                int open = s.lastIndexOf('<', i - 1);
                if (open < 0) return c;
                i = open;
                continue;
            }
            return s.codePointBefore(i);
        }
        return -1;
    }

    /** Code point of the visible character from {@code start} on (MiniMessage tags skipped), or -1. */
    private static int visibleAfter(String s, int start) {
        int i = start;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '<') {
                int close = s.indexOf('>', i);
                if (close < 0) return c;
                i = close + 1;
                continue;
            }
            return s.codePointAt(i);
        }
        return -1;
    }

    private static boolean han(int cp) {
        return cp >= 0 && Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN;
    }

    private static boolean latin(int cp) {
        return cp < 128 && Character.isLetterOrDigit(cp);
    }

    @Override
    public Text obtainedBy(String type) {
        return text("recipe.obtained-by", arg("type", type == null ? "" : type));
    }

    @Override
    public Text amount(int count) {
        return text("recipe.amount", arg("count", count));
    }

    @Override
    public Text extraOutputs(List<Text> items) {
        net.kyori.adventure.text.TextComponent.Builder joined = Component.text();
        String sep = plain("recipe.list-separator");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) joined.append(Component.text(sep));
            joined.append(TextConv.component(items.get(i)));
        }
        return text("recipe.extra-outputs", arg("items", joined.build()));
    }

    @Override
    public String defaultTypeName() {
        return plain("recipe.default-type-name");
    }

    @Override
    public Text gridTooLarge() {
        return text("recipe.grid-too-large");
    }
}
