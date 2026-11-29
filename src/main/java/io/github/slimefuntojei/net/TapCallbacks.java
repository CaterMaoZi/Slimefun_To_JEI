// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.net;

import java.util.List;

/** What the Netty handlers ask the sync service. Netty thread: implementations must not block and never throw. */
public interface TapCallbacks {

    /** {@code ClientboundFinishConfigurationPacket} about to be written: packets to write right before it. */
    default List<Object> configEnd(ClientInfo c) {
        return List.of();
    }

    /** First recipe update of a connection: {@code c} was just identified. */
    void identified(ClientInfo c);

    /** Packets to write immediately before a {@code ClientboundUpdateRecipesPacket}. */
    List<Object> beforeRecipes(ClientInfo c, boolean first);

    /** Packets to write immediately after it. */
    List<Object> afterRecipes(ClientInfo c, boolean first);

    /** A recipe update after login that we did not send (e.g. {@code /minecraft:reload}). */
    void externalRecipeUpdate();

    /** The server sent the player's full recipe book ({@code replace}): our book entries are gone on the client. */
    void bookReset(ClientInfo c);

    /** Click on a recipe-book entry with a display id ≥ 1 000 000: the packet to answer with, or null. */
    Object placeRecipe(ClientInfo c, int containerId, int displayId);

    void warnOnce(String key, String message, Throwable t);
}
