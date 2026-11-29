// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package harness.rei;

import harness.FabricDecode;
import io.github.slimefuntojei.model.Cooking;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Origin;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Recipes;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.search.MarkerKeys;
import io.github.slimefuntojei.search.SearchIndexPack;
import io.github.slimefuntojei.target.rei.ReiBook;
import io.github.slimefuntojei.target.rei.ReiNms;
import io.github.slimefuntojei.target.rei.ReiStacks;
import io.github.slimefuntojei.target.rei.ReiTarget;
import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlaceGhostRecipePacket;
import net.minecraft.network.protocol.game.ClientboundRecipeBookAddPacket;
import net.minecraft.network.protocol.game.ClientboundRecipeBookRemovePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SmithingRecipeDisplay;
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.validation.DirectoryValidator;

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Offline proof of the REI target's recipe-book entries on one 26.x version, with the plugin's own {@link ReiBook} and
 * {@link ReiNms} code running on the official server classes (only the item-stack factory is the harness's: the plugin
 * builds stacks through Bukkit, which a vanilla jar does not have):
 * <ol>
 *   <li>vanilla copies of every recipe of the jar (shaped, shapeless, transmute, the four cooking types, stonecutting,
 *   smithing) and search copies of the generic samples (markers loaded from the generated search pack by the server's
 *   registry loader) are built, written with the server's {@code ClientboundRecipeBookAddPacket.STREAM_CODEC} in chunks
 *   of 256 and read back with the same codec (identical on the client of this version);</li>
 *   <li>every decoded entry is turned into what REI shows, transcribed from REI 26.x's client fillers
 *   ({@code ClientsidedCraftingDisplay}, the cooking fallback by station, stonecutter, smithing;
 *   {@code EntryIngredients.ofSlotDisplay}), and compared with the recipe it stands for: slot by slot the same items in the
 *   same order, names, counts, result, station, category, time and experience;</li>
 *   <li>search copies: the result is an enchanted book whose stored enchantments equal — and hash like, which is what
 *   REI's enchanted-book comparator uses — the book the creative tab lists for that marker
 *   ({@code EnchantmentHelper.createBook}); name, machine line and item model of the real item; <i>Locked</i> variants
 *   show nine named black wool;</li>
 *   <li>what ViaBackwards needs for clients older than 1.21.2: no tag slot anywhere, every slot an item stack or a
 *   composite of them, furnace categories that select the right legacy serializer, stonecutting / smithing only for
 *   protocol 775+;</li>
 *   <li>the remove and ghost packets round-trip; ids are unique, in the target's range, flags 0, no crafting
 *   requirements.</li>
 * </ol>
 *
 * <pre>BookCheck &lt;server.jar&gt; &lt;work-dir&gt;</pre>
 */
public final class BookCheck {

    static final PrintStream OUT = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
    static int failures, checks;
    static final Map<String, Integer> FAILS = new LinkedHashMap<>();
    static RegistryAccess access;
    static Registry<Enchantment> markers;

    static void check(boolean ok, String what) {
        checks++;
        if (ok) return;
        failures++;
        String key = what.length() > 60 ? what.substring(0, 60) : what;
        if (FAILS.merge(key, 1, Integer::sum) <= 3) OUT.println("FAIL " + what);
    }

