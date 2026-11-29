// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.encode.Out;

import java.util.Collection;
import java.util.List;
import java.util.Locale;

/**
 * REI (Roughly Enough Items) wire facts, pure (docs/DESIGN.md §4.7.2, research {@code rei.md} §4).
 *
 * <p>The only REI payload the plugin ever writes is an <em>empty</em> {@code roughlyenoughitems:sync_displays} "SET":
 * REI 18.0.815 / 21.11.816 / 26.x load the client's own vanilla recipes a few seconds after joining a server that has no
 * REI and then reload, which drops every display that came from the server's recipe book (our display-only entries and
 * the unlocked vanilla recipes). Any display sync received before that switches the local fallback off for the
 * connection. The body is REI's {@code DisplaySyncPacket(SET, [], 0)} inside Architectury's framing (12+, MC 1.20.5+):
 * <pre>
 *   VarInt 11            Architectury BufCustomPacketPayload = ByteBufCodecs.BYTE_ARRAY (length of what follows)
 *   byte   3             SplitPacketTransformer ONLY (whole payload in this packet)
 *   VarInt 1             DisplaySyncPacket.SyncType SET (ByIdMap ordinal)
 *   VarInt 0             no displays
 *   int64  0             version (ignored by the client)
 * </pre>
 *
 * <p>The plugin never registers an incoming {@code roughlyenoughitems:*} channel: REI treats the cheat channels
 * ({@code create_item}, {@code create_item_grab}, {@code delete_item}) as "the server has REI" and then ignores the vanilla
 * recipe book, and {@code move_items_new} would switch REI's "+" to its own NBT protocol.
 */
public final class ReiPackets {

    /** Namespace of every REI channel. */
    public static final String NAMESPACE = "roughlyenoughitems";
    /** Server → client display sync (REI 17.0.807+, MC 1.21.2+). */
    public static final String SYNC_DISPLAYS = NAMESPACE + ":sync_displays";
    /** The three channels REI's {@code canUsePackets()} requires on the server; any of them turns recipe-book reading off. */
    public static final List<String> CHEAT_CHANNELS = List.of(NAMESPACE + ":create_item", NAMESPACE + ":create_item_grab",
            NAMESPACE + ":delete_item");
    /** REI's own transfer channel (makes "+" use REI's protocol instead of the vanilla place-recipe packet). */
    public static final String MOVE_ITEMS = NAMESPACE + ":move_items_new";
    /** First client protocol whose REI reads the recipe book and understands {@code sync_displays} (1.21.2). */
    public static final int FIRST_BOOK_PROTOCOL = 768;
    /** {@code DisplaySyncPacket.SyncType} ordinals. */
    static final int APPEND = 0, SET = 1;
    /** Architectury {@code SplitPacketTransformer} header byte for an unsplit payload. */
    static final int ONLY = 3;

    private static final byte[] EMPTY_SYNC = build();

    private ReiPackets() {
    }

    private static byte[] build() {
        Out inner = new Out(16);
        inner.writeByte(ONLY);
        inner.writeVarInt(SET);
        inner.writeVarInt(0);
        inner.writeLong(0L);
        byte[] body = inner.toByteArray();
        Out framed = new Out(body.length + 1);
        framed.writeVarInt(body.length);
        framed.writeBytes(body);
        return framed.toByteArray();
    }

    /** Body of the empty display sync on {@link #SYNC_DISPLAYS} (a fresh copy, 12 bytes). */
    public static byte[] emptyDisplaySync() {
        return EMPTY_SYNC.clone();
    }

    /** True when the client announced any REI channel (REI is installed; Fabric announces about one round trip after login). */
    public static boolean announcesRei(Collection<String> clientChannels) {
        if (clientChannels == null) return false;
        for (String ch : clientChannels) {
            if (ch != null && ch.toLowerCase(Locale.ROOT).startsWith(NAMESPACE + ":")) return true;
        }
        return false;
    }

    /** True when the client announced {@code sync_displays}: REI 17+, which reads the recipe book. */
    public static boolean announcesBookRei(Collection<String> clientChannels) {
        if (clientChannels == null) return false;
        for (String ch : clientChannels) if (SYNC_DISPLAYS.equalsIgnoreCase(ch)) return true;
        return false;
    }

    /**
     * Server-side incoming channels that change REI's behaviour (registered by some other plugin): a non-null result
     * names them. REI ignores the recipe book when all three cheat channels are announced, and uses its own transfer
     * protocol with {@code move_items_new}.
     */
    public static String serverChannelProblem(Collection<String> serverIncoming) {
        if (serverIncoming == null) return null;
        boolean cheats = true;
        for (String c : CHEAT_CHANNELS) cheats &= serverIncoming.contains(c);
        boolean move = serverIncoming.contains(MOVE_ITEMS);
        if (!cheats && !move) return null;
        StringBuilder b = new StringBuilder("another plugin registered ");
        if (cheats) b.append("REI's cheat channels (REI then ignores the recipe book)");
        if (cheats && move) b.append(" and ");
        if (move) b.append(MOVE_ITEMS + " (REI's \"+\" then needs a server-side REI)");
        return b.toString();
    }
}
