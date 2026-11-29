// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.platform.Nms;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Server classes of the recipe-book displays the REI target sends (1.21.2+, reflection, shape-detected; the same
 * classes the vanilla recipe book uses, so ViaVersion / ViaBackwards translate every packet): shaped / shapeless
 * crafting, furnace (smelting, blasting, smoking, campfire), stonecutter and smithing displays with
 * {@code ItemStackSlotDisplay} items ({@code ItemStackTemplate} on 26.x), the station as {@code ItemSlotDisplay} like
 * vanilla, entries without crafting requirements (never shown as craftable) and with flags 0 (no toast, no
 * highlight), the add / remove / ghost packets and {@code ServerRecipeBook.sendInitialRecipeBook}.
 *
 * <p>Works on any class loader set with {@link Nms#useLoader} (the offline harness runs it on the official server jar).
 */
public final class ReiNms {

    /** Recipe-book categories (registry network order 0 … 12). */
    public enum Category {
        CRAFTING_BUILDING_BLOCKS, CRAFTING_REDSTONE, CRAFTING_EQUIPMENT, CRAFTING_MISC, FURNACE_FOOD, FURNACE_BLOCKS,
        FURNACE_MISC, BLAST_FURNACE_BLOCKS, BLAST_FURNACE_MISC, SMOKER_FOOD, STONECUTTER, SMITHING, CAMPFIRE
    }

    /** Crafting station items shown in the display's station slot. */
    public enum Station {
        CRAFTING_TABLE, FURNACE, BLAST_FURNACE, SMOKER, CAMPFIRE, STONECUTTER, SMITHING_TABLE
    }

    private final Constructor<?> stackSlot, composite, shaped, shapeless, furnace, displayId, displayEntry, addEntry,
            addPacket, removePacket, ghost;
    private final Constructor<?> stonecutter, smithing;   // null when absent
    private final Method fromStack;
    private final boolean entryFlagsByte;
    private final Object empty, anyFuel;
    private final Object[] categories = new Object[Category.values().length];
    private final Object[] stations = new Object[Station.values().length];

    public ReiNms() throws ReflectiveOperationException {
        String d = "net.minecraft.world.item.crafting.display.";
        Class<?> slotDisplay = Nms.cls(d + "SlotDisplay");
        Class<?> nmsStack = Nms.cls("net.minecraft.world.item.ItemStack");
        Class<?> template = Nms.firstClass("net.minecraft.world.item.ItemStackTemplate");
        Class<?> recipeDisplay = Nms.cls(d + "RecipeDisplay");
        Class<?> idCls = Nms.cls(d + "RecipeDisplayId");
        Class<?> category = Nms.cls("net.minecraft.world.item.crafting.RecipeBookCategory");
        Class<?> entryCls = Nms.cls(d + "RecipeDisplayEntry");
        Class<?> addEntryCls = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket$Entry");
        Class<?> stackSlotCls = Nms.cls(d + "SlotDisplay$ItemStackSlotDisplay");
        if (template != null) {
            stackSlot = stackSlotCls.getConstructor(template);
            Method f = Nms.methodOrNull(template, "fromNonEmptyStack", nmsStack);
            if (f == null) f = Nms.method(template, "fromStack", nmsStack);
            fromStack = f;
        } else {
            stackSlot = stackSlotCls.getConstructor(nmsStack);
            fromStack = null;
        }
        composite = Nms.cls(d + "SlotDisplay$Composite").getConstructor(List.class);
        empty = Nms.cls(d + "SlotDisplay$Empty").getField("INSTANCE").get(null);
        anyFuel = Nms.cls(d + "SlotDisplay$AnyFuel").getField("INSTANCE").get(null);
        shaped = Nms.cls(d + "ShapedCraftingRecipeDisplay").getConstructor(int.class, int.class, List.class, slotDisplay, slotDisplay);
        shapeless = Nms.cls(d + "ShapelessCraftingRecipeDisplay").getConstructor(List.class, slotDisplay, slotDisplay);
        furnace = Nms.cls(d + "FurnaceRecipeDisplay").getConstructor(slotDisplay, slotDisplay, slotDisplay, slotDisplay, int.class, float.class);
        Class<?> sc = Nms.firstClass(d + "StonecutterRecipeDisplay");
        stonecutter = sc == null ? null : sc.getConstructor(slotDisplay, slotDisplay, slotDisplay);
        Class<?> sm = Nms.firstClass(d + "SmithingRecipeDisplay");
        smithing = sm == null ? null : sm.getConstructor(slotDisplay, slotDisplay, slotDisplay, slotDisplay, slotDisplay);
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
        addPacket = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket").getConstructor(List.class, boolean.class);
        removePacket = Nms.cls("net.minecraft.network.protocol.game.ClientboundRecipeBookRemovePacket").getConstructor(List.class);
        ghost = Nms.cls("net.minecraft.network.protocol.game.ClientboundPlaceGhostRecipePacket").getConstructor(int.class, recipeDisplay);
        Class<?> cats = Nms.cls("net.minecraft.world.item.crafting.RecipeBookCategories");
        for (Category c : Category.values()) {
            categories[c.ordinal()] = cats.getField(c.name()).get(null);
            if (categories[c.ordinal()] == null) throw new IllegalStateException("recipe book categories not bootstrapped");
        }
        Class<?> items = Nms.cls("net.minecraft.world.item.Items");
        Class<?> item = Nms.cls("net.minecraft.world.item.Item");
        Constructor<?> itemSlot = Nms.cls(d + "SlotDisplay$ItemSlotDisplay").getConstructor(item);
        for (Station s : Station.values()) {
            Object it = items.getField(s.name()).get(null);
            if (it == null) throw new IllegalStateException("items not bootstrapped");
            stations[s.ordinal()] = itemSlot.newInstance(it);
        }
    }

    /** Stonecutter and smithing displays exist (1.21.2+; always true on supported servers). */
    public boolean hasStonecutterAndSmithing() {
        return stonecutter != null && smithing != null;
    }

    /** One slot showing exactly {@code nmsStack}. */
    public Object slot(Object nmsStack) throws ReflectiveOperationException {
        return stackSlot.newInstance(fromStack == null ? nmsStack : fromStack.invoke(null, nmsStack));
    }

    /** One slot showing several items in turn; a single item stays a plain slot, none is {@link #empty()}. */
    public Object anyOf(List<Object> slots) throws ReflectiveOperationException {
        if (slots.isEmpty()) return empty;
        return slots.size() == 1 ? slots.get(0) : composite.newInstance(List.copyOf(slots));
    }

    public Object empty() {
        return empty;
    }

    public Object station(Station s) {
        return stations[s.ordinal()];
    }

    public Object shaped(int width, int height, List<Object> cells, Object result, Station station) throws ReflectiveOperationException {
        if (width < 1 || height < 1 || cells.size() != width * height) throw new IllegalArgumentException("bad shape");
        return shaped.newInstance(width, height, List.copyOf(cells), result, station(station));
    }

    public Object shapeless(List<Object> ingredients, Object result, Station station) throws ReflectiveOperationException {
        if (ingredients.isEmpty()) throw new IllegalArgumentException("no ingredient");
        return shapeless.newInstance(List.copyOf(ingredients), result, station(station));
    }

    public Object furnace(Object ingredient, Object result, Station station, int duration, float experience)
            throws ReflectiveOperationException {
        return furnace.newInstance(ingredient, anyFuel, result, station(station), duration, experience);
    }

    public Object stonecutter(Object input, Object result) throws ReflectiveOperationException {
        if (stonecutter == null) throw new IllegalStateException("no StonecutterRecipeDisplay");
        return stonecutter.newInstance(input, result, station(Station.STONECUTTER));
    }

    public Object smithing(Object template, Object base, Object addition, Object result) throws ReflectiveOperationException {
        if (smithing == null) throw new IllegalStateException("no SmithingRecipeDisplay");
        return smithing.newInstance(template, base, addition, result, station(Station.SMITHING_TABLE));
    }

    /** {@code ClientboundRecipeBookAddPacket.Entry}: no toast, not highlighted, no crafting requirements, no group. */
    public Object entry(int id, Object display, Category category) throws ReflectiveOperationException {
        Object e = displayEntry.newInstance(displayId.newInstance(id), display, OptionalInt.empty(),
                categories[category.ordinal()], Optional.empty());
        return entryFlagsByte ? addEntry.newInstance(e, (byte) 0) : addEntry.newInstance(e, false, false);
    }

    /** {@code new ClientboundRecipeBookAddPacket(entries, replace=false)}. */
    public Object addPacket(List<Object> entries) throws ReflectiveOperationException {
        return addPacket.newInstance(List.copyOf(entries), false);
    }

    public Object removePacket(List<Integer> ids) throws ReflectiveOperationException {
        List<Object> out = new ArrayList<>(ids.size());
        for (int i : ids) out.add(displayId.newInstance(i));
        return removePacket.newInstance(out);
    }

    public Object ghostPacket(int containerId, Object display) throws ReflectiveOperationException {
        return ghost.newInstance(containerId, display);
    }

    /**
     * {@code serverPlayer.getRecipeBook().sendInitialRecipeBook(serverPlayer)}: the player's whole book again
     * ({@code replace}). Main / entity thread.
     */
    public static void sendInitialRecipeBook(Object serverPlayer) throws ReflectiveOperationException {
        Object book = Nms.method(serverPlayer.getClass(), "getRecipeBook").invoke(serverPlayer);
        Method send = Nms.methodByArity(book.getClass(), "sendInitialRecipeBook", 1);
        if (send == null) throw new NoSuchMethodException("ServerRecipeBook.sendInitialRecipeBook(ServerPlayer)");
        send.invoke(book, serverPlayer);
    }
}
