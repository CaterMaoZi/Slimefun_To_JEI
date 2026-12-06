// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 CaterMaoZi
package io.github.slimefuntojei.encode;

import io.github.slimefuntojei.ids.IdTable;
import io.github.slimefuntojei.model.Cooking;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.Ingr;
import io.github.slimefuntojei.model.Items;
import io.github.slimefuntojei.model.Named;
import io.github.slimefuntojei.model.Placeholders;
import io.github.slimefuntojei.model.Profile;
import io.github.slimefuntojei.model.Recipe;
import io.github.slimefuntojei.model.Shaped;
import io.github.slimefuntojei.model.Shapeless;
import io.github.slimefuntojei.model.Smithing;
import io.github.slimefuntojei.model.Stonecut;
import io.github.slimefuntojei.model.Text;
import io.github.slimefuntojei.search.MarkerKeys;

import java.util.ArrayList;
import java.util.List;

/**
 * Encodes one recipe body (without its id and serializer) exactly as the vanilla serializer stream codec of the
 * receiving client decodes it, open and — if lockable — locked. Locked = every grid slot (always a full 3×3 grid) is
 * the <i>Locked</i> cell (with {@link Detail#compactLock} only the centre one carries the name, the other eight are
 * plain black wool); the result stays the real item, so the recipe can still be found by searching its name.
 *
 * <p>All numeric ids come from the {@link IdTable} of the client. Anything that cannot be resolved is dropped rather
 * than guessed: an unknown item is removed from an item list (an empty list fails the recipe), an unknown component
 * type is not written. A recipe that cannot be encoded throws {@link IllegalArgumentException}; callers skip it.
 */
public final class RecipeBodyEncoder {

    /** Item id of the search marker book. */
    public static final String BOOK = "minecraft:enchanted_book";

    /** Open and locked body bytes ({@code locked} null when the recipe never locks). */
    public record Bodies(byte[] open, byte[] locked) {
    }

    private final Wire wire;
    private final ComponentDialect c;
    private final IngredientDialect dialect;
    private final IdTable ids;
    private final Detail detail;
    private final Placeholders ph;
    private final boolean legacy;
    private final boolean markers;
    int markedIngredients;

    public RecipeBodyEncoder(Wire wire, ComponentDialect dialect, IngredientDialect ingredients, IdTable ids,
                             Detail detail, Placeholders placeholders) {
        this.wire = wire;
        this.c = dialect;
        this.dialect = ingredients;
        this.ids = ids;
        this.detail = detail;
        this.ph = placeholders;
        this.legacy = wire == Wire.L1_21;
        this.markers = dialect.markers() && ids.item(BOOK) > 0;
    }

    public Detail detail() {
        return detail;
    }

    /** Search markers can be used for this client at all. */
    public boolean markersUsable() {
        return markers;
    }

    /** Ingredients encoded so far that also offer a marker book. */
    public int markedIngredients() {
        return markedIngredients;
    }

    /**
     * Client network id of the marker enchantment of {@code d}, or -1 (not a custom item / marker not live). An
     * enchanted book stacks to 1, so a stack of more needs {@code max_stack_size} (else the client's
     * {@code ItemStack.validateStrict} turns the result into an empty slot).
     */
    public int marker(Display d) {
        if (!markers || d == null || d.mark() == null || d.mark().key() == null) return -1;
        if (d.count() > 1 && c.maxStackSize < 0) return -1;
        return ids.enchantment(MarkerKeys.enchantmentKey(d.mark().key()));
    }

    /** Both variants of {@code r}; {@code resultMarker} ≥ 0 = the result is the marker book of that enchantment id. */
    public Bodies encode(Recipe r, int resultMarker) {
        int before = markedIngredients;
        try {
            Out o = new Out();
            body(o, r, false, resultMarker);
            byte[] open = o.toByteArray();
            byte[] locked = null;
            if (r.lockKey() != null && (r instanceof Shaped || r instanceof Shapeless)) {
                Out l = new Out();
                body(l, r, true, resultMarker);
                locked = l.toByteArray();
            }
            return new Bodies(open, locked);
        } catch (RuntimeException ex) {
            markedIngredients = before;
            throw ex;
        }
    }

    // ------------------------------------------------------------------ recipes

