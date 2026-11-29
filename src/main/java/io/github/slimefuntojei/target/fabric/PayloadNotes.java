// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.encode.CompiledPayload;

import java.util.Map;
import java.util.TreeMap;

/**
 * Log, status and player lines about what a payload had to leave out (shared by the JEI payload targets). Machine work
 * is counted in recipes, not payload entries: a recipe sent with its real result and a search-marker copy counts once.
 */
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

    /**
     * INFO line when some machine work cannot be sent to this client version at all (it uses items the version does
     * not have; nothing to do with the payload limit); null when there is none.
     */
    public static String machineWorkUnencodable(String target, int protocol, CompiledPayload c) {
        if (c.optionalUnencodable() <= 0) return null;
        return target + " protocol " + protocol + ": " + c.optionalUnencodable()
                + " machine-work recipes use items or data this client version does not have and are not sent to it"
                + (c.firstOptionalProblem() == null ? "" : " (first: " + c.firstOptionalProblem() + ")");
    }

    /**
     * Status suffix: the protocols whose payload lacks machine work for size (WARNING), then, without a warning, the
     * protocols that cannot get some machine work at all; empty when neither applies.
     */
    public static String machineWorkStatus(Map<Integer, CompiledPayload> active) {
        Map<Integer, String> cut = new TreeMap<>();
        Map<Integer, Integer> missing = new TreeMap<>();
        for (Map.Entry<Integer, CompiledPayload> e : active.entrySet()) {
            CompiledPayload c = e.getValue();
            if (c.optionalDropped() > 0) cut.put(e.getKey(), c.optionalKept() + "/" + c.optionalTotal());
            if (c.optionalUnencodable() > 0) missing.put(e.getKey(), c.optionalUnencodable());
        }
        StringBuilder s = new StringBuilder();
        if (!cut.isEmpty()) s.append("; WARNING machine work cut for size (recipes kept/total): ").append(cut);
        if (!missing.isEmpty()) s.append("; machine-work recipes with items the client version lacks: ").append(missing);
        return s.toString();
    }

    /**
     * One player's view of a JEI payload target: their protocol, detail level, bytes sent and that protocol's
     * machine-work count. {@code sent}: bytes the client last received (0 = none yet).
     */
    public static String player(int protocol, CompiledPayload c, String markers, int sent, String extra) {
        StringBuilder s = new StringBuilder("protocol ").append(protocol).append(", detail ").append(c.detail().level())
                .append(", ").append(sent > 0 ? sent + " bytes sent" : "nothing sent yet")
                .append(", markers ").append(markers)
                .append(", machine work ").append(c.optionalKept()).append('/').append(c.optionalTotal());
        if (c.optionalMarkerCopies() > 0) s.append(" (+").append(c.optionalMarkerCopies()).append(" marker copies)");
        if (c.optionalDropped() > 0) {
            s.append("; WARNING ").append(c.optionalDropped()).append(" machine-work recipes cut for size");
        }
        if (c.optionalUnencodable() > 0) {
            s.append("; ").append(c.optionalUnencodable()).append(" machine-work recipes use items this version lacks");
        }
        if (extra != null && !extra.isEmpty()) s.append("; ").append(extra);
        return s.toString();
    }

    /** Sidecar fields of a dump: machine work in recipes (kept/total), marker copies, and recipes this version lacks. */
    public static void dumpMeta(Map<String, Object> meta, CompiledPayload c) {
        meta.put("machineWork", c.optionalKept() + "/" + c.optionalTotal());
        meta.put("machineWorkCut", c.optionalDropped());
        meta.put("machineWorkMarkerCopies", c.optionalMarkerCopies());
        meta.put("machineWorkUnencodable", c.optionalUnencodable());
    }
}
