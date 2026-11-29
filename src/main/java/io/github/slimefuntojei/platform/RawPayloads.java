// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import org.bukkit.entity.Player;

/** Sends a raw clientbound custom payload to a player (any thread). Never throws; failures are logged once. */
public interface RawPayloads {
    void send(Player p, String channel, byte[] data);
}
