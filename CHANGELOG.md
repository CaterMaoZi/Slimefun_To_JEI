# Changelog

All notable changes to SlimeFunToJEI are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). The release workflow publishes the section whose heading
matches the tag (`## [1.0.0] - 2026-11-29` for tag `v1.0.0`) as the release notes.

## [Unreleased]

## [1.0.0] - 2026-11-29

First public version. Verified offline (each client version's own Minecraft codecs, and NeoForge's
payload codec, read the plugin's bytes back) and run on isolated test servers (Purpur 26.2 with Slimefun 4 and with Slimefun 5) against protocol-level test
clients, but not yet tested with real modded game clients.

### Added

- Slimefun recipes in **JEI on Fabric** (`fabric:recipe_sync`, Minecraft 1.21.11, 26.1.x, 26.2 and 26.3 clients) and
  **JEI on NeoForge** (`neoforge:recipe_content`, Minecraft 1.21.4, 1.21.5, 1.21.7–1.21.10, 1.21.11, 26.1.x, 26.2 and
  26.3 clients): item recipes (3×3 grids for the grid machines, shapeless for other machines) and machine work (input →
  output pairs of electric machines, multiblocks and other machines that list recipes in the Slimefun Guide). Identical
  work of several machines is listed once and names every machine (`merge-machine-recipes`). Extra outputs are listed
  on an "Also produces" line, vanilla items by their translated name in each client's language. Machine-work recipe
  ids come from the recipe's content (`slimefuntojei:sfm/<machine>/<hash>`), so ids and recipe order stay the same
  across server restarts even though Slimefun builds some machine lists in a different order each time (the payload
  bytes too, unless Slimefun itself renders an item differently: Slimefun 5 lists the enchantment lines of enchanted
  gear in a different order on each start). Fuel lists (Industrial Miner) are not shown as machine work.
- NeoForge: a configuration-phase `minecraft:register` with this server's JEI channels, so new JEI builds wait for the
  recipes; a chat hint once per login (not repeated by `/slimefuntojei reload` or rebuilds) that JEI's "server does not
  provide recipes" line can be ignored; live refresh through
  the payload plus a tags packet (1.21.4 and 1.21.5: at login).
- All server recipes (vanilla data-pack recipes, including shulker box and bundle dyeing and map cloning, and plugin
  recipes) in the same payloads; each source can be switched off. Transmute recipes with a material count are sent
  like the vanilla recipe book shows them: map cloning as one recipe per number of maps (1 to 8 maps give 2 to 9
  filled maps).
- Per-player *Locked* (未解锁) grids of black wool for unresearched recipes, refreshed a few seconds after a research
  is unlocked; *Not craftable* (不支持合成) grids of barriers for items no machine makes and for recipes larger than
  3×3; the machine name as the first line under the result's name.
- Search by name: a generated data pack with one hidden marker enchantment per Slimefun item, so JEI (Fabric and
  NeoForge, 26.x) and REI find Slimefun items by name (R / U on the found book). Includes a guard that keeps the
  Magician Talisman from rolling markers.
- Display-only entries in the vanilla recipe book (never craftable; clicks show a ghost recipe on 1.21.2+ clients).
  They also carry the recipes to REI on 1.21.2+ and, through ViaBackwards, to JEI and REI on 1.20–1.21.1 clients of
  every loader (Fabric, Forge, NeoForge).
- **REI**: the empty display sync that keeps REI 18.0.815, 21.11.816 and 26.x from dropping the recipe-book entries
  after joining; display-only copies of the vanilla recipes a player has not unlocked (`vanilla-copies`); recipe-book
  copies whose result is the search marker book (`search-copies`).
- JEI "+" recipe transfer for every JEI channel family: JEI 18.x+ on Fabric and NeoForge, JEI 19.x on Forge 1.21.1,
  JEI 15.x–17.x (Fabric 1.20.1, Forge 1.20.2–1.20.4, NeoForge 1.20.4). Moves items only, conserves every item, rolls
  back on error, refuses JEI cheat mode for everyone. `RecipeTransferEvent` lets other plugins cancel a transfer.
- Per-client-version item and component ids through ViaVersion / ViaBackwards mapping data, checked by name; payloads
  only for client versions listed in the shipped `compat/verified.yml`, and only across verified Via steps (every step
  between 1.21.4 and 26.3).
- Slimefun 4 (official RC-27 and newer, SlimefunGuguProject 2021.10 and newer) and Slimefun 5 (5.0.1 to 5.3.3.x),
  through reflection only; Slimefun 5.3 server-side item names are rendered. Forks that rename the plugin are found by
  their main class.
- `/slimefuntojei` with `status`, `player`, `reload`, `rebuild`, `refresh` and `dump`; English and Simplified Chinese
  language files, also for the status and player details (the build log lines under "Last build" are the console's
  and stay English). `player` shows what that player holds: for JEI its protocol, detail level, bytes sent and
  machine-work count (and when its client registered no JEI channel), for REI whether the display sync went to it and
  how many vanilla and search copies it holds, for the recipe book how many entries it holds; dumps record machine
  work in recipes (`machineWork` kept/total, marker copies, marker copies cut and version-missing recipes separately).
- Offline harnesses (`tools/harness/`, `harness/neoforge/`, `harness/rei/`, `harness/forge/`) that decode payloads with
  the real client code (also live `/slimefuntojei dump` files with an active search index, `--pack`), check Via mapping
  steps and load the search-index pack with the server's own loader.

### Known limitations

- Not tested with real modded game clients yet (only offline decoders and protocol-level test clients).
- JEI on NeoForge shows plain base items in ingredient slots (no names); names, lore and the machine line are on the
  results, and a locked recipe shows plain black wool with a "Recipe locked" line.
- JEI on NeoForge 1.21.4 and 1.21.5 is updated at login only (1.21.5 live with `refresh-protocol-770: true`).
- Fabric JEI on 1.21.9–1.21.10 gets no payload until a 1.21.10 decoder has verified it.
- Search markers are verified for 26.x payloads only: JEI on 1.21.4–1.21.11 lists the marker books but has no recipe
  behind them.
- On clients older than 1.21.2 (ViaBackwards), clicking a display-only recipe-book entry does nothing: ViaBackwards
  drops ghost-recipe packets for those clients.
- Special recipes without fixed ingredients (`crafting_special_*`, `crafting_dye`) and smithing trims are not sent.
- Very large recipe sets: when even the smallest detail level does not fit `payload.max-bytes`, the search-marker
  copies of machine work are left out first (logged at INFO), then part of the machine work itself (logged as a
  warning and shown in `/slimefuntojei status`, counted in recipes). On 26.x the search index adds a marker copy of
  every recipe whose result has a marker, which roughly doubles the worst case; `search-index.real-results: false`
  removes those copies.
- Recipes that use items an older client version does not have (for example 26.x items on 1.21.x) are not sent to that
  version; for machine work this is logged at INFO and is not a size warning.
- Paper 1.20.6–1.21.1 servers: the plugin loads but stays inactive (planned for 1.1).
- `per-player-language` and NeoForge `named-ingredients` are reserved and have no effect.
- Folia is not declared.
