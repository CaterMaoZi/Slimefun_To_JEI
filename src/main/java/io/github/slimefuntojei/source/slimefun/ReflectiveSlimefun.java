// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
package io.github.slimefuntojei.source.slimefun;

import io.github.slimefuntojei.config.Settings;
import io.github.slimefuntojei.model.Display;
import io.github.slimefuntojei.model.LockView;
import io.github.slimefuntojei.model.Text;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * {@link SlimefunBridge} over any supported Slimefun build, by reflection only (no compile-time Slimefun dependency,
 * no Slimefun bytes linked or shipped). Method names are identical across the v4-modern and v5 lines; the differences
 * that matter are the key types (Bukkit vs Slimefun 5's own {@code NamespacedKey}: always read as
 * {@code String.valueOf(getKey()).toLowerCase()}), item stacks (v4 templates are locked objects: always copied before
 * use) and Slimefun 5's server-side item translation (names rendered through {@code ItemTranslationService}).
 */
public final class ReflectiveSlimefun implements SlimefunBridge {

    private final Plugin plugin;
    private final Layout layout;
    private final Settings.Slimefun cfg;
    private final Logger log;
    private final ClassLoader cl;

    // classes
    private final Class<?> mainCls, itemCls, researchCls, profileCls, aContainer, multiBlock, recipeDisplay;
    private final Class<?> lockedGroup, magicianTalisman, talismanEnchantment;
    // registry and services
    private final Method getRegistry, enabledItems, allItems;
    private final Object permissions;
    private final Method hasPermission;
    private final Object itemData;
    private final Method getItemData;
    private final Method getByItem, getById;
    // item
    private final Method getId, getRecipe, getRecipeType, getRecipeOutput, getItem, getItemName, isHidden, isDisabled,
            hasResearch, getResearch, getAddon, getItemGroup, getItemSettings;
    // recipe type / research / profile
    private final Method typeKey, typeMachine, typeIcon, researchEnabled, researchKey;
    private final Method profileFind, profileRequest, profileHasUnlocked, profileResearches;
    // machines
    private final Method machineRecipesOf, machineInput, machineOutput, multiRecipes, displayRecipes, labelPath;
    // optional
    private final Method lockedGroupUnlocked;
    private final Object translation;
    private final Method nameForLanguage, renderWithItem, renderById;
    private final Object fallbackMode;
    private final Field renderedName, renderedLore;

    private final String language;
    private final RecipeTypeNames typeNames;
    private final Set<String> features = new LinkedHashSet<>();

