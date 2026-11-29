// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.transfer;

import io.github.slimefuntojei.transfer.JeiTransferCodec.Request;
import io.github.slimefuntojei.transfer.TransferPlanner.Layout;
import io.github.slimefuntojei.transfer.TransferPlanner.Plan;
import io.github.slimefuntojei.transfer.TransferPlanner.Stack;
import org.bukkit.GameMode;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Applies a transfer to the player's open crafting menu: only the vanilla crafting table and the player's own 2×2 grid
 * with JEI's exact layout, owned by the player; plans on copies ({@link TransferPlanner}), writes only the planned
 * slots, restores the originals on any exception, then resyncs the inventory. {@code InventoryView} is reached
 * reflectively (it is a class in the 1.20.6 API and an interface from 1.21 on).
 */
final class InventoryApplier {

    private static final Method TOP = viewMethod("getTopInventory");
    private static final Method BOTTOM = viewMethod("getBottomInventory");
    private static final Method GET = viewMethod("getItem", int.class);
    private static final Method SET = viewMethod("setItem", int.class, ItemStack.class);
    private static final Method INVENTORY = viewMethod("getInventory", int.class);
    private static final Method SLOT_TYPE = viewMethod("getSlotType", int.class);

    /** Bukkit items: exact match (type and all components), slot limit = the item's stack size (at most 99). */
    static final TransferPlanner.Kind<ItemStack> ITEMS = new TransferPlanner.Kind<>() {
        @Override
        public boolean same(ItemStack a, ItemStack b) {
            return a.isSimilar(b);
        }

        @Override
        public int max(ItemStack item) {
            return Math.max(1, Math.min(99, item.getMaxStackSize()));
        }
    };

    private final Logger log;

    InventoryApplier(Logger log) {
        this.log = log;
    }

    private static Method viewMethod(String name, Class<?>... args) {
        try {
            return org.bukkit.inventory.InventoryView.class.getMethod(name, args);
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Menu name ({@code WORKBENCH} / {@code CRAFTING}) of the open vanilla crafting menu, or null. */
    static String menu(Player p) {
        try {
            Object view = p.getOpenInventory();
            Inventory top = (Inventory) TOP.invoke(view);
            return top.getType().name();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** True when the planned transfer was applied. */
    boolean apply(Player p, Request r, Predicate<ItemStack> pinned) {
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR) return false;
        try {
            Object view = p.getOpenInventory();
            Inventory top = (Inventory) TOP.invoke(view);
            Inventory bottom = (Inventory) BOTTOM.invoke(view);
            Layout layout = Layout.of(top.getType().name());
            // A real crafting menu (plugin GUIs of type WORKBENCH are not CraftingInventory) owned by this player.
            if (layout == null || !(top instanceof CraftingInventory) || !owner(top, p)
                    || !(bottom instanceof PlayerInventory) || !owner(bottom, p)
                    || top.getSize() != layout.gridStart + layout.gridCount) return false;
            if (TransferPlanner.validate(r, layout) != null) return false;
            Map<Integer, Stack<ItemStack>> start = new HashMap<>();
            Map<Integer, ItemStack> original = new HashMap<>();
            for (int raw : r.craftingSlots()) {
                if (INVENTORY.invoke(view, raw) != top || SLOT_TYPE.invoke(view, raw) != InventoryType.SlotType.CRAFTING) return false;
                snapshot(view, raw, start, original);
            }
            for (int raw : r.inventorySlots()) {
                Object t = SLOT_TYPE.invoke(view, raw);
                if (INVENTORY.invoke(view, raw) != bottom || (t != InventoryType.SlotType.CONTAINER && t != InventoryType.SlotType.QUICKBAR)) {
                    return false;
                }
                snapshot(view, raw, start, original);
            }
            Plan<ItemStack> plan = TransferPlanner.plan(r, start, ITEMS, pinned);
            if (!plan.ok()) return false;
            List<Integer> written = new ArrayList<>();
            try {
                for (Map.Entry<Integer, Stack<ItemStack>> e : plan.after().entrySet()) {
                    int raw = e.getKey();
                    Stack<ItemStack> before = start.get(raw), after = e.getValue();
                    if (sameStack(before, after)) continue;
                    written.add(raw);
                    SET.invoke(view, raw, after == null ? null : copy(after));
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                for (int raw : written) {
                    try {
                        SET.invoke(view, raw, original.get(raw));
                    } catch (ReflectiveOperationException | RuntimeException again) {
                        log.severe("Could not restore slot " + raw + " of " + p.getName() + " after a failed transfer: " + again);
                    }
                }
                log.warning("Recipe transfer for " + p.getName() + " failed and was undone: " + ex);
                return false;
            }
            p.updateInventory();
            return true;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            log.fine("Recipe transfer refused for " + p.getName() + ": " + ex);
            return false;
        }
    }

    private static boolean owner(Inventory inv, Player p) {
        InventoryHolder h = inv.getHolder();
        return h instanceof HumanEntity he && he.getUniqueId().equals(p.getUniqueId());
    }

    private static void snapshot(Object view, int raw, Map<Integer, Stack<ItemStack>> start, Map<Integer, ItemStack> original)
            throws ReflectiveOperationException {
        ItemStack it = (ItemStack) GET.invoke(view, raw);
        if (it == null || it.getType().isAir() || it.getAmount() <= 0) {
            start.put(raw, null);
            original.put(raw, null);
        } else {
            ItemStack c = it.clone();
            start.put(raw, new Stack<>(c, c.getAmount()));
            original.put(raw, it.clone());
        }
    }

    private static boolean sameStack(Stack<ItemStack> a, Stack<ItemStack> b) {
        if (a == null || b == null) return a == b;
        return a.count() == b.count() && a.item().isSimilar(b.item());
    }

    private static ItemStack copy(Stack<ItemStack> st) {
        ItemStack c = st.item().clone();
        c.setAmount(st.count());
        return c;
    }
}
