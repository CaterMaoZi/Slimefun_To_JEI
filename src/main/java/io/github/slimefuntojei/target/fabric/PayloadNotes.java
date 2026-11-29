// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.encode.CompiledPayload;

import java.util.Map;
import java.util.TreeMap;

/** Log and status lines about what a payload had to leave out (shared by the JEI payload targets). */
public final class PayloadNotes {

    private PayloadNotes() {
    }

    /** WARNING line when machine work was left out of a payload for size; null when all of it is in. */
    public static String machineWorkCut(String target, int protocol, CompiledPayload c) {
        if (c.optionalDropped() <= 0) return null;
        return target + " protocol " + protocol + ": payload.max-bytes reached, " + c.optionalDropped() + " of "
                + c.optionalTotal() + " machine-work recipes are not sent (the recipe book still has all of them). "
                + "Fewer recipes (exclude-items / exclude-addons) or a higher payload.max-bytes (at most 1040000) bring them back.";
    }

    /** Status suffix naming the protocols whose payload lacks machine work; empty when none. */
    public static String machineWorkStatus(Map<Integer, CompiledPayload> active) {
        Map<Integer, String> cut = new TreeMap<>();
        for (Map.Entry<Integer, CompiledPayload> e : active.entrySet()) {
            CompiledPayload c = e.getValue();
            if (c.optionalDropped() > 0) cut.put(e.getKey(), c.optionalKept() + "/" + c.optionalTotal());
        }
        return cut.isEmpty() ? "" : "; WARNING machine work cut for size (kept/total): " + cut;
    }
}
