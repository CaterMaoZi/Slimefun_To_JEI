// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.source;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Mark;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Profile;
import io.github.slimefuntojei.model.Text;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Bukkit item stacks and recipe choices → {@link Display} / {@link Ingr}: item, count and display components only
 * (name or item name, lore, glint, item model, head texture); custom data / PDC never leaves the server. Uses only the
 * Bukkit / Paper API of 1.20.6; newer getters (item model, rarity) are reached reflectively when present, and the
 * Paper data-component API is never required. Main thread.
 */
public final class ItemConverter {

    private static final Method HAS_ITEM_MODEL = method(ItemMeta.class, "hasItemModel");
    private static final Method GET_ITEM_MODEL = method(ItemMeta.class, "getItemModel");
    private static final Method STACK_RARITY = method(ItemStack.class, "getRarity");
    private static final Method META_HAS_RARITY = method(ItemMeta.class, "hasRarity");
    private static final Method META_RARITY = method(ItemMeta.class, "getRarity");

    private final Function<ItemStack, String> slimefunId;

    /** {@code slimefunId}: Slimefun id of a stack or null (marks custom items for the search index). */
    public ItemConverter(Function<ItemStack, String> slimefunId) {
        this.slimefunId = slimefunId == null ? s -> null : slimefunId;
    }

