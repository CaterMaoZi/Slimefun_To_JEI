# SlimeFunToJEI — design

Status: design for v1.0, written 2026-11-29 before any implementation. It is based on static analysis of decompiled
JEI, REI, Fabric API, NeoForge, Forge, ViaVersion/ViaBackwards and Mojang code, on reading 24 Slimefun 4/5 jars, and
on a predecessor implementation (a private server plugin by the same author) whose Fabric path was decoded offline for
three client versions. **No modded client has been tested yet.** Every claim in this document carries one of these marks:

| mark | meaning |
|---|---|
| **[V]** | proven offline: real codecs decoded our bytes (predecessor harness) |
| **[C]** | read in decompiled or source code, not executed |
| **[I]** | inferred, not read directly |
| **[L]** | must be checked live with a real client before release |

The rule that follows from this: the plugin sends a byte payload only to (target, client version) pairs that the
offline decoder of the release build has proven (§12.2). Everything else either uses vanilla packets (which ViaVersion
translates) or sends nothing.

---

## 1. Goals and non-goals

**Goals**

1. Show every Slimefun recipe (item recipes and machine work) in recipe viewers without any mod on the server:
   JEI on Fabric, NeoForge and Forge, and REI, wherever the client side technically allows it.
2. Work with most Slimefun builds: Slimefun 4 (official RC-27 → current dev builds, every Chinese "Gugu" fork build since
   2021-10) and Slimefun 5 (5.0.1 → 5.3.3.x), without compiling against Slimefun.
3. Per-player view: recipes the player has not researched show a 3×3 grid of black wool named *Locked* (未解锁); items
   no machine can make show a 3×3 grid of barriers named *Not craftable* (不支持合成); the machine is the first line
   under the result name ("Crafted in the Enhanced Crafting Table" / 需在增强型工作台中制作). Research unlocks refresh the
   view within about 5 seconds.
4. Find Slimefun items by name in JEI/REI (marker-enchantment search index), list them in the vanilla recipe book as
   display-only entries, and make JEI's "+" (recipe transfer) work safely.
5. Translate numeric ids per client version through ViaVersion/ViaBackwards, so one server serves many client versions.
6. Open source under Apache-2.0, reproducible Gradle build, GitHub Actions CI and tag-driven releases.

**Non-goals**

- Client mods, custom JEI/REI categories (those need code on the client), or a Slimefun guide integration (v1 does not
  register Slimefun items; see slimefun research §3 for a later reflective path).
- Giving, creating or deleting items in any way (JEI cheat mode is refused, also for operators).
- Spigot/CraftBukkit, Paper ≤ 1.20.4 and hybrid servers (Arclight, Mohist, …).
- Anything specific to one server: no server items, menus or texts. Without Slimefun the plugin still works as a
  generic "server recipes to JEI/REI" plugin.

---

## 2. Background: where recipe viewers get server recipes

Minecraft 1.21.2 changed everything. Up to 1.21.1 the server sent every recipe in `ClientboundUpdateRecipesPacket`
and every viewer read the client recipe manager. From 1.21.2 that packet carries only item property sets and the
stonecutter list; the recipe book receives `RecipeDisplay` entries for unlocked recipes only. Each viewer then needs
its own source:

| Source | Used by | Format owner |
|---|---|---|
| `fabric:recipe_sync` (Fabric API ≥ 0.137.0+1.21.10) | JEI Fabric 1.21.10 (≥ 26.0.0.5) → 26.3 [C][V for 774/776/777] | Fabric API |
| `neoforge:recipe_content` (NeoForge ≥ 21.4) | JEI NeoForge 1.21.4 → 26.3 [C] | NeoForge |
| vanilla recipe book (`ClientboundRecipeBookAddPacket` / `RemovePacket`) | vanilla clients, REI 17.x+ (1.21.2 → 26.3, Fabric and NeoForge) [C] | Mojang |
| legacy full recipe list (`ClientboundUpdateRecipesPacket` ≤ 1.21.1) | JEI, REI (and EMI) on every loader ≤ 1.21.1 [C] | Mojang |
| `roughlyenoughitems:sync_displays` | REI 17.x+ (only used by us as an empty "switch" packet) [C] | REI |

Two Via facts make one server reach all of them:

- **ViaBackwards 1.21.2 → 1.21** rebuilds an old-style full recipe list for old clients **from the player's recipe-book
  entries** (`RecipeStorage`: shaped/shapeless/furnace kept, stonecutter/smithing dropped, `tag` and
  `with_remainder` slots become empty, `composite` keeps only its first element) [C]. So display-only recipe-book
  entries on a 1.21.2+ server reach JEI/REI on 1.20–1.21.1 clients of **every** loader, Forge included.
- **Via never translates custom-payload bodies** [V]. Every numeric id inside `fabric:recipe_sync` /
  `neoforge:recipe_content` must already be in the client's numbering (§4.6).

---

## 3. Support matrix

### 3.1 Server platforms

| Server | v1.0 status | Notes |
|---|---|---|
| Paper and forks (Purpur, Leaf, …) **1.21.11, 26.1.x, 26.2, 26.3** (protocols 774–777) | **Tier 1**: release gate runs the server-side harness (§12.2) on each | Mojang-named runtime, `ChannelInitializeListenerHolder` present [C] |
| Paper and forks **1.21.3 – 1.21.10** (768–773) | **Tier 2**: same code paths, enabled only when every feature probe passes; README lists them as "untested" until the harness ran on them | `ResourceLocation` instead of `Identifier`, `ItemStackSlotDisplay(ItemStack)` instead of `ItemStackTemplate` — shape-detected, never version-compared |
| Paper **1.20.6, 1.21.1** (766–767) | **loads, features off** in v1.0 with one clear log line; **v1.1** adds the legacy path (§14) | vanilla still sends full recipes there; needs a different injector |
| Paper ≤ 1.20.4, Spigot, CraftBukkit, hybrids | not supported (plugin disables itself with a reason) | Spigot-mapped runtime, no Paper channel API, item NBT instead of components |
| Folia (and forks) | experimental: code is Folia-safe by construction (§4.13); `folia-supported: true` is added after a smoke test with a Folia Slimefun fork | official Slimefun 4/5 do not declare Folia support [C] |

The jar is built with `--release 21` against paper-api 1.20.6 (the lowest API it loads on) and runs on Java 21 and 25.

### 3.2 Client matrix (server Tier 1 with ViaVersion + ViaBackwards on the backend)

Protocols: 763 = 1.20–1.20.1, 764 = 1.20.2, 765 = 1.20.3–4, 766 = 1.20.5–6, 767 = 1.21–1.21.1, 768 = 1.21.2–3,
769 = 1.21.4, 770 = 1.21.5, 771 = 1.21.6, 772 = 1.21.7–8, 773 = 1.21.9–10, 774 = 1.21.11, 775 = 26.1–26.1.2,
776 = 26.2, 777 = 26.3.

Cell codes: **PF** `fabric:recipe_sync` · **PN** `neoforge:recipe_content` · **B** native recipe book ·
**L** legacy recipe list built by ViaBackwards from our recipe-book entries · **—** no such mod build exists ·
**✘** impossible (reason in §3.5).

