# SlimeFunToJEI

**English** | [简体中文](README.zh-CN.md)

A Paper plugin that shows **Slimefun recipes** (and every other server recipe) in **JEI**, **REI** and the
**vanilla recipe book**. Nothing is needed on the server except this plugin: no server mod, no resource pack, and no
client mod beyond the recipe viewer the player already uses.

It works with **Slimefun 4** (official and the SlimefunGuguProject Chinese edition) and **Slimefun 5**, without
compiling against either. Without Slimefun installed, it still sends the vanilla and plugin recipes of the server to JEI.

> **Status: pre-release (1.0.0 in development).** The bytes sent to Fabric JEI were read back offline by Minecraft's
> and Fabric API's own decoders for 26.1.2, 26.2 and 26.3, and the Slimefun adapter was checked against 24 Slimefun
> builds.
> The plugin has **not been tested in game with modded clients yet**. Please tell us what works and what does not
> (there is an issue template for that). The [compatibility](#compatibility) section lists exactly what this version
> does for each client.

## Contents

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
- **Machine name on the first line**: the first line under the result's name says where the recipe is made, for
  example *Crafted in the Enhanced Crafting Table* / *需在增强型工作台中制作*. JEI and REI put every recipe into their
  built-in vanilla categories (such as Crafting) and only a client mod could add a separate "Enhanced Crafting Table"
  tab, so this line tells the player which machine to use.
- **Locked (未解锁)**: a recipe the player has not researched yet (or has no permission for) shows nine black wool
  named *Locked* / *未解锁* instead of its ingredients. The result is still shown, so players can look up what
  exists. After the player unlocks the research, the real recipe appears within a few seconds, without relogging.
- **Not craftable (不支持合成)**: an item that no machine can make (mob drops, GEO resources, ...) shows nine
  barriers named *Not craftable* / *不支持合成* and a line telling how it is obtained. Recipes larger than 3×3 (some
  addon workbenches) are shown the same way, with an explanation.
- **All server recipes**: vanilla recipes and recipes registered by other plugins are sent too (each can be switched
  off).

All texts come from language files. English and Simplified Chinese are included, and other languages can be added.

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
- The marker enchantments cannot be obtained or applied: they fit no item (so no anvil applies them), belong to no
  enchantment tag (so enchanting tables, loot and villager trades never pick them) and have no effect.
- Only items that appear in at least one recipe are indexed.
- In this version, search works for Fabric JEI on Minecraft 26.1.x–26.3, on servers running 26.1.2, 26.2 or 26.3.
  REI also lists the books, but its "show recipes" support for them is planned.

### Vanilla recipe book

Slimefun recipes, machine work and *Not craftable* entries are also added to the crafting table's recipe book, as
**display-only** entries: they are never shown as craftable, and clicking one only shows a ghost recipe in the grid.
No recipe is registered on the server. These entries are also where REI (1.21.2+) and JEI or REI on 1.20–1.21.1
clients get Slimefun recipes from (see [compatibility](#compatibility)).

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
| Slimefun 5 | 5.0.1 to 5.3.3.x | supported, including the server-side item names of 5.3.x |
| Slimefun 4 before RC-27 / Gugu before 2021.10 | | best effort (those builds only run on Minecraft 1.17 and older, which this plugin does not support) |
| Renamed forks | | detected by their package layout; usually work |
| No Slimefun | | works as a plain "server recipes to JEI" plugin |

The plugin reaches Slimefun only through reflection. A unit test reads the class files of 24 Slimefun builds (RC-26
to Dev 1160, Gugu 2021 to 2026.1, Slimefun 5 5.0.1 to 5.3.3.7) and checks that every class and method the plugin uses
exists in each of them. That is a static check, not an in-game test.

### Server

| Server | This version |
|---|---|
| **Paper and forks (Purpur, Leaf, ...) 26.1.x, 26.2, 26.3** | Main target: everything this version does. The search index needs 26.1.2 or newer. |
| Paper and forks 1.21.11 | Recipe book, REI, 1.20–1.21.1 clients, "+" transfer. No JEI payload yet (the 1.21.11 payload is built but not yet verified) and no search index. |
| Paper and forks 1.21.3–1.21.10 | Should work like 1.21.11 (every feature is probed at startup). Untested. |
| Paper 1.20.6–1.21.1 | Loads, but stays inactive with one log line. These servers still send full recipe lists; support is planned for 1.1. |
| Spigot, CraftBukkit, Paper 1.20.4 and older, hybrid servers (Arclight, Mohist, ...) | Not supported. |
| Folia | Not declared yet. The code only uses Folia-safe schedulers; support is declared after testing. |

Java 21 or newer (Minecraft 26.x servers need Java 25 anyway).

### Clients

What a player gets, by client version and recipe viewer, when the server runs 26.x with ViaVersion and ViaBackwards:

| Client | JEI on Fabric | JEI on NeoForge | JEI on Forge | REI (Fabric, NeoForge) | Vanilla |
|---|---|---|---|---|---|
| 26.1.x, 26.2, 26.3 | **Yes**, verified offline, with name search | planned | no Forge JEI exists | limited [1][2] | **Yes** |
| 1.21.11 | planned [3] | planned | no Forge JEI exists | limited [1][2] | **Yes** |
| 1.21.10 | planned [3] | planned | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.5–1.21.9 | impossible [4] | planned (1.21.5, 1.21.7–1.21.9) | no Forge JEI exists | **Yes** [2] | **Yes** |
| 1.21.4 | no Fabric JEI exists | planned (on login only) | no Forge JEI exists | limited [1][2] | **Yes** |
| 1.21.2–1.21.3 | no JEI exists | no JEI exists | no JEI exists | **Yes** [2] | **Yes** |
| 1.20–1.21.1 (through ViaBackwards) | **Yes** [5] | **Yes** [5] | **Yes** [5] | **Yes** [5] (Forge REI up to 1.20.4) | **Yes** |

1. REI 18.0.815 (1.21.4), 21.11.816 (1.21.11) and the 26.x builds load the client's own vanilla recipes a few seconds
   after joining and then drop the recipe-book entries the server sent, including ours. Reading REI's code shows that
   an empty REI display sync, sent before the first recipe update, turns that fallback off. That fix is planned
   (`targets.rei.disable-local-fallback`); in this version these REI builds may lose the Slimefun recipes shortly
   after joining.
2. REI on 1.21.2+ reads the player's recipe book. It shows our entries and the vanilla recipes the player has
   unlocked. Copies of locked vanilla recipes are planned (`targets.recipe-book.vanilla-copies`).
3. The encoder already writes the 1.21.x layout, but a client version only gets a JEI payload after the offline
   decoder has verified the bytes for it (see [the verified list](#the-verified-list)). Fabric JEI on 1.21.10 also
   needs JEI 26.0.0.5+ and Fabric API 0.137.0+.
4. Fabric JEI for 1.21.5–1.21.9 (and 1.21.10 builds up to 26.0.0.4) never reads recipes from the server, and Fabric
   API has no recipe sync before 1.21.10. REI works on these versions.
5. ViaBackwards rebuilds the old full recipe list for these clients from the player's recipe-book entries, so every
   viewer on every loader sees our display-only entries. This comes from reading ViaBackwards' code. In that list a
   slot that accepts several items shows only the first one, and every batch of new entries makes JEI or REI reload on
   that client.

JEI's "+" button:

| JEI build | "+" |
|---|---|
| JEI 18.x and newer (Minecraft 1.20.6+) on Fabric and NeoForge | **Yes** (wherever JEI has recipes, see above) |
| JEI 19.x on Forge 1.21.1 | planned |
| JEI 15.x–17.x (1.20.1–1.20.4) | planned |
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
- JEI payloads only cross the Via steps that were verified: in this version 26.1 ↔ 26.2 ↔ 26.3. A 26.3 server
  therefore serves Fabric JEI on 26.1.x, 26.2 and 26.3.
- Without Via only clients of the server's own version can join, and everything works for them.
- **BungeeCord / Velocity**: fine when Via is installed on the backend. If Via runs only on the proxy, the backend
  cannot know the real client version, so JEI payloads are switched off (a wrong id would disconnect the player). The
  recipe book keeps working. See `network.proxy-without-backend-via`.

### Other plugins

- **Do not combine it with other plugins that send JEI recipe packets** (`fabric:recipe_sync`,
  `neoforge:recipe_content`, for example other "JEI bridge" plugins). The client would get two conflicting lists.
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

Keys marked *planned* are read but not used by this version yet.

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
| `sources.slimefun.grid-recipe-types` | the 5 grid types | Recipe types sent as 3×3 shaped recipes: `slimefun:enhanced_crafting_table`, `slimefun:magic_workbench`, `slimefun:armor_forge`, `slimefun:ancient_altar`, `slimefun:multiblock`. Add the grid types of addons here. |
| `sources.slimefun.unsupported-entries` | `true` | *Not craftable* entries for items no machine makes. |
| `sources.slimefun.display-only-input-machines` | `[]` | Slimefun machine ids whose listed pairs are not real inputs (output from nothing); their pairs are shown as *Not craftable*. |
| `sources.slimefun.exclude-items` | `[]` | Slimefun item ids that are never shown; `*` is a wildcard (`[DEBUG_*]`). |
| `sources.slimefun.exclude-addons` | `[]` | Addon plugin names whose items are never shown. |
| `sources.slimefun.lock-unresearched` | `true` | Show *Locked* grids for recipes the player has not researched (or has no permission for). |
| `sources.slimefun.respect-locked-item-groups` | `false` | Also lock items of locked item groups the player has not unlocked yet. |
| `sources.slimefun.build-delay-ticks` | `40` | Build the recipe data this many ticks after Slimefun finished registering its items. |
| `sources.slimefun.registry-check-seconds` | `30` | Rebuild when the number of Slimefun items changes (addons that register late). `0` = off. |
| `sources.slimefun.per-player-language` | `false` | *Planned*: recipe texts in each player's Slimefun 5 language. |

### `targets`

| Key | Default | Meaning |
|---|---|---|
| `targets.fabric-jei.enabled` | `true` | Send `fabric:recipe_sync` to JEI on Fabric. |
| `targets.fabric-jei.brands` | `[fabric]` | Client brands that select this target (case-insensitive substring). |
| `targets.fabric-jei.protocols` | `default` | `default` = every verified client protocol; a list (e.g. `[776, 777]`) narrows it down. A list never adds unverified protocols. |
| `targets.neoforge-jei.*` | | *Planned*: JEI on NeoForge (`enabled`, `brands`, `protocols`, `config-phase-register`, `refresh-protocol-770`, `named-ingredients`). |
| `targets.recipe-book.enabled` | `true` | Display-only entries in the vanilla recipe book (also the source for REI and for 1.20–1.21.1 clients). |
| `targets.recipe-book.vanilla-clients` | `true` | Also send the entries to vanilla clients and clients with an unknown brand. |
| `targets.recipe-book.vanilla-copies` | `auto` | *Planned*: display-only copies of vanilla recipes the player has not unlocked (`off`, `legacy`, `auto`, `all`). |
| `targets.recipe-book.chunk-size` | `256` | Entries per recipe-book packet. |
| `targets.recipe-book.legacy-chunk-size` | `2048` | Entries per packet for clients older than 1.21.2 (each packet makes JEI/REI reload there, so fewer, bigger packets are better). |
| `targets.recipe-book.skip-bedrock` | `true` | Never send entries to Bedrock players (Geyser / Floodgate). |
| `targets.rei.disable-local-fallback` | `true` | *Planned*: the empty REI display sync described in [compatibility](#clients), note 1. |
| `targets.rei.search-copies` | `true` | *Planned*: recipe-book copies whose result is the search marker book, so REI's "show recipes" works on a searched book. |
| `targets.allow-unverified-protocols` | `false` | **Unsafe.** Also send payloads to client versions that the offline decoder has not verified. One wrong byte disconnects the player. Only for testing. |

### `payload`, `network`

| Key | Default | Meaning |
|---|---|---|
| `payload.max-bytes` | `1000000` | Size cap per payload (clients and proxies reject custom packets over 1 MiB; at most `1040000`). Bigger recipe sets drop details first (ingredient lore, heads, glint), then machine work. |
| `payload.refresh-cooldown-seconds` | `5` | Minimum time between two refreshes of one player (each refresh makes JEI reload on that client). |
| `network.proxy-without-backend-via` | `block` | Behind BungeeCord / Velocity without ViaVersion on this server: `block` = no JEI payloads (recipe book still works); `allow` = treat every client as this server's version (only if every player really uses it). |
| `network.max-via-steps` | `8` | Longest ViaVersion / ViaBackwards chain used to translate ids for one client version. |

### `search-index`, `transfer`, `hints`, `debug`

| Key | Default | Meaning |
|---|---|---|
| `search-index.enabled` | `true` | Write the marker-enchantment data pack (see [search](#search-slimefun-items-by-name)). |
| `search-index.real-results` | `true` | Keep each recipe with the real result item as well as the marker-book copy. If off, only the marker book has the recipe. |
| `search-index.guard-talisman` | `true` | Keep Slimefun's Magician Talisman from rolling marker enchantments (in memory only). |
| `transfer.enabled` | `true` | JEI's "+" button. |
| `transfer.cooldown-ms` | `150` | Minimum time between two transfers of one player. |
| `transfer.pinned-items` | `[]` | Slimefun item ids that "+" never moves (for example items another plugin keeps in a fixed slot). |
| `hints.neoforge-sync-warning` | `true` | *Planned* (NeoForge JEI): tell players once per login that JEI's "server does not provide recipes" line can be ignored. |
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
| `/slimefuntojei player <name>` | `slimefuntojei.command.player` | What was detected for one player: brand, loader, version, announced channels, and per target "sent" or why not. |
| `/slimefuntojei reload` | `slimefuntojei.command.reload` | Reload `config.yml` and the language files, restart the services and rebuild. |
| `/slimefuntojei rebuild` | `slimefuntojei.command.reload` | Rebuild the recipe data now. |
| `/slimefuntojei refresh <player\|*>` | `slimefuntojei.command.refresh` | Send the recipe data again (even if unchanged). |
| `/slimefuntojei dump <target> <protocol\|player>` | `slimefuntojei.command.dump` | Write the exact payload bytes plus a JSON description to `plugins/SlimeFunToJEI/dumps/`, for bug reports and the offline decoder. |

| Permission | Default | Meaning |
|---|---|---|
| `slimefuntojei.admin` | op | All commands and admin notices. |
| `slimefuntojei.command` (and `.status`, `.player`, `.reload`, `.refresh`, `.dump`) | op | The commands above. |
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
3. **Sends** it through a Netty handler (`slimefuntojei`, placed before Paper's `packet_handler`): the JEI payload is
   written right before every vanilla recipe update packet. This order works for every JEI start-up behaviour found in
   the JEI builds that were read. Recipe-book entries follow the vanilla recipe book.
4. **Refreshes** per player: research is polled every 2 seconds (Slimefun's research event is used only as a hint,
   because some unlocks fire no event), permissions every 30 seconds. On a change the player gets the new payload
   followed by the last recipe update, which makes JEI reload. A cooldown (5 s) limits how often this happens.

### Numeric ids and the verified list

The JEI payload contains numeric item and component ids, and **ViaVersion does not translate custom packets**. The
plugin therefore builds an id table per client version: the server's own registry for clients of the server's
version, otherwise ViaVersion/ViaBackwards' mapping data along the protocol path. Every mapped id is checked by name;
items the client does not know are dropped, never guessed. Tags are always expanded into item lists, because a tag
the client lacks would disconnect it.

<a id="the-verified-list"></a>
**The verified list.** One wrong byte disconnects the player. The jar contains `compat/verified.yml`, listing the
client versions whose payloads were read back **by Minecraft's own decoders for that version** (offline harness in
[`tools/harness/`](tools/harness/README.md)), plus the Via steps and data-pack formats that were checked. Payloads go
only to those versions. `/slimefuntojei status` shows which versions are on. `targets.allow-unverified-protocols`
overrides this, for testing only.

### Recipe book entries

Display-only `RecipeBookAdd` entries with ids from 1,000,000 up (the server's own recipes use small ids), shown as
crafting-table recipes with no crafting requirements. The plugin intercepts clicks on them and answers with a ghost
recipe, so the server never sees them. When a player's lock state changes, the changed entries are removed and added
again (REI does not de-duplicate by id). For clients older than 1.21.2, ViaBackwards turns these entries into the old
full recipe list, which is how JEI and REI on 1.20–1.21.1 see Slimefun recipes.

### Search index

`<main world>/datapacks/slimefuntojei_index/` holds one enchantment per indexed Slimefun item at
`data/slimefuntojei/enchantment/zz_sf2jei/sf/<id>.json`: description = item name, fits no item, in no tag, weight 1,
max level 1, no effects. The `zz_` prefix sorts the markers after every vanilla enchantment, so vanilla network ids do
not move. The pack is written atomically, only when its content changes, only for data-pack formats in the verified
list, and never touches other packs. In JEI payloads, each recipe whose result has a live marker gets a copy whose
result is the marker book, made to look like the real item. Ingredients offer both the real item and the book.

### Recipe transfer

The plugin registers JEI's serverbound channels (`jei:recipe_transfer` and its variants), which makes JEI enable
"+". Transfer packets are decoded strictly (size, slot and count limits, no trailing bytes) and only accepted in a
vanilla crafting table or the player's own 2×2 grid. A planner reproduces JEI's server-side algorithm on copies and
proves that every item count stays the same. The result is written only to the planned slots, with a full rollback on
error. Cheat packets are answered with "no cheat permission" and an inventory resync.

## FAQ and troubleshooting

#### JEI says "this server does not provide recipes" or shows no Slimefun recipes

Run `/slimefuntojei player <name>` and look at the JEI line:
- *brand ...*: the client did not report a Fabric brand (see `targets.fabric-jei.brands`);
- *protocol ... not verified*: this client version gets no JEI payload in this build (see [clients](#clients));
- *no permission slimefuntojei.sync*: the player is excluded.

Also check that the player has Fabric API (Fabric JEI reads recipes through it), that Via is installed on this server
when the network uses a proxy, and that `/slimefuntojei status` shows the JEI target on.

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
forces it. Research done by other plugins without an event is found by the poll too.

#### Why does JEI file Slimefun recipes under "Crafting" instead of "Enhanced Crafting Table"?

Categories are defined by the client mod; a server cannot add any. The first line under the result's name names the
machine.

#### REI loses the Slimefun recipes a few seconds after joining

That is REI's local-recipe fallback in 18.0.815, 21.11.816 and the 26.x builds ([clients](#clients), note 1). The
counter-measure is planned.

#### JEI on NeoForge shows nothing

The NeoForge target is planned and not part of this version. JEI on NeoForge 1.20–1.21.1 (through ViaBackwards)
already works through the recipe book.

#### Old clients (1.20–1.21.1) lag or reload JEI often

Every batch of recipe-book entries makes JEI/REI reload on those clients. Raise
`targets.recipe-book.legacy-chunk-size` (fewer, bigger batches) or raise `payload.refresh-cooldown-seconds`.

#### A player was disconnected while joining

That must not happen; please open a bug report. Include `/slimefuntojei status`, `/slimefuntojei player <name>`
(before the disconnect if possible), the client's log and `/slimefuntojei dump fabric-jei <player>`. Keep
`targets.allow-unverified-protocols` off.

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

The jar is built against Paper API 1.20.6 (the lowest API it loads on) with `--release 21`. Every server internal is
reached through reflection and feature probes, so one jar runs on every supported version. CI also compiles and tests
against Paper API 1.21.11 and 26.3.

The offline harness (`tools/harness/`) is separate from the Gradle build. It decodes dumps with the official Minecraft
jars and Fabric API's codecs and produces the entries of `compat/verified.yml`; see [its README](tools/harness/README.md).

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
