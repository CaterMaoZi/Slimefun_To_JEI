// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import java.util.ArrayList;
import java.util.List;

/**
 * JEI's server-side channel families (docs/DESIGN.md §4.11). JEI switches its "+" button on when the server announces
 * a JEI channel in {@code minecraft:register}; Bukkit announces every registered incoming plugin channel. Every family
 * is registered at once (the names do not overlap), so each client finds the one its JEI build looks for:
 *
 * <ul>
 *   <li>{@link Family#T1} — {@code jei:channel} with an ordinal byte first: JEI 15.x on Fabric 1.20.1 (detection
 *   {@code canSend(jei:channel)}; with-result packets on {@code jei:recipe_transfer_result_channel}) and JEI 17.x on
 *   Forge 1.20.4 (Forge 49 {@code EventNetworkChannel.isRemotePresent}, ordinals 0–4 only). JEI 16.x (1.20.2) is assumed
 *   to be the same.</li>
 *   <li>{@link Family#T2} — one {@code jei_to_server:<packet>} id per packet, no ordinal: JEI 17.x on NeoForge 20.4
 *   (detection {@code isConnected(jei_to_server:delete_item)}, which NeoForge 20.4 answers from the server's
 *   {@code minecraft:register} on vanilla connections).</li>
 *   <li>{@link Family#T3} — separate {@code jei:*} ids: JEI 18.x (1.20.6) → 31.x (26.3) on Fabric and NeoForge.</li>
 *   <li>{@link Family#T3_FORGE} — JEI 19.x on Forge 1.21.1: its {@code PayloadChannel} is "present" only when the server
 *   announces <b>all ten</b> child ids, including the two clientbound ones; the client then always uses the
 *   {@code *_with_result} packets, which are always answered.</li>
 * </ul>
 * Not possible: JEI 15.x on Forge 47 / NeoForge 47.1 (1.20.1) trusts only the FML login handshake, which a Bukkit server
 * cannot perform.
 */
public final class JeiChannels {

    private JeiChannels() {
    }

    public enum Family { T1, T2, T3, T3_FORGE }

    // ---- T3 (JEI 18.x+ on Fabric and NeoForge; 19.76+ adds the counted / with-result variants)
    public static final String DELETE_ITEM = "jei:delete_player_item";
    public static final String GIVE_ITEM = "jei:give_item_stack";
    public static final String SET_HOTBAR = "jei:set_hotbar_item_stack";
    public static final String CHEAT_REQUEST = "jei:request_cheat_permission";
    public static final String TRANSFER = "jei:recipe_transfer";
    public static final String TRANSFER_COUNTED = "jei:recipe_transfer_counted";
    public static final String TRANSFER_RESULT = "jei:recipe_transfer_with_result";
    public static final String TRANSFER_COUNTED_RESULT = "jei:recipe_transfer_counted_with_result";
    /** Clientbound. */
    public static final String OUT_TRANSFER_RESULT = "jei:recipe_transfer_result";
    public static final String OUT_CHEAT_PERMISSION = "jei:cheat_permission";

    /** Every T3 play-to-server packet (registered as incoming: this is what switches "+" on). */
    public static final List<String> T3_INCOMING = List.of(DELETE_ITEM, GIVE_ITEM, SET_HOTBAR, CHEAT_REQUEST,
            TRANSFER, TRANSFER_COUNTED, TRANSFER_RESULT, TRANSFER_COUNTED_RESULT);
    public static final List<String> T3_OUTGOING = List.of(OUT_TRANSFER_RESULT, OUT_CHEAT_PERMISSION);
    /**
     * T3-Forge: the two clientbound ids registered as <i>incoming</i> too, so they appear in {@code minecraft:register}
     * (Forge 52's payload channel requires every child id). Messages a client sends on them are ignored.
     */
    public static final List<String> T3_FORGE_EXTRA = T3_OUTGOING;

