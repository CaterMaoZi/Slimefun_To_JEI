// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import java.util.Map;

/** {@link IdTable} over plain maps (name → id). */
public record MapIdTable(int protocol, Map<String, Integer> items, Map<String, Integer> components, String source,
                         Map<String, Integer> enchantments) implements IdTable {

    public MapIdTable {
        items = Map.copyOf(items);
        components = Map.copyOf(components);
        enchantments = Map.copyOf(enchantments);
    }

    public MapIdTable(int protocol, Map<String, Integer> items, Map<String, Integer> components, String source) {
        this(protocol, items, components, source, Map.of());
    }

    @Override
    public int item(String key) {
        Integer i = items.get(key);
        return i == null ? -1 : i;
    }

    @Override
    public int component(String key) {
        Integer i = components.get(key);
        return i == null ? -1 : i;
    }

    @Override
    public int enchantment(String key) {
        Integer i = enchantments.get(key);
        return i == null ? -1 : i;
    }

    @Override
    public MapIdTable withEnchantments(Map<String, Integer> e) {
        return new MapIdTable(protocol, items, components, source, e);
    }
}