    /** What the client should show for {@code s}; null for air / non-items. */
    public Display display(ItemStack s) {
        if (s == null) return null;
        Material type = s.getType();
        if (type.isAir() || !type.isItem()) return null;
        String key = type.getKey().toString();
        Mark mark = mark(s, key);
        int limit = stackLimit(type);
        int amount = s.getAmount();
        // the client checks counts against the base item's stack size: a damageable item can never stack, so clamp it;
        // anything else keeps its count and the encoders add max_stack_size (Display.overStacked)
        if (limit > 0 && amount > limit && durability(type) > 0) amount = limit;
        if (!s.hasItemMeta()) {
            Display d = Display.plain(key, amount).withStackLimit(limit);
            return mark == null ? d : d.withMark(mark);
        }
        ItemMeta m = s.getItemMeta();
        Text name = null;
        boolean itemName = false;
        if (m.hasDisplayName() && m.displayName() != null) {
            name = TextConv.of(m.displayName());
        } else if (m.hasItemName()) {
            name = TextConv.of(m.itemName());
            itemName = true;
        }
        List<Text> lore = new ArrayList<>();
        if (m.hasLore() && m.lore() != null) {
            for (var line : m.lore()) lore.add(TextConv.of(line));
        }
        boolean glint = m.hasEnchantmentGlintOverride() ? Boolean.TRUE.equals(m.getEnchantmentGlintOverride()) : m.hasEnchants();
        String model = itemModel(m);
        Profile profile = null;
        if (m instanceof SkullMeta skull) {
            try {
                var p = skull.getPlayerProfile();
                if (p != null) {
                    for (var prop : p.getProperties()) {
                        if ("textures".equals(prop.getName()) && prop.getValue() != null && prop.getValue().length() <= 32767) {
                            profile = new Profile(p.getId(), prop.getValue(), prop.getSignature());
                            break;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // a head without a usable profile is shown as a plain head
            }
        }
        return new Display(key, amount, name, itemName, lore, glint, model, profile, mark, limit)
                .withCustomModelData(m.hasCustomModelData() ? m.getCustomModelData() : null);
    }

    /**
     * The client translation key of the vanilla item {@code itemId} ({@code item.minecraft.bucket}; block items have
     * {@code block.minecraft.*}), so recipe text can name it in each player's own language. Falls back to
     * {@link #fallbackTranslationKey} when the server does not know the item.
     */
    @SuppressWarnings("deprecation")
    public static String translationKey(String itemId) {
        try {
            Material m = itemId == null ? null : Material.matchMaterial(itemId);
            if (m != null && m.isItem()) {
                String k = m.getItemTranslationKey();
                if (k != null && !k.isBlank()) return k;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // older or unusual API: the item key form
        }
        return fallbackTranslationKey(itemId);
    }

    /** {@code item.<namespace>.<path>} of {@code itemId} (the key form of every non-block item). */
    public static String fallbackTranslationKey(String itemId) {
        String id = itemId == null ? "minecraft:air" : itemId;
        int c = id.indexOf(':');
        String ns = c < 0 ? "minecraft" : id.substring(0, c), path = c < 0 ? id : id.substring(c + 1);
        return "item." + ns + "." + path.replace('/', '.');
    }

    /** The base item's own maximum stack size (0 = unknown). */
    static int stackLimit(Material type) {
        try {
            return type.getMaxStackSize();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
    }

    private static int durability(Material type) {
        try {
            return type.getMaxDurability();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
    }

    private Mark mark(ItemStack s, String key) {
        String id;
        try {
            id = slimefunId.apply(s);
        } catch (RuntimeException | LinkageError ex) {
            id = null;
        }
        if (id == null || id.isBlank()) return null;
        String model = s.hasItemMeta() ? itemModel(s.getItemMeta()) : null;
        return new Mark("sf:" + id, model != null ? model : key, rarity(s));
    }

    private static String itemModel(ItemMeta m) {
        if (HAS_ITEM_MODEL == null || GET_ITEM_MODEL == null) return null;
        try {
            if (!Boolean.TRUE.equals(HAS_ITEM_MODEL.invoke(m))) return null;
            Object k = GET_ITEM_MODEL.invoke(m);
            return k == null ? null : k.toString();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** Effective rarity 0 common … 3 epic, -1 unknown. */
    static int rarity(ItemStack s) {
        try {
            if (STACK_RARITY != null && STACK_RARITY.invoke(s) instanceof Enum<?> e) return e.ordinal();
            if (META_HAS_RARITY != null && s.hasItemMeta()) {
                ItemMeta m = s.getItemMeta();
                if (Boolean.TRUE.equals(META_HAS_RARITY.invoke(m)) && META_RARITY.invoke(m) instanceof Enum<?> e) return e.ordinal();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // unknown
        }
        return -1;
    }

    // ------------------------------------------------------------------ ingredients

    /** Bukkit choice → ingredient; null for "no ingredient". */
    public Ingr ingredient(RecipeChoice c) {
        if (c == null) return null;
        if (c instanceof RecipeChoice.MaterialChoice m) return items(m.getChoices());
        if (c instanceof RecipeChoice.ExactChoice e) return exact(e.getChoices());
        Ingr typed = itemTypeChoice(c);
        if (typed != null) return typed;
        try {
            @SuppressWarnings("deprecation") ItemStack one = c.getItemStack();
            return one == null ? null : exact(List.of(one));
        } catch (RuntimeException ex) {
            return null;                                  // empty choice
        }
    }

    /** Paper 1.21.4+ {@code RecipeChoice.ItemTypeChoice} (reflection: absent from the 1.20.6 API). */
    private static Ingr itemTypeChoice(RecipeChoice c) {
        if (!c.getClass().getName().contains("ItemTypeChoice")) return null;
        try {
            Object set = method(c.getClass(), "itemTypes").invoke(c);
            Object values = set == null ? null : method(set.getClass(), "values").invoke(set);
            if (!(values instanceof Collection<?> col)) return null;
            List<String> keys = new ArrayList<>();
            for (Object typedKey : col) {
                Object k = method(typedKey.getClass(), "key").invoke(typedKey);
                if (k != null) keys.add(method(k.getClass(), "asString").invoke(k).toString());
            }
            return keys.isEmpty() ? null : new Items(keys);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    static Ingr items(List<Material> mats) {
        List<String> keys = new ArrayList<>();
        for (Material m : mats) {
            if (m != null && !m.isAir() && m.isItem()) keys.add(m.getKey().toString());
        }
        return keys.isEmpty() ? null : new Items(keys);
    }

    /** Any of {@code stacks}, shown with the look of the first one (named when it carries a name / lore …). */
    public Ingr exact(List<ItemStack> stacks) {
        Set<String> base = new LinkedHashSet<>();
        Display look = null;
        for (ItemStack s : stacks) {
            Display d = display(s);
            if (d == null) continue;
            base.add(d.item());
            if (look == null) look = d;
        }
        if (look == null) return null;
        return look.decorated() ? new Named(new ArrayList<>(base), look) : new Items(new ArrayList<>(base));
    }

    private static Method method(Class<?> c, String name) {
        try {
            Method m = c.getMethod(name);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException | RuntimeException ex) {
            return null;
        }
    }
}
