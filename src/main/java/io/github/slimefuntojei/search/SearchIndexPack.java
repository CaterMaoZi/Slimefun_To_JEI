// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.search;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Recipes;
import io.github.slimefuntojei.model.Seg;
import io.github.slimefuntojei.model.Text;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Search index data pack (pure, no Bukkit). JEI and REI only list items from the client's creative tabs, so
 * server-only items (Slimefun items) cannot be searched by name. Vanilla's creative tabs, however, list one enchanted
 * book for every enchantment in the (server-synchronised, data-driven) enchantment registry, and both viewers search
 * tooltips. So the server gets a generated data pack with one <em>marker enchantment</em> per custom item that is a
 * result or an ingredient of an emitted recipe, whose description is the item's name; its book shows up in the item
 * list and is found by the item's name. The payloads then show that item as a book carrying the marker (looking
 * exactly like the real item), so "show recipes" on the searched book finds the recipe.
 *
 * <p>Marker enchantments can never be applied or obtained in survival: {@code supported_items} is an empty list (no
 * tag, so no client can fail on a missing tag), they are in no enchantment tag (enchanting table, loot, trades,
 * treasure, curses …), {@code max_level} 1, {@code weight} 1, no effects, no slots.
 */
public final class SearchIndexPack {

    /** Folder name of the generated pack in {@code <world>/datapacks}. */
    public static final String PACK_DIR = "slimefuntojei_index";
    static final String ENCHANTMENT_DIR = "data/" + MarkerKeys.NAMESPACE + "/enchantment/" + MarkerKeys.PREFIX;

    private SearchIndexPack() {
    }

    /** One custom item in the index: {@code mark} = {@code sf:<id>}, {@code name} its display name. */
    public record Entry(String mark, Text name) {
    }

    /**
     * The index for {@code recipes}: every custom item a viewer can lead somewhere from, i.e. the result of a recipe
     * ("show recipes") or an ingredient of one ("show uses"), sorted by mark; the name is taken from a result when the
     * item is one. Custom items that appear in no recipe get no marker (their book would show nothing).
     */
    public static List<Entry> entries(Collection<Recipe> recipes) {
        Map<String, Entry> byMark = new TreeMap<>();
        for (Recipe r : recipes) add(byMark, r.result());
        for (Recipe r : recipes) {
            for (Ingr i : Recipes.ingredients(r)) {
                if (i instanceof Named n) add(byMark, n.look());
            }
        }
        return List.copyOf(byMark.values());
    }

    private static void add(Map<String, Entry> byMark, Display d) {
        if (d == null || d.mark() == null || d.mark().key() == null || d.name() == null) return;
        byMark.putIfAbsent(d.mark().key(), new Entry(d.mark().key(), d.name()));
    }

    /** The pack's files (relative path with '/' → bytes), the number of markers and the entries left out. */
    public record Pack(SortedMap<String, byte[]> files, int entries, List<String> skipped) {
    }

    /**
     * All files of the pack for {@code entries} (deduplicated by mark; entries without a usable name are skipped).
     * {@code format} is the server's data pack format major; {@code description} / {@code readme} come from the
     * language file.
     */
    public static Pack files(Collection<Entry> entries, int format, String description, String readme) {
        SortedMap<String, byte[]> out = new TreeMap<>();
        List<String> skipped = new ArrayList<>();
        Map<String, String> pathOwner = new HashMap<>();
        Set<String> seen = new HashSet<>();
        int n = 0;
        for (Entry e : entries) {
            if (e == null || e.mark() == null || !seen.add(e.mark())) continue;
            String desc = descriptionJson(e.name());
            if (desc == null) {
                skipped.add(e.mark() + ": no plain name");
                continue;
            }
            String path = MarkerKeys.enchantmentPath(e.mark());
            String owner = pathOwner.putIfAbsent(path, e.mark());
            if (owner != null) {
                skipped.add(e.mark() + ": id collides with " + owner);
                continue;
            }
            out.put(ENCHANTMENT_DIR + path.substring(MarkerKeys.PREFIX.length()) + ".json", utf8(enchantmentJson(desc)));
            n++;
        }
        out.put("pack.mcmeta", utf8(packMcmeta(format, description == null ? "SlimeFunToJEI search index" : description)));
        out.put("README.txt", utf8(readme == null ? "" : readme.endsWith("\n") ? readme : readme + "\n"));
        return new Pack(out, n, skipped);
    }

    /**
     * The enchantment JSON (keys sorted, ASCII only). Field set = {@code Enchantment.DIRECT_CODEC} (1.21+): required
     * {@code description}, {@code supported_items}, {@code weight} (1..1024), {@code max_level} (1..255),
     * {@code min_cost}/{@code max_cost}, {@code anvil_cost} (≥0), {@code slots}; optional fields are left out.
     */
    static String enchantmentJson(String descriptionJson) {
        return "{\n"
                + "  \"anvil_cost\": 1,\n"
                + "  \"description\": " + descriptionJson + ",\n"
                + "  \"max_cost\": {\n    \"base\": 1,\n    \"per_level_above_first\": 0\n  },\n"
                + "  \"max_level\": 1,\n"
                + "  \"min_cost\": {\n    \"base\": 1,\n    \"per_level_above_first\": 0\n  },\n"
                + "  \"slots\": [],\n"
                + "  \"supported_items\": [],\n"
                + "  \"weight\": 1\n"
                + "}\n";
    }