| Client | JEI Fabric | JEI NeoForge | JEI Forge | REI Fabric / NeoForge | REI Forge | vanilla book |
|---|---|---|---|---|---|---|
| 763 1.20–1.20.1 | L | L (runs the Forge build) | L | L | L | B via Via |
| 764 1.20.2 | L | — | L | L | L | B |
| 765 1.20.3–4 | L [I] | L | L | L | L | B |
| 766 1.20.5–6 | L [I] | L | L [I] | L | — | B |
| 767 1.21–1.21.1 | L | L | L | L | — | B |
| 768 1.21.2–3 | — | — | — | B | — | B |
| 769 1.21.4 | — | PN (login only, §3.5 #6) | — | B + fallback fix | — | B |
| 770 1.21.5 | ✘ (#1) | PN (refresh off by default) | — | B | — | B |
| 771 1.21.6 | — | — | — | B | — | B |
| 772 1.21.7–8 | ✘ (#1) | PN | — | B | — | B |
| 773 1.21.9–10 | PF on 1.21.10 with JEI ≥ 26.0.0.5 + Fabric API ≥ 0.137.0; ✘ on 1.21.9 (#1) | PN | — | B | — | B |
| 774 1.21.11 | PF [V] | PN (1 warning/login on new JEI, #7) | — | B + fallback fix | — | B |
| 775 26.1.x | PF | PN (#7) | — | B + fallback fix | — | B |
| 776 26.2 | PF [V] | PN (#7) | — | B + fallback fix | — | B |
| 777 26.3 | PF [V] | PN (#7) | — | B + fallback fix | — | B |

- **L** cells assume that the JEI/REI build of that loader reads the client recipe manager like the decompiled
  15.x/17.x/19.x JEI and 12.x–16.x REI builds; cells marked [I] were not decompiled.
- JEI and REI on Forge exist only up to 1.21.1 / 1.20.4 respectively. Forge support therefore means the **L** path
  (plus the "+" transfer, §4.11); there is nothing to send to a Forge client newer than 1.21.1.
- 1.21.9 and 1.21.10 share protocol 773, so the server cannot tell them apart; a 1.21.9 Fabric client simply ignores
  `fabric:recipe_sync` (its Fabric API has no such payload; unknown payloads are discarded) [C].
- **PF/PN cells are sent only when the protocol is in `compat/verified.yml` of the build** (§12.2). At design time
  only Fabric 774/776/777 were decoded offline, by the predecessor encoder; this encoder re-proved Fabric 774–777 and
  NeoForge 769, 770, 772–777. Fabric 773 is written but not verified (no 1.21.10 decoder), so it is not sent.
- **L** needs the vanilla recipe book target. It shows the player's book: unlocked vanilla recipes, our display-only
  entries and (with `vanilla-copies`) display-only copies of locked vanilla recipes. Each recipe-book packet makes
  ViaBackwards resend the whole list, which restarts JEI/REI on that client, so entries are batched (§4.8.4) [C].
- Without Via on the server only clients of the server's own version can join, and all of the above collapses to that
  one row. With Via only on a proxy the backend cannot see the client version (§4.6.3).

### 3.3 Slimefun lines

| Line | Detected by (Slimefun plugin main class) | v1.0 |
|---|---|---|
| Slimefun 4 "v4 layout": official RC-27 → Dev builds, Gugu ≥ 2021-10 (incl. 2026.1), Slimefun5 v5.0.1 | `io.github.thebusybiscuit.slimefun4.implementation.Slimefun` | supported |
| Slimefun 5 "v5 layout": 5.1.1 → 5.3.3.x | `io.github.thebusybiscuit.slimefun5.implementation.Slimefun` | supported, incl. its server-side item translation (§4.3.3) |
| legacy layout (≤ RC-26, Gugu ≤ 2021-08, `SlimefunPlugin`) | `io.github.thebusybiscuit.slimefun4.implementation.SlimefunPlugin` | best effort: name tables cover it, but those builds only run on MC ≤ 1.17, below every supported server |
| renamed forks | any other main class | try v5, v4, legacy tables in that order; keep the first that validates |

All 24 sampled jars resolve every name the adapter needs [C]. Slimefun 5 ships one `slimefun4` shim class
(`…slimefun4.api.items.SlimefunItem`) that is not a superclass of anything: **presence of `slimefun4` classes never
means "Slimefun 4"**.

### 3.4 Features per delivery path

| Feature | PF (Fabric JEI) | PN (NeoForge JEI) | B (REI 1.21.2+, vanilla) | L (≤ 1.21.1, any loader) |
|---|---|---|---|---|
| Slimefun item + machine recipes | yes | yes | yes | yes |
| vanilla + plugin recipes | all server recipes (JEI shows only what we send) | all server recipes | unlocked ones; locked ones via `vanilla-copies` | unlocked ones; locked ones via `vanilla-copies` |
| item names / lore in ingredient slots | yes (`fabric:components` custom ingredient) [V] | plain items; names only with experimental `named-ingredients` (§4.7.3) | yes (full stacks) | yes; multi-choice slots keep only the first item [C] |
| *Locked* grid | named black wool [V] | plain black wool + red line under the result name | named black wool | named black wool |
| *Not craftable* grid | named barriers [V] | plain barriers + "Obtained by" line | named barriers | named barriers |
| machine as first lore line | yes [V] | yes | yes | yes |
| live research refresh | JEI reload (payload + recipe update) | JEI reload (payload + tags); none on 769 | remove + add of changed entries | each change = one full JEI/REI reload on the client |
| search by name (§4.10) | yes on verified protocols | yes (results; ingredients plain) | REI: yes (books folded into REI's "Enchanted Book" group); vanilla: n/a | 767 only (data-driven enchantments start at 1.21) |
| "+" transfer (§4.11) | JEI packets, conserving | JEI packets, conserving | vanilla place-recipe: real recipes by Paper, ours answered with a ghost recipe | JEI packets per family (Forge/NeoForge 1.20.1: impossible) |

### 3.5 What is impossible, and why

1. **Fabric JEI on 1.21.5–1.21.9** (JEI 21.x–25.x, and 1.21.10 builds 26.0.0.1–26.0.0.4): those builds never read
   server recipes at all, and Fabric API had no recipe sync before 1.21.10 [C]. REI works there (B path).
2. **Any JEI on 1.21.2–1.21.3 and 1.21.6; Fabric/Forge JEI on 1.21.4**: no JEI build exists [C].
3. **Forge JEI on 1.21.2+**: there is no Forge JEI after 1.21.1, and Forge has no recipe sync payload up to 26.3 [C].
   **REI on Forge 1.20.5+**: does not exist.
4. **"+" on Forge/NeoForge 1.20.1** (Forge 47 / NeoForge 47.1): JEI trusts only the FML login handshake, which a
   Bukkit server cannot perform [C].
5. **Grids larger than 3×3** (addon workbenches such as 6×6): not representable as vanilla crafting recipes; shown as a
   *Not craftable* entry with an explanatory line, or skipped (config).
6. **Live refresh on NeoForge JEI 1.21.4** (and 1.21.5 builds ≤ 21.1.0.4): JEI clears synced recipes on every restart
   there (model N-0), so a refresh blanks JEI; those players see research changes after relogging [C].
7. **One red "server does not provide recipes" line per login on current NeoForge JEI** (≥ 27.38.0.98 / 29.37.0.99 /
   30.32.0.211, all 26.3 builds): a NeoForge client fires an *empty* recipe event after every vanilla recipe update on
   a non-NeoForge server, and those builds warn before our second copy restores the recipes. The final state is
   correct; players can switch the warning off ("Recipe Sync Warning" in JEI's options). We tell them once per login
   (`hints.neoforge-sync-warning`) [C][L]; the "already told" mark is an attribute of the Netty channel
   (`ClientInfo.firstOnConnection`), so the refreshes after `/slimefuntojei reload` or a rebuild do not repeat it.
8. **Custom JEI/REI categories or category titles** (e.g. "Enhanced Crafting Table" tab): client plugins only. Machines
   appear as the first lore line; everything lands in vanilla categories.
9. **New entries in the JEI/REI item list**: impossible from a server. Search uses marker enchanted books (§4.10).
   Clients ≤ 1.20.6 have no data-driven enchantments, so server-only items cannot be made searchable there.
10. **Exact client version behind a proxy-only ViaVersion**: the backend cannot see it; payloads are off by default in
    that setup (§4.6.3).
11. **JEI cheat mode** (give/delete items): refused by design, also for operators (§8).
12. **EMI**: not researched; no claims (it probably reads the L list on ≤ 1.21.1 like JEI/REI [I]).

---

## 4. Architecture

### 4.1 Overview

```
                ┌──────────── main / global region thread ────────────┐      ┌──── async ────┐
 Bukkit recipes ─┤ source.RecipeCollector ──► model.RecipeSet ────────────────► encode.* per (target, protocol)
 Slimefun ──────┤   (source.slimefun.SlimefunBridge, reflection)        │      │  ids.IdTable   │
                │ search.SearchIndexService (data pack, live markers)   │      └───────┬───────┘
                │ target.book.BookModel (NMS displays)                  │              │ CompiledPayload
                │ sync.SyncService: generations, per-player state, polls├──────────────┘
                └───────────────┬───────────────────────────────────────┘
                                │ per player: LockView snapshot, refresh decisions
             ┌──────────────────▼─────────────── Netty event loop ─────────────────────┐
             │ net.ConnectionTap (one per connection, before "packet_handler"):          │
             │   config end  → [NeoForge] minecraft:register                             │
             │   UpdateRecipes → before: REI empty sync, recipe_sync, recipe_content #1  │
             │                   after:  recipe_content #2                               │
             │   RecipeBookAdd(replace) → "book reset" → main thread re-adds our entries │
             │   inbound PlaceRecipe(our id) → ghost recipe, swallowed                   │
             └───────────────────────────────────────────────────────────────────────────┘
 transfer.TransferService ◄── Bukkit Messenger (jei:* serverbound) ── conserving moves on the player's region thread
```

Design principles (inherited from the predecessor, all proven useful there):

- **Pure core, reflective edges.** `model`, `encode`, the transfer planner and the search-pack writer are pure Java
  and unit-tested byte for byte. Server internals, Slimefun and Via live behind small facades resolved once at enable.
- **Feature probes, not version strings.** Every reflective feature has a probe that returns "ok" or the exact missing
  member; a failed probe switches that feature off with one log line. Nothing guesses.
- **Any failure means "nothing sent".** Netty handlers never throw; problems are logged once per key.
- **Allow-list for bytes.** Custom payloads go only to verified (target, protocol) pairs.

### 4.2 Core model (`model`)

Ported from the predecessor's model, with every text constant moved to the language files:

- `Text` / `Seg`: styled text runs (color, bold, italic, …, translate). Built from MiniMessage/Adventure (`source.TextConv`)
  or legacy `§`/`&` codes (`Text.legacy`). Generated plugin texts are non-italic unless the language file says `<italic>`.
- `Display(item, count, name, itemName, lore, glint, model, profile, mark)`: what the client should render. Never carries
  custom data/PDC. `withNote(Text)` puts the machine line first under the name. `Mark(key, model, rarity)` names the
  Slimefun item (`sf:<ID>`) for the search index.
- `Ingr` = `Items(List<String> itemIds)` | `Named(List<String> base, Display look)`. Tags are always expanded.
- `Recipe` = `Shaped | Shapeless | Cooking | Stonecut | Smithing`, each with `id`, `serializer`, `lockKey`
  (Slimefun item id, or machine id for machine work; null = never locked) and `origin`
  (`SERVER` = a real server recipe, `SLIMEFUN`, `MACHINE`, `UNSUPPORTED`). `Shapeless.optional` marks machine work that
  is dropped first when a payload is too big.
- `Placeholders`: the *Locked* cell, the *Not craftable* cell factory and the "locked" result line, built from the
  language file (`Lang.placeholders()`), so every target uses the same texts.
- `LockView`: `boolean locked(String lockKey)` for one player at one moment; `LockView.NONE` locks nothing.
- `RecipeSet(recipes, stats, problems)`: the result of one collection; ids are unique (`RecipeIds.unique`).

Recipe ids: server recipes keep their keys (the extra material counts of a transmute recipe add `/materials_<n>`,
§4.3.1); generated ones use the `slimefuntojei` namespace: `slimefuntojei:sf/<id>` (item recipe),
`slimefuntojei:sfm/<machine>/<hash>` (machine work, §4.3.2), `slimefuntojei:sfu/<id>` (not craftable),
`slimefuntojei:search/<…>` (search-result copies). Lower-case `[a-z0-9_.-/]`, de-duplicated with `_2`, `_3`, ….
Every generated id is derived from content, never from a position in a list, so the same recipes get the same ids
(and JEI bookmarks keep pointing at the same recipe) after a restart.

### 4.3 Recipe sources (`source`, `source.slimefun`)

#### 4.3.1 Server recipes (`ServerRecipeSource`)

`Bukkit.recipeIterator()` on the main thread: shaped, shapeless, transmute (as shapeless: shulker box and bundle dyeing,
map cloning), the four cooking types, stonecutting and smithing-transform. Paper's `TransmuteRecipe` also implements
`ComplexRecipe`, so it is recognised before the `ComplexRecipe` check. Its Bukkit API has no material count, so
`TransmuteCounts` reads `materialCount` (bounds, open ends 1 / 8) and `addMaterialCountToResult` from the server's own
recipe (`RecipeManager.getRecipes()`, once per collection; 1.21.2–1.21.11 recipes have neither and take one material).
Like vanilla's `TransmuteRecipe.display()`, a recipe becomes one shapeless recipe per material count, the input plus n
materials, the result count grown by n when the recipe adds it: map cloning is `filled_map + n × map → (n + 1) ×
filled_map` for n = 1 … 8. The minimum count keeps the key; the others are `<key>/materials_<n>`, and REI's vanilla
copies map them back to the key for the discovered-recipe check (`RecipeIds.serverKey`). Skipped: special recipes without data
(`crafting_special_*`: armour / firework dyeing, banner / book copying, map extending, repair, decorated pot, …;
`crafting_dye`) and smithing trims (registry-bound patterns). `RecipeChoice.ExactChoice` ingredients become `Named` (real name/lore/model), material choices
become `Items`. Configurable: `sources.server-recipes.vanilla`, `.plugin-recipes`, `.exclude-namespaces`.
`ItemConverter` reads name/lore through Adventure, glint/rarity through `ItemMeta`, item model through
`ItemMeta#getItemModel` when present (reflective; the Paper data-component API is never required).

#### 4.3.2 Slimefun (`SlimefunRecipeSource` over `SlimefunBridge`)

The adapter follows the Slimefun research (`research/slimefun.md` §5) exactly:

1. Find the plugin named `Slimefun`, else an enabled plugin whose main class is a known Slimefun main class (a fork
   renamed in `plugin.yml`; such a fork is not ordered before us by `softdepend`, so the plugin looks again on the
   first tick and restarts its services once if it appears); stop if absent/disabled. Layout from its main class
   (§3.3); classes via `Class.forName(name, false, slimefunLoader)`.
2. Resolve methods from name lists (`getById|getByID`, `getItemGroup|getCategory`, …) into `MethodHandle`s; optional
   features as flags (`registryFinalizedEvent`, `sf5Keys`, `itemTranslation`, `renderWithItem`, …).
3. **Validate** that `AContainer` and `MultiBlockMachine` extend the detected `SlimefunItem` (rejects the SF5 shim and
   mixed class paths) and that every required handle exists. Otherwise: one warning naming the missing members,
   Slimefun features off, server recipes still synced.
4. Keys are always `String.valueOf(getKey()).toLowerCase(Locale.ROOT)` — never cast to Bukkit `NamespacedKey`.

Recipes emitted (generalised from the predecessor):

1. **Item recipes**: every enabled, non-hidden item, not excluded (`exclude-items`, `exclude-addons`), with a recipe and a
   recipe type other than `slimefun:null`.
   - type in `grid-recipe-types` → `Shaped` 3×3;
   - type with a machine (`RecipeType.getMachine() != null`) → `Shapeless` (≤ 9 ingredients) with the machine line;
   - no machine (mob drop, barter, GEO, …) → *Not craftable* entry with "Obtained by: <type name>"
     (`unsupported-entries`), unless a machine-work recipe (steps 2–4) produces the item: that recipe already says
     how it is made;
   - grids with more than 9 cells → *Not craftable* with `recipe.grid-too-large`.
   Lock key = the item id.
2. **AContainer machines**: `getMachineRecipes()` (never `getDisplayRecipes()`, which drops multi-input recipes);
   extra outputs go into the `recipe.extra-outputs` lore line, joined with `recipe.list-separator` (、 in zh_cn); an
   output without its own name is a translatable vanilla item name (the server's `Material.getItemTranslationKey()`,
   so block items get `block.minecraft.*`), which each client shows in its own language; lock key = machine id.
3. **Multiblocks**: `getRecipes()` pairs whose output is not already an item recipe of step 1, plus display pairs when
   the display list is a recipe list (label as in step 4: the Industrial Miner lists its fuels under
   `guide.tooltips.recipes.generator`, which are not input → output pairs).
4. **Other `RecipeDisplayItem`s** (or a public no-arg `getDisplayRecipes()`): only when `getLabelLocalPath()` is
   `guide.tooltips.recipes.machine` or `…gold-pan`; generator/miner/climbing-pick lists are not recipes.
5. `display-only-input-machines`: pairs of those machines become *Not craftable* ("output from nothing").
6. `merge-machine-recipes`: identical pairs (same layout, ingredients and result) of several machines become one
   recipe whose machine line names every machine (`recipe.machine-separator`, machines sorted by id) and whose lock key
   is the composite `sf:A|sf:B|…` (`model.LockKeys`): locked only while every one of those machines is locked. The
   tiers of one machine (Electric Furnace I–III, Electric Ore Grinder I–III, …) otherwise repeat the same work up to
   three times.
7. **Ids and order**: Slimefun builds some machine lists in a different order on every start (Table Saw, Electric
   Furnace, …), so machine work is never numbered by position. The id is `slimefuntojei:sfm/<first machine id>/<hash>`,
   the hash being the first 8 hex digits of SHA-256 over the sorted machine ids, the layout and, per input cell and
   output, item id, amount and Slimefun id (names and lore are left out: they can change with the language or, like
   Blade of Vampires' enchantment lore, between starts). Equal hashes (same items, other names) get `_2`, `_3`, … in
   the order of their full displays. Machine work is emitted sorted by id, so an unchanged server builds the same ids
   in the same order and byte-identical payloads and recipe-book entries, and a rebuild that changes nothing re-sends
   nothing. The one exception is outside the plugin: Slimefun 5 renders the enchantment lore lines of enchanted gear
   (Damascus Steel, Bee and Cactus armour, …) in a different order on each start, so those items' recipe bodies differ
   between starts (ids and order do not). Checked live on Slimefun 2026.1 (all payloads byte-identical over three
   starts) and 5.3.3.7 (same 3362 ids in the same order over two starts; 50 bodies differ only in that lore order).

Machine line: "crafted in" for machines without own pairs (crafting tables), "processed in" for machines that list
pairs. Machine and recipe-type names: plain text (colour codes stripped); recipe-type names from Slimefun's
`languages/<lang>/recipes.yml` (trailing `(English name)` stripped), then `RecipeType.toItem()`, then
`recipe.default-type-name`.

Ingredient amounts > 1 keep the count on the stack (and `recipe.amount` in the book). Stacks from Slimefun are never
mutated: they are copied to plain `ItemStack`s first (v4 templates are locked objects).

#### 4.3.3 Names on Slimefun 5

SF5 ≥ 5.3.0 stores item **ids** as server-side names and translates per player in its own Netty handler, which only
rewrites container/slot packets — not our payloads or recipe-book packets [C]. The bridge therefore renders names itself:
`ItemTranslationService.getNameForLanguage` / `renderForPacketWithItem` (≥ 5.3.3) or `renderForPacket` (5.3.0.x), with a
fallback to the raw stack. Machine names (the machine line) take the same order: `getNameForLanguage`, then the
rendered name of `renderForPacket`, then `getItemName()` (an id on 5.3.0+), then the id. Language = Slimefun's default language; `per-player-language: true` builds one payload variant
per language in use (cache key = protocol + language).

#### 4.3.4 Locks, research and profiles

- Locked = `lock-unresearched` && (no permission for the item || (item has an enabled research && profile has not
  unlocked it)) [|| `respect-locked-item-groups` && item's `LockedItemGroup` not unlocked].
- Before the profile is loaded (`PlayerProfile.find` empty → `request`), every item with an enabled research counts as
  locked (`beforeProfile()`); the login payload uses that view and the first poll after the profile loads refreshes it.
- `ResearchUnlockEvent` fires *before* the research is stored, may be cancelled and may be async; `/sf research reset`
  and addons calling `setResearched` fire nothing. So: register the event reflectively as a **hint** (check 6 s later),
  and poll each online player's research signature every 2 s; refresh only on change, with the per-player cooldown.
  Permission changes are re-checked every 30 s per player, spread over the 2 s polls by a UUID bucket (15 buckets), so
  a big server never re-checks every player in the same tick.
- Build trigger: `SlimefunItemRegistryFinalizedEvent` + `build-delay-ticks` (it fires before the ore-crusher and
  smeltery recipes are added); without that event, `ServerLoadEvent` + 100 ticks. Then the registry size is compared every
  `registry-check-seconds` and a change triggers a debounced rebuild.

### 4.4 Build pipeline and per-player assembly (`sync`)

1. **Snapshot (main/global thread)**: `RecipeCollector.collect()` → `RecipeSet`; `SearchIndexService.update(set)`
   (writes the pack if its content changed; returns live marker ids); `BookModel.prepare(set)` (NMS displays, because
   building NMS item stacks off-thread is unsafe).
2. **Ids**: native table from the server registries; for each allowed client protocol of each enabled payload target, a
   client table (§4.6) or a reason why that protocol is off.
3. **Encode (async)**: for each (target, protocol[, language]): try detail levels 0 → 5 until the worst case fits
   `payload.max-bytes`; if none does, level 6 keeps every non-optional recipe and as much machine work as fits (in
   order). The search-marker copies of machine work go first: the real entries of the machine-work recipes are kept as
   far as they fit, and only the space left after that takes marker copies (logged at INFO, `optionalMarkerCopiesDropped`
   in the status and dumps). Machine-work recipes that still do not fit raise a WARNING in the log and in the target's
   status. Machine work is counted, kept and dropped per recipe: with search markers one recipe is two entries (real
   result and marker copy, `Entry.recipe` names the source recipe), and a copy never stays without its recipe. On 26.x
   the marker copies roughly double the worst case (every recipe whose result has a marker); `search-index.real-results:
   false` sends each such recipe once, with the marker book as its result. `optionalTotal` counts only the machine work this client version can
   be sent; recipes whose items the version does not have (older clients through Via) are `optionalUnencodable`,
   logged at INFO and listed without a warning in the status, because no payload size brings them back. Only a cut at
   level 6 raises the size WARNING. `CompiledPayload` holds every recipe body twice (open and locked) where lockable.
4. **Swap**: a new generation replaces the old one atomically; every player is marked dirty; refreshes are spread over
   ticks (at most a few players per tick).
5. **Per player**: `assemble(LockView)` concatenates the right variant of each recipe. The `LockView` is snapshotted on
   the main thread (a `Set<String>` of locked keys); assembly runs on the async scheduler; the bytes are compared with
   what the client has, and sent only if different (or forced).

Memory: about one compiled payload (≤ 1 MB, typically 0.1–0.7 MB) per (target, protocol); built eagerly for every allowed
protocol because the login hook runs on the Netty thread and cannot wait.

### 4.5 Client detection (`net.ClientInfo`)

Decided at the first `ClientboundUpdateRecipesPacket` of a connection (configuration is finished then):

- **uuid/name** from the connection's packet listener (`ServerPlayer`).
- **brand** from `ServerPlayer#getBukkitEntity().getClientBrandName()`; fallback fields `clientBrand` (26.x),
  `playerBrand` (1.21.11), `clientBrandName` (≤ 1.21.10).
- **loader** from the brand: contains `neoforge` → NEOFORGE (checked first), `forge` → FORGE, `fabric` or `quilt` →
  FABRIC, `vanilla` → VANILLA, otherwise UNKNOWN; Bedrock when Floodgate reports the player or the brand contains
  `geyser`. Target selection uses the configurable `brands` lists, not this enum.
- **protocol** from Via's handler in the same pipeline (`UserConnection.getProtocolInfo().getProtocolVersion()`); without
  Via = the server protocol (`SharedConstants.getProtocolVersion()`).
- **channels**: the live `Player#getListeningPluginChannels()` set. Fabric announces its receivers about one round trip
  after login, NeoForge at the end of configuration [C]. Used to know "JEI present" (`jei:` channels) and "REI present"
  (`roughlyenoughitems:` channels) for refresh and copy decisions — never to gate the login payload.

### 4.6 Per-client id mapping (`ids`, `ids.via`)

#### 4.6.1 Native table
`BuiltInRegistries.ITEM` and `DATA_COMPONENT_TYPE` ids by key (reflection), enchantment network ids from the live
`registryAccess()` (data-driven). Wire layout from the server protocol.

#### 4.6.2 Client table through Via
- Path: `ProtocolManager#getProtocolPath(client, server)`, reversed to run server → client; built with
  `ProtocolVersion.getProtocol(int)` (never version constants); at most `network.max-via-steps`; every step must be in
  `verified.yml/via-steps` (unless `allow-unverified-protocols`). Tables are built only after Via reports
  `hasLoadedMappings()`.
- Items and data-component types: compose each step's `getNewItemId` / `getDataComponentSerializerMappings().getNewId`
  and check every result **by name** against the client-side identifiers of the last step
  (`FullMappings#mappedIdentifier`); drop anything that maps to air, maps to another name (ViaBackwards look-alikes)
  or is unknown. Sanity gates: `custom_name` and `lore` must resolve, ≥ 90 % of the server's items must resolve.
- Enchantment markers: usable for a client only if no step's registry-data rewriter adds or removes enchantment entries
  (registry order guard); otherwise that protocol gets no markers (search falls back to real items).
- `ids.via` is the only package that links Via types; it is loaded only when ViaVersion is enabled and every entry
  catches `LinkageError`.

#### 4.6.3 Without Via, and proxies
Without Via every client speaks the server protocol, so the native table is exact. **Danger: Via only on the proxy.**
The backend sees its own protocol for every client while the payload content is not translated, so a newer client would
get wrong ids (wrong items, or a decode error = disconnect). The backend cannot detect it. When proxy mode is configured
(`spigot.yml settings.bungeecord`, Paper `proxies.velocity.enabled`) and Via is not on this server,
`network.proxy-without-backend-via: block` (default) turns the payload targets off and logs a prominent warning;
recipe-book entries (vanilla packets, translated by the proxy's Via) keep working.

### 4.7 Encoders (`encode`)

#### 4.7.1 Shared recipe bodies
`RecipeBodyEncoder(Wire, ComponentDialect, IngredientDialect, IdTable, Detail, Placeholders)` encodes one recipe body
(without its id) open and, if lockable, locked. Locked = every grid slot (always a full 3×3) is the *Locked* cell; the
result stays the real item. Wire layouts [C, V for the marked]:

| Wire | Protocols | Layout |
|---|---|---|
| `L1_21` | 769–774 | shaped: `utf group, VarInt category, VarInt w, VarInt h, list<OptionalIngredient>, ItemStack result, bool notify`; shapeless: `group, category, result, list<Ingredient>`; cooking: `group, VarInt cookCategory, Ingredient, ItemStack, float xp, int time`; stonecutting: `group, Ingredient, ItemStack`; `ItemStack` = `VarInt count, VarInt item, patch`; smithing_transform differs on 769 (skipped there) [V 774] |
| `V26` | 775–777 | `Recipe.CommonInfo(bool notify)` first, `CraftingBookInfo(category, group)`, results are `ItemStackTemplate(item, count, patch)` [V 776/777] |

Ingredient = holder set: `VarInt n+1` + n item ids (tags are never sent: a tag the client lacks is a disconnect).
Empty grid slot = `VarInt 1` (empty optional).

`ComponentDialect` (per client protocol) decides which components exist and how they are written: `custom_name`,
`item_name`, `lore` (≤ 256 lines), `enchantment_glint_override`, `item_model` (≥ 768), `profile` (layout of 774–777
[V]; the boundary to the older layout is believed to be 1.21.9 = 773 [I] and must be decoded per protocol), `rarity`,
`max_stack_size`, `stored_enchantments` (with `show_in_tooltip` ≤ 769) and `tooltip_display` (≥ 770). Text is network NBT: a legacy-coded string tag when exact, otherwise the structured compound.

`Detail` levels 0–6 trade size for detail in this order: ingredient lore; ingredient heads and glint, result lore beyond
12 lines and the Locked cell's hint line; the compact Locked grid (one named cell in the centre, eight plain black
wool); the rest of the result lore (the pinned machine / locked lines always stay); heads on results; and only at
level 6 machine work, partly. A result whose count is above its base item's own stack size (Slimefun's potion ×4) gets
`max_stack_size` = count (else the client's `validateStrict` turns it into an empty slot); without that component the
count is clamped.

#### 4.7.2 Framing
- `PayloadFormat.FABRIC_RECIPE_SYNC`: `VarInt groups`, per serializer: `utf serializerId`, `VarInt n`, n × (`utf recipeId`
  + body). Unknown serializers make the client skip the whole payload (no disconnect); JEI accepts every `minecraft:*`
  serializer [C]. Ids must be unique (26.3 JEI builds a registry from them).
- `PayloadFormat.NEOFORGE_RECIPE_CONTENT`: `VarInt nTypes` + recipe-type ids, `VarInt nRecipes`, per recipe
  `utf recipeId, VarInt serializerId, body`. Type set = crafting, stonecutting, smelting, smoking, blasting,
  campfire_cooking, smithing (+ brewing on 777); never empty. **Any wrong number disconnects the client**, so the
  numeric tables are fixed per protocol in `NeoForgeTables` (research `loaders-jei.md` §7):
  - serializers 769–774: 0 shaped, 1 shapeless, …, 12 transmute, 14 smelting, 15 blasting, 16 smoking,
    17 campfire, 18 stonecutting, 19 smithing_transform, 20 smithing_trim;
  - 775–776: 0 shaped, 1 shapeless, 4 transmute, 14–17 cooking, 18 stonecutting, 19 smithing_transform;
  - 777: as 776, 20 brewing, 21 smithing_trim;
  - recipe types (all): 0 crafting, 1 smelting, 2 blasting, 3 smoking, 4 campfire_cooking, 5 stonecutting, 6 smithing,
    7 brewing (777 only).
- REI: `ReiPackets.emptyDisplaySync()` = `0B 03 01 00 00 00 00 00 00 00 00 00` on `roughlyenoughitems:sync_displays`
  (Architectury 12+ framing: length 11, ONLY, SET, 0 displays, version 0) [C][L].

#### 4.7.3 Ingredient dialects
- `FABRIC_COMPONENTS`: `VarInt -1, utf "fabric:components", holder set, DataComponentPatch` (patch must be non-empty)
  — always decodable on Fabric API clients [V].
- `NEOFORGE_COMPONENTS` (experimental, `named-ingredients`): `VarInt -1000, VarInt ingredientTypeId, NBT` of
  `neoforge:components` (items by name, components by name). The type id depends on registration order on the client
  (expected 1, not guaranteed with other mods) → only for protocols in `verified.yml/neoforge-named-ingredients` [I].
- `PLAIN`: holder set only. Locked recipes then show plain black wool and the result gets `recipe.locked-result-line`.

### 4.8 Targets and send rules (`target`)

```java
interface ClientTarget {                     // implemented by fabric, neoforge, book, rei
    String id();                             // "fabric-jei", "neoforge-jei", "recipe-book", "rei"
    List<Object> beforeRecipes(ClientInfo c, boolean first);   // Netty thread: NMS packets to write before
    List<Object> afterRecipes(ClientInfo c, boolean first);    // … and after ClientboundUpdateRecipesPacket
    void onBookReset(Player p, ClientInfo c);                  // main thread
    Refresh refresh(Player p, ClientInfo c, LockView locks, boolean force);  // main thread
    Msg skipReason(ClientInfo c);            // null = applies (settings, brand, protocol ∈ verified ∩ configured,
                                             // permission); else why not (shown by /slimefuntojei player)
    Msg status();                            // target-wide detail for /slimefuntojei status (on: what, off: why)
    Msg playerStatus(ClientInfo c);          // what THIS client holds, for /slimefuntojei player (default: status())
}
```

`Msg` (`config.Msg`) is a language key with named arguments, rendered in the reader's language (`Lang.render`); the
status and player texts are `detail.*` / `reason.*` keys of the language files, technical values (protocols, config
keys, errors, brands) are inserted as they are. Per player: the JEI payload targets show the player's protocol, bytes
sent, detail level, markers and machine-work count, plus a note when the client registered no `jei:*` channel at all;
REI shows whether the display sync goes to this client (and how often it was written) and the vanilla and search
copies it holds now; the recipe book the entries it holds and how many are locked. Protocol lists and build totals
stay in `status`.

#### 4.8.1 Login sequence (server 1.21.2+)

```
config  …  [NeoForge brand, config-phase-register] minecraft:register(all Bukkit incoming channels)  ← before FinishConfiguration [C][L]
play    ClientboundLoginPacket
        minecraft:register                         (Paper: our jei:* channels)
  ►     roughlyenoughitems:sync_displays (empty)   [Fabric/NeoForge brand, protocol ≥ 768, rei.disable-local-fallback]
  ►     fabric:recipe_sync                         [fabric-jei applies]
  ►     neoforge:recipe_content  #1                [neoforge-jei applies]
        ClientboundUpdateRecipesPacket             (NeoForge client fires an EMPTY recipe event here)
  ►     neoforge:recipe_content  #2                [neoforge-jei applies]
        ClientboundRecipeBookAddPacket(replace)    (vanilla initial book) → "book reset"
  ►     (main thread, once the Slimefun profile is known) RecipeBookAdd(replace=false) chunks   [recipe-book applies]
  ►     hint chat line                             [NeoForge brand + JEI channels, hints.neoforge-sync-warning]
```

Why each piece (all [C], to be confirmed [L]):
- Fabric JEI start models F-A (starts on the payload), F-B1/F-B2 (start on the next UpdateRecipes; F-B2 only counts a
  sync received since the previous UpdateRecipes): "payload immediately before every UpdateRecipes" satisfies all.
- NeoForge JEI models N-0/N-1/N-2a/N-2b: #1 starts JEI with our data, the empty event wipes or keeps it depending on the
  model, #2 restores it. The configuration-phase register makes new builds believe JEI is on the server before
  `LoggingIn`, saving one warning; one warning stays (§3.5 #7).
- REI's local fallback (18.0.815, 21.11.816, 26.x) would wipe recipe-book entries a few seconds after join; any
  `sync_displays` received before the fallback finishes switches it off. Harmless to clients without REI (discarded
  payload; NeoForge logs one WARN) [L].

#### 4.8.2 Later vanilla recipe updates
On every later `ClientboundUpdateRecipesPacket` the tap writes the *current* before/after packets again. If the update was
not our own resend (e.g. `/minecraft:reload`), the sync service schedules a rebuild (100 ticks). The vanilla book that
follows triggers the book reset as at login.

#### 4.8.3 Refresh (research, permission, rebuild; per player, `refresh-cooldown-seconds`)
Triggers: the 2 s poll (research signature, generation, permission bucket), research hints, book resets, respawn
(Paper retires entity tasks of a dead player: a task queued while the player is dead is never run, so the poll skips
dead players, clears the queued flag when a task is retired and re-queues a flag older than 10 s), and the client's
`jei:*` channel registration (`PlayerRegisterChannelEvent`, 5 ticks later on the player's thread). Order within one
refresh: fabric-jei first; if it resent the recipe update, the REI follow-up (below) runs and every target is told
about the book reset at once; then the other targets, which therefore re-add their entries in the same refresh.
- **fabric-jei**: swap the current payload; if the client announced `jei:` channels, resend the last UpdateRecipes
  (F-A restarts on the payload, F-B on the update). If the client also announced REI channels, follow with the vanilla
  initial recipe book (`ServerRecipeBook.sendInitialRecipeBook`), because every UpdateRecipes makes REI drop all
  book-derived displays [C]; the tap does not report that self-sent reset a second time. **Before the channels arrive**
  (Fabric registers them only after it handled the login packet, so the first refresh after the profile loads can come
  first) the new view is kept as `PENDING`: it rides on the next recipe update, the poll retries for 30 s, and the
  channel registration retries at once, without waiting for the cooldown. What the client last *received* is tracked
  separately from what the next update carries, so a pending view is never mistaken for a delivered one.
- **neoforge-jei**: send recipe_content, then resend `ClientboundUpdateTagsPacket` (current server tags) — N-1 restarts
  on tags + recipes, N-2 on the payload. Never on 769; on 770 only with `refresh-protocol-770` [C]. Sent unless the
  client announced its own play channels and none is JEI's (channels other plugins announce for the client, such as
  ViaVersion's `vv:*`, do not count); a client that registers in play is refreshed again on the registration.
- **recipe-book**: for changed entries `RecipeBookRemove(ids)` then `RecipeBookAdd(entries)` (REI does not de-duplicate
  by id, so re-adding without removing duplicates the entry) [C]. After a rebuild the entries are compared by content
  (the recipe model and placeholders of each index): an unchanged rebuild sends nothing, otherwise only the changed
  indices and the ones the new build no longer has.

#### 4.8.4 Recipe book entries (`target.book`)
- Entries: every non-`SERVER` recipe of the set (Slimefun, machine, not craftable), shown as
  `ShapedCraftingRecipeDisplay` 3×3 (or shapeless) with `ItemStackSlotDisplay` full stacks, station = crafting table,
  no crafting requirements (so the client never shows them as craftable), category `CRAFTING_MISC`, entry flags 0
  (no toast, no highlight).
- Ids: `1_000_000 + index` of the prepared list (the server's own display ids are 0 … n); stable within a generation.
- Per player: the variant (open/locked) as last sent per id; a click (`ServerboundPlaceRecipePacket` with our id) is
  answered with `ClientboundPlaceGhostRecipePacket` (at most one per 100 ms per connection: the tap runs before Paper's
  packet limiter) and never reaches the server. Clients < 768: ViaBackwards 5.12.3 maps the legacy string id back to
  the display id (`Integer.parseInt` after stripping the namespace), but **cancels every `PLACE_GHOST_RECIPE`** for those
  clients (a 1.21.2 recipe display has no legacy recipe id) [C, javap of `BlockItemPacketRewriter1_21_2`; seen live
  on a 1.20.4 client]. The click is swallowed and not answered.
- Reload / disable: the stopping service removes every entry it added from the players who stay online (the next
  service starts with empty per-connection state and adds everything again); not done while the server shuts down.
- Multi-choice slots: `SlotDisplay.Composite` of stacks for native clients; first choice only for clients < 768
  (ViaBackwards keeps only the first element anyway).
- `vanilla-copies`: display-only copies of server recipes the player has not discovered (`Player#hasDiscoveredRecipe`),
  for legacy clients (< 768) and/or REI clients. Removed on `PlayerRecipeDiscoverEvent`; a 30 s poll catches
  un-discovery. Like the book entries, re-sent after a rebuild only where their content changed, and removed on
  reload / disable.
- `rei.search-copies`: for REI clients, a copy of each recipe whose result is the marker book (REI's R on a searched
  book), when markers are live.
- Chunking: `chunk-size` entries per packet; clients < 768 get `legacy-chunk-size`, because ViaBackwards turns every
  add packet into a full legacy recipe list = one JEI/REI reload on that client.
- Not sent to Bedrock players (`skip-bedrock`): Geyser builds Bedrock recipes from the book and would show entries that
  cannot be crafted [I].

#### 4.8.5 REI (`target.rei`)
No REI channel is ever registered (registering REI's cheat channels makes REI ignore the recipe book; `move_items_new`
would switch "+" to REI's own NBT protocol) [C]. The REI target contributes the empty display sync, REI detection and the
search copies; everything else REI sees comes from the book target.

### 4.9 Netty hook (`net`)

- Installed through Paper's `ChannelInitializeListenerHolder.addListener(Key, proxy)` (a `java.lang.reflect.Proxy` of
  `ChannelInitializeListener`), plus the channels of players already online. Handler name `slimefuntojei`, added before
  `packet_handler` (falls back to last).
- `ConnectionTap extends ChannelDuplexHandler`, not sharable. Outbound: `FinishConfiguration` (config register),
  `ClientboundUpdateRecipesPacket` (before/after packets, first-time identification), `ClientboundRecipeBookAddPacket`
  with `replace()` (book reset). Inbound: `ServerboundPlaceRecipePacket` with an id ≥ 1 000 000.
- Payload packets: `new ClientboundCustomPayloadPacket(new DiscardedPayload(id, data))`; the `DiscardedPayload`
  constructor is chosen by parameter type: `byte[]` (seen 1.21.4+) or `ByteBuf` (1.20.6/1.21.1). With a `ByteBuf` a
  **fresh** buffer is built per write, because the server codec consumes it.
- Own resends are counted so they are not mistaken for external recipe updates.
- `uninstall()` removes the listener and every handler on plugin disable.
- Other plugins that inject JEI payloads (any second sender of `fabric:recipe_sync`) conflict; the README says so.

### 4.10 Search index data pack (`search`)

JEI and REI list one enchanted book per enchantment of the server-synced registry and search tooltips by default, so:

- `SearchIndexPack` (pure) writes `<main world>/datapacks/slimefuntojei_index/`: `pack.mcmeta` for the detected pack
  format (only formats in `verified.yml/datapack-formats`), and one enchantment per Slimefun item that is a result or an
  ingredient of an emitted recipe: `data/slimefuntojei/enchantment/zz_sf2jei/sf/<id>.json` with description = item name,
  `supported_items` = empty list (no tag), weight 1, max level 1, no slots, no effects, in no enchantment tag (so never
  from enchanting tables, loot, trades or anvils). The `zz_` path prefix sorts markers after every vanilla enchantment,
  so vanilla network ids do not move.
- Written atomically and only when the content changed; loaded at the **next server start**; admins with
  `slimefuntojei.notify` are told. Removing the plugin leaves the pack in place (harmless); the README explains removal.
- `SearchIndexService` reads the live registry: markers present now → network ids (`IdTable.withEnchantments`).
- In payloads, a recipe whose result has a live marker is encoded with the marker book as result (item model, rarity,
  glint, name and lore of the real item; the stored-enchantment line hidden); with `real-results` the real-result
  recipe stays too. Fabric ingredients offer the real item and the book in the same `fabric:components` ingredient.
- Guards: per-protocol Via enchantment-order check (§4.6.2); `guard-talisman` turns the Magician Talisman settings for
  marker enchantments off in memory (Slimefun's `ItemSetting.update`, `Items.yml` untouched). Other plugins that roll
  random enchantments from the whole registry could pick markers; the README names that risk.
- REI folds matching books into its built-in "Enchanted Book" group; players expand it before pressing R [C][L].

### 4.11 Recipe transfer ("+") per loader (`transfer`)

JEI enables "+" when it believes the server has JEI, decided from the channels the server announced in
`minecraft:register` (Bukkit announces every registered *incoming* channel) [C]. Families:

| Family | Clients | Detection channel(s) | Framing |
|---|---|---|---|
| T1 ordinal | JEI 15.x Fabric (1.20.1), JEI 17.x Forge (1.20.4) [C]; 16.x (1.20.2) assumed [I] | `jei:channel` (+ `jei:recipe_transfer_result_channel`) | first byte = ordinal: 0 transfer, 1 delete, 2 give, 3 set hotbar, 4 cheat request, 5 counted (15.x), 6/7 with result on the result channel; clientbound 0 cheat permission `bool`, 1 transfer result `VarInt id, bool` |
| T2 NeoForge 20.4 | JEI 17.x NeoForge (1.20.4) [I] | `jei_to_server:{recipe_transfer, delete_item, give_item, set_hotbar_item, cheat_permission_request}` | one id per packet, no ordinal; clientbound `jei_to_client:cheat_permission` |
| T3 separate ids | JEI 18.x+ (1.20.6) → 31.x (26.3), all loaders | `jei:delete_player_item` | `jei:recipe_transfer`, `…_counted`, `…_with_result`, `…_counted_with_result` (19.76+); clientbound `jei:cheat_permission (bool, list<string>)`, `jei:recipe_transfer_result (VarInt id, bool)` |
| T3-Forge | JEI 19.x Forge 1.21.1 | **all 10** ids registered (8 serverbound + the 2 clientbound, registered as incoming too) | as T3; the client then always uses `*_with_result`, so every transfer is answered |
| none | Forge 47 / NeoForge 47.1 (1.20.1) | FML handshake only | impossible |

Body (all families): `VarInt n`, n × (`VarInt sourceSlot`, `VarInt targetSlot`[, `VarInt count`]), `list<VarInt>
craftingSlots`, `list<VarInt> inventorySlots`, `bool maxTransfer`, `bool requireCompleteSets`[, `VarInt transferId`].
Slot numbers use JEI's menu layout, identical in every version: player 2×2 = grid 1–4 / inventory 9–44; crafting table =
grid 1–9 / inventory 10–45 [C].

Handling (ported from the predecessor, made generic):
1. Strict decode: size ≤ 4096 bytes, ≤ 64 operations, ≤ 64 slots, counts 1–99, booleans 0/1, no trailing bytes.
2. Only the vanilla crafting table and the player's own 2×2 grid, owned by the player, with JEI's exact layout; the
   player alive, not a spectator; `slimefuntojei.transfer`; per-player cooldown.
3. `RecipeTransferEvent` (cancellable) lets other plugins veto (tutorials, locked inventories, …).
4. The pure planner reproduces JEI's server algorithm on **copies**, never drops items (if anything would not fit, the
   plan fails), skips `pinned-items`, and proves conservation (same total of every item before and after).
5. The applier writes only the planned slots; on any exception it restores the originals; then `updateInventory()`.
6. With-result packets are always answered (`success` = the plan was applied).
7. Cheat packets (delete, give, set hotbar, cheat request): never acted upon; answered with "no cheat permission" and an
   inventory resync. Also for operators.

REI never uses these packets: with no REI channel registered, REI's "+" uses vanilla `ServerboundPlaceRecipePacket`
(real recipes: Paper's own conserving auto-fill; our display ids: ghost recipe) [C].

### 4.12 Threading and Folia

- Slimefun, Bukkit recipes and NMS stack building: global region thread (= main thread on Paper).
- Per-player work (lock snapshot, refresh, transfer apply): the player's entity scheduler.
- Encoding, assembly, pack writing: async scheduler. Netty handlers run on the event loop and only read immutable data;
  they never call the Bukkit API (`slimefuntojei.sync` at login comes from the player's previous session, unknown =
  allowed; the join event and every refresh set the real value on the player's thread).
- Lifecycle: `SyncService.stop()` marks the instance stopped; an encoding still running after a reload / disable is
  dropped (its `activate` step never runs, a queued rebuild never starts, the REI target never re-registers its
  listener), so a stale service cannot rewrite the search pack with old settings.
- Only Paper's region/global/async/entity schedulers are used (they exist on plain Paper ≥ 1.20.6), never the legacy
  `BukkitScheduler`, so the plugin is Folia-safe by construction. `folia-supported: true` waits for a smoke test.

### 4.13 Failure handling and logging

- Startup prints one summary per feature: `enabled (detail)` or `disabled: <probe reason>`.
- Every build logs per (target, protocol): id source (native / Via path), recipe count by serializer, detail level,
  bytes for a new player and worst case, skipped recipes (first five reasons).
- Warnings are de-duplicated by key; `debug: true` logs per-player decisions.

---

## 5. Configuration (`config.yml`)

Defaults are the shipped `src/main/resources/config.yml`. `Settings.load` clamps every number and logs unknown keys.

| Key | Default | Meaning |
|---|---|---|
| `config-version` | 1 | for future migrations |
| `language.default` | `auto` | `auto` = Slimefun default language (`zh-*` → `zh_cn`, else `en_us`), or a file name in `lang/` |
| `language.per-player-messages` | true | command messages in the sender's locale when a file exists |
| `sources.server-recipes.vanilla` / `.plugin-recipes` | true / true | include server recipes (needed for JEI 1.21.2+) |
| `sources.server-recipes.exclude-namespaces` | [] | recipe namespaces never sent |
| `sources.slimefun.enabled` / `.item-recipes` / `.machine-recipes` | true | Slimefun parts |
| `sources.slimefun.merge-machine-recipes` | true | identical work of several machines → one recipe (§4.3.2 step 6) |
| `sources.slimefun.grid-recipe-types` | 5 core grid types | shaped 3×3 types |
| `sources.slimefun.unsupported-entries` | true | *Not craftable* entries |
| `sources.slimefun.display-only-input-machines` | [] | machine pairs shown as *Not craftable* |
| `sources.slimefun.exclude-items` / `.exclude-addons` | [] | ids (wildcard `*`) / addon plugin names |
| `sources.slimefun.lock-unresearched` | true | *Locked* grids |
| `sources.slimefun.respect-locked-item-groups` | false | also lock locked item groups |
| `sources.slimefun.build-delay-ticks` | 40 | after registry finalisation |
| `sources.slimefun.registry-check-seconds` | 30 | late-addon detection, 0 = off |
| `sources.slimefun.per-player-language` | false | SF5 per-language payloads |
| `targets.fabric-jei.enabled` / `.brands` / `.protocols` | true / [fabric] / `default` | `default` = verified list; a list is intersected with it |
| `targets.neoforge-jei.enabled` / `.brands` / `.protocols` | true / [neoforge] / `default` | |
| `targets.neoforge-jei.config-phase-register` | true | §4.8.1 |
| `targets.neoforge-jei.refresh-protocol-770` | false | §3.5 #6 |
| `targets.neoforge-jei.named-ingredients` | false | experimental §4.7.3 |
| `targets.recipe-book.enabled` / `.vanilla-clients` | true / true | |
| `targets.recipe-book.vanilla-copies` | `auto` | `off`, `legacy`, `auto` (legacy + REI clients), `all` |
| `targets.recipe-book.chunk-size` / `.legacy-chunk-size` | 256 / 2048 | entries per packet |
| `targets.recipe-book.skip-bedrock` | true | |
| `targets.rei.disable-local-fallback` / `.search-copies` | true / true | §4.8.5 |
| `targets.allow-unverified-protocols` | false | unsafe override of the verified list |
| `payload.max-bytes` | 1 000 000 | capped at 1 040 000 |
| `payload.refresh-cooldown-seconds` | 5 | min 2 |
| `network.proxy-without-backend-via` | `block` | `block` / `allow` (§4.6.3) |
| `network.max-via-steps` | 8 | |
| `search-index.enabled` / `.real-results` / `.guard-talisman` | true / true / true | §4.10 |
| `transfer.enabled` / `.cooldown-ms` / `.pinned-items` | true / 150 / [] | §4.11 |
| `hints.neoforge-sync-warning` | true | §3.5 #7 |
| `debug` | false | verbose decisions |

Not configurable on purpose: the verified list (shipped in the jar), the display id base, marker namespace, the
transfer decode limits, the "never give items" rule.

## 6. Language files

- Shipped: `lang/zh_cn.yml` (Simplified Chinese) and `lang/en_us.yml` (English), copied to
  `plugins/SlimeFunToJEI/lang/` on first start and never overwritten; missing keys fall back to the jar's file of the
  same language, then to `en_us`. Admins add languages by adding files.
- Format: MiniMessage; placeholders are MiniMessage tags (`<machine>`, `<type>`, `<count>`, `<player>`, …) inserted
  unparsed (names cannot inject tags). A unit test keeps the key sets of both files identical.
- `recipe.*` keys become item text inside payloads and recipe-book entries (one language per payload: §4.3.3);
  `command.*`, `status.*`, `player.*` are chat messages (per sender locale), and so are their details `detail.*`,
  `reason.*`, `refresh.*`, `build-reason.*` (§4.8); `hint.*`, `notify.*` go to players/admins.
- Console logs are English only (stable for bug reports). `/slimefuntojei status` repeats the build's console lines
  under *Last build* as they are (English), with a header saying so.

## 7. Commands and permissions

`/slimefuntojei` (aliases `/sf2jei`, `/sfjei`), tab completion for sub-commands, players, targets and protocols.

| Sub-command | Permission | Does |
|---|---|---|
| (none) / `help` | `slimefuntojei.command` | help lines |
| `status` | `slimefuntojei.command.status` | server/Slimefun/Via detection, each feature on/off with reason (protocol lists sorted), last build per (target, protocol), search index, online players with loader/protocol/targets |
| `player <name>` | `slimefuntojei.command.player` | brand, loader, protocol, announced channels, per target what this client holds or why it gets nothing (`ClientTarget.playerStatus`, §4.8: never the target-wide totals), research signature |
| `reload` | `slimefuntojei.command.reload` | reload config + language files, restart services, rebuild |
| `rebuild` | `slimefuntojei.command.reload` | rebuild recipe data now |
| `refresh <player\|*>` | `slimefuntojei.command.refresh` | force a refresh (ignores "unchanged", keeps the cooldown floor of 1 s) |
| `dump <target> <protocol\|player>` | `slimefuntojei.command.dump` | write the exact payload bytes + a JSON sidecar (target, client/server protocol, Via path, detail, counts, sha256; for the JEI payloads `machineWork` as recipes kept/total, `machineWorkCut`, `machineWorkMarkerCopies`, `machineWorkMarkerCopiesCut`, `machineWorkUnencodable`) to `plugins/SlimeFunToJEI/dumps/` for the offline decoder |

Other permissions: `slimefuntojei.admin` (op; all of the above + `notify`), `slimefuntojei.notify` (op; admin notices),
`slimefuntojei.sync` (default true; receive payloads/book entries — evaluated at login on the Netty thread as a read, and
again in polls), `slimefuntojei.transfer` (default true).

## 8. Safety rules (non-negotiable)

1. **Never create, give, delete or duplicate items.** No recipe is ever registered on the server; display-only entries
   exist only in packets; clicks on them return a ghost recipe. Cheat packets are refused for everyone.
2. **Transfer conserves items**: plan on copies, prove equal totals, write all-or-nothing with rollback, only inside the
   player's own crafting grid and inventory, only in the two vanilla crafting menus, strict decoding, cooldown,
   cancellable event.
3. **Bytes only where verified**: payloads only for (target, protocol) in the shipped verified list; ≤ `max-bytes`;
   tags always expanded; unknown items dropped, never guessed; recipe ids unique; Via guards (§4.6.2).
4. **Never break the connection pipeline**: handlers never throw; one failure disables that feature, not the plugin.
5. **No persistent changes outside our folders**: config/lang/dumps in the plugin folder; the only world file is our
   own data pack folder (written atomically, only for verified formats, never touching other packs); Slimefun state is
   only changed in memory (talisman guard, optional).
6. **No player data storage**, no network calls, no telemetry.
7. **Slimefun stacks are never mutated**; Slimefun is called only on its thread.
8. **Docs warn**: do not run `/minecraft:reload` on Paper (drops plugin recipes); install Via on the backend; do not
   combine with other plugins that send JEI recipe payloads.

## 9. Package layout

Root package `io.github.slimefuntojei` (rename before the first release if the repository lives under a personal
account, e.g. `io.github.<owner>.slimefuntojei`; plugin name and namespace `slimefuntojei` stay).

```
io.github.slimefuntojei
├─ SlimeFunToJEI                 JavaPlugin: wiring, enable/disable/reload order
├─ api/        RecipeTransferEvent
├─ command/    AdminCommand, completion
├─ config/     Settings (records, load/clamp), Lang (MiniMessage, per-locale, placeholders())
├─ model/      Text, Seg, Display, Mark, Profile, Ingr/Items/Named, Recipe (+5 records), Origin, RecipeIds,
│              Placeholders, LockView, RecipeSet
├─ encode/     Out, NbtText, Wire, ComponentDialect, IngredientDialect, Detail, SearchOptions, RecipeBodyEncoder,
│              CompiledPayload, PayloadFormat (fabric/neoforge framers), NeoForgeTables, ReiPackets
├─ ids/        IdTable, NativeIds (server registries, pack format, datapack dir), IdTables, Verified
│  └─ via/     ViaIds (protocol path, composition, guards, enchantment order), ViaPlayers (client protocol)
├─ search/     SearchIndexPack (pure), SearchIndexService, MarkerKeys
├─ source/     RecipeCollector, ServerRecipeSource, ItemConverter, TextConv
│  └─ slimefun/ SlimefunBridge, ProfileView, SlimefunDetector, Layout, Handles, Features, ReflectiveSlimefun,
│               SfItemView, SfMachineRecipe, SlimefunRecipeSource, RecipeTypeNames
├─ platform/   Nms (class/method lookup, probes), ServerShape, Scheduler (Folia-safe), Packets (custom payload,
│              update recipes, update tags, initial book), RawPayloads, ProxyMode
├─ net/        NettyInstaller, ConnectionTap, ClientInfo, Loader, TapCallbacks
├─ target/     ClientTarget, Targets (selection), Refresh
│  ├─ fabric/  FabricJeiTarget
│  ├─ neoforge/ NeoForgeJeiTarget, ConfigRegister
│  ├─ book/    RecipeBookTarget, BookNms, BookModel, VanillaCopies, Ghosts
│  └─ rei/     ReiTarget
├─ sync/       SyncService, BuildPipeline, Generation, PlayerState, Dumps
└─ transfer/   TransferService, JeiChannels, JeiTransferCodec, TransferPlanner, InventoryApplier
```

Resources: `plugin.yml`, `config.yml`, `lang/zh_cn.yml`, `lang/en_us.yml`, `compat/verified.yml`.
Outside the jar: `tools/harness/` (offline decoder, §12.2), `docs/`.

## 10. Build

- Gradle 9.9.3 wrapper (distribution checksum pinned, `validateDistributionUrl=true`), Kotlin DSL, configuration and
  build cache on.
- `compileOnly`: `io.papermc.paper:paper-api:1.20.6-R0.1-SNAPSHOT`, `com.viaversion:viaversion-api:5.12.3`,
  `io.netty:netty-transport:4.1.97.Final`. **No Slimefun dependency** (reflection only), nothing shaded.
- Tests: JUnit 6.1.3, ASM 9.11.1 (reads reference class files without loading them).
- `-PpaperApi=<coordinate>` compiles against other APIs; `-PapiJvm=25` for the Java-25 26.x API
  (`TargetJvmVersion` attribute override; class files stay Java 21).
- `-Pversion=<x.y.z>` sets the jar version (`plugin.yml` is filtered); jar name `SlimeFunToJEI-<version>.jar`; manifest
  `paperweight-mappings-namespace: mojang` (skips Paper's plugin remapping on 1.20.5–1.21.11); `LICENSE` and `NOTICE` in
  `META-INF/`.
- `-PcompatDir=<dir>` points the static compatibility tests at reference jars (skipped when unset).
- Local: `./gradlew build`.

## 11. CI and releases

- `.github/workflows/build.yml` (push, pull request, manual): matrix JDK 21 + paper-api 1.20.6 (primary; uploads the
  jar artifact), JDK 21 + 1.21.11, JDK 25 + 26.3 (`-PapiJvm=25`); `./gradlew build` = compile + unit tests; test
  reports uploaded on failure. `gradle/actions/setup-gradle@v6` validates the wrapper jar; `cache-provider: basic`
  (MIT-licensed cache instead of the proprietary default).
- `.github/workflows/release.yml` (tag `v*`): checks the tag is `v<major>.<minor>.<patch>[-suffix]`, builds with
  `-Pversion`, writes a `.sha256`, publishes a GitHub release with both files and generated notes; tags containing `-`
  become pre-releases.
- Release procedure: run the harness (§12.2) on the release candidate, commit the updated `compat/verified.yml`, tag,
  attach the harness report to the release.
- Later: Dependabot (actions + Gradle), build provenance attestation, Modrinth/Hangar upload.

## 12. Testing strategy

### 12.1 Unit tests (CI, pure, no server)
- `model`: legacy-text parsing, `withNote`, id sanitising/uniqueness, placeholders.
- `encode`: golden bytes per wire layout and dialect for small recipes (shaped, shapeless, cooking, stonecutting,
  locked variant, named ingredient, marker result, head profile); framing for Fabric and NeoForge; NeoForge tables per
  protocol; detail-level fallback and size bounds; empty REI sync bytes.
- `ids`: Via composition and every guard with fake `MappingData`; verified-list parsing and intersection.
- `search`: pack JSON validity, file naming/ordering, change detection, atomic write in a temp dir.
- `source`: Slimefun recipe conversion through a fake `SlimefunBridge` (grid types, machines, unsupported, exclusions,
  amounts, >9 cells); lock rules; recipe-type name stripping.
- `transfer`: codec per family (round trip, malformed input, trailing bytes, limits), planner properties (conservation
  over random inventories, never drops, complete sets, max transfer, pinned items), layout validation.
- `config`/`lang`: defaults, clamping, unknown keys; both language files have identical key sets and valid MiniMessage.

### 12.2 Offline harness (`tools/harness`, local or manual CI job; never part of the jar)
Executes only official Mojang jars, loader jars (Fabric API, NeoForge) and the server/Via jars used on the test servers;
JEI and REI are only read, never run. Reference jars are downloaded into `tools/harness/refs/` (git-ignored) with their
checksums.
1. **Client decode** per (target, client protocol): our dump decoded with the client version's real codecs — Fabric:
   `fabric:recipe_sync` via Fabric API's payload codec on the client registries (26.x on the Mojang-named jars,
   1.21.11 on the obfuscated jar renamed with Mojang's `server.txt`); NeoForge: type set + `RecipeHolder.STREAM_CODEC`
   list with our numeric tables, through NeoForge's own `RecipeContentPayload` codec; payload fully consumed, every
   recipe decodes, `display()` built for crafting recipes, names/lore rendered as expected, results valid stacks, ids
   unique. Pass → add the protocol to `verified.yml`.
2. **Via mapping**: for every step, Via's `MappingData` against both versions' real registry dumps — every item/component
   we emit maps to the same name; enchantment registry order kept. Pass → `via-steps`.
3. **ViaBackwards book → legacy**: feed our recipe-book add packets through ViaBackwards' 1.21.2→1.21 rewriter and
   decode the produced 1.21 recipe list with 1.21.1 classes (names kept, ids `%06d`, no tag slots).
4. **Server side** on each Tier-1 server jar: every reflective member resolves; the packets we build (custom payload in
   play and configuration, book add/remove, ghost, update tags) are written by the server's own codecs exactly as
   intended.
5. **Search index**: the server's registry loader accepts the generated pack; markers sort after vanilla; the registry
   data packet survives Via unchanged. Pass → `datapack-formats`, `search-markers`. Live dumps with markers are decoded
   with `--pack <world>/datapacks/slimefuntojei_index`: the client enchantment registry is rebuilt from that pack in
   the order of the dump's sidecar (`"enchantments"`, the server's registry order, which equals the client's whenever
   markers are on for it), an explicit order file, or the server's own order.
6. **Slimefun signatures**: every class/method of the adapter tables resolves in each reference Slimefun jar by reading
   class files with ASM (also a unit test when `-PcompatDir` is set).

### 12.3 Live checks (isolated test servers only, one tester per server, restore afterwards)
Minimum before v1.0 (each: no disconnect, no unexpected warning, recipes visible, *Locked* → research → refreshed in
≈ 5 s, *Not craftable*, machine line, search by name, "+" moves items and conserves them, cheat refused):
- Fabric 26.3 + JEI 31.x (+ REI 26.3 in a second run), Fabric 1.21.11 + JEI 27.55, Fabric 1.21.10 + JEI 26.3.x;
- NeoForge 26.3 + JEI 31.23 (expect exactly one warning), NeoForge 1.21.11 + JEI 27.55 and an N-1 build (27.10);
- Forge 1.21.1 + JEI 19.x and Forge 1.20.1 + JEI 15.x through ViaBackwards (L path; transfer on 1.21.1 only);
- REI on Fabric 1.21.11/26.x: entries still there 10 s after join (fallback fix), no duplicates after research;
- vanilla 26.3 and 1.21.11 clients: nothing unusual, recipe book entries, ghost recipe on click;
- Slimefun lines: Gugu 2026.1, official dev build, Slimefun 5 5.3.3.x;
- server Tier 1 versions: at least 26.3 and 1.21.11.

## 13. Module contracts (shared signatures)

Each type below has exactly one owner package. Other packages compile against these signatures; changing one is a
coordinated change.

```java
// ---- model (pure) ----
public record Seg(String text, String translate, String color, byte bold, byte italic,
                  byte underlined, byte strikethrough, byte obfuscated) { public static final byte UNSET = -1; }
public record Text(List<Seg> segs) { public static Text legacy(String s); public String plain(); public boolean isEmpty(); }
public record Profile(UUID id, String textures, String signature) {}
public record Mark(String key, String model, int rarity) {}                       // key "sf:<ID>"
public record Display(String item, int count, Text name, boolean itemName, List<Text> lore, boolean glint,
                      String model, Profile profile, Mark mark, int stackLimit /* base item's max stack, 0 = unknown */) {
    public static Display plain(String item, int count); public boolean overStacked();
    public Display withNote(Text note); public Display withCount(int n); public Display withMark(Mark m);
    public Display withStackLimit(int limit); }
public final class LockKeys { public static String anyOf(Collection<String> keys); public static LockView aware(LockView base); }
public sealed interface Ingr permits Items, Named {}
public record Items(List<String> items) implements Ingr {}
public record Named(List<String> base, Display look) implements Ingr {}
public enum Origin { SERVER, SLIMEFUN, MACHINE, UNSUPPORTED }
public sealed interface Recipe permits Shaped, Shapeless, Cooking, Stonecut, Smithing {
    String id(); String serializer(); Origin origin(); default String lockKey() { return null; } Display result(); }
public record Shaped(String id, String group, int category, int width, int height, List<Ingr> cells, Display result,
                     Text note, String lockKey, Origin origin) implements Recipe {}
public record Shapeless(String id, String group, int category, List<Ingr> ingredients, Display result, Text note,
                        String lockKey, boolean optional, Origin origin) implements Recipe {}
public record Cooking(String serializer, String id, String group, int category, Ingr input, Display result,
                      float experience, int time, Origin origin) implements Recipe {}
public record Stonecut(String id, Ingr input, Display result, Origin origin) implements Recipe {}
public record Smithing(String id, Ingr template, Ingr base, Ingr addition, Display result, Origin origin) implements Recipe {}
public record Placeholders(Named locked, Text lockedResultLine, Text unsupportedName) {
    public Named unsupported(Text note); public Shaped unsupportedRecipe(String id, Display result, Text note, Origin o); }
@FunctionalInterface public interface LockView { boolean locked(String lockKey); LockView NONE = k -> false; }
public record RecipeSet(List<Recipe> recipes, Map<String, Integer> stats, List<String> problems) {}
public final class RecipeIds { public static String unique(String raw, Set<String> used); }

// ---- ids ----
public interface IdTable {
    int protocol(); String source(); Wire wire();
    int item(String key); int component(String key); int enchantment(String key);   // -1 = unknown
    IdTable withEnchantments(Map<String, Integer> markerIds); }
public final class IdTables {
    public static IdTable nativeTable(ClassLoader serverLoader) throws ReflectiveOperationException;
    public static Result forClient(int clientProtocol, IdTable nativeTable, int maxViaSteps,
                                   Set<String> verifiedSteps, boolean allowUnverified);
    public record Result(IdTable table, String reason) {}                              // table null => reason
    public static String markerOrderProblem(int serverProtocol, int clientProtocol);   // null = markers ok
    public static int serverProtocol(); }
public final class NativeIds {
    public static java.nio.file.Path datapackDir(); public static int dataPackFormat();
    public static Map<String, Integer> enchantmentIds(); }
public record Verified(Set<Integer> fabricJei, Set<Integer> neoforgeJei, Set<Integer> neoforgeNamedIngredients,
                       Set<Integer> searchMarkers, Set<Integer> datapackFormats, Set<String> viaSteps) {
    public static Verified load(); }                                                   // from compat/verified.yml

// ---- encode ----
public enum Wire { L1_21, V26; public static Wire forProtocol(int protocol); }
public record Detail(int level /* … */) { public static Detail of(int level); public static final int MAX_LEVEL = 6; }
public record SearchOptions(boolean realResults) {}
public final class CompiledPayload {
    public byte[] assemble(LockView locked); public int worstCaseSize(); public int recipes(); public int skipped();
    public List<String> problems(); public Detail detail(); public Map<String, Integer> counts();
    public int markedResults();
    // machine work, counted per recipe (a search-marker copy is not a second recipe)
    public int optionalTotal(); public int optionalKept(); public int optionalDropped();
    public int optionalMarkerCopies(); public int optionalMarkerCopiesDropped(); public int optionalUnencodable(); }
public enum PayloadFormat {
    FABRIC_RECIPE_SYNC("fabric:recipe_sync"), NEOFORGE_RECIPE_CONTENT("neoforge:recipe_content");
    public String channel(); public boolean supports(int clientProtocol);
    public CompiledPayload compile(RecipeSet set, IdTable ids, Detail d, SearchOptions s, Placeholders ph,
                                   boolean namedIngredients); }
public final class ReiPackets { public static final String SYNC_DISPLAYS = "roughlyenoughitems:sync_displays";
    public static byte[] emptyDisplaySync(); }

// ---- search ----
public final class SearchIndexService {
    public SearchIndexService(Logger log, Verified v,
            java.util.function.ToIntFunction<java.util.function.Predicate<String>> talismanGuard); // null = no guard
    public Result update(RecipeSet set);                 // main thread; pack IO may be deferred to async
    public static boolean isMarker(String enchantmentKey);
    public record Result(Map<String, Integer> liveMarkers, boolean packChanged, int entries, String summary) {} }

// ---- source / source.slimefun / config ----
public final class RecipeCollector {
    public RecipeCollector(Settings.Sources cfg, Lang lang, Optional<SlimefunBridge> sf, Logger log);
    public RecipeSet collect(); }                        // main / global region thread
public interface SlimefunBridge {
    String describe(); String layout(); int registrySize(); String defaultLanguage();
    String idOf(org.bukkit.inventory.ItemStack stack);   // null = not a Slimefun item
    Optional<ProfileView> profile(org.bukkit.entity.Player p);   // empty while loading (starts loading)
    LockView beforeProfile();
    void onResearchHint(org.bukkit.plugin.Plugin plugin, java.util.function.Consumer<UUID> hint); // may call async
    boolean onRegistryFinalized(org.bukkit.plugin.Plugin plugin, Runnable r);                  // false = event absent
    int disableTalismanEnchantments(java.util.function.Predicate<String> enchantmentKey); }
public interface ProfileView { int signature(); LockView locks(org.bukkit.entity.Player p); }
public final class SlimefunDetector { public static Optional<SlimefunBridge> detect(Logger log, Settings.Sources cfg); }
public record Settings(/* records mirroring §5 */) { public static Settings load(org.bukkit.configuration.ConfigurationSection root, Logger log); }
public final class Lang {
    public static Lang load(org.bukkit.plugin.Plugin plugin, Settings.Language cfg, java.util.function.Supplier<String> slimefunLang);
    public String code(); public void send(org.bukkit.command.CommandSender to, String key, TagResolver... args);
    public Component message(org.bukkit.command.CommandSender to, String key, TagResolver... args);
    public Text text(String key, TagResolver... args); public Placeholders placeholders(); }

// ---- platform (used by transfer) ----
public interface RawPayloads { void send(org.bukkit.entity.Player p, String channel, byte[] data); } // never throws

// ---- transfer ----
public final class TransferService {
    public TransferService(org.bukkit.plugin.Plugin plugin, Settings.Transfer cfg, RawPayloads out,
                           Optional<SlimefunBridge> sf, Logger log);
    public void start(); public void stop(); public String summary(); }
public final class RecipeTransferEvent extends org.bukkit.event.player.PlayerEvent implements org.bukkit.event.Cancellable {}
```

## 14. Roadmap and release gate

- **v1.0**: Tier-1 servers (+ Tier 2 when probes pass); Fabric JEI, NeoForge JEI, recipe book, REI fixes, L path for
  1.20–1.21.1 clients of every loader through ViaBackwards; search index; transfer families T1–T3; Slimefun v4/v5.
  Gate: unit tests green on all CI legs; harness passes for every protocol listed in `verified.yml`; live checks of §12.3.
- **v1.1**: Paper 1.20.6/1.21.1 servers: per-player injection of display-only recipes into the full
  `ClientboundUpdateRecipesPacket` (server-native format, Via translates it), unlock packets for REI 17+ clients that join
  through ViaVersion, and Fabric/NeoForge payloads for newer clients mapped upward along the Via path.
- **v1.2**: NeoForge named ingredients on by default (after harness work with the NeoForge installer output), furnace /
  smoker / blast-furnace transfer, per-player language by default, Folia declared, optional API for other plugins to
  contribute display-only recipes, Modrinth/Hangar publishing.

## 15. Open questions and risks

1. Nothing has run against a real modded client; every [C] statement above needs §12.3.
2. Can a configuration-phase `minecraft:register` be written from Netty on Paper/Purpur, and does Paper keep the client's
   configuration-phase channel list for `getListeningPluginChannels()`? (ServerSideCheck + live.)
3. NeoForge custom-ingredient type ids per version and with other mods installed (why `named-ingredients` is off).
4. NeoForge sends the payload twice per login (≈ 2× bandwidth, still ≤ 1 MiB each). Acceptable?
5. REI fallback-wipe mitigation and the collapsed "Enchanted Book" group behaviour; REI on a proxy server switch.
6. ViaBackwards book → legacy conversion is from decompiled code; size of the rebuilt list on big servers.
7. 1.21.5 NeoForge builds 21.0.0.1–21.1.0.4 (N-0) cannot be told apart from N-1; hence refresh off on 770.
8. Package name / GitHub owner for `website:` and the root package.
9. Coexistence with ProtocolLib / packetevents and other Netty injectors.
10. Geyser behaviour with display-only book entries (why they are skipped for Bedrock players).
11. Licensing: the plugin links no GPL code (reflection only); this is a design choice, not legal advice.
