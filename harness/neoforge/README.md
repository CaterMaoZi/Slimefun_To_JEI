# Offline harness: NeoForge JEI (`neoforge:recipe_content`)

Proves, before a release, that what SlimeFunToJEI sends to NeoForge clients is what those clients decode. The plugin
sends `neoforge:recipe_content` only to client protocols listed under `neoforge-jei` in
`src/main/resources/compat/verified.yml`; an entry may only be added after `run.sh` passed for that version with the
release build. The Fabric, Via and search-pack checks live in `tools/harness/`, the JEI "+" channel check for Forge in
`harness/forge/`.

Nothing here is part of the plugin jar or of the Gradle build. Every downloaded file goes into its own folder under the
`refs` directory you pass, and is checked against the checksum its publisher lists next to it (`fetch.sh`).

## What is executed

The official Mojang server jar of the client version, ASM (to rename the obfuscated 1.21.x jars with Mojang's own
published mappings, `Remap.java`), the single class `RecipeContentPayload` (plus the NeoForge marker interface it
implements on 21.5, which `run.sh` checks contains no code) from the NeoForge universal jar, and the plugin's pure
encoder classes. No NeoForge runtime, no JEI.

## Running

Needs `JAVA_HOME` = Java 25. Build the plugin first (`./gradlew build`) and pass `build/classes/java/main`.

```bash
# downloads Mojang / NeoForge / ASM jars, then one decode run per client version of versions.txt
harness/neoforge/run-all.sh <refs-dir> build/classes/java/main <work-dir>
# one version, with payload dumps from a live server (/slimefuntojei dump neoforge-jei <protocol|player>)
harness/neoforge/run.sh 26.3 <refs-dir> build/classes/java/main <work-dir> dump.bin
# 26.x dumps of a server whose search index is active (the payload contains marker books): add the server's pack;
# the client's enchantment order comes from the dump's .json sidecar, else --order <file>, else the server's own order
harness/neoforge/run.sh 26.2 <refs-dir> build/classes/java/main <work-dir> \
    --pack <world>/datapacks/slimefuntojei_index [--order client-enchantments.txt] neoforge-jei-776-….bin
# Via steps between the 1.21.x versions use the registry dumps the runs wrote (<work-dir>/<version>/out/registry.tsv):
tools/harness/via/run.sh <viaversion.jar> <viabackwards.jar> build/classes/java/main <work> \
    forward:com.viaversion.viaversion.protocols.v1_21_9to1_21_11.Protocol1_21_9To1_21_11 \
    <work-dir>/1.21.10/out/registry.tsv <work-dir>/1.21.11/out/registry.tsv 773 774 <any 26.x libraries dir>
```

`run.sh` prints `### <version> (<protocol>): PASS` only when every check passed.

## What `run.sh` checks per client version

1. `NeoForgeTables.serializers(p)` / `recipeTypes(p)` equal the client's `minecraft:recipe_serializer` and
   `minecraft:recipe_type` registries entry by entry (a NeoForge client on a vanilla connection uses its built-in
   registries; vanilla registers first and mods only append).
2. Every vanilla recipe of that jar plus generic Slimefun-like samples, encoded with the plugin encoder in that
   version's numbering, at all seven detail levels, open, all locked and mixed: decoded with NeoForge's codec, payload
   fully consumed, recipe ids unique, every serializer and recipe type as intended and in the announced type set,
   `display()` of every recipe resolves; the Slimefun samples show the machine as first lore line, the locked grid as
   nine black wool with the "Recipe locked" line under the result, the not-craftable grid as nine barriers with the
   "Obtained by" line, structured (hex colour) names, `item_name`, heads with textures on 1.21.9+, and a result above
   its item's stack size (potion ×4) that stays a stack of 4 instead of an empty slot.
3. 26.x: the plugin's search-index pack is loaded by the server's own pack repository and registry loader; samples
   with marker results decode with NeoForge's codec on registries that include those markers.
4. `out/registry.tsv` for the Via step checks.
5. With `--pack` (26.x): the given dumps decoded on a client enchantment registry that contains the server's live
   marker pack (`NeoForgeLive`, shared loader `tools/harness/client/LiveRegistry.java`); every marker book must carry
   its item's name.

NeoForge patches two codecs used inside recipe bodies (`Ingredient.CONTENTS_STREAM_CODEC`: a first VarInt of -1000
selects a custom ingredient, anything else resets the reader; `ByteBufCodecs.holderSet`: negative counts select custom
holder sets). The plugin's plain dialect never writes a negative VarInt there (the vanilla codec used here would reject
it), so on the client NeoForge takes the vanilla path for every ingredient and decodes the same values.