    /**
     * Text component JSON of an item name with its colours only (no decorations: it is shown as a tooltip line). Null
     * when the name is missing, empty, obfuscated or contains a translation.
     */
    static String descriptionJson(Text name) {
        if (name == null) return null;
        List<Seg> segs = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        for (Seg s : name.segs()) {
            if (s.translate() != null || s.obfuscated() == 1) return null;
            if (s.text().isEmpty()) continue;
            if (s.text().indexOf('§') >= 0) return null;
            segs.add(s);
            plain.append(s.text());
        }
        if (plain.toString().isBlank()) return null;
        List<String[]> runs = new ArrayList<>();
        for (Seg s : segs) {
            if (!runs.isEmpty() && Objects.equals(runs.get(runs.size() - 1)[1], s.color())) {
                runs.get(runs.size() - 1)[0] += s.text();
            } else {
                runs.add(new String[]{s.text(), s.color()});
            }
        }
        if (runs.size() == 1) return part(runs.get(0)[0], runs.get(0)[1]);
        StringBuilder b = new StringBuilder("{\"extra\": [");
        for (int i = 0; i < runs.size(); i++) {
            if (i > 0) b.append(", ");
            b.append(part(runs.get(i)[0], runs.get(i)[1]));
        }
        return b.append("], \"text\": \"\"}").toString();
    }

    private static String part(String text, String color) {
        StringBuilder b = new StringBuilder("{");
        if (color != null) b.append("\"color\": ").append(quote(color.toLowerCase(Locale.ROOT))).append(", ");
        return b.append("\"text\": ").append(quote(text)).append('}').toString();
    }

    /**
     * pack.mcmeta: {@code min_format}/{@code max_format} for formats ≥ 82 (1.21.9+, decoded offline for 107),
     * {@code pack_format} before that.
     */
    static String packMcmeta(int format, String description) {
        String versions = format >= 82
                ? "    \"max_format\": " + format + ",\n    \"min_format\": " + format + "\n"
                : "    \"pack_format\": " + format + "\n";
        return "{\n  \"pack\": {\n    \"description\": " + quote(description) + ",\n" + versions + "  }\n}\n";
    }

    /** JSON string literal, ASCII only (everything else as {@code \\uXXXX}). */
    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (ch < 0x20 || ch > 0x7E) b.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    else b.append(ch);
                }
            }
        }
        return b.append('"').toString();
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ writing

    /** What {@link #write} did. */
    public record Written(int written, int deleted) {
        public boolean changed() {
            return written + deleted > 0;
        }
    }

    /**
     * Brings {@code packDir} to exactly {@code files}: only files whose bytes differ are rewritten, each through a
     * temporary {@code *.tmp} sibling and an atomic rename (Minecraft only reads {@code *.json} / {@code pack.mcmeta},
     * so a half-written file is never loaded); marker files no longer wanted (only below the marker folder) are
     * deleted; {@code pack.mcmeta} is written last. Nothing outside {@code packDir} is touched.
     */
    public static Written write(Path packDir, SortedMap<String, byte[]> files) throws IOException {
        Path dir = packDir.toAbsolutePath().normalize();
        Files.createDirectories(dir);
        int written = 0, deleted = 0;
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (e.getKey().equals("pack.mcmeta")) continue;
            if (writeIfChanged(dir, e.getKey(), e.getValue())) written++;
        }
        Path root = inside(dir, ENCHANTMENT_DIR);
        if (Files.isDirectory(root)) {
            List<Path> all;
            try (Stream<Path> s = Files.walk(root)) {
                all = s.sorted(Comparator.reverseOrder()).toList();
            }
            for (Path p : all) {
                if (Files.isRegularFile(p)) {
                    String rel = dir.relativize(p).toString().replace('\\', '/');
                    if (!files.containsKey(rel)) {
                        Files.delete(p);
                        if (!rel.endsWith(".tmp")) deleted++;
                    }
                } else if (Files.isDirectory(p) && !p.equals(root)) {
                    try (Stream<Path> s = Files.list(p)) {
                        if (s.findAny().isEmpty()) Files.delete(p);
                    }
                }
            }
        }
        byte[] meta = files.get("pack.mcmeta");
        if (meta != null && writeIfChanged(dir, "pack.mcmeta", meta)) written++;
        return new Written(written, deleted);
    }

    private static Path inside(Path dir, String rel) throws IOException {
        Path p = dir.resolve(rel).normalize();
        if (!p.startsWith(dir) || p.equals(dir)) throw new IOException("path outside the pack: " + rel);
        return p;
    }

    private static boolean writeIfChanged(Path dir, String rel, byte[] data) throws IOException {
        Path f = inside(dir, rel);
        if (Files.isRegularFile(f) && Arrays.equals(Files.readAllBytes(f), data)) return false;
        Files.createDirectories(f.getParent());
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.write(tmp, data);
        try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
        return true;
    }
}