    static void report(boolean ok, String what) {
        OUT.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        FabricDecode.bindItemComponents();
        Nms.useLoader(BookCheck.class.getClassLoader());
        OUT.println("Minecraft " + SharedConstants.getCurrentVersion().name() + " protocol " + SharedConstants.getProtocolVersion());
        try {
            run(Path.of(args[0]), Path.of(args[1]));
        } catch (Throwable t) {
            t.printStackTrace(OUT);
            failures++;
        }
        OUT.println(failures == 0 ? "BOOK OK protocol " + SharedConstants.getProtocolVersion() + " (" + checks + " checks)"
                : "BOOK FAILED " + failures + " of " + checks);
        System.exit(failures == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ setup

    static void run(Path jar, Path work) throws Exception {
        List<Recipe> samples = FabricDecode.samples();
        markers = loadMarkers(samples, work);
        List<Registry<?>> all = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(all::add);
        all.add(markers);
        access = new RegistryAccess.ImmutableRegistryAccess(all).freeze();
        Map<String, Integer> live = new HashMap<>();
        for (int i = 0; i < markers.size(); i++) live.put(markers.getKey(markers.byId(i)).toString(), i);

        List<Recipe> recipes = new ArrayList<>(FabricDecode.vanilla(jar));
        int server = recipes.size();
        recipes.addAll(samples);
        ReiNms nms = new ReiNms();
        report(nms.hasStonecutterAndSmithing(), "server has stonecutter and smithing recipe displays");
        long t0 = System.nanoTime();
        ReiBook.Prepared p = ReiBook.prepare(recipes, live, FabricDecode.PH, nms, new Stacks(), true, true, ReiTarget.BASE_ID);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        int expectSearch = 0;
        for (Recipe r : samples) {
            if (Recipes.crafting(r) && r.result() != null && r.result().mark() != null
                    && live.containsKey(MarkerKeys.enchantmentKey(r.result().mark().key()))) expectSearch++;
        }
        report(p.vanilla() == server && p.skipped() == 0, "built " + p.vanilla() + " vanilla copies of " + server
                + " server recipes and " + p.search() + " search copies in " + ms + " ms, skipped " + p.skipped() + " " + p.problems());
        report(p.search() == expectSearch && expectSearch >= 4, "search copies for every sample with a live marker (" + expectSearch + ")");

        // ---- wire: add packets in chunks, read back
        Map<Integer, RecipeDisplayEntry> decoded = new LinkedHashMap<>();
        Map<Integer, RecipeDisplayEntry> decodedLocked = new LinkedHashMap<>();
        int maxBytes = 0, packets = 0;
        for (boolean lockedVariant : new boolean[]{false, true}) {
            List<Object> entries = new ArrayList<>();
            for (ReiBook.Copy c : p.copies()) {
                Object e = lockedVariant ? c.lockedEntry() : c.openEntry();
                if (e != null) entries.add(e);
            }
            for (int i = 0; i < entries.size(); i += 256) {
                Object packet = nms.addPacket(entries.subList(i, Math.min(entries.size(), i + 256)));
                byte[] bytes = encode(ClientboundRecipeBookAddPacket.STREAM_CODEC, (ClientboundRecipeBookAddPacket) packet);
                maxBytes = Math.max(maxBytes, bytes.length);
                packets++;
                RegistryFriendlyByteBuf in = new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(bytes), access);
                ClientboundRecipeBookAddPacket back = ClientboundRecipeBookAddPacket.STREAM_CODEC.decode(in);
                check(in.readableBytes() == 0, "add packet consumed");
                check(!back.replace(), "add packet does not replace the book");
                for (ClientboundRecipeBookAddPacket.Entry e : back.entries()) {
                    check(!e.notification() && !e.highlight(), "entry flags 0 (no toast, no highlight)");
                    RecipeDisplayEntry c = e.contents();
                    check(c.craftingRequirements().isEmpty() && c.group().isEmpty(), "no crafting requirements, no group");
                    Map<Integer, RecipeDisplayEntry> into = lockedVariant ? decodedLocked : decoded;
                    check(into.put(c.id().index(), c) == null, "unique id " + c.id().index());
                }
            }
        }
        report(decoded.size() == p.size(), p.size() + " entries decoded in " + packets + " add packets, largest " + maxBytes
                + " bytes uncompressed");
        report(maxBytes < 2_097_152, "every 256-entry add packet stays below 2 MiB (the frame limit without compression)");
        for (int i = 0; i < p.size(); i++) {
            check(decoded.containsKey(ReiTarget.BASE_ID + i), "id " + (ReiTarget.BASE_ID + i) + " present");
        }

        // ---- REI's view of every entry, compared with the recipe
        int vanillaOk = 0, searchOk = 0, legacyFurnaceHidden = 0, lockedOk = 0;
        Map<String, Integer> kinds = new LinkedHashMap<>();
        for (int i = 0; i < p.size(); i++) {
            ReiBook.Copy c = p.copies().get(i);
            RecipeDisplayEntry e = decoded.get(ReiTarget.BASE_ID + i);
            if (e == null) continue;
            Recipe r = byId(recipes, c.recipeId());
            int before = failures;
            noTags(e.display(), c.recipeId());
            if (c.kind() == ReiBook.Kind.VANILLA) {
                kinds.merge(e.display().getClass().getSimpleName(), 1, Integer::sum);
                compareVanilla(r, c, e);
                if (e.display() instanceof FurnaceRecipeDisplay f && !legacyReiShows(f)) legacyFurnaceHidden++;
                if (failures == before) vanillaOk++;
            } else {
                compareSearch(r, c, e, false);
                RecipeDisplayEntry le = decodedLocked.get(ReiTarget.BASE_ID + i);
                if (c.lockedEntry() != null) {
                    check(le != null, c.recipeId() + ": locked variant decoded");
                    if (le != null) compareSearch(r, c, le, true);
                    if (failures == before) lockedOk++;
                } else {
                    check(r.lockKey() == null, c.recipeId() + ": lockable recipe has a locked variant");
                }
                if (failures == before) searchOk++;
            }
        }
        report(vanillaOk == p.vanilla(), "REI view of " + vanillaOk + "/" + p.vanilla() + " vanilla copies equals the recipe " + kinds);
        report(searchOk == p.search(), "REI view of " + searchOk + "/" + p.search() + " search copies: marker book result equals the "
                + "creative-tab book (" + lockedOk + " with locked variant)");
        OUT.println("note  REI 17.0-21.11 show a furnace entry only when its station is a furnace / smoker / blast furnace: "
                + legacyFurnaceHidden + " campfire copies are visible on REI 26.1+ only (vanilla does the same)");

        // ---- remove + ghost round trips
        Object remove = nms.removePacket(List.of(ReiTarget.BASE_ID, ReiTarget.BASE_ID + p.size() - 1));
        byte[] rb = encode(ClientboundRecipeBookRemovePacket.STREAM_CODEC, (ClientboundRecipeBookRemovePacket) remove);
        ClientboundRecipeBookRemovePacket rback = ClientboundRecipeBookRemovePacket.STREAM_CODEC.decode(
                new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(rb), access));
        report(rback.recipes().equals(List.of(new RecipeDisplayId(ReiTarget.BASE_ID), new RecipeDisplayId(ReiTarget.BASE_ID + p.size() - 1))),
                "remove packet round trip " + rback.recipes());
        ReiBook.Copy anySearch = p.copies().stream().filter(c -> c.kind() == ReiBook.Kind.SEARCH && c.lockedDisplay() != null)
                .findFirst().orElseThrow();
        Object ghost = nms.ghostPacket(3, anySearch.lockedDisplay());
        byte[] gb = encode(ClientboundPlaceGhostRecipePacket.STREAM_CODEC, (ClientboundPlaceGhostRecipePacket) ghost);
        ClientboundPlaceGhostRecipePacket gback = ClientboundPlaceGhostRecipePacket.STREAM_CODEC.decode(
                new RegistryFriendlyByteBuf(Unpooled.wrappedBuffer(gb), access));
        report(gback.containerId() == 3 && gback.recipeDisplay() instanceof ShapedCraftingRecipeDisplay,
                "ghost recipe packet round trip (container 3, " + gback.recipeDisplay().getClass().getSimpleName() + ")");
        if (!FAILS.isEmpty()) OUT.println("failure kinds: " + FAILS);
    }

