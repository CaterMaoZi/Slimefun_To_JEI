// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Strict decoder of JEI's transfer body (common to every family): {@code VarInt n}, n × ({@code VarInt sourceSlot},
 * {@code VarInt targetSlot}[, {@code VarInt count}]), {@code list<VarInt> craftingSlots},
 * {@code list<VarInt> inventorySlots}, {@code bool maxTransfer}, {@code bool requireCompleteSets}[,
 * {@code VarInt transferId}]. Anything malformed throws {@link IllegalArgumentException}.
 */
public final class JeiTransferCodec {

    public static final int MAX_PAYLOAD = 4096;
    public static final int MAX_OPS = 64;
    public static final int MAX_SLOTS = 64;
    /** One operation never asks for more than a stack. */
    public static final int MAX_COUNT = 99;

    private JeiTransferCodec() {
    }

    public record Op(int source, int target, int count) {
    }

    public record Request(List<Op> ops, List<Integer> craftingSlots, List<Integer> inventorySlots, boolean maxTransfer,
                          boolean requireCompleteSets, boolean withResult, int transferId) {
    }

    public static Request decode(byte[] data, boolean counted, boolean withResult) {
        if (data == null || data.length > MAX_PAYLOAD) throw new IllegalArgumentException("payload size");
        Reader in = new Reader(data);
        int n = in.size(MAX_OPS);
        List<Op> ops = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int source = in.varint();
            int target = in.varint();
            int count = counted ? in.varint() : 1;
            if (count < 1 || count > MAX_COUNT) throw new IllegalArgumentException("count " + count);
            ops.add(new Op(source, target, count));
        }
        List<Integer> crafting = in.varints(MAX_SLOTS);
        List<Integer> inventory = in.varints(MAX_SLOTS);
        boolean max = in.bool();
        boolean complete = in.bool();
        int id = withResult ? in.varint() : 0;
        in.end();
        return new Request(List.copyOf(ops), crafting, inventory, max, complete, withResult, id);
    }

    /** T3 channel name → decode. */
    public static Request decode(String channel, byte[] data) {
        if (!JeiChannels.isTransfer(channel)) throw new IllegalArgumentException("not a transfer channel: " + channel);
        return decode(data, JeiChannels.counted(channel), JeiChannels.withResult(channel));
    }

    /**
     * One T1 packet ({@code jei:channel} / {@code jei:recipe_transfer_result_channel}): the {@code PacketIdServer}
     * ordinal byte, then the packet body. {@code request} is null for cheat packets (their bodies are never read).
     */
    public record T1Packet(int ordinal, Request request) {
        public boolean cheat() {
            return request == null;
        }
    }

    /** T1: ordinal byte + body; unknown ordinals and malformed transfer bodies throw {@link IllegalArgumentException}. */
    public static T1Packet decodeT1(byte[] data) {
        if (data == null || data.length < 1 || data.length > MAX_PAYLOAD) throw new IllegalArgumentException("payload size");
        int ordinal = data[0];
        if (JeiChannels.isT1Cheat(ordinal)) return new T1Packet(ordinal, null);
        if (!JeiChannels.isT1Transfer(ordinal)) throw new IllegalArgumentException("unknown JEI packet id " + ordinal);
        boolean counted = ordinal == JeiChannels.T1_TRANSFER_COUNTED || ordinal == JeiChannels.T1_TRANSFER_COUNTED_RESULT;
        boolean result = ordinal == JeiChannels.T1_TRANSFER_RESULT || ordinal == JeiChannels.T1_TRANSFER_COUNTED_RESULT;
        return new T1Packet(ordinal, decode(java.util.Arrays.copyOfRange(data, 1, data.length), counted, result));
    }

    /** T2 ({@code jei_to_server:recipe_transfer}): body without ordinal, never counted, no result. */
    public static Request decodeT2(String channel, byte[] data) {
        if (!JeiChannels.T2_TRANSFER.equals(channel)) throw new IllegalArgumentException("not a transfer channel: " + channel);
        return decode(data, false, false);
    }

    /** T1 transfer result on {@code jei:recipe_transfer_result_channel}: ordinal 1, VarInt transferId, bool success. */
    public static byte[] t1ResultPayload(int transferId, boolean success) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(7);
        out.write(JeiChannels.T1_OUT_TRANSFER_RESULT);
        writeVarint(out, transferId);
        out.write(success ? 1 : 0);
        return out.toByteArray();
    }

    /** T1 cheat permission on {@code jei:channel}: ordinal 0, bool hasPermission = false. */
    public static byte[] t1CheatDenied() {
        return new byte[]{(byte) JeiChannels.T1_OUT_CHEAT_PERMISSION, 0};
    }

    /** T2 {@code jei_to_client:cheat_permission}: bool hasPermission = false. */
    public static byte[] t2CheatDenied() {
        return new byte[]{0};
    }

    /** {@code jei:recipe_transfer_result}: VarInt transferId, bool success. */
    public static byte[] resultPayload(int transferId, boolean success) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(6);
        writeVarint(out, transferId);
        out.write(success ? 1 : 0);
        return out.toByteArray();
    }

    /** {@code jei:cheat_permission}: bool hasPermission = false, empty list of allowed cheating methods. */
    public static byte[] cheatDenied() {
        return new byte[]{0, 0};
    }

    /** Encoder (tests and the offline harness). */
    public static byte[] encode(Request r, boolean counted) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarint(out, r.ops().size());
        for (Op op : r.ops()) {
            writeVarint(out, op.source());
            writeVarint(out, op.target());
            if (counted) writeVarint(out, op.count());
        }
        writeVarint(out, r.craftingSlots().size());
        for (int s : r.craftingSlots()) writeVarint(out, s);
        writeVarint(out, r.inventorySlots().size());
        for (int s : r.inventorySlots()) writeVarint(out, s);
        out.write(r.maxTransfer() ? 1 : 0);
        out.write(r.requireCompleteSets() ? 1 : 0);
        if (r.withResult()) writeVarint(out, r.transferId());
        return out.toByteArray();
    }

    static void writeVarint(ByteArrayOutputStream out, int v) {
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }

    static final class Reader {
        private final byte[] b;
        private int pos;

        Reader(byte[] b) {
            this.b = b;
        }

        int varint() {
            int value = 0;
            for (int i = 0; i < 5; i++) {
                if (pos >= b.length) throw new IllegalArgumentException("truncated");
                int x = b[pos++];
                value |= (x & 0x7F) << (7 * i);
                if ((x & 0x80) == 0) return value;
            }
            throw new IllegalArgumentException("varint too long");
        }

        boolean bool() {
            if (pos >= b.length) throw new IllegalArgumentException("truncated");
            int x = b[pos++];
            if (x == 0) return false;
            if (x == 1) return true;
            throw new IllegalArgumentException("bad bool " + x);
        }

        int size(int max) {
            int n = varint();
            if (n < 0 || n > max) throw new IllegalArgumentException("list size " + n);
            return n;
        }

        List<Integer> varints(int max) {
            int n = size(max);
            List<Integer> l = new ArrayList<>(n);
            for (int i = 0; i < n; i++) l.add(varint());
            return List.copyOf(l);
        }

        void end() {
            if (pos != b.length) throw new IllegalArgumentException("trailing bytes");
        }
    }
}
