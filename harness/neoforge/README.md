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
   version's numbering, at all five detail levels, open, all locked and mixed: decoded with NeoForge's codec, payload
   fully consumed, recipe ids unique, every serializer and recipe type as intended and in the announced type set,
   `display()` of every recipe resolves; the Slimefun samples show the machine as first lore line, the locked grid as
   nine black wool with the "Recipe locked" line under the result, the not-craftable grid as nine barriers with the
   "Obtained by" line, structured (hex colour) names, `item_name`, heads with textures on 1.21.9+.
3. 26.x: the plugin's search-index pack is loaded by the server's own pack repository and registry loader; samples
   with marker results decode with NeoForge's codec on registries that include those markers.
4. `out/registry.tsv` for the Via step checks.

NeoForge patches two codecs used inside recipe bodies (`Ingredient.CONTENTS_STREAM_CODEC`: a first VarInt of -1000
selects a custom ingredient, anything else resets the reader; `ByteBufCodecs.holderSet`: negative counts select custom
holder sets). The plugin's plain dialect never writes a negative VarInt there (the vanilla codec used here would reject
it), so on the client NeoForge takes the vanilla path for every ingredient and decodes the same values.

## Results (2026-11-29, plugin build of this commit)

### NeoForge `neoforge:recipe_content`

| client | NeoForge jar | Mojang server jar (sha256) | recipes decoded (detail 0) | bytes open / all locked |
|---|---|---|---|---|
| 1.21.4 (769) | 21.4.161 | `1066970b09e9c671…` (remapped) | 1338 (9 smithing skipped by design: 1.21.4 smithing layout) | 88 771 / 88 965 |
| 1.21.5 (770) | 21.5.101 | `ae7681dadce21b6b…` (remapped) | 1350 | 89 424 / 89 618 |
| 1.21.8 (772) | 21.8.57 | `2349d9a8f0d4be2c…` (remapped) | 1384 | 91 969 / 92 163 |
| 1.21.10 (773) | 21.10.64 | `5bb64dc47379903e…` (remapped) | 1438 | 96 012 / 96 206 |
| 1.21.11 (774) | 21.11.48 | `f83b8e093865806f…` (remapped) | 1447 | 96 622 / 96 816 |
| 26.1.2 (775) | 26.1.2.130 | `cd47e7c38328f647…` | 1473, search markers decode | 98 841 / 99 035 |
| 26.2 (776) | 26.2.0.95 | `cdacdfb25898de5e…` | 1543, search markers decode | 103 353 / 103 547 |
| 26.3 (777) | 26.3.0.118 | `d052f14d7a173734…` | 1721, search markers decode | 116 787 / 116 981 |

All five detail levels, open / all locked / mixed, passed on every version (`run-all.sh`: `### overall: PASS`). The
sizes are vanilla recipes + 7 samples, without Slimefun; a real server adds its Slimefun recipes.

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

- No real NeoForge client has been run: the JEI start models (N-0 … N-2b), the configuration-phase
  `minecraft:register`, the one warning per login on new JEI builds and the refresh through `ClientboundUpdateTagsPacket`
  are from reading decompiled code. They need the live checks of `docs/DESIGN.md` §12.3.
- NeoForge named ingredients (`neoforge-named-ingredients`) are not implemented; the plain dialect is used everywhere.