    static Recipe byId(List<Recipe> all, String id) {
        for (Recipe r : all) if (r.id().equals(id)) return r;
        throw new IllegalStateException("no recipe " + id);
    }

    @SuppressWarnings("unchecked")
    static <T> byte[] encode(net.minecraft.network.codec.StreamCodec<? super RegistryFriendlyByteBuf, T> codec, T value) {
        RegistryFriendlyByteBuf out = new RegistryFriendlyByteBuf(Unpooled.buffer(), access);
        codec.encode(out, value);
        byte[] b = new byte[out.readableBytes()];
        out.readBytes(b);
        return b;
    }

    // ------------------------------------------------------------------ REI's view (transcribed from REI 26.x)

    /** {@code EntryIngredients.ofSlotDisplay}: the stacks REI shows for one slot. */
    static List<ItemStack> rei(SlotDisplay s) {
        List<ItemStack> out = new ArrayList<>();
        switch (s) {
            case SlotDisplay.Empty x -> {
            }
            case SlotDisplay.ItemSlotDisplay x -> out.add(new ItemStack(x.item()));
            case SlotDisplay.ItemStackSlotDisplay x -> out.add(x.stack().create());
            case SlotDisplay.Composite x -> {
                for (SlotDisplay c : x.contents()) out.addAll(rei(c));
            }
            default -> throw new IllegalStateException("unexpected slot display " + s);
        }
        return out;
    }

