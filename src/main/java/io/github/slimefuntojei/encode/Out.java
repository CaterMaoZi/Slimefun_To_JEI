// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.encode;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Minimal growable big-endian writer for Minecraft's wire primitives (no Netty needed, so tests stay pure). */
public final class Out {
    private byte[] buf;
    private int len;

    public Out() {
        this(256);
    }

    public Out(int cap) {
        buf = new byte[Math.max(16, cap)];
    }

    public int size() {
        return len;
    }

    public byte[] toByteArray() {
        return Arrays.copyOf(buf, len);
    }

    private void ensure(int extra) {
        if (len + extra > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, len + extra));
    }

    public Out writeByte(int b) {
        ensure(1);
        buf[len++] = (byte) b;
        return this;
    }

    public Out writeBytes(byte[] b) {
        ensure(b.length);
        System.arraycopy(b, 0, buf, len, b.length);
        len += b.length;
        return this;
    }

    public Out writeBoolean(boolean v) {
        return writeByte(v ? 1 : 0);
    }

    public Out writeShort(int v) {
        return writeByte(v >>> 8).writeByte(v);
    }

    public Out writeInt(int v) {
        return writeByte(v >>> 24).writeByte(v >>> 16).writeByte(v >>> 8).writeByte(v);
    }

    public Out writeLong(long v) {
        return writeInt((int) (v >>> 32)).writeInt((int) v);
    }

    public Out writeFloat(float v) {
        return writeInt(Float.floatToIntBits(v));
    }

    public Out writeVarInt(int v) {
        while ((v & ~0x7F) != 0) {
            writeByte((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        return writeByte(v);
    }

    /** {@code Utf8String.write}: VarInt byte length + UTF-8, at most {@code maxChars} UTF-16 units. */
    public Out writeUtf(String s, int maxChars) {
        if (s.length() > maxChars) throw new IllegalArgumentException("String too long: " + s.length() + " > " + maxChars);
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        if (b.length > maxChars * 3) throw new IllegalArgumentException("String too long (bytes)");
        writeVarInt(b.length);
        return writeBytes(b);
    }

    public Out writeUtf(String s) {
        return writeUtf(s, 32767);
    }

    /** NBT string payload: Java modified UTF-8 with an unsigned short length. */
    public Out writeNbtString(String s) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(s.length() * 3 + 2);
            new DataOutputStream(bos).writeUTF(s);
            return writeBytes(bos.toByteArray());
        } catch (IOException ex) {
            throw new IllegalArgumentException("NBT string too long", ex);
        }
    }

    public static int varIntSize(int v) {
        int n = 1;
        while ((v & ~0x7F) != 0) {
            n++;
            v >>>= 7;
        }
        return n;
    }

    /** UTF string as bytes ({@link #writeUtf(String)}). */
    public static byte[] utf(String s) {
        return new Out(s.length() + 4).writeUtf(s).toByteArray();
    }
}
