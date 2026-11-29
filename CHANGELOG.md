# Changelog

All notable changes to SlimeFunToJEI are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html). The release workflow publishes the section whose heading
matches the tag (`## [1.0.0] - 2026-12-01` for tag `v1.0.0`) as the release notes.

## [Unreleased]

First public version, in development. Verified offline (Minecraft's and Fabric API's own decoders read the plugin's
bytes back), but not yet tested in game with modded clients.

### Added

- Slimefun recipes in JEI on Fabric (Minecraft 26.1.x, 26.2 and 26.3 clients, `fabric:recipe_sync`): item recipes
  (3×3 grids for the grid machines, shapeless for other machines) and machine work (input → output pairs of
  electric machines, multiblocks and other machines that list recipes in the Slimefun Guide).
- All server recipes (vanilla data-pack recipes and plugin recipes) in the same payload, each source can be switched
  off.
- Per-player *Locked* (未解锁) grids of black wool for unresearched recipes, refreshed a few seconds after a research
  is unlocked; *Not craftable* (不支持合成) grids of barriers for items no machine makes and for recipes larger than
  3×3; the machine name as the first line under the result's name.
- Search by name: a generated data pack with one hidden marker enchantment per Slimefun item, so JEI finds Slimefun
  items by name (R / U on the found book). Includes a guard that keeps the Magician Talisman from rolling markers.
- Display-only entries in the vanilla recipe book (never craftable; clicks show a ghost recipe). They also carry the
  recipes to REI on 1.21.2+ and, through ViaBackwards, to JEI and REI on 1.20–1.21.1 clients of every loader.
- JEI "+" recipe transfer for JEI 18.x and newer on Fabric and NeoForge: moves items only, conserves every item,
  rolls back on error, refuses JEI cheat mode for everyone. `RecipeTransferEvent` lets other plugins cancel a
  transfer.
- Per-client-version item and component ids through ViaVersion / ViaBackwards mapping data, checked by name; payloads
  only for client versions listed in the shipped `compat/verified.yml` (Fabric JEI 26.1.x, 26.2, 26.3).
- Slimefun 4 (official RC-27 and newer, SlimefunGuguProject 2021.10 and newer) and Slimefun 5 (5.0.1 to 5.3.3.x),
  through reflection only; Slimefun 5.3 server-side item names are rendered.
- `/slimefuntojei` with `status`, `player`, `reload`, `rebuild`, `refresh` and `dump`; English and Simplified Chinese
  language files.
- Offline harness (`tools/harness/`) that decodes payloads with the real client code, checks Via mapping steps and
  loads the search-index pack with the server's own loader.

### Known limitations

- JEI on NeoForge, the REI local-fallback fix, REI search copies and copies of locked vanilla recipes are planned;
  their configuration keys are already present and have no effect yet.
- No JEI payload for 1.21.10 and 1.21.11 clients until the offline decoder has verified them.
- Paper 1.20.6–1.21.1 servers: the plugin loads but stays inactive (planned for 1.1).
- "+" transfer for JEI on Forge 1.21.1 and for JEI 15.x–17.x is planned.
- Folia is not declared.