    /** ViaBackwards' {@code RecipeStorage.readSlotDisplay} turns tags into empty slots and keeps one composite entry. */
    static void noTags(RecipeDisplay d, String id) {
        List<SlotDisplay> slots = new ArrayList<>();
        switch (d) {
            case ShapedCraftingRecipeDisplay x -> {
                slots.addAll(x.ingredients());
                slots.add(x.result());
            }
            case ShapelessCraftingRecipeDisplay x -> {
                slots.addAll(x.ingredients());
                slots.add(x.result());
            }
            case FurnaceRecipeDisplay x -> {
                slots.add(x.ingredient());
                slots.add(x.result());
            }
            case StonecutterRecipeDisplay x -> {
                slots.add(x.input());
                slots.add(x.result());
            }
            case SmithingRecipeDisplay x -> {
                slots.add(x.template());
                slots.add(x.base());
                slots.add(x.addition());
                slots.add(x.result());
            }
            default -> check(false, id + ": unexpected display " + d.getClass().getSimpleName());
        }
        for (SlotDisplay s : slots) check(legacySafe(s), id + ": every slot is an item stack / composite of item stacks (no tag)");
    }

    static boolean legacySafe(SlotDisplay s) {
        return switch (s) {
            case SlotDisplay.Empty x -> true;
            case SlotDisplay.ItemStackSlotDisplay x -> true;
            case SlotDisplay.Composite x -> x.contents().stream().allMatch(c -> c instanceof SlotDisplay.ItemStackSlotDisplay);
            default -> false;
        };
    }

    /** REI 17.0-21.11 fill a furnace display only when its station is a furnace, smoker or blast furnace. */
    static boolean legacyReiShows(FurnaceRecipeDisplay f) {
        for (ItemStack st : rei(f.craftingStation())) {
            if (st.is(net.minecraft.world.item.Items.FURNACE) || st.is(net.minecraft.world.item.Items.SMOKER)
                    || st.is(net.minecraft.world.item.Items.BLAST_FURNACE)) return true;
        }
        return false;
    }

