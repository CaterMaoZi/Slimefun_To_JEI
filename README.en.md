# SlimeFunToJEI

[简体中文](README.md) | **English**

A Paper plugin that shows **Slimefun recipes** (and every other server recipe) in **JEI**, **REI** and the
**vanilla recipe book**. Nothing is needed on the server except this plugin: no server mod, no resource pack, and no
client mod beyond the recipe viewer the player already uses.

It works with **Slimefun 4** (official and the SlimefunGuguProject Chinese edition) and **Slimefun 5**, without
compiling against either. Without Slimefun installed, it still sends the vanilla and plugin recipes of the server to JEI.

> **Status: 1.0.0 (first public version).** The bytes sent to JEI (Fabric and NeoForge) and REI were read back
> offline with each client version's own Minecraft codecs (NeoForge's own payload codec for NeoForge; Fabric API's and
> REI's framing re-implemented from their code), and the Slimefun adapter was checked against 24 Slimefun builds. On isolated test servers (Purpur 26.2 with
> Slimefun 4 and with Slimefun 5) the plugin ran against protocol-level test clients with Fabric, NeoForge, REI, Forge
> and vanilla brands, and their payloads were decoded with the real codecs.
> Version 1.0.0 had not been tested with real modded game clients; since then, name search and recipe screens have
> been checked on a real 26.3 Fabric JEI client, see [Changes since 1.0.0](#changes-since-100). Please tell us what
> works and what does not (there is an issue template for that). The [compatibility](#compatibility) section lists
> exactly what this version does for each client.

## Contents

- [Changes since 1.0.0](#changes-since-100)
- [What it does](#what-it-does)
- [Compatibility](#compatibility)
- [Installation](#installation)
- [Configuration](#configuration)
- [Commands and permissions](#commands-and-permissions)
- [How it works](#how-it-works)
- [FAQ and troubleshooting](#faq-and-troubleshooting)
- [Building from source](#building-from-source)
- [Contributing](#contributing)
- [License](#license)

## Changes since 1.0.0

These changes were found and made while running the plugin on the MiaoMC TianGong server (LoongPur 1.21.6 with
ViaVersion). They are merged into `main` and not yet part of a release.

- **Recipe visibility API**: new `io.github.slimefuntojei.api.RecipeVisibility`. When another plugin registers an
  implementation with Bukkit's `ServicesManager`, the recipe catalogue leaves out hidden Slimefun items: server recipes
  whose result is hidden; item recipes whose item, crafting machine or any ingredient is hidden; machine work whose
  machine, any input or any output is hidden. Without a registered implementation nothing changes from 1.0.0.
- **Resource-pack models**: a Slimefun item's `custom_model_data` is now sent with the JEI and REI payloads and the
  recipe-book entries, so clients with the server resource pack see the custom model. 1.21.4+ clients get the new
  layout (the integer as the first float), older clients the integer. PDC and other item data are still never sent.
- **Split payloads for Fabric JEI on 26.3**: for protocol 777 (26.3), a Fabric JEI payload larger than
  `payload.max-bytes` is split into `fabric:split` fragments (Fabric API's format), each no larger than
  `payload.max-bytes`, sent back to back before the recipe-update packet; the whole payload may be up to 8 MiB.
  Below that size nothing is dropped or reduced for the single-packet cap. Every other protocol and loader keeps the
  single-packet cap; on servers whose recipes exceed it, Fabric JEI on 26.1.x and 26.2 still gets the reduced payload,
  so those players can use REI or move to 26.3.
- **Name search on 1.21.6 servers**: data pack format 80 is now in `compat/verified.yml`, so 1.21.6 servers also write
  the search pack. Checked with Mojang 1.21.6's own registry loader (renamed with the official mappings): the pack is
  picked up as a compatible world pack, all 5 test markers (including escaped and Unicode names) load, none applies
  to any item, and they sort after the 42 vanilla enchantments. As on other versions, the pack loads on the next restart.
- **Verification**: new unit tests `FabricSplitTest` (reassembly, no splitting on unverified versions, size limit)
  and a `custom_model_data` case in `PayloadEncoderTest`; `tools/harness/client/FabricSplitCheck.java` reassembles the
  plugin's fragments with Fabric API 0.165.0's own `FabricSplitPacketPayload.CODEC` and `FabricPacketMerger`;
  `tools/harness/search/run-1.21.6.sh` checks the format-80 search pack (see
  [`tools/harness/README.md`](tools/harness/README.md)). On 2026-12-04, name search and recipe screens were also
  checked with a real 26.3 Fabric client (JEI 31.18.0.117, Fabric API 0.165.0+26.3, Mezz Config 0.7.1) on a server
  running LoongPur 1.21.6 with ViaVersion 5.12.3.

## What it does

Since Minecraft 1.21.2 the server no longer sends its full recipe list to clients. JEI now expects the server's
recipes in a loader-specific packet, and Paper sends none. On a plain Paper server JEI therefore warns that the server
does not provide recipes, and every recipe the server adds is missing. Slimefun recipes are not vanilla recipes at
all, so no recipe viewer ever showed them. SlimeFunToJEI builds those packets itself, per player and per client
version.

### Slimefun recipes in JEI

- **Item recipes**: every enabled, visible Slimefun item with a recipe. Recipes of the grid machines (Enhanced
  Crafting Table, Magic Workbench, Armor Forge, Ancient Altar, multiblock structures) keep their 3×3 layout. Recipes
  of other machines are shown as shapeless crafting recipes.
- **Machine work**: the input → output pairs of Slimefun machines (electric machines such as the Electric Ore
  Grinder, multiblocks such as the Ore Crusher, and other machines that list their recipes in the Slimefun Guide).
  Identical work of several machines (Electric Furnace, Electric Furnace II and III, ...) is listed once and names
  every machine; it stays locked until the player has researched any of them. Extra outputs are listed on an *Also
  produces* / *同时产出* line; vanilla items there appear in each player's own client language.
- **Machine name on the first line**: the first line under the result's name says where the recipe is made, for
  example *Crafted in the Enhanced Crafting Table* / *需在增强型工作台中制作*. JEI and REI put every recipe into their
  built-in vanilla categories (such as Crafting) and only a client mod could add a separate "Enhanced Crafting Table"
  tab, so this line tells the player which machine to use.
- **Locked (未解锁)**: a recipe the player has not researched yet (or has no permission for) shows nine black wool
  named *Locked* / *未解锁* instead of its ingredients. The result is still shown, so players can look up what
  exists. After the player unlocks the research, the real recipe appears within a few seconds, without relogging.
- **Not craftable (不支持合成)**: an item that no machine can make (mob drops, GEO resources, ...) shows nine
  barriers named *Not craftable* / *不支持合成* and a line telling how it is obtained. Recipes larger than 3×3 (some
  addon workbenches) are shown the same way, with an explanation. An item whose own recipe type has no machine but
  that some machine produces gets that machine recipe instead.
- **All server recipes**: vanilla recipes (including shulker box and bundle dyeing and map cloning, which is shown
  once per number of maps like in the vanilla recipe book) and recipes registered by other plugins are sent too (each
  source can be switched off). Recipes without fixed ingredients are
  not sent, see the [FAQ](#some-vanilla-recipes-are-missing-from-jei).

All texts come from language files, including the details of `/slimefuntojei status` and `player`; only the build log
lines under *Last build* (copied from the console) and technical values such as protocol numbers, config keys and error
messages stay as they are. English and Simplified Chinese are included, and other languages can be added.

### Search Slimefun items by name

JEI and REI can only list items the client knows. A Slimefun item is a vanilla item with a custom name, so it never
gets its own entry in the item list and typing its name finds nothing. Its recipes are still in JEI, but they are
filed under the base item: a Slimefun item made from an iron ingot shows up among the iron ingot recipes.

SlimeFunToJEI fixes this with a small data pack it writes into the main world: **one hidden marker enchantment per
Slimefun item, named after the item**. JEI and REI list one enchanted book per enchantment and search tooltip text
by default, so:

1. Type the item's name in the JEI search box, for example `Enhanced Crafting Table` or `增强型工作台`. An enchanted
   book with that name shows up.
2. Hover over it and press **R** (or left-click) to see how the item is made, or **U** (or right-click) to see the
   recipes that use it.
3. In the recipe view the result looks like the real item (model, name, lore). The same recipe is also listed with
   the real item as its result.

Notes:

- Minecraft loads enchantments only when the server starts. The plugin writes the pack when it first starts (and
  again whenever the indexed Slimefun items change), so **search works after the next restart**. Admins with
  `slimefuntojei.notify` are told when a restart is needed.
- The marker enchantments cannot be obtained in survival or applied to items: they fit no item (so no anvil applies
  them), belong to no enchantment tag (so enchanting tables, loot and villager trades never pick them) and have no
  effect. The creative inventory and `/give` can still hand out a marker book; it does nothing.
- Only items that appear in at least one recipe are indexed.
- Search needs a server running 1.21.6, 26.1.2, 26.2 or 26.3 (1.21.6 since 1.0.0). It works for JEI on Fabric and NeoForge 26.1.x–26.3 (the marker
  books are part of the JEI payload), for REI on 1.21.2 and newer, and for JEI and REI on 1.21–1.21.1 behind
  ViaBackwards (recipe-book copies whose result is the marker book).
- JEI on 1.21.4–1.21.11 also lists the books and finds them by name, because those clients receive every
  enchantment of the server, but no recipe is behind them yet: markers are only verified inside 26.x payloads.

### Vanilla recipe book

Slimefun recipes, machine work and *Not craftable* entries are also added to the crafting table's recipe book, as
**display-only** entries: they are never shown as craftable, and clicking one only shows a ghost recipe in the grid
(on 1.21.2+ clients; see the [FAQ](#clicking-a-slimefun-entry-in-the-recipe-book-does-nothing-on-an-old-client) for
older ones). No recipe is registered on the server. These entries are also where REI (1.21.2+) and JEI or REI on
1.20–1.21.1 clients get Slimefun recipes from (see [compatibility](#compatibility)).

REI players and clients older than 1.21.2 also get display-only copies of the vanilla recipes they have not unlocked
yet (`targets.recipe-book.vanilla-copies`), so those viewers list every recipe, as they did before 1.21.2.

### JEI's "+" button (recipe transfer)

JEI only enables its "+" button when it thinks the server has JEI. SlimeFunToJEI answers JEI's transfer packets
itself, so "+" (and shift + "+") moves the ingredients from the player's inventory into the crafting grid of a
crafting table or of the player's 2×2 inventory grid.

- Items are only moved, never created or deleted. Each transfer is planned on copies, checked to keep every item
  count the same, and rolled back completely if anything goes wrong.
- JEI's cheat mode (give items, delete items) is refused, for operators too.
- The vanilla grid only crafts vanilla and plugin recipes. For a Slimefun recipe "+" can still lay out the
  ingredients, but the item has to be crafted in the machine named on the first line.
- Other plugins can cancel a transfer through `RecipeTransferEvent` (see [for developers](#for-developers)).

## Compatibility

### Slimefun

| Slimefun line | Builds | Status |
|---|---|---|
| Slimefun 4, official | RC-27 (2021) to the current Dev builds | supported |
| Slimefun 4, SlimefunGuguProject (Chinese edition) | 2021.10 to 2026.1 | supported |
| Slimefun 5 | 5.0.1 to 5.3.3.x | supported, including the server-side item names of 5.3.x (machine names on 5.3.0.x come from Slimefun's renderer) |
| Slimefun 4 before RC-27 / Gugu before 2021.10 | | best effort (those builds only run on Minecraft 1.17 and older, which this plugin does not support) |
| Forks | | found by the plugin name `Slimefun`, or by a known Slimefun main class if the fork renamed the plugin; the class layout is then picked from the package names. Usually work |
| No Slimefun | | works as a plain "server recipes to JEI" plugin |

The plugin reaches Slimefun only through reflection. A unit test reads the class files of 24 Slimefun builds (RC-26
to Dev 1160, Gugu 2021 to 2026.1, Slimefun 5 5.0.1 to 5.3.3.7) and checks that every class and method the adapter
needs exists in each of them, with the exact parameter types for the methods it looks up by signature (registry,
permission, item-data and localization services included). That is a static check, not an in-game test. Slimefun 4
and Slimefun 5 both ran on the test servers.

### Server

| Server | This version |
|---|---|
| **Paper and forks (Purpur, Leaf, ...) 26.1.x, 26.2, 26.3** | Main target: everything this version does (run on Purpur 26.2 test servers). The search index needs 26.1.2 or newer. |
| Paper and forks 1.21.11 | JEI payloads (Fabric and NeoForge, for the client versions of the [client table](#clients)), recipe book, REI, 1.20–1.21.1 clients, "+" transfer. No search index (its data-pack format is not verified). Not run on a 1.21.11 server yet. |
| **Paper and forks 1.21.6** | Since 1.0.0: the format-80 search pack was checked with the 1.21.6 server's registry loader and loads on the next restart; 26.x clients joining through ViaVersion get the verified recipe encoding. Name search and recipe screens were checked with 26.3 Fabric JEI on LoongPur 1.21.6. |
| Paper and forks 1.21.3–1.21.5, 1.21.7–1.21.10 | Should work like 1.21.11 (every feature is probed at startup). Untested. |
| Paper 1.20.6–1.21.1 | Loads, but stays inactive with one log line. These servers still send full recipe lists; support is planned for 1.1. |
| Spigot, CraftBukkit, Paper 1.20.4 and older, hybrid servers (Arclight, Mohist, ...) | Not supported. |
| Folia | Not declared yet. The code only uses Folia-safe schedulers; support is declared after testing. |

Java 21 or newer (Minecraft 26.x servers need Java 25 anyway).

### Clients

What a player gets, by client version and recipe viewer, when the server runs 26.x with ViaVersion and ViaBackwards:

| Client | JEI on Fabric | JEI on NeoForge | JEI on Forge | REI (Fabric, NeoForge) | Vanilla |
|---|---|---|---|---|---|
| 26.1.x, 26.2, 26.3 | **Yes**, with name search | **Yes** [1], with name search | no Forge JEI exists | **Yes** [2], with name search | **Yes** |
| 1.21.11 | **Yes** [3] | **Yes** [1] | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.9–1.21.10 | not yet [4] | **Yes** [1] | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.7–1.21.8 | impossible [5] | **Yes** [1] | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.6 | impossible [5] | no NeoForge JEI exists | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.5 | impossible [5] | **Yes**, updated at login [1] | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.4 | no Fabric JEI exists | **Yes**, updated at login [1] | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.2–1.21.3 | no JEI exists | no JEI exists | no JEI exists | **Yes** [2] | **Yes** |
| 1.20–1.21.1 (through ViaBackwards) | **Yes** [6] | **Yes** [6] | **Yes** [6] | **Yes** [6] (Forge REI up to 1.20.4) | **Yes** |

1. JEI on NeoForge gets `neoforge:recipe_content`. **Ingredient slots show the plain base items**: a Slimefun
   ingredient appears as the vanilla item it is made of (the Battery recipe shows an iron ingot, glowstone dust and a
   brick where Fabric JEI shows Zinc Ingot, Sulfate and Copper Ingot). Names, lore and the machine line are on the
   results; a locked recipe shows nine plain black wool and a "Recipe locked" line under the result name.
   Before configuration ends, NeoForge clients get a `minecraft:register` with the JEI channels of this server
   (`targets.neoforge-jei.config-phase-register`), so new JEI builds wait for these recipes. New JEI builds (1.21.11
   and newer) still print one "server does not provide recipes" line per login; the plugin tells the player once in
   chat that it can be ignored (`hints.neoforge-sync-warning`). 1.21.4 and 1.21.5 (unless
   `refresh-protocol-770: true`) get new data only at login: after a research the recipe opens at the next login.
2. REI 17+ reads the player's recipe book: our entries, the vanilla recipes the player has unlocked and copies of the
   ones not unlocked yet (`targets.recipe-book.vanilla-copies`). REI 18.0.815 (1.21.4), 21.11.816 (1.21.11) and the
   26.x builds would load the client's own recipes a few seconds after joining and drop the recipe-book entries; an
   empty REI display sync before the first recipe update turns that fallback off
   (`targets.rei.disable-local-fallback`, sent to Fabric and NeoForge clients of 1.21.2–26.3). Name search in REI uses
   recipe-book copies whose result is the marker book (`targets.rei.search-copies`).
3. Fabric JEI on 1.21.11 reads the payload through Fabric API. It uses the 1.21.x layout, was verified offline only
   (no 1.21.11 Fabric test client ran) and carries no marker books (see [search](#search-slimefun-items-by-name)).
4. The encoder writes the 1.21.10 layout, but no 1.21.10 decoder has verified it yet, so Fabric JEI on 1.21.9–1.21.10
   gets no payload in this version ([the verified list](#the-verified-list)). It would also need JEI 26.0.0.5+ and
   Fabric API 0.137.0+.
5. Fabric JEI for 1.21.5–1.21.8 (and 1.21.10 builds up to 26.0.0.4) never reads recipes from the server, and Fabric
   API has no recipe sync before 1.21.10. REI works on these versions.
6. ViaBackwards rebuilds the old full recipe list for these clients from the player's recipe-book entries, so every
   viewer on every loader sees our display-only entries and the vanilla copies. This comes from reading ViaBackwards'
   code and was seen on the test servers. In that list a slot that accepts several items shows only the first one,
   and every batch of new entries makes JEI or REI reload on that client.

A client version older than the server lacks the items added after it (a 1.21.x client has no 26.x items). Recipes
that use such items are left out of that version's JEI payload; for machine work the console says so at
INFO ("... machine-work recipes use items or data this client version does not have ..."). That is not a size problem,
and a larger `payload.max-bytes` does not change it.

JEI's "+" button:

| JEI build | "+" |
|---|---|
| JEI 18.x and newer (Minecraft 1.20.6+) on Fabric and NeoForge | **Yes** (wherever JEI has recipes, see above) |
| JEI 19.x on Forge 1.21.1 | **Yes** (all ten JEI channel ids are announced, as Forge 52 requires) |
| JEI 15.x (Fabric 1.20.1), 16.x–17.x (Forge 1.20.2–1.20.4), 17.x (NeoForge 1.20.4) | **Yes** (their older channel formats; Forge 1.20.4 was run on a test server) |
| Forge or NeoForge on 1.20.1 | impossible: JEI there only trusts Forge's login handshake, which a Bukkit server cannot perform |

Things no server plugin can do:

- Add new entries to the JEI or REI item list, or add custom recipe categories such as an "Enhanced Crafting Table"
  tab. Both need a client mod. This plugin uses the marker books for search and the first tooltip line for the machine.
- Make Slimefun items searchable on clients older than 1.21 (no data-driven enchantments there).
- Let JEI's cheat mode give or delete items: this plugin refuses it on purpose.

### ViaVersion, ViaBackwards and proxies

- Install **ViaVersion** (and **ViaBackwards** for older clients) **on the backend server itself**. Via does not
  translate the contents of JEI packets, so the plugin converts item and component ids to each client's numbering
  itself, using Via's mapping data. Mapping checks were run with ViaVersion and ViaBackwards 5.12.3.
- JEI payloads only cross the Via steps that were verified: in this version every step between 1.21.4 and 26.3, in
  both directions. A 26.x server therefore serves JEI on every client version of the [client table](#clients).
- Without Via only clients of the server's own version can join, and everything works for them.
- **BungeeCord / Velocity**: fine when Via is installed on the backend. If Via runs only on the proxy, the backend
  cannot know the real client version, so JEI payloads are switched off (a wrong id would disconnect the player). The
  recipe book keeps working. See `network.proxy-without-backend-via`.

### Other plugins

- **Do not combine it with other plugins that send JEI recipe packets** (`fabric:recipe_sync`,
  `neoforge:recipe_content`, for example other "JEI bridge" plugins, or the JEI module of a server's own core
  plugin). The client would get two conflicting lists. Turn the other plugin's JEI sync, recipe book and "+" handling
  off first.
- Geyser / Floodgate: Bedrock players get nothing (Bedrock has no JEI, and recipe-book entries they cannot craft
  would only confuse them).
- Slimefun's Magician Talisman could roll a marker enchantment; the plugin turns that off in memory (`Items.yml` is
  not changed). Other plugins that pick random enchantments from the whole registry could pick a marker (it does
  nothing). Disable `search-index` if that matters to you.
- Other Netty-level packet plugins (ProtocolLib, packetevents) have not been tested together with this one yet.

## Installation

1. Use a supported server (Paper or a fork, ideally 26.x) on Java 21+.
2. Download `SlimeFunToJEI-<version>.jar` from the [latest release](../../releases/latest). Each release also has
   a `.sha256` file; check the download with `sha256sum -c SlimeFunToJEI-<version>.jar.sha256`.
3. Put the jar into `plugins/`. Recommended alongside it: Slimefun (any supported build), and ViaVersion +
   ViaBackwards if players join with other client versions.
4. Start the server. The plugin creates `plugins/SlimeFunToJEI/` (`config.yml`, `lang/`) and writes the search
   index pack to `<main world>/datapacks/slimefuntojei_index/`.
5. **Restart once more**, so that the server loads the search index (26.1.2+ servers).
6. Run `/slimefuntojei status` to check that every feature is on and to see why one is off.

Players only need their recipe viewer; the [client table](#clients) shows what works on each loader and version.
For Fabric JEI on 26.x, any current JEI and Fabric API build works.

**Updating**: replace the jar and restart. Your `config.yml` and `lang/` files are kept; keys missing from them use
their defaults.

**Updating Minecraft**: delete `<main world>/datapacks/slimefuntojei_index/` before starting the new Minecraft
version, then restart once more after the plugin has written the new pack. An index written for an older Minecraft
version is loaded before any plugin starts and might not match the new version's format.

**Removing the plugin**: delete the jar, then delete `<main world>/datapacks/slimefuntojei_index/` and restart. The
pack is harmless if left behind, but it only does something while the plugin runs.

## Configuration

`plugins/SlimeFunToJEI/config.yml`. Every key has a safe default: delete a key to get its default back. Unknown keys
(typos) are reported in the console. `/slimefuntojei reload` applies changes; search-index changes take effect after
the next restart.

Keys marked *reserved* are read but not used by this version.

### `language`

| Key | Default | Meaning |
|---|---|---|
| `language.default` | `auto` | Language of every text inside JEI, REI and the recipe book (*Locked*, *Not craftable*, machine line) and of command messages. `auto` follows Slimefun's default language (`zh-*` → `zh_cn`, everything else → `en_us`). Any file name in `plugins/SlimeFunToJEI/lang/` without `.yml` also works. |
| `language.per-player-messages` | `true` | Command messages in the sender's client language when a matching language file exists. |

### `sources`

| Key | Default | Meaning |
|---|---|---|
| `sources.server-recipes.vanilla` | `true` | Send the vanilla recipes. On 1.21.2+ JEI shows only what the server sends, so turning this off removes vanilla recipes from JEI. |
| `sources.server-recipes.plugin-recipes` | `true` | Send recipes registered by other plugins. |
| `sources.server-recipes.exclude-namespaces` | `[]` | Recipe namespaces that are never sent, e.g. `[someplugin]`. |
| `sources.slimefun.enabled` | `true` | Read Slimefun at all. |
| `sources.slimefun.item-recipes` | `true` | The recipe of every enabled, visible Slimefun item. |
| `sources.slimefun.machine-recipes` | `true` | Input → output pairs of Slimefun machines. |
| `sources.slimefun.merge-machine-recipes` | `true` | Identical work of several machines (e.g. the tiers of one machine) becomes one recipe naming every machine; it is locked until the player has researched any of them. |
| `sources.slimefun.grid-recipe-types` | the 5 grid types | Recipe types sent as 3×3 shaped recipes: `slimefun:enhanced_crafting_table`, `slimefun:magic_workbench`, `slimefun:armor_forge`, `slimefun:ancient_altar`, `slimefun:multiblock`. Add the grid types of addons here. |
| `sources.slimefun.unsupported-entries` | `true` | *Not craftable* entries for items no machine makes. |
| `sources.slimefun.display-only-input-machines` | `[]` | Slimefun machine ids whose listed pairs are not real inputs (output from nothing); their pairs are shown as *Not craftable*. |
| `sources.slimefun.exclude-items` | `[]` | Slimefun item ids that are never shown; `*` is a wildcard (`[DEBUG_*]`). Also the way to hide guide or display items that an addon registers as visible Slimefun items (they show up as *Not craftable*). |
| `sources.slimefun.exclude-addons` | `[]` | Addon plugin names whose items are never shown. |
| `sources.slimefun.lock-unresearched` | `true` | Show *Locked* grids for recipes the player has not researched (or has no permission for). |
| `sources.slimefun.respect-locked-item-groups` | `false` | Also lock items of locked item groups the player has not unlocked yet. |
| `sources.slimefun.build-delay-ticks` | `40` | Build the recipe data this many ticks after Slimefun finished registering its items. |
| `sources.slimefun.registry-check-seconds` | `30` | Rebuild when the number of Slimefun items changes (addons that register late). `0` = off. |
| `sources.slimefun.per-player-language` | `false` | *Reserved*: recipe texts in each player's Slimefun 5 language. |

### `targets`

| Key | Default | Meaning |
|---|---|---|
| `targets.fabric-jei.enabled` | `true` | Send `fabric:recipe_sync` to JEI on Fabric. |
| `targets.fabric-jei.brands` | `[fabric]` | Client brands that select this target (case-insensitive substring). |
| `targets.fabric-jei.protocols` | `default` | `default` = every verified client protocol; a list (e.g. `[776, 777]`) narrows it down. A list never adds unverified protocols. |
| `targets.neoforge-jei.enabled` | `true` | Send `neoforge:recipe_content` to JEI on NeoForge (before and after every vanilla recipe update). |
| `targets.neoforge-jei.brands` | `[neoforge]` | Client brands that select this target. |
| `targets.neoforge-jei.protocols` | `default` | As for Fabric: `default` = every verified client protocol. |
| `targets.neoforge-jei.config-phase-register` | `true` | Announce this server's JEI channels to NeoForge clients before configuration ends, so new JEI builds wait for the recipes. |
| `targets.neoforge-jei.refresh-protocol-770` | `false` | Live refresh after research for 1.21.5 clients. Off by default because early JEI 21.x builds empty JEI on a refresh; those clients get new data at the next login. 1.21.4 is never refreshed live. |
| `targets.neoforge-jei.named-ingredients` | `false` | *Reserved*: names in NeoForge ingredient slots. Not available; plain items are always sent. |
| `targets.recipe-book.enabled` | `true` | Display-only entries in the vanilla recipe book (also the source for REI and for 1.20–1.21.1 clients). |
| `targets.recipe-book.vanilla-clients` | `true` | Also send the entries to vanilla clients and clients with an unknown brand. |
| `targets.recipe-book.vanilla-copies` | `auto` | Display-only copies of the server recipes the player has not unlocked: `off`, `legacy` (clients older than 1.21.2), `auto` (legacy + clients that announce REI), `all`. A copy is removed when the player unlocks the real recipe. |
| `targets.recipe-book.chunk-size` | `256` | Entries per recipe-book packet. |
| `targets.recipe-book.legacy-chunk-size` | `2048` | Entries per packet for clients older than 1.21.2 (each packet makes JEI/REI reload there, so fewer, bigger packets are better). |
| `targets.recipe-book.skip-bedrock` | `true` | Never send entries to Bedrock players (Geyser / Floodgate). |
| `targets.rei.disable-local-fallback` | `true` | The empty REI display sync described in [compatibility](#clients), note 2. |
| `targets.rei.search-copies` | `true` | Recipe-book copies whose result is the search marker book, so REI's "show recipes" works on a searched book. |
| `targets.allow-unverified-protocols` | `false` | **Unsafe.** Also send payloads to client versions that the offline decoder has not verified. One wrong byte disconnects the player. Only for testing. |

### `payload`, `network`

| Key | Default | Meaning |
|---|---|---|
| `payload.max-bytes` | `1000000` | Size cap per payload (clients and proxies reject custom packets over 1 MiB; at most `1040000`). Bigger recipe sets drop details first (ingredient lore; heads and glint on ingredients; most result lore; the Locked grid becomes one named cell plus eight plain wool; the rest of the result lore; heads on results). Only then does machine work give way, and only as much as needed: first the search-marker copies of machine work (logged at INFO; the recipes stay with their real result), then machine-work recipes themselves, with a WARNING in the console and in `/slimefuntojei status` that gives the number left out (counted in recipes: a recipe's marker copy never stays without the recipe). |
| `payload.refresh-cooldown-seconds` | `5` | Minimum time between two refreshes of one player (each refresh makes JEI reload on that client). |
| `network.proxy-without-backend-via` | `block` | Behind BungeeCord / Velocity without ViaVersion on this server: `block` = no JEI payloads (recipe book still works); `allow` = treat every client as this server's version (only if every player really uses it). |
| `network.max-via-steps` | `8` | Longest ViaVersion / ViaBackwards chain used to translate ids for one client version. |

### `search-index`, `transfer`, `hints`, `debug`

| Key | Default | Meaning |
|---|---|---|
| `search-index.enabled` | `true` | Write the marker-enchantment data pack (see [search](#search-slimefun-items-by-name)). |
| `search-index.real-results` | `true` | Keep each recipe with the real result item as well as the marker-book copy. If off, only the marker book has the recipe; this also removes the extra copy per marked recipe from 26.x JEI payloads, which roughly halves what the search index adds to their size. |
| `search-index.guard-talisman` | `true` | Keep Slimefun's Magician Talisman from rolling marker enchantments (in memory only). |
| `transfer.enabled` | `true` | JEI's "+" button. |
| `transfer.cooldown-ms` | `150` | Minimum time between two transfers of one player. |
| `transfer.pinned-items` | `[]` | Slimefun item ids that "+" never moves (for example items another plugin keeps in a fixed slot). |
| `hints.neoforge-sync-warning` | `true` | Tell NeoForge JEI players (1.21.11+) once per login that JEI's "server does not provide recipes" line can be ignored (`/slimefuntojei reload` and rebuilds do not repeat it). |
| `debug` | `false` | Log per-player decisions. |

### Language files

`plugins/SlimeFunToJEI/lang/en_us.yml` and `zh_cn.yml` are copied on first start and never overwritten. They use
[MiniMessage](https://docs.advntr.dev/minimessage/format.html). Keep placeholders such as `<machine>` as they are.
Missing keys fall back to the jar's file of the same language, then to English. To add a language, copy a file
under a new name (for example `de_de.yml`) and set `language.default: de_de`. The `recipe.*` keys are the texts shown
inside the recipe viewers: change `recipe.locked-name` to rename *Locked*, `recipe.crafted-in` for the machine line,
and so on.

## Commands and permissions

`/slimefuntojei` (aliases `/sf2jei`, `/sfjei`), with tab completion.

| Command | Permission | What it does |
|---|---|---|
| `/slimefuntojei` or `help` | `slimefuntojei.command` | Help. |
| `/slimefuntojei status` | `slimefuntojei.command.status` | Server, Slimefun and Via detection; each feature on or off with the reason; the last build per client version; online players with loader, version and the targets they get. |
| `/slimefuntojei player <name>` | `slimefuntojei.command.player` | What was detected for one player: brand, loader, version, announced channels, and per target what this player holds or why it gets nothing. The JEI lines show only this player's protocol: bytes sent, detail level, search markers and that protocol's machine-work count, and say so when the client registered no JEI channel (JEI is probably not installed). The REI line shows whether the display sync goes to this client and how many vanilla and search copies it holds; the recipe-book line how many entries it holds. Protocol lists and build totals are in `status`. |
| `/slimefuntojei reload` | `slimefuntojei.command.reload` | Reload `config.yml` and the language files, restart the services and rebuild. |
| `/slimefuntojei rebuild` | `slimefuntojei.command.reload` | Rebuild the recipe data now. |
| `/slimefuntojei refresh <player\|*>` | `slimefuntojei.command.refresh` | Send the recipe data again (even if unchanged). |
| `/slimefuntojei dump <target> <protocol\|player>` | `slimefuntojei.command.dump` | Write the exact payload bytes plus a JSON description to `plugins/SlimeFunToJEI/dumps/`, for bug reports and the offline decoder. |

| Permission | Default | Meaning |
|---|---|---|
| `slimefuntojei.admin` | op | All commands and admin notices. |
| `slimefuntojei.command` (and `.status`, `.player`, `.reload`, `.refresh`, `.dump`) | op | The commands above. Each sub-command node also grants `slimefuntojei.command`, so giving a staff member only `slimefuntojei.command.status` is enough for `/slimefuntojei status`. |
| `slimefuntojei.notify` | op | Admin notices, such as "search index updated, restart needed". |
| `slimefuntojei.sync` | everyone | Receive recipe data (JEI payloads and recipe-book entries). Take it away to exclude a player. |
| `slimefuntojei.transfer` | everyone | Use JEI's "+" button. |

## How it works

This section explains the protocol side for admins and contributors. [`docs/DESIGN.md`](docs/DESIGN.md) has every
detail, with the evidence behind each statement.

### Where recipe viewers get recipes on 1.21.2+

| Source | Read by |
|---|---|
| `fabric:recipe_sync` (Fabric API 0.137.0+, Minecraft 1.21.10+) | JEI on Fabric |
| `neoforge:recipe_content` (NeoForge 21.4+, Minecraft 1.21.4+) | JEI on NeoForge |
| vanilla recipe book packets | the vanilla recipe book, REI 17+ |
| full recipe list (Minecraft 1.21.1 and older) | JEI, REI and others on every loader |

Paper sends none of the first two. SlimeFunToJEI:

1. **Collects** recipes on the main thread: every Bukkit recipe (vanilla data-pack recipes and plugin recipes), and
   Slimefun item recipes and machine work through a reflective adapter. The adapter picks the Slimefun 4 or Slimefun 5
   class layout from the main class of the Slimefun plugin. Slimefun 5.3+ stores item names server-side and
   translates them per player in its own packet handler, which does not touch our packets, so the adapter renders
   those names itself.
2. **Encodes** the recipes off the main thread, once per client version in use. Each lockable recipe is encoded twice
   (open and *Locked*), so a player's payload is just the right variant of each recipe joined together. If the result
   would exceed `payload.max-bytes`, it drops details step by step.
3. **Sends** it through a Netty handler (`slimefuntojei`, placed before Paper's `packet_handler`): the Fabric JEI
   payload is written right before every vanilla recipe update packet, the NeoForge payload right before and right
   after it. This order works for every JEI start-up behaviour found in the JEI builds that were read. Recipe-book
   entries follow the vanilla recipe book.
4. **Refreshes** per player: research is polled every 2 seconds (Slimefun's research event is used only as a hint,
   because some unlocks fire no event), permissions about every 30 seconds (spread over the polls), and once more
   when the client announces its JEI channels or the player respawns. On a change a Fabric JEI player gets the new
   payload followed by the last recipe update, which makes JEI reload; a NeoForge JEI player gets the payload and a
   tags packet; changed recipe-book entries are removed and added again. A cooldown (5 s) limits how often this
   happens. If JEI has not announced its channels yet (Fabric does so a moment after login), the new data is kept,
   retried for 30 seconds and sent the moment the channels arrive.

### Numeric ids and the verified list

The JEI payload contains numeric item and component ids, and **ViaVersion does not translate custom packets**. The
plugin therefore builds an id table per client version: the server's own registry for clients of the server's
version, otherwise ViaVersion/ViaBackwards' mapping data along the protocol path. Every mapped id is checked by name;
items the client does not know are dropped, never guessed. Tags are always expanded into item lists, because a tag
the client lacks would disconnect it.

<a id="the-verified-list"></a>
**The verified list.** One wrong byte disconnects the player. The jar contains `compat/verified.yml`, listing the
client versions whose payloads were read back **by Minecraft's own decoders for that version** (offline harnesses in
[`tools/harness/`](tools/harness/README.md), [`harness/neoforge/`](harness/neoforge/README.md) and
[`harness/rei/`](harness/rei/README.md)), plus the Via steps and data-pack formats that were checked. Payloads go
only to those versions. `/slimefuntojei status` shows which versions are on. `targets.allow-unverified-protocols`
overrides this, for testing only.

### Recipe book entries

Display-only `RecipeBookAdd` entries with ids from 1,000,000 up (the server's own recipes use small ids), shown as
crafting-table recipes with no crafting requirements. The plugin intercepts clicks on them and answers with a ghost
recipe (at most one per 100 ms per player), so the server never sees them. When a player's lock state or an entry
changes, those entries are removed and added again (REI does not de-duplicate by id); a rebuild that changes nothing
sends nothing, and `/slimefuntojei reload` or disabling the plugin removes the entries from online players. For clients
older than 1.21.2, ViaBackwards turns these entries into the old full recipe list, which is how JEI and REI on
1.20–1.21.1 see Slimefun recipes.

### Search index

`<main world>/datapacks/slimefuntojei_index/` holds one enchantment per indexed Slimefun item at
`data/slimefuntojei/enchantment/zz_sf2jei/sf/<id>.json`: description = item name, fits no item, in no tag, weight 1,
max level 1, no effects. The `zz_` prefix sorts the markers after every vanilla enchantment, so vanilla network ids do
not move. The pack is written atomically, only when its content changes, only for data-pack formats in the verified
list, and never touches other packs. In JEI payloads (Fabric and NeoForge, 26.x), each recipe whose result has a live
marker gets a copy whose result is the marker book, made to look like the real item; on Fabric, ingredients offer
both the real item and the book. For REI the same copies are recipe-book entries.

### Recipe transfer

The plugin registers JEI's serverbound channels (`jei:recipe_transfer` and its variants), which makes JEI enable
"+". Transfer packets are decoded strictly (size, slot and count limits, no trailing bytes) and only accepted in a
vanilla crafting table or the player's own 2×2 grid. A planner reproduces JEI's server-side algorithm on copies and
proves that every item count stays the same. The result is written only to the planned slots, with a full rollback on
error. Cheat packets are answered with "no cheat permission" and an inventory resync.

## FAQ and troubleshooting

#### JEI says "this server does not provide recipes" or shows no Slimefun recipes

Run `/slimefuntojei player <name>` and look at the JEI line:
- *client brand ...*: the client did not report a Fabric brand (see `targets.fabric-jei.brands`);
- *protocol ... is not verified*: this client version gets no JEI payload in this build (see [clients](#clients));
- *no permission slimefuntojei.sync*: the player is excluded;
- *the client registered no JEI channel*: the payload was sent, but the client has no JEI (or JEI failed to load).

Also check that the player has Fabric API (Fabric JEI reads recipes through it), that Via is installed on this server
when the network uses a proxy, and that `/slimefuntojei status` shows the JEI target on.

New JEI builds on NeoForge (1.21.11 and newer) print this line once per login even though the recipes arrive right
after it; the plugin tells those players once per login in chat that it can be ignored. They can switch it off with JEI's
"Recipe Sync Warning" setting.

#### Search finds nothing

The index is loaded at server start: restart once after the plugin first wrote it, and after every "search index
updated" notice.
`/slimefuntojei status` shows the search-index state (for example "not written: data pack format ... is not
verified" on Minecraft versions not covered yet). Only items that appear in a recipe are indexed. If a player turned
off JEI's tooltip search, prefix the search with `#`.

#### Can I use `/minecraft:reload` to load the index or apply changes?

No. Enchantments are only loaded at server start, so the index needs a restart. On Paper, `/minecraft:reload` also
drops the recipes that plugins registered in code, until those plugins register them again (usually at the next
restart). If someone runs it anyway, SlimeFunToJEI notices the new recipe list and rebuilds its data about 5 seconds
later. Reloading plugins (`/reload`, plugin managers) is not supported either; restart the server.

#### A player researched an item, but JEI still shows *Locked*

It refreshes within a few seconds (2-second poll plus the 5-second cooldown). `/slimefuntojei refresh <player>`
forces it. Research done by other plugins without an event is found by the poll too. JEI on NeoForge 1.21.4 and
1.21.5 is only updated at the next login (see [clients](#clients), note 1).

#### Why does JEI file Slimefun recipes under "Crafting" instead of "Enhanced Crafting Table"?

Categories are defined by the client mod; a server cannot add any. The first line under the result's name names the
machine.

#### REI loses the Slimefun recipes a few seconds after joining

That is REI's local-recipe fallback in 18.0.815, 21.11.816 and the 26.x builds ([clients](#clients), note 2). The
plugin switches it off with an empty REI display sync. Check that `/slimefuntojei status` shows "display sync" for
the player's version under REI, and that no other plugin registers `roughlyenoughitems:*` channels (the status line
warns about that: REI then ignores the recipe book).

#### JEI on NeoForge shows vanilla items in the grid, or "Recipe locked" under the result

That is how NeoForge receives recipes from a non-NeoForge server: ingredient slots can only hold plain items, so a
Slimefun ingredient shows its vanilla base item ([clients](#clients), note 1). The result keeps its name, lore and
machine line. A locked recipe shows nine black wool and the "Recipe locked" line. Fabric JEI shows the named items.

#### Machine work is missing in Fabric JEI

Large Slimefun installations can hit `payload.max-bytes`. The plugin first drops details and makes the *Locked* grid
smaller. If that is not enough, it leaves out the search-marker copies of machine work (the recipes stay with their real
result; INFO in the console), and only then part of the machine work itself. The console and `/slimefuntojei status`
then show "machine work cut for size" with the number of recipes kept and in total (the recipe book always has all of
it); `/slimefuntojei player <name>` shows the count for that player's version.

On 26.x clients the search index is what makes the payload large: every recipe whose result has a marker is sent twice,
once with the real result and once with the marker book, which roughly doubles the worst case. If space is tight, set
`search-index.real-results: false` (each such recipe is then sent once, with the marker book as its result; R on the
plain base item no longer lists it) or turn the search index off. Also hide addons or items you do not need
(`exclude-addons`, `exclude-items`), keep `merge-machine-recipes` on, or raise `payload.max-bytes` (at most `1040000`).
On a client version older than the server, machine work that uses items the version does not have is never sent; the
console lists it at INFO, and the status shows it without a warning ([clients](#clients)).

#### Some vanilla recipes are missing from JEI

Recipes without fixed ingredients cannot be described as a recipe list and are not sent: the `crafting_special_*`
recipes (armour and firework dyeing, banner and book copying, map extending, repairing, decorated pots, suspicious
stew, tipped arrows, ...), `crafting_dye` and the smithing trims. On 1.21.2+ JEI shows only what the server sends, so
these are not in JEI on Fabric or NeoForge. Shulker box and bundle dyeing and map cloning are sent.

#### An addon's guide or display items show up as *Not craftable*

Some addons register guide-only items as visible Slimefun items with a recipe type that no machine has. Hide them with
a wildcard, for example `sources.slimefun.exclude-items: ["MYADDON_GUIDE_*"]`, then `/slimefuntojei reload`.

#### Slimefun 5 lists SlimeFunToJEI as an addon with 0 items

Slimefun 5 lists every plugin that depends on Slimefun as an addon, and its low-level check reports such plugins as
"built before slimefun-api was recorded". SlimeFunToJEI only reads Slimefun and registers no items, so both lines can
be ignored.

#### Clicking a Slimefun entry in the recipe book does nothing on an old client

On clients older than 1.21.2 (joining through ViaBackwards) the click reaches the server, but ViaBackwards drops every
ghost-recipe packet for those clients (a 1.21.2 recipe display has no legacy form), so the plugin does not answer. The
entries still show the recipe; nothing else happens, and nothing is crafted.

#### Old clients (1.20–1.21.1) lag or reload JEI often

Every batch of recipe-book entries makes JEI/REI reload on those clients. Raise
`targets.recipe-book.legacy-chunk-size` (fewer, bigger batches) or raise `payload.refresh-cooldown-seconds`. A rebuild
that changes nothing sends them nothing.

#### A player was disconnected while joining

That must not happen; please open a bug report. Include `/slimefuntojei status`, `/slimefuntojei player <name>`
(before the disconnect if possible), the client's log and `/slimefuntojei dump fabric-jei <player>` (or
`neoforge-jei`). Keep `targets.allow-unverified-protocols` off.

#### Can players cheat with JEI?

No. Give, delete and cheat-mode packets are refused for everyone, operators included. "+" only moves items the
player already has.

#### Does the plugin change Slimefun data or my worlds?

No player data is stored. The only file written outside the plugin folder is the search index pack (in its own
folder). The Magician Talisman guard changes a Slimefun setting in memory only. The plugin makes no network
connections and sends no telemetry.

### For developers

`io.github.slimefuntojei.api.RecipeTransferEvent` is fired on the player's thread before "+" moves anything. Cancel
it to refuse the transfer (tutorials, minigames, locked inventories):

```java
@EventHandler
public void onTransfer(RecipeTransferEvent event) {
    if (inTutorial(event.getPlayer())) event.setCancelled(true);
}
```

Add `softdepend: [SlimeFunToJEI]` to your `plugin.yml` and depend on the jar as `compileOnly`.

## Building from source

Needs JDK 21 or newer. Nothing else: Gradle comes with the wrapper, and Slimefun is not a build dependency.

```bash
./gradlew build
```

The plugin jar is `build/libs/SlimeFunToJEI-<version>.jar`. `build` also runs the unit tests.

| Option | Use |
|---|---|
| `-Pversion=1.2.3` | Set the version (the release workflow passes the tag). |
| `-PpaperApi=<coordinate>` | Compile against another Paper API, e.g. `1.21.11-R0.1-SNAPSHOT`. |
| `-PpaperApi=26.3.build.265-stable -PapiJvm=25` | Compile against a Java 25 API (needs JDK 25); class files stay Java 21. |
| `-PcompatDir=<dir>` | Folder of reference Slimefun jars for the signature test (skipped when not set). |
| `-Pwebsite=<url>` | The `website` shown by `/version` and plugin lists. CI builds use the GitHub repository they run in; without either the line is left out. |

The jar is built against Paper API 1.20.6 (the lowest API it loads on) with `--release 21`. Every server internal is
reached through reflection and feature probes, so one jar runs on every supported version. CI also compiles and tests
against Paper API 1.21.11 and 26.3.

The offline harnesses are separate from the Gradle build. They decode generated payloads and `/slimefuntojei dump`
files with the official Minecraft jars and produce the entries of `compat/verified.yml`:
[`tools/harness/`](tools/harness/README.md) (Fabric JEI 26.x and 1.21.11, Via steps, search pack),
[`harness/neoforge/`](harness/neoforge/README.md) (NeoForge JEI with NeoForge's payload codec),
[`harness/rei/`](harness/rei/README.md) (REI display sync and recipe-book copies) and
[`harness/forge/`](harness/forge/README.md) (JEI "+" channels).

### Releases

Releases are built by GitHub Actions ([`.github/workflows/release.yml`](.github/workflows/release.yml)):

1. Make sure `src/main/resources/compat/verified.yml` reflects a harness run on the release candidate.
2. In [`CHANGELOG.md`](CHANGELOG.md), rename `## [Unreleased]` to `## [x.y.z] - YYYY-MM-DD` and commit.
3. Tag and push: `git tag vX.Y.Z && git push origin vX.Y.Z`.

The workflow checks the tag format, builds and tests with `-Pversion=x.y.z`, and publishes a GitHub release with the
jar, its `.sha256` file and the changelog section as release notes. Tags with a suffix (`v1.1.0-beta.1`) become
pre-releases.

## Contributing

Bug reports, compatibility reports ("works with X") and pull requests are welcome. Please read
[CONTRIBUTING.md](CONTRIBUTING.md) first. Report problems that let players duplicate items or disconnect other
players privately, as described in [SECURITY.md](SECURITY.md).

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE).

SlimeFunToJEI is an independent project. It is not affiliated with or endorsed by Slimefun, JEI, REI, Fabric,
NeoForge, Minecraft Forge, PaperMC, ViaVersion, ViaBackwards, Mojang Studios or Microsoft. It contains no code from
those projects and reaches Slimefun and the server internals only through reflection at runtime.
