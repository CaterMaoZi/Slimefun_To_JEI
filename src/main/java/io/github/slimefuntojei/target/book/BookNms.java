// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.book;

import io.github.slimefuntojei.net.NettyInstaller;
import io.github.slimefuntojei.platform.Nms;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The server classes of the recipe-book packets (1.21.2+, by reflection, shape-detected). Builds display-only
 * {@code RecipeDisplayEntry}s ({@code ShapedCraftingRecipeDisplay} at the crafting table, no crafting requirements, so
 * the client never counts them as craftable), the add / remove packets and the ghost recipe answer. Slot items are
 * {@code ItemStackSlotDisplay(ItemStackTemplate)} on 26.x and {@code ItemStackSlotDisplay(ItemStack)} before. Every
 * packet is a real server packet sent through the player's connection, so ViaVersion / ViaBackwards translate it.
 */
final class BookNms {

    static final int BASE_ID = NettyInstaller.DISPLAY_ID_BASE;

    private final Constructor<?> stackSlot, composite, shaped, displayId, displayEntry, addEntry, addPacket, removePacket, ghost;
    private final Method fromStack;
    private final boolean entryFlagsByte;
    private final Object empty;
    private final Object[] categories;

    BookNms() throws ReflectiveOperationException {
        Class<?> slotDisplay = Nms.cls("net.minecraft.world.item.crafting.display.SlotDisplay");
        Class<?> nmsStack = Nms.cls("net.minecraft.world.item.ItemStack");
        Class<?> template = Nms.firstClass("net.minecraft.world.item.ItemStackTemplate");
        Class<?> recipeDisplay = Nms.cls("net.minecraft.world.item.crafting.display.RecipeDisplay");
        Class<?> idCls = Nms.cls("net.minecraft.world.item.crafting.display.RecipeDisplayId");
        Class<?> category = Nms.cls("net.minecraft.world.item.crafting.RecipeBookCategory");
        Class<?> entryCls = Nms.cls("net.minecraft.world.item.crafting.display.RecipeDisplayEntry");
        Class<?> addEntryCls = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket$Entry");
        Class<?> stackSlotCls = Nms.cls("net.minecraft.world.item.crafting.display.SlotDisplay$ItemStackSlotDisplay");
        if (template != null) {
            stackSlot = stackSlotCls.getConstructor(template);
            Method f = Nms.methodOrNull(template, "fromNonEmptyStack", nmsStack);
            if (f == null) f = Nms.method(template, "fromStack", nmsStack);
            fromStack = f;
        } else {
            stackSlot = stackSlotCls.getConstructor(nmsStack);
            fromStack = null;
        }
        composite = Nms.cls("net.minecraft.world.item.crafting.display.SlotDisplay$Composite").getConstructor(List.class);
        empty = Nms.cls("net.minecraft.world.item.crafting.display.SlotDisplay$Empty").getField("INSTANCE").get(null);
        shaped = Nms.cls("net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay")
                .getConstructor(int.class, int.class, List.class, slotDisplay, slotDisplay);
        displayId = idCls.getConstructor(int.class);
        displayEntry = entryCls.getConstructor(idCls, recipeDisplay, OptionalInt.class, category, Optional.class);
        Constructor<?> flags = null, bools = null;
        for (Constructor<?> k : addEntryCls.getConstructors()) {
            Class<?>[] p = k.getParameterTypes();
            if (p.length == 3 && p[0] == entryCls && p[1] == boolean.class && p[2] == boolean.class) bools = k;
            if (p.length == 2 && p[0] == entryCls && p[1] == byte.class) flags = k;
        }
        if (bools == null && flags == null) throw new NoSuchMethodException("ClientboundRecipeBookAddPacket.Entry(RecipeDisplayEntry, …)");
        addEntry = bools != null ? bools : flags;
        entryFlagsByte = bools == null;
        Class<?> addPacketCls = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket");
        addPacket = addPacketCls.getConstructor(List.class, boolean.class);
        removePacket = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookRemovePacket").getConstructor(List.class);
        ghost = Nms.cls("net.minecraft.network.protocol.game.ClientboundPlaceGhostRecipePacket").getConstructor(int.class, recipeDisplay);
        Class<?> cats = Nms.cls("net.minecraft.world.item.crafting.RecipeBookCategories");
        categories = new Object[]{cats.getField("CRAFTING_BUILDING_BLOCKS").get(null), cats.getField("CRAFTING_REDSTONE").get(null),
                cats.getField("CRAFTING_EQUIPMENT").get(null), cats.getField("CRAFTING_MISC").get(null)};
        for (Object c : categories) if (c == null) throw new IllegalStateException("recipe book categories not bootstrapped");
    }

    /** One slot showing exactly {@code nmsStack}. */
    Object slot(Object nmsStack) throws ReflectiveOperationException {
        return stackSlot.newInstance(fromStack == null ? nmsStack : fromStack.invoke(null, nmsStack));
    }

    /** One slot showing several items in turn ({@code SlotDisplay.Composite}); a single item stays a plain slot. */
    Object anyOf(List<Object> slots) throws ReflectiveOperationException {
        if (slots.isEmpty()) return empty;
        return slots.size() == 1 ? slots.get(0) : composite.newInstance(List.copyOf(slots));
    }

    Object empty() {
        return empty;
    }

    /** 3×3 crafting table display: {@code cells} row-major (9 slot displays, {@link #empty} for no ingredient). */
    Object grid(List<Object> cells, Object result, Object station) throws ReflectiveOperationException {
        if (cells.size() != 9) throw new IllegalArgumentException("grid needs 9 cells");
        return shaped.newInstance(3, 3, List.copyOf(cells), result, station);
    }

    /** {@code ClientboundRecipeBookAddPacket.Entry}: no toast, not highlighted, no crafting requirements. */
    Object entry(int id, Object display, int category) throws ReflectiveOperationException {
        Object cat = categories[category < 0 || category >= categories.length ? 3 : category];
        Object e = displayEntry.newInstance(displayId.newInstance(id), display, OptionalInt.empty(), cat, Optional.empty());
        return entryFlagsByte ? addEntry.newInstance(e, (byte) 0) : addEntry.newInstance(e, false, false);
    }

    Object addPacket(List<Object> entries) throws ReflectiveOperationException {
        return addPacket.newInstance(List.copyOf(entries), false);
    }

    Object removePacket(List<Integer> ids) throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>(ids.size());
        for (int i : ids) out.add(displayId.newInstance(i));
        return removePacket.newInstance(out);
    }

    Object ghostPacket(int containerId, Object display) throws ReflectiveOperationException {
        return ghost.newInstance(containerId, display);
    }
}