    static String key(ItemStack s) {
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    static String plain(Component c) {
        return c == null ? null : c.getString();
    }

    /** One slot of the recipe: the items it allows, in order (unknown items are left out like the plugin does). */
    static List<String> expected(Ingr in) {
        if (in == null) return List.of();
        return switch (in) {
            case Items it -> it.items();
            case Named n -> n.base();
        };
    }

    static void slot(String id, String what, Ingr in, SlotDisplay s) {
        List<ItemStack> got = rei(s);
        List<String> keys = got.stream().map(BookCheck::key).toList();
        check(keys.equals(expected(in)), id + " " + what + ": items " + keys + " = " + expected(in));
        if (in instanceof Named n) {
            for (ItemStack st : got) {
                Component name = n.look().itemName() ? st.get(DataComponents.ITEM_NAME) : st.get(DataComponents.CUSTOM_NAME);
                check(n.look().name() == null || Objects.equals(plain(name), n.look().name().plain()), id + " " + what + ": name kept");
                check(st.getCount() == Math.min(n.look().count(), st.getMaxStackSize()), id + " " + what + ": count kept");
            }
        }
    }

    static void result(String id, Display d, SlotDisplay s) {
        List<ItemStack> got = rei(s);
        check(got.size() == 1, id + ": one result stack");
        if (got.isEmpty()) return;
        ItemStack st = got.get(0);
        check(key(st).equals(d.item()), id + ": result " + key(st) + " = " + d.item());
        check(st.getCount() == Math.min(d.count(), st.getMaxStackSize()), id + ": result count " + st.getCount() + " = " + d.count());
    }

    static void station(String id, SlotDisplay s, net.minecraft.world.item.Item item) {
        List<ItemStack> st = rei(s);
        check(st.size() == 1 && st.get(0).is(item), id + ": station " + st + " = " + item);
    }

    static void category(String id, RecipeDisplayEntry e, RecipeBookCategory expect) {
        check(e.category() == expect, id + ": category " + BuiltInRegistries.RECIPE_BOOK_CATEGORY.getKey(e.category()) + " = "
                + BuiltInRegistries.RECIPE_BOOK_CATEGORY.getKey(expect));
    }

    static void compareVanilla(Recipe r, ReiBook.Copy c, RecipeDisplayEntry e) {
        String id = r.id();
        check(r.origin() == Origin.SERVER && id.equals(c.recipeKey()), id + ": vanilla copy keyed by its recipe");
        switch (r) {
            case Shaped s -> {
                if (!(e.display() instanceof ShapedCraftingRecipeDisplay d)) {
                    check(false, id + ": shaped display");
                    return;
                }
                check(d.width() == s.width() && d.height() == s.height(), id + ": shape " + d.width() + "x" + d.height());
                for (int k = 0; k < s.cells().size() && k < d.ingredients().size(); k++) slot(id, "cell " + k, s.cells().get(k), d.ingredients().get(k));
                result(id, s.result(), d.result());
                station(id, d.craftingStation(), net.minecraft.world.item.Items.CRAFTING_TABLE);
                category(id, e, crafting(s.category()));
            }
            case Shapeless s -> {
                if (!(e.display() instanceof ShapelessCraftingRecipeDisplay d)) {
                    check(false, id + ": shapeless display");
                    return;
                }
                check(d.ingredients().size() == s.ingredients().size(), id + ": ingredient count");
                for (int k = 0; k < s.ingredients().size() && k < d.ingredients().size(); k++) {
                    slot(id, "ingredient " + k, s.ingredients().get(k), d.ingredients().get(k));
                }
                result(id, s.result(), d.result());
                station(id, d.craftingStation(), net.minecraft.world.item.Items.CRAFTING_TABLE);
                category(id, e, crafting(s.category()));
            }
            case Cooking k -> {
                if (!(e.display() instanceof FurnaceRecipeDisplay d)) {
                    check(false, id + ": furnace display");
                    return;
                }
                slot(id, "input", k.input(), d.ingredient());
                result(id, k.result(), d.result());
                check(d.fuel() instanceof SlotDisplay.AnyFuel, id + ": fuel slot = any fuel");
                check(d.duration() == k.time() && d.experience() == k.experience(), id + ": time and experience");
                var item = switch (k.serializer()) {
                    case "minecraft:blasting" -> net.minecraft.world.item.Items.BLAST_FURNACE;
                    case "minecraft:smoking" -> net.minecraft.world.item.Items.SMOKER;
                    case "minecraft:campfire_cooking" -> net.minecraft.world.item.Items.CAMPFIRE;
                    default -> net.minecraft.world.item.Items.FURNACE;
                };
                station(id, d.craftingStation(), item);
                // ViaBackwards picks the legacy serializer from the category: 4-6 smelting, 7-8 blasting, 9 smoking, 12 campfire
                int cat = BuiltInRegistries.RECIPE_BOOK_CATEGORY.getId(e.category());
                String legacy = switch (cat) {
                    case 4, 5, 6 -> "minecraft:smelting";
                    case 7, 8 -> "minecraft:blasting";
                    case 9 -> "minecraft:smoking";
                    case 12 -> "minecraft:campfire_cooking";
                    default -> "?";
                };
                check(legacy.equals(k.serializer()), id + ": category " + cat + " selects " + legacy + " for ViaBackwards");
                // REI 26.x cooking fallback: smoker station -> smoking, blast furnace -> blasting, anything else -> smelting
                String rei26 = item == net.minecraft.world.item.Items.SMOKER ? "smoking"
                        : item == net.minecraft.world.item.Items.BLAST_FURNACE ? "blasting" : "smelting";
                String expect26 = switch (k.serializer()) {
                    case "minecraft:smoking" -> "smoking";
                    case "minecraft:blasting" -> "blasting";
                    default -> "smelting";
                };
                check(rei26.equals(expect26), id + ": REI 26.x shows it under " + rei26);
            }
            case Stonecut s -> {
                if (!(e.display() instanceof StonecutterRecipeDisplay d)) {
                    check(false, id + ": stonecutter display");
                    return;
                }
                slot(id, "input", s.input(), d.input());
                result(id, s.result(), d.result());
                station(id, d.craftingStation(), net.minecraft.world.item.Items.STONECUTTER);
                category(id, e, RecipeBookCategories.STONECUTTER);
                check(c.minProtocol() == ReiBook.STONECUTTER_SMITHING_PROTOCOL, id + ": only for REI 26.1+ (protocol 775)");
            }
            case Smithing s -> {
                if (!(e.display() instanceof SmithingRecipeDisplay d)) {
                    check(false, id + ": smithing display");
                    return;
                }
                slot(id, "template", s.template(), d.template());
                slot(id, "base", s.base(), d.base());
                slot(id, "addition", s.addition(), d.addition());
                result(id, s.result(), d.result());
                station(id, d.craftingStation(), net.minecraft.world.item.Items.SMITHING_TABLE);
                category(id, e, RecipeBookCategories.SMITHING);
                check(c.minProtocol() == ReiBook.STONECUTTER_SMITHING_PROTOCOL, id + ": only for REI 26.1+ (protocol 775)");
            }
        }
        if (!(r instanceof Stonecut) && !(r instanceof Smithing)) check(c.minProtocol() == 0, id + ": for every protocol");
    }

    static RecipeBookCategory crafting(int c) {
        return switch (c) {
            case Recipe.BUILDING -> RecipeBookCategories.CRAFTING_BUILDING_BLOCKS;
            case Recipe.REDSTONE -> RecipeBookCategories.CRAFTING_REDSTONE;
            case Recipe.EQUIPMENT -> RecipeBookCategories.CRAFTING_EQUIPMENT;
            default -> RecipeBookCategories.CRAFTING_MISC;
        };
    }

    static void compareSearch(Recipe r, ReiBook.Copy c, RecipeDisplayEntry e, boolean locked) {
        String id = r.id() + (locked ? " (locked)" : "");
        if (!(e.display() instanceof ShapedCraftingRecipeDisplay d)) {
            check(false, id + ": search copy is a shaped 3x3 display");
            return;
        }
        check(d.width() == 3 && d.height() == 3 && d.ingredients().size() == 9, id + ": 3x3 grid");
        List<Ingr> grid = Recipes.grid3x3(r);
        for (int k = 0; k < 9; k++) {
            if (locked) {
                List<ItemStack> st = rei(d.ingredients().get(k));
                check(st.size() == 1 && key(st.get(0)).equals(io.github.slimefuntojei.model.Placeholders.LOCKED_ITEM)
                        && FabricDecode.PH.locked().look().name().plain().equals(plain(st.get(0).get(DataComponents.CUSTOM_NAME))),
                        id + ": cell " + k + " is the named Locked wool");
            } else {
                slot(id, "cell " + k, grid.get(k), d.ingredients().get(k));
            }
        }
        List<ItemStack> res = rei(d.result());
        check(res.size() == 1, id + ": one result");
        if (res.isEmpty()) return;
        ItemStack book = res.get(0);
        Display real = r.result();
        String marker = MarkerKeys.enchantmentKey(real.mark().key());
        check(book.is(net.minecraft.world.item.Items.ENCHANTED_BOOK), id + ": result is the marker book");
        Holder<Enchantment> h = markers.get(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(marker))).orElseThrow();
        ItemStack creative = EnchantmentHelper.createBook(new EnchantmentInstance(h, h.value().getMaxLevel()));
        ItemEnchantments mine = book.get(DataComponents.STORED_ENCHANTMENTS), tab = creative.get(DataComponents.STORED_ENCHANTMENTS);
        check(Objects.equals(mine, tab) && Objects.hashCode(mine) == Objects.hashCode(tab),
                id + ": stored enchantments equal and hash like the creative-tab book (REI's comparator) " + mine + " / " + tab);
        check(real.name() == null || real.name().plain().equals(plain(book.get(DataComponents.CUSTOM_NAME))), id + ": real item's name");
        ItemLore lore = book.get(DataComponents.LORE);
        if (r.note() != null) {
            check(lore != null && !lore.lines().isEmpty() && r.note().plain().equals(plain(lore.lines().get(0))), id + ": machine line first");
        }
        String model = real.model() != null ? real.model() : real.mark().model() != null ? real.mark().model() : real.item();
        Identifier m = book.get(DataComponents.ITEM_MODEL);
        check(m != null && m.toString().equals(model), id + ": item model " + m + " = " + model);
        check(book.getCount() == real.count(), id + ": book holds " + real.count());
        check(c.minProtocol() == 0 && Objects.equals(c.lockKey(), r.lockKey()), id + ": lock key kept");
        category(id, e, crafting(Recipes.category(r)));
    }