## Results (2026-11-29, plugin classes of the commit that adds the seven detail levels)

### NeoForge `neoforge:recipe_content`

| client | NeoForge jar | Mojang server jar (sha256) | recipes decoded (detail 0) | bytes open / all locked |
|---|---|---|---|---|
| 1.21.4 (769) | 21.4.161 | `1066970b09e9c671…` (remapped) | 1339 (9 smithing skipped by design: 1.21.4 smithing layout) | 88 886 / 89 120 |
| 1.21.5 (770) | 21.5.101 | `ae7681dadce21b6b…` (remapped) | 1351 | 89 539 / 89 773 |
| 1.21.8 (772) | 21.8.57 | `2349d9a8f0d4be2c…` (remapped) | 1385 | 92 084 / 92 318 |
| 1.21.10 (773) | 21.10.64 | `5bb64dc47379903e…` (remapped) | 1439 | 96 127 / 96 361 |
| 1.21.11 (774) | 21.11.48 | `f83b8e093865806f…` (remapped) | 1448 | 96 737 / 96 971 |
| 26.1.2 (775) | 26.1.2.130 | `cd47e7c38328f647…` | 1474, search markers decode | 98 957 / 99 191 |
| 26.2 (776) | 26.2.0.95 | `cdacdfb25898de5e…` | 1544, search markers decode | 103 469 / 103 703 |
| 26.3 (777) | 26.3.0.118 | `d052f14d7a173734…` | 1722, search markers decode | 116 903 / 117 137 |

All seven detail levels, open / all locked / mixed, passed on every version (`run.sh` per version: `PASS`). The
sizes are vanilla recipes + 8 samples, without Slimefun; a real server adds its Slimefun recipes.

Live dump: `/slimefuntojei dump neoforge-jei 776` of a Purpur 26.2 test server (Slimefun 4, search index active),
decoded with `--pack` on 26.2 / NeoForge 26.2.0.95: 1868 recipes, 35 machine-work recipes, 158 marker results, 0 name
mismatches.

NeoForge jar sha256 (first 16 hex): 21.4.161 `1d847bed89977be0`, 21.5.101 `be5409e8414d901e`, 21.8.57
`7ca66866927ec0f1`, 21.10.64 `51dc4f8418cc0c06`, 21.11.48 `95882e7dda195b8c`, 26.1.2.130 `4a09431a36c6812b`, 26.2.0.95
`6f8527ba7d83c2e3`, 26.3.0.118 `bd367011766caa4e`.

1.21.6 (771) has no JEI build for NeoForge; its registry is dumped for the Via chain only.

### Via steps 1.21.4 → 26.1 (ViaVersion / ViaBackwards 5.12.3, `f7ee2e4f…` / `e1352dd0…`)

| step | items same name / wrong / dropped | components same / wrong |
|---|---|---|
| 769>770, 770>769 | 1385 / 0 / 0, 1385 / 0 / 11 | 65 / 0 |
| 770>771, 771>770 | 1396 / 0 / 0, 1396 / 0 / 19 | 96 / 0 |
| 771>772, 772>771 | 1415 / 0 / 0, 1415 / 0 / 1 | 96 / 0 |
| 772>773, 773>772 | 1415 / 0 / 1, 1415 / 0 / 73 | 96 / 0 |
| 773>774, 774>773 | 1488 / 0 / 0, 1488 / 0 / 17 | 96 / 0 |
| 774>775, 775>774 | 1505 / 0 / 0, 1505 / 0 / 1 | 104 / 0 |

"Dropped" items are items the older client does not have; the encoder leaves them out instead of guessing.

## Not covered

- Real NeoForge game clients. On the isolated test servers, protocol-level test clients with NeoForge brands (26.1 and
  1.21.11) received the configuration-phase `minecraft:register`, the payloads before and after every recipe update,
  the tags packet of a refresh and the chat hint, and their payloads decoded with NeoForge's codec; JEI's own start
  models (N-0 … N-2b) and the one warning per login on new JEI builds are from reading decompiled code.
- NeoForge named ingredients (`neoforge-named-ingredients`) are not implemented; ingredient slots always show the plain
  base items (a Slimefun ingredient shows its vanilla base item, e.g. an iron ingot for a zinc ingot).
