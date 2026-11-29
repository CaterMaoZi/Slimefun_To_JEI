// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target;

import io.github.slimefuntojei.config.Msg;

/** Status and skip texts shared by the targets (language keys {@code reason.*} and {@code detail.*}). */
public final class Notes {

    public static final Msg TARGET_OFF = Msg.of("reason.target-off");
    public static final Msg NO_PERMISSION = Msg.of("reason.no-permission");
    public static final Msg BEDROCK = Msg.of("reason.bedrock");
    public static final Msg NOT_BUILT = Msg.of("detail.not-built");
    public static final Msg PROXY_BLOCKED = Msg.of("detail.proxy-blocked");
    public static final Msg NO_VERIFIED_PROTOCOL = Msg.of("detail.no-verified-protocol");

    private Notes() {
    }

    /** The client's brand does not match the target's {@code brands}. */
    public static Msg brand(String brand) {
        return brand == null || brand.isBlank() ? Msg.of("reason.no-brand") : Msg.of("reason.brand", "brand", brand);
    }

    /** The client protocol is not in the verified (or configured) list of the target. */
    public static Msg protocolNotVerified(int protocol) {
        return Msg.of("reason.protocol-not-verified", "protocol", protocol);
    }

    /** A config switch {@code key} is false. */
    public static Msg configOff(String key) {
        return Msg.of("detail.config-off", "key", key);
    }

    /** The target needs server internals of 1.21.2+ that are missing ({@code error}: technical). */
    public static Msg needsServer(String error) {
        return Msg.of("detail.needs-server", "error", Msg.raw(error));
    }

    /** {@code protocols} got a payload; {@code unavailable} could not (empty = none). */
    public static Msg protocols(Iterable<Integer> protocols) {
        return Msg.of("detail.protocols", "protocols", list(protocols));
    }

    public static Msg unavailable(Iterable<Integer> protocols) {
        return Msg.of("detail.unavailable", "protocols", list(protocols));
    }

    /** No payload could be built for any allowed protocol ({@code reasons}: protocol → technical reason). */
    public static Msg noPayload(java.util.Map<Integer, String> reasons) {
        java.util.List<Msg> parts = new java.util.ArrayList<>();
        for (java.util.Map.Entry<Integer, String> e : reasons.entrySet()) {
            parts.add(Msg.of("detail.no-payload-protocol", "protocol", e.getKey(), "reason", Msg.raw(e.getValue())));
        }
        return Msg.of("detail.no-payload", "reasons", parts);
    }

    private static java.util.List<Integer> list(Iterable<Integer> it) {
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for (Integer i : it) out.add(i);
        return out;
    }
}