    // ------------------------------------------------------------------ markers and stacks

    @SuppressWarnings("unchecked")
    static Registry<Enchantment> loadMarkers(List<Recipe> samples, Path work) throws Exception {
        int format = SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA).major();
        SearchIndexPack.Pack pack = SearchIndexPack.files(SearchIndexPack.entries(samples), format, "harness", "readme");
        Path datapacks = work.resolve("world").resolve("datapacks");
        Path dir = datapacks.resolve(SearchIndexPack.PACK_DIR);
        if (Files.exists(dir)) {
            try (Stream<Path> s = Files.walk(dir)) {
                for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        SearchIndexPack.write(dir, pack.files());
        List<Pack> found = new ArrayList<>();
        new FolderRepositorySource(datapacks, PackType.SERVER_DATA, PackSource.WORLD, new DirectoryValidator(p -> true)).loadPacks(found::add);
        Object opened = Pack.class.getMethod("open").invoke(found.get(0));
        List<PackResources> res = opened instanceof PackResources one ? List.of(one) : ((Stream<PackResources>) opened).toList();
        java.lang.reflect.Field f;
        try {
            f = RegistryDataLoader.class.getField("WORLDGEN_REGISTRIES");
        } catch (NoSuchFieldException ex) {
            f = RegistryDataLoader.class.getField("WORLD_REGISTRIES");
        }
        RegistryDataLoader.RegistryData<?> data = ((List<RegistryDataLoader.RegistryData<?>>) f.get(null)).stream()
                .filter(d -> d.key() == Registries.ENCHANTMENT).findFirst().orElseThrow();
        List<HolderLookup.RegistryLookup<?>> ctx = new ArrayList<>();
        BuiltInRegistries.REGISTRY.forEach(r -> ctx.add((HolderLookup.RegistryLookup<?>) r));
        try (MultiPackResourceManager rm = new MultiPackResourceManager(PackType.SERVER_DATA, res)) {
            var loaded = RegistryDataLoader.load(rm, ctx, List.of(data), Runnable::run).join();
            Registry<Enchantment> reg = loaded.lookupOrThrow(Registries.ENCHANTMENT);
            report(reg.size() == pack.entries() && reg.size() >= 4, reg.size() + " marker enchantments loaded from the generated pack (format " + format + ")");
            return reg;
        }
    }

    /**
     * The harness's {@link ReiStacks}: the same components the plugin's Bukkit stacks carry (name or item name, lore,
     * glint, item model; marker books: the stored marker, model, rarity, glint override, stack size), built directly on
     * the server classes. Texts are plain.
     */
    static final class Stacks implements ReiStacks {

        @Override
        public Object stack(Display d) {
            Item item = item(d.item());
            if (item == null) return null;
            ItemStack s = new ItemStack(item, Math.max(1, Math.min(d.count(), item.getDefaultMaxStackSize())));
            decorate(s, d, d.model());
            if (d.glint()) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            return s;
        }

        @Override
        public Object markerBook(Display d, String enchantmentKey) {
            var h = markers.get(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(enchantmentKey)));
            if (h.isEmpty()) return null;
            int count = Math.max(1, Math.min(99, d.count()));
            ItemStack s = new ItemStack(net.minecraft.world.item.Items.ENCHANTED_BOOK, 1);
            if (count > 1) s.set(DataComponents.MAX_STACK_SIZE, Math.min(99, Math.max(count, 64)));
            s.setCount(count);
            ItemEnchantments.Mutable m = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            m.set(h.get(), 1);
            s.set(DataComponents.STORED_ENCHANTMENTS, m.toImmutable());
            String model = d.model() != null ? d.model() : d.mark() != null && d.mark().model() != null ? d.mark().model() : d.item();
            decorate(s, d, model);
            s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, d.glint());
            int rarity = d.mark() == null ? -1 : d.mark().rarity();
            if (rarity >= 0 && rarity < Rarity.values().length) s.set(DataComponents.RARITY, Rarity.values()[rarity]);
            return s;
        }

        static Item item(String id) {
            Item it = id == null ? null : BuiltInRegistries.ITEM.getValue(Identifier.parse(id));
            return it == null || it == net.minecraft.world.item.Items.AIR ? null : it;
        }

        static void decorate(ItemStack s, Display d, String model) {
            if (d.name() != null && !d.name().isEmpty()) {
                s.set(d.itemName() ? DataComponents.ITEM_NAME : DataComponents.CUSTOM_NAME, Component.literal(d.name().plain()));
            }
            if (!d.lore().isEmpty()) {
                List<Component> lines = new ArrayList<>();
                for (Text t : d.lore()) lines.add(Component.literal(t.plain()));
                s.set(DataComponents.LORE, new ItemLore(lines));
            }
            if (model != null) s.set(DataComponents.ITEM_MODEL, Identifier.parse(model));
        }
    }
}
