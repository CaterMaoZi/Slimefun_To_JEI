package io.github.slimefuntojei.transfer;

import java.util.List;

/**
 * JEI's server-side channel families (docs/DESIGN.md §4.11). JEI switches its "+" button on when the server announces
 * a JEI channel in {@code minecraft:register}; Bukkit announces every registered incoming plugin channel.
 *
 * <p>Implemented: {@link Family#T3} — separate ids per packet, JEI 18.x (1.20.6) → 31.x (26.3) on Fabric and NeoForge.
 * Extension points for the Forge / older-JEI work: T1 ({@code jei:channel} + ordinal byte, JEI 15.x Fabric / 17.x
 * Forge), T2 ({@code jei_to_server:*}, JEI 17.x NeoForge) and T3-Forge (JEI 19.x Forge 1.21.1: all ten ids including
 * the two clientbound ones must be registered as incoming).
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
}
