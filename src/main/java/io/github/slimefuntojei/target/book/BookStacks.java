// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.target.book;

import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.platform.Nms;
import io.github.slimefuntojei.source.TextConv;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@link Display} → server item stack for the recipe book: a fresh Bukkit stack carrying exactly what the viewers show
 * (name, lore, glint, item model, head texture; never custom data), converted with {@code CraftItemStack.asNMSCopy}.
 * Main thread.
 */
final class BookStacks {

    private final Method asNms;
    private final Method setItemModel;

    BookStacks() throws ReflectiveOperationException {
        String craft = Bukkit.getServer().getClass().getPackageName() + ".inventory.CraftItemStack";
        asNms = Class.forName(craft, true, Nms.serverLoader()).getMethod("asNMSCopy", ItemStack.class);
        setItemModel = Nms.methodOrNull(ItemMeta.class, "setItemModel", NamespacedKey.class);
    }

    Object nms(Display d) throws ReflectiveOperationException {
        ItemStack s = bukkit(d);
        return s == null ? null : asNms.invoke(null, s);
    }

    ItemStack bukkit(Display d) {
        Material m = d == null || d.item() == null ? null : Material.matchMaterial(d.item());
        if (m == null || m.isAir() || !m.isItem()) return null;
        ItemStack s = new ItemStack(m, Math.max(1, Math.min(d.count(), m.getMaxStackSize())));
        if (!d.decorated()) return s;
        ItemMeta meta = s.getItemMeta();
        if (meta == null) return s;
        if (d.name() != null && !d.name().isEmpty()) {
            if (d.itemName()) meta.itemName(TextConv.component(d.name()));
            else meta.displayName(TextConv.component(d.name()));
        }
        if (!d.lore().isEmpty()) {
            List<Component> lore = new ArrayList<>(d.lore().size());
            for (Text t : d.lore()) lore.add(TextConv.component(t));
            meta.lore(lore);
        }
        if (d.glint()) meta.setEnchantmentGlintOverride(true);
        if (d.customModelData() != null) meta.setCustomModelData(d.customModelData());
        if (d.model() != null && setItemModel != null) {
            NamespacedKey key = NamespacedKey.fromString(d.model());
            if (key != null) {
                try {
                    setItemModel.invoke(meta, key);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // base model
                }
            }
        }
        if (d.profile() != null && d.profile().textures() != null && meta instanceof SkullMeta skull) {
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
        s.setItemMeta(meta);
        return s;
    }
}