    private void body(Out o, Recipe r, boolean locked, int resultMarker) {
        switch (r) {
            case Shaped s -> {
                if (s.width() < 1 || s.height() < 1 || s.width() > 3 || s.height() > 3
                        || s.cells().size() != s.width() * s.height()) {
                    throw new IllegalArgumentException("bad shape");
                }
                boolean any = false;
                for (Ingr i : s.cells()) any |= i != null;
                if (!any) throw new IllegalArgumentException("empty pattern");
                int w = locked ? 3 : s.width(), h = locked ? 3 : s.height();
                craftingHeader(o, s.group(), s.category());
                o.writeVarInt(w);
                o.writeVarInt(h);
                o.writeVarInt(w * h);
                if (locked) {
                    for (int k = 0; k < Placeholders.SLOTS; k++) lockedCell(o, k);
                } else {
                    for (Ingr i : s.cells()) {
                        if (i == null) o.writeVarInt(1);   // OPTIONAL_CONTENTS: empty holder set = no ingredient
                        else ingredient(o, i, false);
                    }
                }
                result(o, s.result(), s.note(), locked, resultMarker, legacy);
                if (legacy) o.writeBoolean(true);          // 1.21.x: showNotification after the result
            }
            case Shapeless s -> {
                if (s.ingredients().isEmpty() || s.ingredients().size() > 9) throw new IllegalArgumentException("bad ingredient count");
                for (Ingr i : s.ingredients()) if (i == null) throw new IllegalArgumentException("null ingredient");
                craftingHeader(o, s.group(), s.category());
                result(o, s.result(), s.note(), locked, resultMarker, legacy);
                if (locked) {
                    o.writeVarInt(Placeholders.SLOTS);
                    for (int k = 0; k < Placeholders.SLOTS; k++) lockedCell(o, k);
                } else {
                    o.writeVarInt(s.ingredients().size());
                    for (Ingr i : s.ingredients()) ingredient(o, i, false);
                }
            }
            case Cooking k -> {
                int cat = k.category() < 0 || k.category() > 2 ? 2 : k.category();
                if (legacy) {
                    o.writeUtf(k.group() == null ? "" : k.group());
                    o.writeVarInt(cat);
                } else {
                    o.writeBoolean(true);
                    o.writeVarInt(cat);
                    o.writeUtf(k.group() == null ? "" : k.group());
                }
                if (k.input() == null) throw new IllegalArgumentException("no input");
                ingredient(o, k.input(), false);
                result(o, k.result(), null, false, resultMarker, legacy);
                o.writeFloat(k.experience());
                o.writeInt(Math.max(1, k.time()));
            }
            case Stonecut k -> {
                if (legacy) o.writeUtf("");                // 1.21.x: group
                else o.writeBoolean(true);
                if (k.input() == null) throw new IllegalArgumentException("no input");
                ingredient(o, k.input(), false);
                result(o, k.result(), null, false, resultMarker, legacy);
            }
            case Smithing k -> {
                if (legacy && c.protocol <= 769) throw new IllegalArgumentException("1.21.4 smithing layout not supported");
                if (!legacy) o.writeBoolean(true);         // 1.21.x: no CommonInfo
                if (k.base() == null) throw new IllegalArgumentException("no base");
                optionalIngredient(o, k.template());
                ingredient(o, k.base(), false);
                optionalIngredient(o, k.addition());
                result(o, k.result(), null, false, resultMarker, false); // TransmuteResult / ItemStackTemplate: item first
            }
        }
    }

    private void craftingHeader(Out o, String group, int category) {
        int cat = category < 0 || category > 3 ? Recipe.MISC : category;
        if (legacy) {                                      // 1.21.x: group, category
            o.writeUtf(group == null ? "" : group);
            o.writeVarInt(cat);
        } else {                                           // 26.x: CommonInfo.showNotification, CraftingBookInfo
            o.writeBoolean(true);
            o.writeVarInt(cat);
            o.writeUtf(group == null ? "" : group);
        }
    }

    // ------------------------------------------------------------------ ingredients

    /** Slot {@code k} (0 … 8) of the Locked grid: the named Locked cell, or (compact) plain wool except the centre. */
    private void lockedCell(Out o, int k) {
        if (detail.compactLock() && k != Placeholders.SLOTS / 2) holderSet(o, ph.locked().base());
        else ingredient(o, ph.locked(), true);
    }

    private void optionalIngredient(Out o, Ingr i) {
        if (i == null) o.writeVarInt(1);
        else ingredient(o, i, false);
    }

