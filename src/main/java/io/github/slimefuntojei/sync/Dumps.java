// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.sync;

import io.github.slimefuntojei.target.ClientTarget;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * {@code /slimefuntojei dump}: the exact payload bytes plus a JSON sidecar (target, protocols, Via path, detail level,
 * counts, sha256) in {@code plugins/SlimeFunToJEI/dumps/}, for the offline decoder ({@code tools/harness}).
 */
public final class Dumps {

    private Dumps() {
    }

    /** Written file and its sha256. */
    public record Written(Path file, int bytes, String sha256) {
    }

    public static Written write(Path dir, String label, ClientTarget.Dump dump) throws IOException {
        Files.createDirectories(dir);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
        String base = sanitize(label) + "-" + stamp;
        Path bin = dir.resolve(base + ".bin");
        Files.write(bin, dump.bytes());
        String sha = sha256(dump.bytes());
        Map<String, Object> meta = new LinkedHashMap<>(dump.meta());
        meta.put("bytes", dump.bytes().length);
        meta.put("sha256", sha);
        meta.put("written", stamp);
        Files.writeString(dir.resolve(base + ".json"), json(meta) + "\n", StandardCharsets.UTF_8);
        return new Written(bin, dump.bytes().length, sha);
    }

    /** File-name safe: {@code [a-z0-9_.-]}, at most 80 characters. */
    public static String sanitize(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : (s == null ? "dump" : s.toLowerCase(Locale.ROOT)).toCharArray()) {
            boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-' || c == '.';
            b.append(ok ? c : '_');
            if (b.length() >= 80) break;
        }
        String out = b.toString().replaceAll("^\\.+", "_");
        return out.isEmpty() ? "dump" : out;
    }

    static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Minimal JSON for maps / collections / strings / numbers / booleans. */
    static String json(Object v) {
        if (v == null) return "null";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof Map<?, ?> m) {
            StringBuilder b = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) b.append(", ");
                first = false;
                b.append(quote(String.valueOf(e.getKey()))).append(": ").append(json(e.getValue()));
            }
            return b.append('}').toString();
        }
        if (v instanceof Collection<?> c) {
            StringBuilder b = new StringBuilder("[");
            boolean first = true;
            for (Object o : c) {
                if (!first) b.append(", ");
                first = false;
                b.append(json(o));
            }
            return b.append(']').toString();
        }
        return quote(v.toString());
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }
}
