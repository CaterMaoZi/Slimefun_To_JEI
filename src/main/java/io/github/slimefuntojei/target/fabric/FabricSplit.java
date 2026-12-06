// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.encode.Out;
import io.github.slimefuntojei.encode.PayloadFormat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Fabric API 0.165.0 (26.3) large-payload transport; each wire fragment stays below the ordinary payload cap. */
public final class FabricSplit {
    public static final String CHANNEL = "fabric:split";
    // The client permits 64 MiB. Eight MiB keeps server-side per-language/player copies bounded.
    public static final int MAX_PAYLOAD_BYTES = PayloadFormat.MAX_FABRIC_LARGE_BYTES;
    // Verified against GameProtocols.CLIENTBOUND_TEMPLATE in the official 26.3 jar.
    public static final int CUSTOM_PAYLOAD_PACKET_777 = 24;

    private FabricSplit() {
    }

    public record Part(String channel, byte[] bytes) {
    }

    public static int budget(int protocol, int ordinaryLimit) {
        return protocol == 777 ? MAX_PAYLOAD_BYTES : ordinaryLimit;
    }

    /**
     * Fabric's first fragment starts with the VarInt size of the complete encoded Minecraft packet, followed by
     * that packet (client packet id, payload channel, body). Later fragments are consecutive packet bytes only.
     * They must all be written immediately before the recipe-update packet, with no interleaving packets.
     */
    public static List<Part> frame(int protocol, byte[] body, int fragmentLimit) {
        if (body.length <= fragmentLimit) return List.of(new Part(PayloadFormat.FABRIC_RECIPE_SYNC.channel(), body));
        if (protocol != 777 || body.length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Unverified or oversized Fabric split payload: " + protocol + ", " + body.length);
        }
        if (fragmentLimit < 65536 || fragmentLimit > PayloadFormat.MAX_ALLOWED_BYTES) {
            throw new IllegalArgumentException("Invalid Fabric fragment limit: " + fragmentLimit);
        }
        byte[] packet = new Out(body.length + 32).writeVarInt(CUSTOM_PAYLOAD_PACKET_777)
                .writeUtf(PayloadFormat.FABRIC_RECIPE_SYNC.channel()).writeBytes(body).toByteArray();
        List<Part> parts = new ArrayList<>();
        int firstSize = fragmentLimit - Out.varIntSize(packet.length);
        parts.add(new Part(CHANNEL, new Out(fragmentLimit).writeVarInt(packet.length)
                .writeBytes(Arrays.copyOf(packet, firstSize)).toByteArray()));
        for (int offset = firstSize; offset < packet.length; offset += fragmentLimit) {
            parts.add(new Part(CHANNEL, Arrays.copyOfRange(packet, offset, Math.min(packet.length, offset + fragmentLimit))));
        }
        return List.copyOf(parts);
    }
}