    /** {@code Ingredient.CONTENTS_STREAM_CODEC}, with the custom-ingredient branch of the dialect. */
    private void ingredient(Out o, Ingr i, boolean placeholder) {
        switch (i) {
            case Items it -> holderSet(o, it.items());
            case Named n -> {
                if (dialect == IngredientDialect.PLAIN) {
                    holderSet(o, n.base());
                    return;
                }
                if (dialect != IngredientDialect.FABRIC_COMPONENTS) {
                    throw new UnsupportedOperationException("ingredient dialect " + dialect + " not implemented");
                }
                int mk = placeholder ? -1 : marker(n.look());
                List<byte[]> comps = components(n.look(), true, placeholder, 0, mk);
                if (comps.isEmpty()) {                     // nothing to show: plain ingredient (patch must be non-empty)
                    holderSet(o, n.base());
                    return;
                }
                List<String> base = n.base();
                if (mk >= 0 && !base.contains(BOOK)) {
                    // fabric:components shows every base item with the same components: the real item and the marker
                    // book (identical look), so "show uses" works on both
                    base = new ArrayList<>(base);
                    base.add(BOOK);
                }
                o.writeVarInt(-1);
                o.writeUtf("fabric:components");
                holderSet(o, base);
                patch(o, comps);
                if (mk >= 0) markedIngredients++;
            }
        }
    }

    private void holderSet(Out o, List<String> items) {
        List<Integer> resolved = new ArrayList<>(items.size());
        for (String k : items) {
            if (k == null || k.equals("minecraft:air")) continue;
            int id = ids.item(k);
            if (id < 0) continue;
            if (!resolved.contains(id)) resolved.add(id);
        }
        if (resolved.isEmpty()) throw new IllegalArgumentException("no known item in " + items);
        o.writeVarInt(resolved.size() + 1);
        for (int id : resolved) o.writeVarInt(id);
    }

    // ------------------------------------------------------------------ items and components

    /**
     * {@code ItemStackTemplate} (26.x, item first) or 1.21.x {@code ItemStack} (count first). {@code note} becomes the
     * first lore line; on the {@link IngredientDialect#PLAIN} dialect a locked variant also gets the locked line.
     */
    private void result(Out o, Display d, Text note, boolean locked, int marker, boolean countFirst) {
        if (d == null || d.item() == null || d.item().equals("minecraft:air")) throw new IllegalArgumentException("no result");
        if (ids.item(d.item()) < 0) throw new IllegalArgumentException("unknown result item " + d.item());
        int id = ids.item(marker >= 0 ? BOOK : d.item());
        if (id < 0) throw new IllegalArgumentException("unknown result item " + BOOK);
        int count = Math.max(1, d.count());                // an ItemStack with count 0 is empty = decode error
        if (marker < 0 && d.overStacked() && c.maxStackSize < 0) count = d.stackLimit();   // cannot raise the limit here
        if (countFirst) {
            o.writeVarInt(count);
            o.writeVarInt(id);
        } else {
            o.writeVarInt(id);
            o.writeVarInt(count);
        }
        Display shown = d;
        int pinned = 0;
        if (locked && dialect == IngredientDialect.PLAIN && ph.lockedResultLine() != null && !ph.lockedResultLine().isEmpty()) {
            shown = shown.withNote(ph.lockedResultLine());
            pinned++;
        }
        if (note != null && !note.isEmpty()) {
            shown = shown.withNote(note);
            pinned++;
        }
        patch(o, components(shown, false, false, pinned, marker));
    }

