// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.ids;

import io.github.slimefuntojei.encode.Wire;

import java.util.Map;

/** Registry ids in the numbering of one receiving client; -1 = unknown (the encoder then drops the value). */
public interface IdTable {

    /** Client protocol the ids belong to. */
    int protocol();

    /** Where the ids come from (log text): "server registry" or the Via path. */
    String source();

    /** Recipe wire layout of the client. */
    default Wire wire() {
        return Wire.forProtocol(protocol());
    }

    int item(String key);

    int component(String key);

    /** Network id of an enchantment (e.g. a search marker) in the client's registry; -1 = unknown. */
    int enchantment(String key);

    /** Same ids plus these enchantment network ids. */
    IdTable withEnchantments(Map<String, Integer> enchantmentIds);
}