    // ---- T1 (JEI 15.x Fabric 1.20.1, JEI 17.x Forge 1.20.4): jei:channel + PacketIdServer ordinal
    public static final String T1_CHANNEL = "jei:channel";
    /** JEI 15.x: the with-result packets go here (and their answers come back here). */
    public static final String T1_RESULT_CHANNEL = "jei:recipe_transfer_result_channel";
    public static final List<String> T1_CHANNELS = List.of(T1_CHANNEL, T1_RESULT_CHANNEL);
    /** {@code PacketIdServer} ordinals of JEI 15.x (17.x stops after {@link #T1_CHEAT_REQUEST}). */
    public static final int T1_TRANSFER = 0, T1_DELETE = 1, T1_GIVE = 2, T1_SET_HOTBAR = 3, T1_CHEAT_REQUEST = 4,
            T1_TRANSFER_COUNTED = 5, T1_TRANSFER_RESULT = 6, T1_TRANSFER_COUNTED_RESULT = 7;
    /** {@code PacketIdClient} ordinals: 0 = cheat permission ({@code bool}), 1 = transfer result (15.x). */
    public static final int T1_OUT_CHEAT_PERMISSION = 0, T1_OUT_TRANSFER_RESULT = 1;

    // ---- T2 (JEI 17.x NeoForge 20.4): jei_to_server:<PacketIdServer name lower-case>, body without ordinal
    public static final String T2_TRANSFER = "jei_to_server:recipe_transfer";
    public static final String T2_DELETE = "jei_to_server:delete_item";
    public static final String T2_GIVE = "jei_to_server:give_item";
    public static final String T2_SET_HOTBAR = "jei_to_server:set_hotbar_item";
    public static final String T2_CHEAT_REQUEST = "jei_to_server:cheat_permission_request";
    public static final List<String> T2_INCOMING = List.of(T2_TRANSFER, T2_DELETE, T2_GIVE, T2_SET_HOTBAR, T2_CHEAT_REQUEST);
    /** Clientbound: {@code bool hasPermission}. */
    public static final String T2_OUT_CHEAT_PERMISSION = "jei_to_client:cheat_permission";

    /** Every channel registered as incoming (all families). */
    public static List<String> allIncoming() {
        List<String> out = new ArrayList<>(T3_INCOMING);
        out.addAll(T3_FORGE_EXTRA);
        out.addAll(T1_CHANNELS);
        out.addAll(T2_INCOMING);
        return List.copyOf(out);
    }

    /** Every channel the server sends on (all families). */
    public static List<String> allOutgoing() {
        List<String> out = new ArrayList<>(T3_OUTGOING);
        out.addAll(T1_CHANNELS);
        out.add(T2_OUT_CHEAT_PERMISSION);
        return List.copyOf(out);
    }

    /** Family a serverbound channel belongs to, or null. */
    public static Family family(String channel) {
        if (channel == null) return null;
        if (T1_CHANNELS.contains(channel)) return Family.T1;
        if (T2_INCOMING.contains(channel)) return Family.T2;
        if (T3_INCOMING.contains(channel)) return Family.T3;
        if (T3_FORGE_EXTRA.contains(channel)) return Family.T3_FORGE;
        return null;
    }

    public static boolean isTransfer(String channel) {
        return TRANSFER.equals(channel) || TRANSFER_COUNTED.equals(channel) || TRANSFER_RESULT.equals(channel)
                || TRANSFER_COUNTED_RESULT.equals(channel);
    }

    public static boolean isCheat(String channel) {
        return DELETE_ITEM.equals(channel) || GIVE_ITEM.equals(channel) || SET_HOTBAR.equals(channel) || CHEAT_REQUEST.equals(channel);
    }

    public static boolean counted(String channel) {
        return TRANSFER_COUNTED.equals(channel) || TRANSFER_COUNTED_RESULT.equals(channel);
    }

    public static boolean withResult(String channel) {
        return TRANSFER_RESULT.equals(channel) || TRANSFER_COUNTED_RESULT.equals(channel);
    }

    /** T1 ordinal of a transfer packet. */
    public static boolean isT1Transfer(int ordinal) {
        return ordinal == T1_TRANSFER || ordinal == T1_TRANSFER_COUNTED || ordinal == T1_TRANSFER_RESULT
                || ordinal == T1_TRANSFER_COUNTED_RESULT;
    }

    /** T1 ordinal of a cheat packet (delete, give, set hotbar, cheat request). */
    public static boolean isT1Cheat(int ordinal) {
        return ordinal >= T1_DELETE && ordinal <= T1_CHEAT_REQUEST;
    }
}
