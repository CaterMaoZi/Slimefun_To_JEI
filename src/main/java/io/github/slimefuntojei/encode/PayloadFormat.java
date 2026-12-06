// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.RecipeSet;
import io.github.slimefuntojei.model.Shapeless;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Custom-payload formats that carry recipes: channel, the client protocols whose recipe wire layout the encoder
 * knows, and the framing around the shared recipe bodies.
 *
 * <p>{@link #FABRIC_RECIPE_SYNC} and {@link #NEOFORGE_RECIPE_CONTENT} share the recipe bodies
 * ({@link RecipeBodyEncoder}); only the framing and the ingredient dialect differ.
 */
public enum PayloadFormat {

    /**
     * Fabric API {@code fabric:recipe_sync}: {@code VarInt groups}, per serializer {@code utf serializerId, VarInt n,
     * n × (utf recipeId + body)}. Unknown serializers make the client skip the whole payload; JEI marks every
     * {@code minecraft:*} serializer as synced. Ids must be unique (26.3 JEI builds a registry from them).
     */
    FABRIC_RECIPE_SYNC("fabric:recipe_sync", 773, 777) {
        @Override
        IngredientDialect dialect(boolean namedIngredients) {
            return IngredientDialect.FABRIC_COMPONENTS;
        }

        @Override
        byte[] frame(int protocol, List<CompiledPayload.Entry> entries, LockView locked) {
            Map<String, List<CompiledPayload.Entry>> groups = groups(entries);
            Out out = new Out(1 << 16);
            out.writeVarInt(groups.size());
            for (Map.Entry<String, List<CompiledPayload.Entry>> g : groups.entrySet()) {
                out.writeUtf(g.getKey());
                out.writeVarInt(g.getValue().size());
                for (CompiledPayload.Entry e : g.getValue()) {
                    out.writeUtf(e.id());
                    out.writeBytes(e.lockable() && locked.locked(e.lockKey()) ? e.locked() : e.open());
                }
            }
            return out.toByteArray();
        }

        @Override
        int worstCaseSize(int protocol, List<CompiledPayload.Entry> entries) {
            int n = 5;
            for (Map.Entry<String, List<CompiledPayload.Entry>> g : groups(entries).entrySet()) {
                n += groupOverhead(g.getKey());
                for (CompiledPayload.Entry e : g.getValue()) n += entryWorstSize(e);
            }
            return n;
        }

        @Override
        int entryWorstSize(CompiledPayload.Entry e) {
            return Out.utf(e.id()).length + Math.max(e.open().length, e.locked() == null ? 0 : e.locked().length);
        }

        @Override
        int groupOverhead(String serializer) {
            return Out.utf(serializer).length + 5;
        }
    },

    /**
     * NeoForge {@code neoforge:recipe_content} (NeoForge 21.4 / 1.21.4 → 26.3): {@code VarInt nTypes, nTypes × VarInt
     * recipeTypeId} (a set; never empty), then {@code VarInt nRecipes} and per recipe {@code utf recipeId, VarInt
     * serializerId, body} ({@code RecipeHolder.STREAM_CODEC}). Serializer and type ids are the client's numbers from
     * {@link NeoForgeTables}. Unlike Fabric there is no "skip unknown" path: any wrong number disconnects the client.
     * Ingredients are plain item lists ({@link IngredientDialect#PLAIN}); {@link IngredientDialect#NEOFORGE_COMPONENTS}
     * only where the named-ingredient encoding was verified.
     */
    NEOFORGE_RECIPE_CONTENT("neoforge:recipe_content", NeoForgeTables.MIN_PROTOCOL, NeoForgeTables.MAX_PROTOCOL) {
        @Override
        IngredientDialect dialect(boolean namedIngredients) {
            return namedIngredients ? IngredientDialect.NEOFORGE_COMPONENTS : IngredientDialect.PLAIN;
        }

        @Override
        void check(int protocol, Recipe r) {
            if (NeoForgeTables.serializerId(protocol, r.serializer()) < 0 || NeoForgeTables.typeOf(r.serializer()) == null
                    || NeoForgeTables.recipeTypeId(protocol, NeoForgeTables.typeOf(r.serializer())) < 0) {
                throw new IllegalArgumentException("no NeoForge serializer / type id for " + r.serializer() + " on " + protocol);
            }
        }

        @Override
        byte[] frame(int protocol, List<CompiledPayload.Entry> entries, LockView locked) {
            Out out = new Out(1 << 16);
            List<String> types = NeoForgeTables.syncedTypes(protocol);
            out.writeVarInt(types.size());
            for (String t : types) out.writeVarInt(NeoForgeTables.recipeTypeId(protocol, t));
            out.writeVarInt(entries.size());
            for (List<CompiledPayload.Entry> g : groups(entries).values()) {
                for (CompiledPayload.Entry e : g) {
                    out.writeUtf(e.id());
                    out.writeVarInt(NeoForgeTables.serializerId(protocol, e.serializer()));
                    out.writeBytes(e.lockable() && locked.locked(e.lockKey()) ? e.locked() : e.open());
                }
            }
            return out.toByteArray();
        }

        @Override
        int worstCaseSize(int protocol, List<CompiledPayload.Entry> entries) {
            int n = 5 + 5 * NeoForgeTables.syncedTypes(protocol).size() + 5;
            for (CompiledPayload.Entry e : entries) n += entryWorstSize(e);
            return n;
        }

        @Override
        int entryWorstSize(CompiledPayload.Entry e) {
            return Out.utf(e.id()).length + 5 + Math.max(e.open().length, e.locked() == null ? 0 : e.locked().length);
        }

        @Override
        int groupOverhead(String serializer) {
            return 0;
        }
    };

    /** Serializer order of the payload groups (any order is valid; fixed for reproducible dumps). */
    public static final List<String> SERIALIZERS = List.of("minecraft:crafting_shaped", "minecraft:crafting_shapeless",
            "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking",
            "minecraft:stonecutting", "minecraft:smithing_transform");

    /** Hard cap: clients and proxies reject custom payloads over 1 MiB (1048576); room for the packet framing. */
    public static final int MAX_ALLOWED_BYTES = 1_040_000;
    /** Bounded logical payload for the verified Fabric 26.3 split transport (client maximum: 64 MiB). */
    public static final int MAX_FABRIC_LARGE_BYTES = 8 * 1024 * 1024;

    private final String channel;
    private final int minProtocol, maxProtocol;

    PayloadFormat(String channel, int minProtocol, int maxProtocol) {
        this.channel = channel;
        this.minProtocol = minProtocol;
        this.maxProtocol = maxProtocol;
    }

    /** Custom payload channel id. */
    public String channel() {
        return channel;
    }

    /** True when the encoder knows the recipe wire layout of this client protocol (not: verified). */
    public boolean supports(int clientProtocol) {
        return clientProtocol >= minProtocol && clientProtocol <= maxProtocol;
    }

    abstract IngredientDialect dialect(boolean namedIngredients);

    /** Throws {@link IllegalArgumentException} when this format cannot carry {@code r} for {@code protocol}. */
    void check(int protocol, Recipe r) {
    }

    abstract byte[] frame(int protocol, List<CompiledPayload.Entry> entries, LockView locked);

    abstract int worstCaseSize(int protocol, List<CompiledPayload.Entry> entries);

    /** Worst-case bytes one entry adds (id + framing + its larger body). */
    abstract int entryWorstSize(CompiledPayload.Entry e);

    /** Bytes a serializer group adds once it has an entry. */
    abstract int groupOverhead(String serializer);

    static Map<String, List<CompiledPayload.Entry>> groups(List<CompiledPayload.Entry> entries) {
        Map<String, List<CompiledPayload.Entry>> g = new LinkedHashMap<>();
        for (String s : SERIALIZERS) g.put(s, new ArrayList<>());
        for (CompiledPayload.Entry e : entries) g.computeIfAbsent(e.serializer(), k -> new ArrayList<>()).add(e);
        g.values().removeIf(List::isEmpty);
        return g;
    }

    /**
     * Encodes every recipe of {@code set} for the client of {@code ids}; recipes that cannot be encoded are skipped
     * and reported. A recipe whose result has a live marker ({@link IdTable#enchantment}) is encoded with the marker
     * book as its result, plus (with {@link SearchOptions#realResults}) once more with the real result under its own
     * id; the marker variant then gets the id {@code slimefuntojei:search/<namespace>/<path>}.
     *
     * <p>Machine work (optional recipes) is counted per recipe: {@link CompiledPayload#optionalTotal} counts the ones
     * this client version can be sent, {@link CompiledPayload#optionalUnencodable} the ones it cannot (items it does
     * not have). A level without machine work ({@link Detail#optionalRecipes} false) still checks them for that count.
     */
    public CompiledPayload compile(RecipeSet set, IdTable ids, Detail d, SearchOptions s, Placeholders ph,
                                   boolean namedIngredients) {
        if (!supports(ids.protocol())) throw new IllegalArgumentException(name() + " does not support protocol " + ids.protocol());
        SearchOptions search = s == null ? SearchOptions.DEFAULT : s;
        RecipeBodyEncoder enc = new RecipeBodyEncoder(ids.wire(), new ComponentDialect(ids), dialect(namedIngredients),
                ids, d, ph);
        RecipeBodyEncoder probe = null;                   // counts machine work on a level that leaves it out
        List<CompiledPayload.Entry> entries = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Recipe r : set.recipes()) seen.add(r.id());
        Set<String> written = new HashSet<>();
        int skipped = 0, markedResults = 0, optionalTotal = 0, optionalUnencodable = 0;
        String firstOptionalProblem = null;
        for (Recipe r : set.recipes()) {
            boolean optional = r instanceof Shapeless sl && sl.optional();
            if (optional && !d.optionalRecipes()) {
                if (probe == null) probe = new RecipeBodyEncoder(ids.wire(), new ComponentDialect(ids),
                        dialect(namedIngredients), ids, d, ph);
                try {
                    checkCommon(ids.protocol(), r);
                    probe.encode(r, -1);
                    optionalTotal++;
                } catch (RuntimeException ex) {
                    optionalUnencodable++;
                    if (firstOptionalProblem == null) firstOptionalProblem = r.id() + ": " + ex.getMessage();
                }
                continue;
            }
            try {
                checkCommon(ids.protocol(), r);
                if (!written.add(r.id())) throw new IllegalArgumentException("duplicate id");
                int mk = enc.marker(r.result());
                List<CompiledPayload.Entry> made = new ArrayList<>(2);
                if (mk < 0 || search.realResults()) {
                    RecipeBodyEncoder.Bodies b = enc.encode(r, -1);
                    made.add(new CompiledPayload.Entry(r.id(), r.serializer(), b.open(), b.locked(), r.lockKey(), optional,
                            false, r.id()));
                }
                if (mk >= 0) {
                    RecipeBodyEncoder.Bodies b = enc.encode(r, mk);
                    String id = made.isEmpty() ? r.id() : searchId(r.id(), seen);
                    made.add(new CompiledPayload.Entry(id, r.serializer(), b.open(), b.locked(), r.lockKey(), optional, true,
                            r.id()));
                    markedResults++;
                }
                entries.addAll(made);
                if (optional) optionalTotal++;
            } catch (RuntimeException ex) {
                skipped++;
                if (problems.size() < 50) problems.add(r.id() + ": " + ex.getMessage());
                if (optional) {
                    optionalUnencodable++;
                    if (firstOptionalProblem == null) firstOptionalProblem = r.id() + ": " + ex.getMessage();
                }
            }
        }
        return new CompiledPayload(this, ids.protocol(), entries, skipped, problems, d, markedResults, enc.markedIngredients(),
                optionalTotal, optionalUnencodable, firstOptionalProblem);
    }

    private void checkCommon(int protocol, Recipe r) {
        if (!SERIALIZERS.contains(r.serializer())) throw new IllegalArgumentException("unsupported serializer " + r.serializer());
        check(protocol, r);
    }

    /**
     * {@link #compile} at the first detail level whose worst case fits {@code maxBytes}. Machine work (optional recipes)
     * is the last thing to go: if no level with all of it fits, the last level first leaves out the search-marker
     * copies of machine work ({@link CompiledPayload#optionalMarkerCopiesDropped}), then keeps as many machine-work
     * recipes as fit ({@link CompiledPayload#optionalDropped}, counted per recipe); throws when even the payload without
     * machine work is too large. Only that last step leaves machine work out for size.
     */
    public CompiledPayload compileWithin(RecipeSet set, IdTable ids, SearchOptions s, Placeholders ph,
                                         boolean namedIngredients, int maxBytes) {
        // Only protocol 777's verified Fabric large-payload transport may exceed the single-packet ceiling.
        // All other targets retain their original cap; the sender splits this payload into ordinary-sized packets.
        int ceiling = this == FABRIC_RECIPE_SYNC && ids.protocol() == 777 ? MAX_FABRIC_LARGE_BYTES : MAX_ALLOWED_BYTES;
        int limit = Math.min(maxBytes, ceiling);
        CompiledPayload last = null;
        for (int level = 0; level < Detail.MAX_LEVEL; level++) {
            CompiledPayload c = compile(set, ids, Detail.of(level), s, ph, namedIngredients);
            if (c.worstCaseSize() <= limit) return c;
            last = c;
        }
        CompiledPayload trimmed = last.keepOptionalWithin(limit, Detail.of(Detail.MAX_LEVEL));
        if (trimmed.worstCaseSize() <= limit) return trimmed;
        throw new IllegalStateException("payload larger than " + limit + " bytes at every detail level");
    }

    /** {@code slimefuntojei:search/<ns>/<path>}, unique within {@code seen} (added to it). */
    static String searchId(String id, Set<String> seen) {
        int c = id.indexOf(':');
        String base = "slimefuntojei:search/" + (c < 0 ? "minecraft/" + id : id.substring(0, c) + "/" + id.substring(c + 1));
        String out = base;
        for (int n = 2; !seen.add(out); n++) out = base + "_" + n;
        return out;
    }
}