    ReflectiveSlimefun(Plugin plugin, Layout layout, Settings.Slimefun cfg, Logger log) throws ReflectiveOperationException {
        this.plugin = plugin;
        this.layout = layout;
        this.cfg = cfg;
        this.log = log;
        this.cl = plugin.getClass().getClassLoader();
        mainCls = cls(layout.main());
        itemCls = cls(layout.item());
        Class<?> typeCls = cls(layout.recipeType());
        researchCls = cls(layout.research());
        profileCls = cls(layout.profile());
        aContainer = cls(Layout.ACONTAINER);
        Class<?> machineRecipe = cls(Layout.MACHINE_RECIPE);
        multiBlock = cls(layout.multiBlockMachine());
        recipeDisplay = cls(layout.recipeDisplayItem());
        // Validation: rejects the Slimefun 5 "slimefun4" shim and mixed class paths.
        if (!itemCls.isAssignableFrom(aContainer) || !itemCls.isAssignableFrom(multiBlock)) {
            throw new IllegalStateException("AContainer / MultiBlockMachine do not extend " + itemCls.getName());
        }
        getRegistry = first(mainCls, "getRegistry");
        Object registry = getRegistry.invoke(null);
        enabledItems = first(registry.getClass(), "getEnabledSlimefunItems");
        allItems = first(registry.getClass(), "getAllSlimefunItems");
        permissions = first(mainCls, "getPermissionsService").invoke(null);
        hasPermission = twoArg(permissions.getClass(), "hasPermission", Permissible.class, itemCls);
        itemData = first(mainCls, "getItemDataService").invoke(null);
        getItemData = exact(itemData.getClass(), "getItemData", ItemStack.class);
        getByItem = exact(itemCls, "getByItem", ItemStack.class);
        getById = firstWith(itemCls, new Class<?>[]{String.class}, "getById", "getByID");
        getId = first(itemCls, "getId", "getID");
        getRecipe = first(itemCls, "getRecipe");
        getRecipeType = first(itemCls, "getRecipeType");
        getRecipeOutput = first(itemCls, "getRecipeOutput");
        getItem = first(itemCls, "getItem");
        getItemName = first(itemCls, "getItemName");
        isHidden = first(itemCls, "isHidden");
        isDisabled = first(itemCls, "isDisabled");
        hasResearch = first(itemCls, "hasResearch");
        getResearch = first(itemCls, "getResearch");
        getAddon = first(itemCls, "getAddon");
        getItemGroup = optional(itemCls, "getItemGroup", "getCategory");
        getItemSettings = optional(itemCls, "getItemSettings");
        typeKey = first(typeCls, "getKey");
        typeMachine = first(typeCls, "getMachine");
        typeIcon = optional(typeCls, "toItem");
        researchEnabled = first(researchCls, "isEnabled");
        researchKey = first(researchCls, "getKey");
        profileFind = exact(profileCls, "find", OfflinePlayer.class);
        profileRequest = exact(profileCls, "request", OfflinePlayer.class);
        profileHasUnlocked = exact(profileCls, "hasUnlocked", researchCls);
        profileResearches = first(profileCls, "getResearches");
        machineRecipesOf = first(aContainer, "getMachineRecipes");
        machineInput = first(machineRecipe, "getInput");
        machineOutput = first(machineRecipe, "getOutput");
        multiRecipes = first(multiBlock, "getRecipes");
        displayRecipes = first(recipeDisplay, "getDisplayRecipes");
        labelPath = optional(recipeDisplay, "getLabelLocalPath");
        Class<?> lg = optionalClass(layout.lockedGroup());
        lockedGroup = lg;
        lockedGroupUnlocked = lg == null ? null : twoArgOrNull(lg, "hasUnlocked", Player.class, profileCls);
        if (lockedGroupUnlocked != null) features.add("lockedGroups");
        magicianTalisman = optionalClass(layout.magicianTalisman());
        talismanEnchantment = optionalClass(layout.talismanEnchantment());
        if (optionalClass(layout.registryFinalizedEvent()) != null) features.add("registryFinalized");
        // Slimefun 5 server-side item translation (5.2.5+ service; 5.3.0+ ids as server-side names).
        Object its = null;
        Method name = null, withItem = null, byId = null;
        Object fallback = null;
        Field rn = null, rl = null;
        Method itsGetter = optional(mainCls, "getItemTranslationService");
        if (itsGetter != null) {
            try {
                its = itsGetter.invoke(null);
                if (its != null) {
                    name = optionalWith(its.getClass(), new Class<?>[]{String.class, String.class}, "getNameForLanguage");
                    Class<?> tc = optionalClass(layout.translationConfig());
                    Class<?> fm = optionalClass(layout.translationConfig() + "$FallbackMode");
                    if (tc != null && fm != null) {
                        fallback = optional(tc, "fallback") == null ? null : optional(tc, "fallback").invoke(null);
                        withItem = optionalWith(its.getClass(), new Class<?>[]{ItemStack.class, String.class, String.class, fm, boolean.class},
                                "renderForPacketWithItem");
                        byId = optionalWith(its.getClass(), new Class<?>[]{String.class, String.class, fm, boolean.class}, "renderForPacket");
                    }
                    Class<?> rd = optionalClass(layout.itemTranslationService() + "$RenderedDisplay");
                    if (rd != null) {
                        rn = rd.getField("name");
                        rl = rd.getField("lore");
                    }
                    features.add("itemTranslation");
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                its = null;
            }
        }
        translation = its;
        nameForLanguage = name;
        renderWithItem = fallback == null || rn == null ? null : withItem;
        renderById = fallback == null || rn == null ? null : byId;
        fallbackMode = fallback;
        renderedName = rn;
        renderedLore = rl;
        language = readLanguage();
        typeNames = new RecipeTypeNames(plugin, language);
    }

    private Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, false, cl);
    }

    private Class<?> optionalClass(String name) {
        try {
            return Class.forName(name, false, cl);
        } catch (ClassNotFoundException | LinkageError ex) {
            return null;
        }
    }

    private String readLanguage() {
        try {
            Object loc = first(mainCls, "getLocalization").invoke(null);
            Object lang = first(loc.getClass(), "getDefaultLanguage").invoke(loc);
            Object id = lang == null ? null : first(lang.getClass(), "getId").invoke(lang);
            return id == null ? "en" : id.toString();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return "en";
        }
    }

    // ------------------------------------------------------------------ description

    @Override
    public String describe() {
        return "Slimefun " + SlimefunDetector.version(plugin) + " (layout " + layout.name() + ", language " + language
                + (features.isEmpty() ? "" : ", " + String.join(", ", features)) + ")";
    }

    @Override
    public String layout() {
        return layout.name();
    }

    @Override
    public String defaultLanguage() {
        return language;
    }

    @Override
    public int registrySize() {
        try {
            return ((Collection<?>) allItems.invoke(getRegistry.invoke(null))).size();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return -1;
        }
    }

    private List<Object> enabled() throws ReflectiveOperationException {
        Object list = enabledItems.invoke(getRegistry.invoke(null));
        return list instanceof Collection<?> c ? new ArrayList<>(c) : List.of();
    }

    // ------------------------------------------------------------------ items

    @Override
    public List<SfItemView> items(Function<ItemStack, Display> convert) {
        List<SfItemView> out = new ArrayList<>();
        List<Object> all;
        try {
            all = enabled();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            log.warning("Could not read the Slimefun registry: " + ex);
            return out;
        }
        Map<Object, Boolean> listsPairs = new HashMap<>();
        for (Object sf : all) {
            String id = null;
            try {
                if (Boolean.TRUE.equals(isHidden.invoke(sf)) || Boolean.TRUE.equals(isDisabled.invoke(sf))) continue;
                id = (String) getId.invoke(sf);
                Object type = getRecipeType.invoke(sf);
                if (type == null) continue;
                String key = String.valueOf(typeKey.invoke(type)).toLowerCase(Locale.ROOT);
                ItemStack output = (ItemStack) getRecipeOutput.invoke(sf);
                if (output == null || output.getType().isAir()) output = (ItemStack) getItem.invoke(sf);
                Display result = convert.apply(shown(output, id));
                if (result == null) continue;
                ItemStack[] recipe = (ItemStack[]) getRecipe.invoke(sf);
                List<Display> grid = new ArrayList<>();
                if (recipe != null) {
                    for (ItemStack s : recipe) grid.add(s == null || s.getType().isAir() ? null : convert.apply(shown(s, idOf(s))));
                }
                Object machine = machineOf(type);
                String machineId = null, machineName = null;
                boolean pairs = false;
                if (machine != null) {
                    machineId = (String) getId.invoke(machine);
                    machineName = nameOf(machine, machineId);
                    pairs = listsPairs.computeIfAbsent(machine, this::listsPairs);
                }
                out.add(new SfItemView(id, addonName(sf), result, key, typeName(key, type), machineId, machineName, pairs, grid));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                log.fine("Slimefun item " + id + " skipped: " + ex);
            }
        }
        return out;
    }

    private Object machineOf(Object type) {
        try {
            return typeMachine.invoke(type);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /** True when {@code machine} lists its own input → output pairs (crushers, smelteries …), false for tables. */
    private boolean listsPairs(Object machine) {
        try {
            if (aContainer.isInstance(machine)) return !((List<?>) machineRecipesOf.invoke(machine)).isEmpty();
            if (recipeDisplay.isInstance(machine)) {
                Object l = displayRecipes.invoke(machine);
                return l instanceof List<?> list && list.size() >= 2;
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
        return false;
    }

    private String typeName(String key, Object type) {
        String n = typeNames.name(key);
        if (n != null) return n;
        try {
            if (typeIcon != null && typeIcon.invoke(type) instanceof ItemStack icon && icon.hasItemMeta()) {
                ItemMeta m = icon.getItemMeta();
                if (m.hasDisplayName()) {
                    @SuppressWarnings("deprecation") String dn = m.getDisplayName();
                    String s = RecipeTypeNames.strip(dn);
                    if (!s.isBlank()) return s;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // no icon name
        }
        return null;
    }

    private String addonName(Object sf) {
        try {
            Object addon = getAddon.invoke(sf);
            if (addon == null) return null;
            Method jp = optional(addon.getClass(), "getJavaPlugin");
            Object p = jp == null ? null : jp.invoke(addon);
            if (p instanceof Plugin pl) return pl.getName();
            Method name = optional(addon.getClass(), "getName");
            return name == null ? null : String.valueOf(name.invoke(addon));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    /**
     * Plain display name of an item. Slimefun 5.3+ keeps ids where names used to be ({@code getItemName()} returns e.g.
     * {@code ENHANCED_CRAFTING_TABLE}), so the translation service is asked first: {@code getNameForLanguage} (5.3.3+),
     * else the rendered name of {@code renderForPacket} (5.3.0+); {@code getItemName()} last, then the id.
     */
    private String nameOf(Object sf, String id) {
        return pickName(() -> translation != null && nameForLanguage != null ? nameForLanguage.invoke(translation, language, id) : null,
                () -> {
                    if (translation == null || renderById == null || renderedName == null || id == null || id.startsWith("_")) return null;
                    Object d = renderById.invoke(translation, id, language, fallbackMode, false);
                    return d == null ? null : renderedName.get(d);
                },
                () -> getItemName.invoke(sf), id);
    }

    /** One source of a name (may throw; null = none). */
    @FunctionalInterface
    interface NameSource {
        Object get() throws ReflectiveOperationException;
    }

    /** The first non-blank name of the sources in order (legacy codes removed), else {@code id}. */
    static String pickName(NameSource forLanguage, NameSource rendered, NameSource itemName, String id) {
        for (NameSource s : new NameSource[]{forLanguage, rendered, itemName}) {
            try {
                Object n = s == null ? null : s.get();
                if (n != null && !n.toString().isBlank()) {
                    String plain = Text.stripLegacy(n.toString());
                    if (!plain.isBlank()) return plain;
                }
            } catch (ReflectiveOperationException | RuntimeException ex) {
                // next source
            }
        }
        return id;
    }

    /**
     * Plain copy of a Slimefun stack (never the template itself) with Slimefun 5's per-language name and lore applied
     * where that Slimefun translates items on the server.
     */
    private ItemStack shown(ItemStack s, String id) {
        if (s == null) return null;
        ItemStack copy = new ItemStack(s.getType(), Math.max(1, s.getAmount()));
        if (s.hasItemMeta()) copy.setItemMeta(s.getItemMeta());
        if (translation == null || id == null || id.startsWith("_") || renderedName == null) return copy;
        try {
            Object display = null;
            if (renderWithItem != null) display = renderWithItem.invoke(translation, copy, id, language, fallbackMode, true);
            else if (renderById != null) display = renderById.invoke(translation, id, language, fallbackMode, true);
            if (display == null) return copy;
            ItemMeta meta = copy.getItemMeta();
            if (meta == null) return copy;
            Object name = renderedName.get(display);
            Object lore = renderedLore == null ? null : renderedLore.get(display);
            applyLegacy(meta, name instanceof String n ? n : null, lore instanceof List<?> l ? l : null);
            copy.setItemMeta(meta);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // raw stack
        }
        return copy;
    }

    @SuppressWarnings("deprecation")
    private static void applyLegacy(ItemMeta meta, String name, List<?> lore) {
        if (name != null && !name.isEmpty()) meta.setDisplayName(name);
        if (lore != null) {
            List<String> lines = new ArrayList<>(lore.size());
            for (Object o : lore) lines.add(String.valueOf(o));
            meta.setLore(lines.isEmpty() ? null : lines);
        }
    }

    // ------------------------------------------------------------------ machines

    @Override
    public List<SfMachineRecipe> machineRecipes(Function<ItemStack, Display> convert) {
        List<SfMachineRecipe> out = new ArrayList<>();
        List<Object> all;
        try {
            all = enabled();
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return out;
        }
        for (Object sf : all) {
            String id = null;
            try {
                if (Boolean.TRUE.equals(isHidden.invoke(sf)) || Boolean.TRUE.equals(isDisabled.invoke(sf))) continue;
                id = (String) getId.invoke(sf);
                String name = nameOf(sf, id), addon = addonName(sf);
                if (aContainer.isInstance(sf)) {
                    for (Object mr : new ArrayList<>((List<?>) machineRecipesOf.invoke(sf))) {
                        ItemStack[] in = (ItemStack[]) machineInput.invoke(mr), outS = (ItemStack[]) machineOutput.invoke(mr);
                        add(out, id, name, addon, displays(in, convert, false), displays(outS, convert, false),
                                SfMachineRecipe.Kind.CONTAINER, true);
                    }
                } else if (multiBlock.isInstance(sf)) {
                    boolean processes = listsPairs(sf);
                    Set<String> seen = new java.util.HashSet<>();
                    List<?> recipes = new ArrayList<>((List<?>) multiRecipes.invoke(sf));
                    for (int i = 0; i + 1 < recipes.size(); i += 2) {
                        if (recipes.get(i) instanceof ItemStack[] in && recipes.get(i + 1) instanceof ItemStack[] o) {
                            List<Display> a = displays(in, convert, true), b = displays(o, convert, false);
                            if (seen.add(signature(a, b))) add(out, id, name, addon, a, b, SfMachineRecipe.Kind.MULTIBLOCK, processes);
                        }
                    }
                    // display pairs only from a recipe list: the Industrial Miner's is its fuel list ("generator" label),
                    // an unordered set that pairing would turn into made-up log -> log recipes
                    if (recipeLabel(sf)) {
                        for (Pair pair : pairs(sf, convert)) {
                            if (seen.add(signature(pair.in(), pair.out()))) {
                                add(out, id, name, addon, pair.in(), pair.out(), SfMachineRecipe.Kind.MULTIBLOCK, true);
                            }
                        }
                    }
                } else if (recipeDisplay.isInstance(sf) && recipeLabel(sf)) {
                    for (Pair pair : pairs(sf, convert)) add(out, id, name, addon, pair.in(), pair.out(), SfMachineRecipe.Kind.DISPLAY, true);
                } else if (!recipeDisplay.isInstance(sf)) {
                    Method m = sf.getClass().getMethod("getDisplayRecipes");
                    if (m.getParameterCount() == 0 && List.class.isAssignableFrom(m.getReturnType())) {
                        for (Pair pair : pairs(sf, convert)) add(out, id, name, addon, pair.in(), pair.out(), SfMachineRecipe.Kind.DISPLAY, true);
                    }
                }
            } catch (NoSuchMethodException ex) {
                // not a machine
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                log.fine("Slimefun machine " + id + " skipped: " + ex);
            }
        }
        return out;
    }

    private static void add(List<SfMachineRecipe> out, String id, String name, String addon, List<Display> in,
                            List<Display> o, SfMachineRecipe.Kind kind, boolean processes) {
        boolean anyIn = false;
        for (Display d : in) anyIn |= d != null;
        if (!anyIn || o.isEmpty()) return;
        out.add(new SfMachineRecipe(id, name, addon, in, o, kind, processes));
    }

    private static String signature(List<Display> in, List<Display> out) {
        StringBuilder b = new StringBuilder();
        for (Display d : in) b.append(d == null ? "-" : key(d)).append(',');
        b.append("->");
        for (Display d : out) b.append(key(d)).append(',');
        return b.toString();
    }

    private static String key(Display d) {
        return (d.mark() != null ? d.mark().key() : d.item()) + "x" + d.count();
    }

    /** Only {@code guide.tooltips.recipes.machine} / {@code …gold-pan} lists are input → output pairs. */
    private boolean recipeLabel(Object sf) {
        if (labelPath == null) return true;
        try {
            Object p = labelPath.invoke(sf);
            String s = p == null ? "" : p.toString();
            return s.endsWith("recipes.machine") || s.endsWith("recipes.gold-pan");
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    private record Pair(List<Display> in, List<Display> out) {
    }

    private List<Pair> pairs(Object sf, Function<ItemStack, Display> convert) throws ReflectiveOperationException {
        Object v = recipeDisplay.isInstance(sf) ? displayRecipes.invoke(sf) : sf.getClass().getMethod("getDisplayRecipes").invoke(sf);
        List<Pair> out = new ArrayList<>();
        if (!(v instanceof List<?> l)) return out;
        List<?> copy = new ArrayList<>(l);
        for (int i = 0; i + 1 < copy.size(); i += 2) {
            if (copy.get(i) instanceof ItemStack in && copy.get(i + 1) instanceof ItemStack o) {
                List<Display> a = displays(new ItemStack[]{in}, convert, false), b = displays(new ItemStack[]{o}, convert, false);
                if (!a.isEmpty() && !b.isEmpty()) out.add(new Pair(a, b));
            }
        }
        return out;
    }

    /** {@code positions}: keep empty cells as nulls (grid layout of multiblock crafting tables). */
    private List<Display> displays(ItemStack[] stacks, Function<ItemStack, Display> convert, boolean positions) {
        List<Display> out = new ArrayList<>();
        if (stacks == null) return out;
        for (ItemStack s : stacks) {
            Display d = s == null || s.getType().isAir() ? null : convert.apply(shown(s, idOf(s)));
            if (d != null || positions) out.add(d);
        }
        return out;
    }

    // ------------------------------------------------------------------ ids, profiles, locks

    @Override
    public String idOf(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return null;
        try {
            Object o = getItemData.invoke(itemData, stack);
            if (o instanceof Optional<?> opt && opt.isPresent()) return opt.get().toString();
            return null;
        } catch (ReflectiveOperationException | RuntimeException ex) {
            try {
                Object sf = getByItem.invoke(null, stack);
                return sf == null ? null : (String) getId.invoke(sf);
            } catch (ReflectiveOperationException | RuntimeException again) {
                return null;
            }
        }
    }

    private Object itemById(String id) {
        try {
            return getById.invoke(null, id);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return null;
        }
    }

    private Object itemOfLockKey(String key) {
        return key != null && key.startsWith(SlimefunRecipeSource.LOCK_PREFIX)
                ? itemById(key.substring(SlimefunRecipeSource.LOCK_PREFIX.length())) : null;
    }

    private Object researchOf(Object sf) throws ReflectiveOperationException {
        if (!Boolean.TRUE.equals(hasResearch.invoke(sf))) return null;
        Object r = getResearch.invoke(sf);
        return r != null && Boolean.TRUE.equals(researchEnabled.invoke(r)) ? r : null;
    }

    @Override
    public LockView beforeProfile() {
        Map<String, Boolean> memo = new HashMap<>();
        return io.github.slimefuntojei.model.LockKeys.aware(key -> memo.computeIfAbsent(key, k -> {
            Object sf = itemOfLockKey(k);
            try {
                return sf != null && researchOf(sf) != null;
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return false;
            }
        }));
    }

    @Override
    public Optional<ProfileView> profile(Player p) {
        try {
            Object opt = profileFind.invoke(null, p);
            if (opt instanceof Optional<?> o && o.isPresent()) return Optional.of(new Profile(o.get()));
            profileRequest.invoke(null, p);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // profile service not ready
        }
        return Optional.empty();
    }

    private final class Profile implements ProfileView {
        private final Object profile;

        Profile(Object profile) {
            this.profile = profile;
        }

        @Override
        public int signature() {
            try {
                Object set = profileResearches.invoke(profile);
                if (!(set instanceof Collection<?> c)) return 0;
                String[] keys = new String[c.size()];
                int i = 0;
                for (Object r : new ArrayList<>(c)) keys[i++] = String.valueOf(researchKey.invoke(r)).toLowerCase(Locale.ROOT);
                Arrays.sort(keys, 0, i);
                return Arrays.hashCode(Arrays.copyOf(keys, i)) * 31 + i;
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return 0;
            }
        }

        @Override
        public LockView locks(Player p) {
            Map<String, Boolean> memo = new HashMap<>();
            return io.github.slimefuntojei.model.LockKeys.aware(key -> memo.computeIfAbsent(key, k -> locked(p, k)));
        }

        private boolean locked(Player p, String key) {
            Object sf = itemOfLockKey(key);
            if (sf == null) return false;
            try {
                try {
                    if (!Boolean.TRUE.equals(hasPermission.invoke(permissions, p, sf))) return true;
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    // permission service not ready: research decides
                }
                Object research = researchOf(sf);
                if (research != null && !Boolean.TRUE.equals(profileHasUnlocked.invoke(profile, research))) return true;
                if (cfg.respectLockedItemGroups() && lockedGroup != null && lockedGroupUnlocked != null && getItemGroup != null) {
                    Object group = getItemGroup.invoke(sf);
                    if (lockedGroup.isInstance(group) && !Boolean.TRUE.equals(lockedGroupUnlocked.invoke(group, p, profile))) return true;
                }
                return false;
            } catch (ReflectiveOperationException | RuntimeException ex) {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------ events

    @Override
    public void onResearchHint(Plugin owner, Consumer<UUID> hint) {
        HandlerList.unregisterAll(LISTENER);              // a reload registers again
        Class<?> ev = optionalClass(layout.researchUnlockEvent());
        if (ev == null || !Event.class.isAssignableFrom(ev)) return;
        Method getPlayer = optional(ev, "getPlayer");
        if (getPlayer == null) return;
        @SuppressWarnings("unchecked") Class<? extends Event> type = (Class<? extends Event>) ev;
        Bukkit.getPluginManager().registerEvent(type, LISTENER, EventPriority.MONITOR, (l, e) -> {
            if (!type.isInstance(e)) return;
            try {
                if (getPlayer.invoke(e) instanceof Player p) hint.accept(p.getUniqueId());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // no player
            }
        }, owner, true);
    }

    @Override
    public boolean onRegistryFinalized(Plugin owner, Runnable r) {
        Class<?> ev = optionalClass(layout.registryFinalizedEvent());
        if (ev == null || !Event.class.isAssignableFrom(ev)) return false;
        @SuppressWarnings("unchecked") Class<? extends Event> type = (Class<? extends Event>) ev;
        Bukkit.getPluginManager().registerEvent(type, LISTENER, EventPriority.MONITOR, (l, e) -> {
            if (type.isInstance(e)) r.run();
        }, owner, false);
        return true;
    }

    /** Listener identity for the reflective registrations ({@link HandlerList#unregisterAll(Plugin)} removes them). */
    private static final Listener LISTENER = new Listener() {
    };

    @Override
    public int disableTalismanEnchantments(Predicate<String> enchantmentKey) {
        if (magicianTalisman == null || talismanEnchantment == null || getItemSettings == null) return 0;
        int n = 0;
        try {
            Object list = allItems.invoke(getRegistry.invoke(null));
            for (Object sf : new ArrayList<>((Collection<?>) list)) {
                if (!magicianTalisman.isInstance(sf)) continue;
                for (Object setting : new ArrayList<>((Collection<?>) getItemSettings.invoke(sf))) {
                    if (!talismanEnchantment.isInstance(setting)) continue;
                    Method ge = optional(setting.getClass(), "getEnchantment");
                    Method gv = optional(setting.getClass(), "getValue");
                    Method up = null;
                    for (Method m : setting.getClass().getMethods()) if (m.getName().equals("update") && m.getParameterCount() == 1) up = m;
                    if (ge == null || gv == null || up == null) continue;
                    Object ench = ge.invoke(setting);
                    if (!(ench instanceof org.bukkit.enchantments.Enchantment e)) continue;
                    if (enchantmentKey.test(e.getKey().toString()) && Boolean.TRUE.equals(gv.invoke(setting))) {
                        up.invoke(setting, Boolean.FALSE);
                        n++;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
            log.fine("Magician Talisman guard failed: " + ex);
        }
        return n;
    }

    // ------------------------------------------------------------------ reflection helpers

    private static Method first(Class<?> c, String... names) throws NoSuchMethodException {
        Method m = optional(c, names);
        if (m == null) throw new NoSuchMethodException(c.getName() + "." + String.join("|", names) + "()");
        return m;
    }

    private static Method optional(Class<?> c, String... names) {
        return optionalWith(c, new Class<?>[0], names);
    }

    private static Method firstWith(Class<?> c, Class<?>[] params, String... names) throws NoSuchMethodException {
        Method m = optionalWith(c, params, names);
        if (m == null) throw new NoSuchMethodException(c.getName() + "." + String.join("|", names));
        return m;
    }

    private static Method optionalWith(Class<?> c, Class<?>[] params, String... names) {
        for (String n : names) {
            try {
                Method m = c.getMethod(n, params);
                trySetAccessible(m);
                return m;
            } catch (NoSuchMethodException | RuntimeException ignored) {
                // next name
            }
        }
        return null;
    }

    private static Method exact(Class<?> c, String name, Class<?>... params) throws NoSuchMethodException {
        Method m = c.getMethod(name, params);
        trySetAccessible(m);
        return m;
    }

    /** Public method {@code name(a, b)} whose parameters accept {@code a} and {@code b}. */
    private static Method twoArg(Class<?> c, String name, Class<?> a, Class<?> b) throws NoSuchMethodException {
        Method m = twoArgOrNull(c, name, a, b);
        if (m == null) throw new NoSuchMethodException(c.getName() + "." + name + "(" + a.getSimpleName() + ", " + b.getSimpleName() + ")");
        return m;
    }

    private static Method twoArgOrNull(Class<?> c, String name, Class<?> a, Class<?> b) {
        for (Method m : c.getMethods()) {
            Class<?>[] p = m.getParameterTypes();
            if (m.getName().equals(name) && p.length == 2 && p[0].isAssignableFrom(a) && p[1].isAssignableFrom(b)) {
                trySetAccessible(m);
                return m;
            }
        }
        return null;
    }

    private static void trySetAccessible(Method m) {
        try {
            m.setAccessible(true);
        } catch (RuntimeException ignored) {
            // public
        }
    }
}
