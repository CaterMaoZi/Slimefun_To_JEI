// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import java.util.List;
import java.util.Map;

/**
 * Numeric ids that {@code neoforge:recipe_content} carries and Via never translates: recipe serializers and recipe
 * types in the receiving client's numbering. On a vanilla (Bukkit) connection a NeoForge client uses its own built-in
 * registries; vanilla registers its entries first and mods only append, so the vanilla part of each registry is the
 * vanilla registration order of that client version. A wrong number disconnects the client (NeoForge has no "skip
 * unknown" path), so these lists are the complete registry order per version range and the offline harness
 * ({@code harness/neoforge}) compares every entry with the real registry of each client version.
 */
public final class NeoForgeTables {

    private NeoForgeTables() {
    }

    /** 1.21.4 – 1.21.11 (769–774). */
    static final List<String> SERIALIZERS_1_21 = List.of(
            "minecraft:crafting_shaped", "minecraft:crafting_shapeless", "minecraft:crafting_special_armordye",
            "minecraft:crafting_special_bookcloning", "minecraft:crafting_special_mapcloning",
            "minecraft:crafting_special_mapextending", "minecraft:crafting_special_firework_rocket",
            "minecraft:crafting_special_firework_star", "minecraft:crafting_special_firework_star_fade",
            "minecraft:crafting_special_tippedarrow", "minecraft:crafting_special_bannerduplicate",
            "minecraft:crafting_special_shielddecoration", "minecraft:crafting_transmute",
            "minecraft:crafting_special_repairitem", "minecraft:smelting", "minecraft:blasting", "minecraft:smoking",
            "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing_transform",
            "minecraft:smithing_trim", "minecraft:crafting_decorated_pot");

    /** 26.1 – 26.2 (775–776). */
    static final List<String> SERIALIZERS_26_1 = List.of(
            "minecraft:crafting_shaped", "minecraft:crafting_shapeless", "minecraft:crafting_dye", "minecraft:crafting_imbue",
            "minecraft:crafting_transmute", "minecraft:crafting_decorated_pot", "minecraft:crafting_special_bookcloning",
            "minecraft:crafting_special_mapextending", "minecraft:crafting_special_firework_rocket",
            "minecraft:crafting_special_firework_star", "minecraft:crafting_special_firework_star_fade",
            "minecraft:crafting_special_bannerduplicate", "minecraft:crafting_special_shielddecoration",
            "minecraft:crafting_special_repairitem", "minecraft:smelting", "minecraft:blasting", "minecraft:smoking",
            "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing_transform", "minecraft:smithing_trim");

    /** 26.3 (777): brewing is a recipe now and takes 20, smithing_trim moves to 21. */
    static final List<String> SERIALIZERS_26_3 = List.of(
            "minecraft:crafting_shaped", "minecraft:crafting_shapeless", "minecraft:crafting_dye", "minecraft:crafting_imbue",
            "minecraft:crafting_transmute", "minecraft:crafting_decorated_pot", "minecraft:crafting_special_bookcloning",
            "minecraft:crafting_special_mapextending", "minecraft:crafting_special_firework_rocket",
            "minecraft:crafting_special_firework_star", "minecraft:crafting_special_firework_star_fade",
            "minecraft:crafting_special_bannerduplicate", "minecraft:crafting_special_shielddecoration",
            "minecraft:crafting_special_repairitem", "minecraft:smelting", "minecraft:blasting", "minecraft:smoking",
            "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing_transform", "minecraft:brewing",
            "minecraft:smithing_trim");

    /** 1.21.4 – 26.2 (769–776). */
    static final List<String> TYPES_1_21 = List.of("minecraft:crafting", "minecraft:smelting", "minecraft:blasting",
            "minecraft:smoking", "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing");

    /** 26.3 (777). */
    static final List<String> TYPES_26_3 = List.of("minecraft:crafting", "minecraft:smelting", "minecraft:blasting",
            "minecraft:smoking", "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing",
            "minecraft:brewing");

    /** Recipe type of each serializer the encoder writes ({@link PayloadFormat#SERIALIZERS}). */
    static final Map<String, String> TYPE_OF = Map.of(
            "minecraft:crafting_shaped", "minecraft:crafting",
            "minecraft:crafting_shapeless", "minecraft:crafting",
            "minecraft:smelting", "minecraft:smelting",
            "minecraft:blasting", "minecraft:blasting",
            "minecraft:smoking", "minecraft:smoking",
            "minecraft:campfire_cooking", "minecraft:campfire_cooking",
            "minecraft:stonecutting", "minecraft:stonecutting",
            "minecraft:smithing_transform", "minecraft:smithing");

    /** Lowest and highest client protocol with {@code neoforge:recipe_content} (NeoForge 21.4 → 26.3). */
    public static final int MIN_PROTOCOL = 769, MAX_PROTOCOL = 777;

    /** Vanilla {@code minecraft:recipe_serializer} registry order of a client protocol (empty when unknown). */
    public static List<String> serializers(int protocol) {
        if (protocol < MIN_PROTOCOL || protocol > MAX_PROTOCOL) return List.of();
        if (protocol <= 774) return SERIALIZERS_1_21;
        return protocol <= 776 ? SERIALIZERS_26_1 : SERIALIZERS_26_3;
    }

    /** Vanilla {@code minecraft:recipe_type} registry order of a client protocol (empty when unknown). */
    public static List<String> recipeTypes(int protocol) {
        if (protocol < MIN_PROTOCOL || protocol > MAX_PROTOCOL) return List.of();
        return protocol <= 776 ? TYPES_1_21 : TYPES_26_3;
    }

    /** Network id of serializer {@code key} for a client of {@code protocol}, -1 = unknown. */
    public static int serializerId(int protocol, String key) {
        return serializers(protocol).indexOf(key);
    }

    /** Network id of recipe type {@code key} for a client of {@code protocol}, -1 = unknown. */
    public static int recipeTypeId(int protocol, String key) {
        return recipeTypes(protocol).indexOf(key);
    }

    /** Recipe type the client files a recipe of {@code serializer} under, or null. */
    public static String typeOf(String serializer) {
        return TYPE_OF.get(serializer);
    }

    /**
     * The recipe types announced as "synced" in every payload: exactly the set JEI's own server side sends
     * ({@code crafting, stonecutting, smelting, smoking, blasting, campfire_cooking, smithing}, plus {@code brewing} on
     * 26.3). Never empty: new JEI builds treat an empty set as "this server sends no recipes".
     */
    public static List<String> syncedTypes(int protocol) {
        return recipeTypes(protocol);
    }
}
