// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.platform;

import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * {@link RawPayloads}: Bukkit's plugin messaging when the client registered the channel (and the plugin registered it
 * as outgoing), else the vanilla custom-payload packet directly (Bukkit refuses unregistered channels, but Fabric and
 * NeoForge clients accept payloads they have a receiver for without announcing them first).
 */
public final class NmsRawPayloads implements RawPayloads {

    private final Plugin plugin;
    private final Logger log;
    private final Set<String> warned = ConcurrentHashMap.newKeySet();

    public NmsRawPayloads(Plugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
    }

    @Override
    public void send(Player p, String channel, byte[] data) {
        try {
            if (p.getListeningPluginChannels().contains(channel)
                    && plugin.getServer().getMessenger().isOutgoingChannelRegistered(plugin, channel)) {
                p.sendPluginMessage(plugin, channel, data);
                return;
            }
            Packets.send(p, ServerShape.get().customPayload(channel, data));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            if (warned.add(channel)) log.warning("Could not send " + channel + ": " + Nms.describe(ex));
        }
    }
}
