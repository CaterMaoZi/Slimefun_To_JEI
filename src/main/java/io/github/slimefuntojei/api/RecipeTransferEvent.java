// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.api;

import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;

/**
 * Fired on the player's thread before SlimeFunToJEI moves items for JEI's "+" button (recipe transfer) into the
 * player's crafting grid. Cancel it to refuse the transfer (tutorials, locked inventories, minigames …); nothing is
 * moved then and JEI is told the transfer failed. The transfer itself only ever moves items between the player's own
 * inventory and the crafting grid, and never creates or deletes items.
 */
public final class RecipeTransferEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    /** {@code WORKBENCH} (crafting table) or {@code CRAFTING} (the player's own 2×2 grid). */
    private final String menu;
    private final int operations;
    private final boolean maxTransfer;
    private boolean cancelled;

    public RecipeTransferEvent(Player who, String menu, int operations, boolean maxTransfer) {
        super(who);
        this.menu = menu;
        this.operations = operations;
        this.maxTransfer = maxTransfer;
    }

    /** {@code WORKBENCH} or {@code CRAFTING} ({@code InventoryType} name of the open menu). */
    public String getMenu() {
        return menu;
    }

    /** Number of slot operations JEI asked for. */
    public int getOperations() {
        return operations;
    }

    /** Shift-click "+" (as many sets as possible). */
    public boolean isMaxTransfer() {
        return maxTransfer;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancel) {
        this.cancelled = cancel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