    /**
     * Component entries, each = VarInt type id + value bytes. {@code pinned}: leading lore lines that are always kept
     * (machine line, locked line) even when the item's own lore is cut. {@code marker} ≥ 0 adds what makes an enchanted
     * book look like {@code d}: its item model (always), an explicit glint override, its rarity, the marker in
     * {@code stored_enchantments} and a {@code tooltip_display} hiding the stored enchantments line.
     */
    private List<byte[]> components(Display d, boolean ingredient, boolean placeholder, int pinned, int marker) {
        List<byte[]> out = new ArrayList<>();
        if (d.name() != null && !d.name().isEmpty()) {
            int type = d.itemName() && c.itemName >= 0 ? c.itemName : c.customName;
            if (type >= 0) out.add(entry(type, NbtText.encode(d.name(), NbtText.NAME_DEFAULT)));
        }
        int maxLore;
        if (placeholder) maxLore = detail.lockedHint() ? 1 : 0;
        else if (ingredient) maxLore = detail.ingredientLore();
        else maxLore = detail.resultLore();
        List<Text> lines = d.lore();
        if (!ingredient && pinned > 0 && lines.size() >= pinned) {
            List<Text> own = lines.subList(pinned, lines.size());
            List<Text> kept = new ArrayList<>(pinned + Math.min(own.size(), maxLore));
            kept.addAll(lines.subList(0, pinned));
            kept.addAll(own.subList(0, Math.min(own.size(), maxLore)));
            lines = kept;
        } else if (lines.size() > maxLore) {
            lines = lines.subList(0, Math.max(0, maxLore));
        }
        if (!lines.isEmpty() && c.lore >= 0) {
            Out v = new Out();
            v.writeVarInt(Math.min(256, lines.size()));
            for (int i = 0; i < lines.size() && i < 256; i++) v.writeBytes(NbtText.encode(lines.get(i), NbtText.LORE_DEFAULT));
            out.add(entry(c.lore, v.toByteArray()));
        }
        boolean wantGlint = !ingredient || detail.ingredientGlint();
        if (marker >= 0) out.add(entry(c.glint, new byte[]{(byte) (d.glint() && wantGlint ? 1 : 0)}));
        else if (d.glint() && wantGlint && c.glint >= 0) out.add(entry(c.glint, new byte[]{1}));
        String itemModel = d.model();
        if (itemModel == null && marker >= 0) itemModel = d.mark().model() != null ? d.mark().model() : d.item();
        if (itemModel != null && c.itemModel >= 0) out.add(entry(c.itemModel, Out.utf(itemModel)));
        if (d.customModelData() != null && c.customModelData >= 0) {
            Out data = new Out();
            if (c.protocol >= 769) {
                // 1.21.4+: floats, flags, strings, colours; Slimefun's integer model occupies float[0].
                data.writeVarInt(1).writeFloat(d.customModelData()).writeVarInt(0).writeVarInt(0).writeVarInt(0);
            } else {
                data.writeVarInt(d.customModelData());
            }
            out.add(entry(c.customModelData, data.toByteArray()));
        }
        boolean wantProfile = ingredient ? detail.ingredientProfile() : detail.resultProfile();
        if (d.profile() != null && wantProfile && c.profile >= 0 && d.profile().textures() != null) {
            out.add(entry(c.profile, profileBytes(d.profile())));
        }
        if (marker < 0 && !ingredient && d.overStacked() && c.maxStackSize >= 0) {
            // a count above the base item's stack size (potion ×4): the client turns such a result into an empty slot
            // unless the stack may hold it
            out.add(entry(c.maxStackSize, new Out().writeVarInt(Math.min(99, d.count())).toByteArray()));
        }
        if (marker >= 0) {
            if (!ingredient && d.count() > 1) {            // MAX_STACK_SIZE (1..99): the book must hold the stack
                out.add(entry(c.maxStackSize, new Out().writeVarInt(Math.min(99, Math.max(d.count(), 64))).toByteArray()));
            }
            if (c.rarity >= 0 && d.mark().rarity() >= 0 && d.mark().rarity() <= 3) {
                out.add(entry(c.rarity, new Out().writeVarInt(d.mark().rarity()).toByteArray())); // common 0 … epic 3
            }
            Out e = new Out();                             // ItemEnchantments.STREAM_CODEC: map size, (holder id, level)*
            e.writeVarInt(1);
            e.writeVarInt(marker);
            e.writeVarInt(1);
            out.add(entry(c.storedEnchantments, e.toByteArray()));
            Out t = new Out();                             // TooltipDisplay.STREAM_CODEC: hide_tooltip, hidden types
            t.writeBoolean(false);
            t.writeVarInt(1);
            t.writeVarInt(c.storedEnchantments);
            out.add(entry(c.tooltipDisplay, t.toByteArray()));
        }
        return out;
    }

    private static byte[] entry(int type, byte[] value) {
        Out o = new Out(value.length + 3);
        o.writeVarInt(type);
        o.writeBytes(value);
        return o.toByteArray();
    }

    /** {@code DataComponentPatch.STREAM_CODEC}: added count, removed count, (type, value)*. */
    private static void patch(Out o, List<byte[]> comps) {
        o.writeVarInt(comps.size());
        o.writeVarInt(0);
        for (byte[] c : comps) o.writeBytes(c);
    }

    /**
     * {@code ResolvableProfile.STREAM_CODEC} of 1.21.9+: Either(right = Partial{Optional name, Optional UUID,
     * properties}) + PlayerSkin.Patch (4 empty optionals).
     */
    static byte[] profileBytes(Profile p) {
        Out v = new Out();
        v.writeBoolean(false);                 // Either.right -> Partial
        v.writeBoolean(false);                 // no name
        if (p.id() != null) {
            v.writeBoolean(true);
            v.writeLong(p.id().getMostSignificantBits());
            v.writeLong(p.id().getLeastSignificantBits());
        } else {
            v.writeBoolean(false);
        }
        v.writeVarInt(1);                      // one property
        v.writeUtf("textures", 64);
        v.writeUtf(p.textures(), 32767);
        if (p.signature() != null && p.signature().length() <= 1024) {
            v.writeBoolean(true);
            v.writeUtf(p.signature(), 1024);
        } else {
            v.writeBoolean(false);
        }
        v.writeBoolean(false).writeBoolean(false).writeBoolean(false).writeBoolean(false); // skin patch
        return v.toByteArray();
    }
}
