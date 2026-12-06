// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.target.fabric;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class FabricSplitTest {
    @Test
    void smallPayloadKeepsOriginalChannelAndBytes() {
        byte[] body = {1, 2, 3};
        var parts = FabricSplit.frame(777, body, 1_000_000);
        assertEquals(1, parts.size());
        assertEquals("fabric:recipe_sync", parts.getFirst().channel());
        assertSame(body, parts.getFirst().bytes());
    }

    @Test
    void largePayloadReassemblesWithClientPacketIdAndChannel() {
        byte[] body = new byte[2_100_000];
        new Random(123).nextBytes(body);
        var parts = FabricSplit.frame(777, body, 1_000_000);
        assertEquals(3, parts.size());
        var first = Unpooled.wrappedBuffer(parts.getFirst().bytes());
        int size = readVarInt(first);
        ByteArrayOutputStream assembled = new ByteArrayOutputStream();
        byte[] remainder = new byte[first.readableBytes()];
        first.readBytes(remainder);
        first.release();
        assembled.writeBytes(remainder);
        for (int i = 1; i < parts.size(); i++) assembled.writeBytes(parts.get(i).bytes());
        for (var part : parts) {
            assertEquals("fabric:split", part.channel());
            assertTrue(part.bytes().length <= 1_000_000);
        }
        assertEquals(size, assembled.size());
        var packet = Unpooled.wrappedBuffer(assembled.toByteArray());
        assertEquals(24, readVarInt(packet));
        assertEquals("fabric:recipe_sync", packet.readCharSequence(readVarInt(packet), StandardCharsets.UTF_8).toString());
        byte[] result = new byte[packet.readableBytes()];
        packet.readBytes(result);
        packet.release();
        assertArrayEquals(body, result);
    }

    @Test
    void unverifiedVersionsCannotUseSplitTransport() {
        assertEquals(1_000_000, FabricSplit.budget(776, 1_000_000));
        assertThrows(IllegalArgumentException.class, () -> FabricSplit.frame(776, new byte[1_000_001], 1_000_000));
        assertThrows(IllegalArgumentException.class, () -> FabricSplit.frame(777, new byte[FabricSplit.MAX_PAYLOAD_BYTES + 1], 1_000_000));
    }

    private static int readVarInt(io.netty.buffer.ByteBuf buf) {
        int result = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = buf.readUnsignedByte();
            result |= (b & 127) << shift;
            if ((b & 128) == 0) return result;
        }
        throw new IllegalArgumentException("VarInt too long");
    }
}
