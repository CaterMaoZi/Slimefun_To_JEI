// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.target.rei;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.source.TextConv;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@link ReiStacks} on a running server: a fresh Bukkit stack carrying exactly what the viewers show (name, lore, glint,
 * item model, head texture; never custom data), converted with {@code CraftItemStack.asNMSCopy}. Same rules as the
 * recipe-book target's stacks; marker books add the stored marker enchantment. Main thread.
 */
final class BukkitStacks implements ReiStacks {

    private final Method asNms;
    private final Method setItemModel;

    BukkitStacks() throws ReflectiveOperationException {
        String craft = Bukkit.getServer().getClass().getPackageName() + ".inventory.CraftItemStack";
        asNms = Class.forName(craft, true, Nms.serverLoader()).getMethod("asNMSCopy", ItemStack.class);
        setItemModel = Nms.methodOrNull(ItemMeta.class, "setItemModel", NamespacedKey.class);
    }

    @Override
    public Object stack(Display d) throws ReflectiveOperationException {
        Material m = material(d == null ? null : d.item());
        if (m == null) return null;
        ItemStack s = new ItemStack(m, Math.max(1, Math.min(d.count(), m.getMaxStackSize())));
        if (d.decorated()) {
            ItemMeta meta = s.getItemMeta();
            if (meta != null) {
                decorate(meta, d, d.model());
                if (d.glint()) meta.setEnchantmentGlintOverride(true);
                if (d.profile() != null && d.profile().textures() != null && meta instanceof SkullMeta skull) head(skull, d);
                s.setItemMeta(meta);
            }
        }
        return asNms.invoke(null, s);
    }

    @Override
    @SuppressWarnings({"deprecation", "removal"})   // Registry.ENCHANTMENT: the stable lookup from 1.20.6 to 26.x
    public Object markerBook(Display d, String enchantmentKey) throws ReflectiveOperationException {
        NamespacedKey key = NamespacedKey.fromString(enchantmentKey);
        Enchantment marker = key == null ? null : Registry.ENCHANTMENT.get(key);
        if (marker == null || d == null) return null;
        int count = Math.max(1, Math.min(99, d.count()));
        ItemStack s = new ItemStack(Material.ENCHANTED_BOOK, count);
        if (!(s.getItemMeta() instanceof EnchantmentStorageMeta meta)) return null;
        meta.addStoredEnchant(marker, 1, true);
        String model = d.model() != null ? d.model()
                : d.mark() != null && d.mark().model() != null ? d.mark().model() : d.item();
        decorate(meta, d, model);
        meta.setEnchantmentGlintOverride(d.glint());
        if (count > 1) meta.setMaxStackSize(Math.min(99, Math.max(count, 64)));
        int rarity = d.mark() == null ? -1 : d.mark().rarity();
        if (rarity >= 0 && rarity < ItemRarity.values().length) meta.setRarity(ItemRarity.values()[rarity]);
        s.setItemMeta(meta);
        return asNms.invoke(null, s);
    }

    private static Material material(String item) {
        Material m = item == null ? null : Material.matchMaterial(item);
        return m == null || m.isAir() || !m.isItem() ? null : m;
    }

    private void decorate(ItemMeta meta, Display d, String model) {
        if (d.customModelData() != null) meta.setCustomModelData(d.customModelData());
        if (d.name() != null && !d.name().isEmpty()) {
            if (d.itemName()) meta.itemName(TextConv.component(d.name()));
            else meta.displayName(TextConv.component(d.name()));
        }
        if (!d.lore().isEmpty()) {
            List<Component> lore = new ArrayList<>(d.lore().size());
            for (Text t : d.lore()) lore.add(TextConv.component(t));
            meta.lore(lore);
        }
        if (model != null && setItemModel != null) {
            NamespacedKey key = NamespacedKey.fromString(model);
            if (key != null) {
                try {
                    setItemModel.invoke(meta, key);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // base model
                }
            }
        }
    }

    private static void head(SkullMeta skull, Display d) {
        try {
            UUID id = d.profile().id() != null ? d.profile().id()
                    : UUID.nameUUIDFromBytes(d.profile().textures().getBytes(StandardCharsets.UTF_8));
            var profile = Bukkit.createProfile(id, null);
            profile.setProperty(new com.destroystokyo.paper.profile.ProfileProperty("textures", d.profile().textures(),
                    d.profile().signature()));
            skull.setPlayerProfile(profile);
        } catch (RuntimeException ignored) {
            // a plain head is fine
        }
    }
}
