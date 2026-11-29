// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.fabric;

import io.github.slimefuntojei.config.Msg;
import io.github.slimefuntojei.encode.CompiledPayload;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Log, status and player lines about what a payload had to leave out (shared by the JEI payload targets). Machine work
 * is counted in recipes, not payload entries: a recipe sent with its real result and a search-marker copy counts once.
 * Log lines are English (console); status and player texts are {@link Msg}s in the reader's language.
 */
public final class PayloadNotes {

    private PayloadNotes() {
    }

    /** WARNING line when machine work was left out of a payload for size; null when all of it is in. */
    public static String machineWorkCut(String target, int protocol, CompiledPayload c) {
        if (c.optionalDropped() <= 0) return null;
        return target + " protocol " + protocol + ": payload.max-bytes reached, " + c.optionalDropped() + " of "
                + c.optionalTotal() + " machine-work recipes are not sent (the recipe book still has all of them; "
                + "the search-marker copies of machine work went first). Fewer recipes (exclude-items / exclude-addons), "
                + "search-index.real-results: false or a higher payload.max-bytes (at most 1040000) bring them back.";
    }

    /**
     * INFO line when search-marker copies of machine work were left out for size while every machine-work recipe is
     * still sent with its real result; null otherwise (with recipes cut, {@link #machineWorkCut} says it all).
     */
    public static String markerCopiesCut(String target, int protocol, CompiledPayload c) {
        if (c.optionalMarkerCopiesDropped() <= 0 || c.optionalDropped() > 0) return null;
        return target + " protocol " + protocol + ": payload.max-bytes reached, " + c.optionalMarkerCopiesDropped() + " of "
                + c.optionalMarkerCopiesTotal() + " search-marker copies of machine work are not sent; every machine-work "
                + "recipe is still sent with its real result (the marker book of those items lists fewer recipes).";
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
     * Status parts: the protocols whose payload lacks machine work for size (WARNING), the protocols that left out
     * search-marker copies of machine work, then, without a warning, the protocols that cannot get some machine work at
     * all; empty when none applies.
     */
    public static List<Msg> machineWorkStatus(Map<Integer, CompiledPayload> active) {
        Map<Integer, String> cut = new TreeMap<>();
        Map<Integer, String> copies = new TreeMap<>();
        Map<Integer, Integer> missing = new TreeMap<>();
        for (Map.Entry<Integer, CompiledPayload> e : active.entrySet()) {
            CompiledPayload c = e.getValue();
            if (c.optionalDropped() > 0) cut.put(e.getKey(), c.optionalKept() + "/" + c.optionalTotal());
            if (c.optionalMarkerCopiesDropped() > 0) {
                copies.put(e.getKey(), c.optionalMarkerCopiesDropped() + "/" + c.optionalMarkerCopiesTotal());
            }
            if (c.optionalUnencodable() > 0) missing.put(e.getKey(), c.optionalUnencodable());
        }
        List<Msg> out = new ArrayList<>(3);
        if (!cut.isEmpty()) out.add(Msg.of("detail.machine-cut", "protocols", cut));
        if (!copies.isEmpty()) out.add(Msg.of("detail.marker-copies-cut", "protocols", copies));
        if (!missing.isEmpty()) out.add(Msg.of("detail.machine-unencodable", "protocols", missing));
        return out;
    }

    /** The search-marker state of a built payload ({@code on}, {@code none} or {@code off (reason)}). */
    public static Msg markers(String markers) {
        if (markers == null || markers.equals("none")) return Msg.of("detail.markers-none");
        if (markers.equals("on")) return Msg.of("detail.markers-on");
        String why = markers.startsWith("off (") && markers.endsWith(")") ? markers.substring(5, markers.length() - 1) : markers;
        if (why.startsWith("markers not verified for ")) return Msg.of("detail.markers-not-verified");
        return Msg.of("detail.markers-off", "reason", Msg.raw(why));
    }

    /**
     * One player's view of a JEI payload target: their protocol, detail level, bytes received, markers and that
     * protocol's machine-work count. {@code sent}: bytes the client last received (0 = none yet); {@code extra}:
     * further parts (pending views ...).
     */
    public static Msg player(int protocol, CompiledPayload c, String markers, int sent, List<Msg> extra) {
        List<Msg> parts = new ArrayList<>();
        parts.add(sent > 0 ? Msg.of("detail.player-payload", "protocol", protocol, "bytes", sent)
                : Msg.of("detail.player-payload-none", "protocol", protocol));
        parts.add(Msg.of("detail.detail-level", "level", c.detail().level()));
        parts.add(markers(markers));
        parts.add(c.optionalMarkerCopies() > 0
                ? Msg.of("detail.machine-work-copies", "kept", c.optionalKept(), "total", c.optionalTotal(),
                "copies", c.optionalMarkerCopies())
                : Msg.of("detail.machine-work", "kept", c.optionalKept(), "total", c.optionalTotal()));
        if (c.optionalDropped() > 0) parts.add(Msg.of("detail.player-machine-cut", "count", c.optionalDropped()));
        if (c.optionalMarkerCopiesDropped() > 0) {
            parts.add(Msg.of("detail.player-copies-cut", "count", c.optionalMarkerCopiesDropped()));
        }
        if (c.optionalUnencodable() > 0) parts.add(Msg.of("detail.player-machine-unencodable", "count", c.optionalUnencodable()));
        if (extra != null) parts.addAll(extra);
        return Msg.join(parts);
    }

    /** Sidecar fields of a dump: machine work in recipes (kept/total), marker copies, and recipes this version lacks. */
    public static void dumpMeta(Map<String, Object> meta, CompiledPayload c) {
        meta.put("machineWork", c.optionalKept() + "/" + c.optionalTotal());
        meta.put("machineWorkCut", c.optionalDropped());
        meta.put("machineWorkMarkerCopies", c.optionalMarkerCopies());
        meta.put("machineWorkMarkerCopiesCut", c.optionalMarkerCopiesDropped());
        meta.put("machineWorkUnencodable", c.optionalUnencodable());
    }
}
