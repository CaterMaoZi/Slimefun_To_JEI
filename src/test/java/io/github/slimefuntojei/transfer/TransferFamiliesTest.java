// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import io.github.slimefuntojei.transfer.JeiTransferCodec.Op;
import io.github.slimefuntojei.transfer.JeiTransferCodec.Request;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** JEI channel families T1 (jei:channel + ordinal), T2 (jei_to_server:*), T3-Forge (all ten ids). */
class TransferFamiliesTest {

    static Request req(boolean result) {
        return new Request(List.of(new Op(12, 1, 1), new Op(13, 5, 1)), List.of(1, 2, 3, 4, 5, 6, 7, 8, 9),
                List.of(10, 11, 12, 13), false, true, result, 77);
    }

    static byte[] withOrdinal(int ordinal, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(ordinal);
        o.writeBytes(body);
        return o.toByteArray();
    }

    @Test
    void t1TransferOrdinals() {
        Request plain = req(false), result = req(true);
        // 0: transfer (JEI 15.x expanded / 17.x one op per slot), no count, no result
        JeiTransferCodec.T1Packet p0 = JeiTransferCodec.decodeT1(withOrdinal(0, JeiTransferCodec.encode(plain, false)));
        assertFalse(p0.cheat());
        assertEquals(plain.ops(), p0.request().ops());
        assertFalse(p0.request().withResult());
        // 5: counted
        Request counted = new Request(List.of(new Op(12, 1, 3)), List.of(1), List.of(12), true, false, false, 0);
        assertEquals(3, JeiTransferCodec.decodeT1(withOrdinal(5, JeiTransferCodec.encode(counted, true))).request().ops().get(0).count());
        // 6: with result (15.x on jei:recipe_transfer_result_channel): body ends with the transfer id
        JeiTransferCodec.T1Packet p6 = JeiTransferCodec.decodeT1(withOrdinal(6, JeiTransferCodec.encode(result, false)));
        assertTrue(p6.request().withResult());
        assertEquals(77, p6.request().transferId());
        // 7: counted with result
        JeiTransferCodec.T1Packet p7 = JeiTransferCodec.decodeT1(withOrdinal(7, JeiTransferCodec.encode(result, true)));
        assertEquals(77, p7.request().transferId());
        // wrong framing for the ordinal: trailing / missing bytes are rejected
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(withOrdinal(0, JeiTransferCodec.encode(result, false))));
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(withOrdinal(6, JeiTransferCodec.encode(plain, false))));
    }

    @Test
    void t1CheatAndUnknown() {
        for (int ord = 1; ord <= 4; ord++) {
            JeiTransferCodec.T1Packet p = JeiTransferCodec.decodeT1(new byte[]{(byte) ord, 1, 2, 3});
            assertTrue(p.cheat(), "ordinal " + ord);
            assertNull(p.request());
        }
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(new byte[]{8}));
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(new byte[]{-1}));
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT1(new byte[JeiTransferCodec.MAX_PAYLOAD + 1]));
    }

    @Test
    void replies() {
        // PacketIdClient ordinals of JEI 15.x / 17.x: 0 cheat permission (bool), 1 transfer result (VarInt id, bool)
        assertArrayEquals(new byte[]{0, 0}, JeiTransferCodec.t1CheatDenied());
        assertArrayEquals(new byte[]{1, (byte) 0xAC, 0x02, 1}, JeiTransferCodec.t1ResultPayload(300, true));
        assertArrayEquals(new byte[]{0}, JeiTransferCodec.t2CheatDenied());
        assertArrayEquals(new byte[]{0, 0}, JeiTransferCodec.cheatDenied());
        assertArrayEquals(new byte[]{5, 0}, JeiTransferCodec.resultPayload(5, false));
    }

    @Test
    void t2() {
        Request plain = req(false);
        Request back = JeiTransferCodec.decodeT2(JeiChannels.T2_TRANSFER, JeiTransferCodec.encode(plain, false));
        assertEquals(plain.ops(), back.ops());
        assertThrows(IllegalArgumentException.class, () -> JeiTransferCodec.decodeT2(JeiChannels.T2_DELETE, new byte[]{0}));
    }

    @Test
    void channelFamilies() {
        Set<String> in = new HashSet<>(JeiChannels.allIncoming());
        assertEquals(JeiChannels.allIncoming().size(), in.size(), "no duplicates");
        // Forge 1.21.1 (JEI 19.x): every child id of its payload channel must be announced, clientbound ones included
        for (String s : List.of("jei:delete_player_item", "jei:give_item_stack", "jei:set_hotbar_item_stack",
                "jei:request_cheat_permission", "jei:recipe_transfer", "jei:recipe_transfer_counted",
                "jei:recipe_transfer_with_result", "jei:recipe_transfer_counted_with_result", "jei:cheat_permission",
                "jei:recipe_transfer_result")) {
            assertTrue(in.contains(s), s);
        }
        assertTrue(in.containsAll(List.of("jei:channel", "jei:recipe_transfer_result_channel")));
        assertTrue(in.containsAll(List.of("jei_to_server:recipe_transfer", "jei_to_server:delete_item", "jei_to_server:give_item",
                "jei_to_server:set_hotbar_item", "jei_to_server:cheat_permission_request")));
        assertTrue(JeiChannels.allOutgoing().containsAll(List.of("jei:cheat_permission", "jei:recipe_transfer_result",
                "jei:channel", "jei:recipe_transfer_result_channel", "jei_to_client:cheat_permission")));
        assertEquals(JeiChannels.Family.T1, JeiChannels.family("jei:channel"));
        assertEquals(JeiChannels.Family.T1, JeiChannels.family("jei:recipe_transfer_result_channel"));
        assertEquals(JeiChannels.Family.T2, JeiChannels.family("jei_to_server:give_item"));
        assertEquals(JeiChannels.Family.T3, JeiChannels.family("jei:recipe_transfer"));
        assertEquals(JeiChannels.Family.T3_FORGE, JeiChannels.family("jei:cheat_permission"));
        assertNull(JeiChannels.family("minecraft:register"));
        // Bukkit channel names: namespaced, lower case, at most 64 characters
        for (String s : JeiChannels.allIncoming()) assertTrue(s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") && s.length() <= 64, s);
    }
}
