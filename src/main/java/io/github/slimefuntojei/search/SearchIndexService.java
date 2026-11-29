// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.search;

import io.github.slimefuntojei.ids.NativeIds;
import io.github.slimefuntojei.ids.Verified;
import io.github.slimefuntojei.model.RecipeSet;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps {@code <main world>/datapacks/slimefuntojei_index/} in line with the emitted recipes and reports which marker
 * enchantments the running server already has (they are loaded at server start, so a changed pack takes effect after
 * the next restart). Main / global region thread.
 */
public final class SearchIndexService {

    /**
     * Live markers (enchantment key → server network id), whether the pack changed, its size, a log line and (when
     * markers are live) every key of the server's enchantment registry in network-id order (for payload dumps: the
     * offline decoder rebuilds the client's registry from it).
     */
    public record Result(Map<String, Integer> liveMarkers, boolean packChanged, int entries, String summary,
                         List<String> enchantmentOrder) {
        public static final Result OFF = new Result(Map.of(), false, 0, "search index: off", List.of());
    }

    /** Texts for the pack (from the language file). */
    public record Texts(String description, String readme) {
    }

    private final Logger log;
    private final Verified verified;
    private final boolean allowUnverified;
    private final ToIntFunction<Predicate<String>> talismanGuard;
    private boolean guarded;

    public SearchIndexService(Logger log, Verified v, boolean allowUnverified, ToIntFunction<Predicate<String>> talismanGuard) {
        this.log = log;
        this.verified = v;
        this.allowUnverified = allowUnverified;
        this.talismanGuard = talismanGuard;
    }

    /** Writes the pack when its content changed and returns the live markers for the current index. */
    public Result update(RecipeSet set, Texts texts) {
        List<SearchIndexPack.Entry> entries = SearchIndexPack.entries(set.recipes());
        String written = "unchanged";
        boolean changed = false;
        try {
            int format = NativeIds.dataPackFormat();
            if (!allowUnverified && !verified.datapackFormats().contains(format)) {
                written = "not written: data pack format " + format + " is not verified";
            } else if (!allowUnverified && verified.searchMarkers().isEmpty()) {
                written = "not written: no client version has verified search markers in this build";
            } else {
                Path dir = NativeIds.datapackDir().resolve(SearchIndexPack.PACK_DIR);
                SearchIndexPack.Pack pack = SearchIndexPack.files(entries, format, texts.description(), texts.readme());
                SearchIndexPack.Written w = SearchIndexPack.write(dir, pack.files());
                if (w.changed()) {
                    changed = true;
                    written = w.written() + " files written, " + w.deleted() + " removed (" + pack.entries()
                            + " markers; loaded at the next server start)";
                    log.info("Search index pack " + dir + ": " + written);
                }
                if (!pack.skipped().isEmpty()) {
                    log.info("Search index skipped " + pack.skipped().size() + ": "
                            + pack.skipped().subList(0, Math.min(5, pack.skipped().size())));
                }
            }
        } catch (Throwable t) {
            written = "not written: " + t;
            log.log(Level.WARNING, "Could not write the search index pack", t);
        }
        Map<String, Integer> live = new HashMap<>();
        List<String> order = List.of();
        String summary;
        try {
            Map<String, Integer> registry = NativeIds.enchantmentIds();
            String[] byId = new String[registry.size()];
            boolean dense = true;
            for (Map.Entry<String, Integer> e : registry.entrySet()) {
                int id = e.getValue();
                if (id < 0 || id >= byId.length || byId[id] != null) dense = false;
                else byId[id] = e.getKey();
            }
            if (dense) order = List.of(byId);
            for (SearchIndexPack.Entry e : entries) {
                String key = MarkerKeys.enchantmentKey(e.mark());
                Integer id = registry.get(key);
                if (id != null) live.put(key, id);
            }
            long stale = registry.keySet().stream().filter(MarkerKeys::isMarker).count() - live.size();
            summary = "search index: " + entries.size() + " items, " + live.size() + " markers loaded"
                    + (stale > 0 ? " (+" + stale + " unused)" : "") + ", pack " + written;
            if (!live.isEmpty() && talismanGuard != null && !guarded) {
                int off = talismanGuard.applyAsInt(MarkerKeys::isMarker);
                guarded = true;
                if (off > 0) log.info("Turned off " + off + " Magician Talisman settings for search markers (in memory)");
            }
        } catch (Throwable t) {
            summary = "search index: markers unavailable (" + t + ")";
            log.log(Level.FINE, "Could not read the enchantment registry; search markers are not used", t);
            live.clear();
            order = List.of();
        }
        return new Result(Map.copyOf(live), changed, entries.size(), summary, live.isEmpty() ? List.of() : order);
    }
}
