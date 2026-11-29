# Offline harness

Proves, before a release, that the bytes SlimeFunToJEI sends decode exactly as the client of each version decodes
them. The plugin only sends payloads to client versions listed in `src/main/resources/compat/verified.yml`, and an entry
may only be added there after the matching check below passed for the release build. See `docs/DESIGN.md` §12.2.

Nothing here is part of the plugin jar or of the normal Gradle build. Reference jars are downloaded into `refs/`
(git-ignored) and checked against published checksums; runs write only to `work/` (git-ignored).

Only official Mojang jars, loader jars (Fabric API, NeoForge) and the server / ViaVersion / ViaBackwards jars that the
test servers run are executed. JEI and REI jars are only read (decompiled for reference), never executed.

Layout (✓ = implemented):

| folder | check | `verified.yml` key it feeds |
|---|---|---|
| `client/` ✓ (Fabric, 26.x) | decode `fabric:recipe_sync` dumps with the client version's real codecs (NeoForge `recipe_content`: `harness/neoforge/`, Forge "+" channels: `harness/forge/`) | `fabric-jei` (`neoforge-jei`: `harness/neoforge/`) |
| `via/` ✓ | ViaVersion / ViaBackwards `MappingData` per step against both versions' real registries | `via-steps` |
| `search/` ✓ (pack + markers) | the server's registry loader accepts the generated search-index pack; marker order; payloads with markers decode with the client enchantment registry (registry packet through Via: to do) | `datapack-formats`, `search-markers` |
| `backwards/` | recipe-book add packets through ViaBackwards 1.21.2→1.21, decoded with 1.21.1 classes | (L path evidence) |
| `server/` | every reflective member resolves on each Tier-1 server jar; our packets encode as intended with the server's codecs | (server tier evidence) |

Inputs come from `/slimefuntojei dump <target> <protocol|player>` (payload bytes plus a JSON sidecar).

## Running

All scripts need `JAVA_HOME` (Java 25 for 26.x jars) and take every path as an argument. "Mojang server jar" means
the official jar inside the bundler (`META-INF/versions/<v>/server-<v>.jar`), "libraries" that bundler's
`META-INF/libraries` folder. Build the plugin first (`./gradlew build`), then pass `build/classes/java/main`.

```bash
# 1. fabric:recipe_sync on one client version (also writes <work>/dumps/registry.tsv for step 2)
client/run.sh <server-26.3.jar> <libraries> build/classes/java/main <work-263> [dump.bin ...]
# 2. one Via step: forward (newer client) or backwards (older client)
via/run.sh <viaversion.jar> <viabackwards.jar> build/classes/java/main <work> \
    forward:com.viaversion.viaversion.protocols.v26_2to26_3.Protocol26_2To26_3 \
    <work-262>/dumps/registry.tsv <work-263>/dumps/registry.tsv 776 777 <libraries>
via/run.sh … backwards:26.3:26.2:com.viaversion.viaversion.protocols.v26_2to26_3.Protocol26_2To26_3 \
    <work-263>/dumps/registry.tsv <work-262>/dumps/registry.tsv 777 776 <libraries>
# 3. search-index pack + marker payloads on one server version
search/run.sh <server-26.3.jar> <libraries> build/classes/java/main <work-pack-263>
```

## Results (2026-11-29, plugin classes of commit `5c1b0d0`, encoder unchanged since)

| check | input | result |
|---|---|---|
| client 777 | Mojang 26.3 (`a362163eec5d1612…`) | 1714 vanilla + 7 samples, 5 detail levels, open + locked: all decode, fully consumed; 116 336 / 119 613 bytes at level 0 |
| client 776 | Mojang 26.2 (`183c0499c5f85557…`) | 1536 + 7 recipes: all decode; 103 081 / 106 358 bytes |
| client 775 | Mojang 26.1.2 (`4723380bd2a0a020…`) | 1466 + 7 recipes: all decode; 98 639 / 101 916 bytes |
| via 775>776, 776>777 | ViaVersion 5.12.3 | 1506 / 1537 items and 110 / 109 components keep their names |
| via 777>776, 776>775 | ViaBackwards 5.12.3 | 1537 / 1506 items, 109 / 110 components keep their names; items the older client lacks are dropped (121 / 31) |
| search 101, 107, 121 | Mojang 26.1.2, 26.2, 26.3 | pack found and loaded by the server's own loader; markers apply to no item, sort after the 43 vanilla enchantments; payloads with 4 marker results decode at every level |
| predecessor equivalence | scratch, not in the repo | 34 422 recipe bodies (26.3 vanilla + samples, wires 774 and 777, with and without markers, 5 levels) byte-identical to the predecessor encoder |

Not covered yet: 1.21.11 (774) and older clients (needs Mojang-named 1.21.x classes), NeoForge, the registry data
packet through Via's registry rewriters (the plugin checks the rewriter rules at runtime instead), JEI's creative-tab
listing of the marker books.
