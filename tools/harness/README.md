# Offline harness

Proves, before a release, that the bytes SlimeFunToJEI sends decode exactly as the client of each version decodes
them. The plugin only sends payloads to client versions listed in `src/main/resources/compat/verified.yml`, and an entry
may only be added there after the matching check passed for the release build. See `docs/DESIGN.md` §12.2.

Nothing here is part of the plugin jar or of the normal Gradle build. Reference jars are downloaded into `refs/`
(git-ignored) and checked against published checksums; runs write only to the work folder you pass (`work/` is
git-ignored).

Only official Mojang jars, loader classes (Fabric API's framing is re-implemented here, NeoForge's `RecipeContentPayload`
class is loaded), ASM (to rename obfuscated 1.21.x jars with Mojang's own mappings) and the server / ViaVersion /
ViaBackwards jars that the test servers run are executed. JEI and REI jars are only read (decompiled for reference),
never executed.

## The harness folders

| folder | check | `verified.yml` key it feeds |
|---|---|---|
| `tools/harness/client/` (`run.sh`: 26.x; `run-1.21.11.sh`: 1.21.11) | decode `fabric:recipe_sync` (generated, or `/slimefuntojei dump` files) with the client version's real codecs | `fabric-jei` |
| `tools/harness/via/` | ViaVersion / ViaBackwards `MappingData` per step against both versions' real registries | `via-steps` |
| `tools/harness/search/` | the server's registry loader accepts the generated search-index pack; marker order; payloads with markers decode with the client enchantment registry | `datapack-formats`, `search-markers` |
| [`harness/neoforge/`](../../harness/neoforge/README.md) | decode `neoforge:recipe_content` with NeoForge's own payload codec, 1.21.4 – 26.3 | `neoforge-jei` |
| [`harness/rei/`](../../harness/rei/README.md) | the empty REI display sync with each version's codecs; REI's view of the recipe-book copies | `rei-display-sync` |
| [`harness/forge/`](../../harness/forge/README.md) | the JEI "+" channels the server announces, as Forge / NeoForge clients read them | ("+" families) |

Inputs from a live server come from `/slimefuntojei dump <target> <protocol|player>` (payload bytes plus a JSON
sidecar). Once the search index is active (the default on 26.x after one restart), the payloads contain marker books:
pass the server's `<world>/datapacks/slimefuntojei_index` folder with `--pack` (below). The client's enchantment order
is then taken from the dump's sidecar (`"enchantments"`, written by this version's `dump`), else from `--order <file>`
(one key per line, e.g. captured by a test client), else from the server's own order.

## Running

All scripts need `JAVA_HOME` (Java 25 for 26.x jars) and take every path as an argument. "Mojang server jar" means
the official jar inside the bundler (`META-INF/versions/<v>/server-<v>.jar`), "libraries" that bundler's
`META-INF/libraries` folder. Build the plugin first (`./gradlew build`), then pass `build/classes/java/main`.

```bash
# 1. fabric:recipe_sync on one 26.x client version (also writes <work>/dumps/registry.tsv for step 3)
client/run.sh <server-26.3.jar> <libraries> build/classes/java/main <work-263> [dump.bin ...]
#    live dumps once the search index is active:
client/run.sh <server-26.2.jar> <libraries> build/classes/java/main <work-262> \
    --pack <world>/datapacks/slimefuntojei_index [--order client-enchantments.txt] fabric-jei-776-….bin
# 2. fabric:recipe_sync on 1.21.11 (renames the obfuscated jar with Mojang's server.txt through harness/neoforge/Remap.java)
client/run-1.21.11.sh <1.21.11 bundler server.jar> <1.21.11 server.txt> <asm-9.x dir> build/classes/java/main <work-2111> [dump.bin ...]
# 3. one Via step: forward (newer client) or backwards (older client)
via/run.sh <viaversion.jar> <viabackwards.jar> build/classes/java/main <work> \
    forward:com.viaversion.viaversion.protocols.v26_2to26_3.Protocol26_2To26_3 \
    <work-262>/dumps/registry.tsv <work-263>/dumps/registry.tsv 776 777 <libraries>
via/run.sh … backwards:26.3:26.2:com.viaversion.viaversion.protocols.v26_2to26_3.Protocol26_2To26_3 \
    <work-263>/dumps/registry.tsv <work-262>/dumps/registry.tsv 777 776 <libraries>
# 4. search-index pack + marker payloads on one server version
search/run.sh <server-26.3.jar> <libraries> build/classes/java/main <work-pack-263>
# 5. search-index pack on the 1.21.6 server used by TianGong
search/run-1.21.6.sh <1.21.6 bundler.jar> <server.txt> <asm-dir> build/classes/java/main <work-pack-1216>
```

NeoForge, REI and Forge: see the README in each `harness/` folder (`harness/neoforge/run.sh` takes `--pack` / `--order`
the same way for 26.x dumps).

## Results (2026-11-29, plugin classes of the commit that adds this section)

| check | input | result |
|---|---|---|
| client 777 | Mojang 26.3 (`a362163eec5d1612…`) | 1714 vanilla + 8 samples, 7 detail levels, open + locked + mixed: all decode, fully consumed; 116 451 / 120 460 bytes at level 0; compact Locked grid (levels 3+), potion ×4 result valid |
| client 776 | Mojang 26.2 (`183c0499c5f85557…`) | 1536 + 8 recipes: all decode; 103 196 / 107 205 bytes |
| client 775 | Mojang 26.1.2 (`4723380bd2a0a020…`) | 1466 + 8 recipes: all decode; 98 754 / 102 763 bytes |
| client 774 | Mojang 1.21.11 (bundler `f83b8e093865806f…`, renamed with `server.txt`) | 1440 + 8 recipes, 1.21.x wire: all decode at every level; 96 560 / 100 569 bytes |
| live dump, Fabric 776 | `/slimefuntojei dump fabric-jei 776` of a Purpur 26.2 test server (Slimefun 4) with its live index pack | 1868 recipes decode, 158 marker results, 0 name mismatches |
| live dump, Fabric 775 | payload captured by a 26.1 test client on a Purpur 26.2 server (Slimefun 5), with the client's enchantment order | 2538 recipes decode, 546 marker results, 0 name mismatches; the 4 potion results of that older build fail as expected (fixed since: `max_stack_size`) |
| via 775>776, 776>777 | ViaVersion 5.12.3 | 1506 / 1537 items and 110 / 109 components keep their names |
| via 777>776, 776>775 | ViaBackwards 5.12.3 | 1537 / 1506 items, 109 / 110 components keep their names; items the older client lacks are dropped (121 / 31) |
| via 769 … 775 | ViaVersion / ViaBackwards 5.12.3, registry dumps of `harness/neoforge` | every step both ways: 0 wrong names (see `harness/neoforge/README.md`) |
| search 101, 107, 121 | Mojang 26.1.2, 26.2, 26.3 | pack found and loaded by the server's own loader; markers apply to no item, sort after the 43 vanilla enchantments; payloads with marker results decode at every level |
| search 80 (2026-12-04) | Mojang 1.21.6, renamed with its official server mappings | all 5 representative/escaped/Unicode marker names loaded; compatible automatic world pack; no supported items, slots, effects or enchantment tags; markers follow all 42 vanilla enchantments; second write changes nothing |

## TianGong 26.3 verification (2026-12-04)

`client/FabricSplitCheck.java` runs Fabric API 0.165.0's actual `FabricSplitPacketPayload.CODEC` and
`FabricPacketMerger` against plugin-produced fragments. The small packet adapter supplies the interfaces normally
injected by mixins; the merger and its size/channel/packet-id checks are the unmodified client library classes.
Compile with the official 26.3 server jar, its libraries, the plugin classes, Fabric networking API and Fabric Loader;
run `harness.FabricSplitCheck <live-dump.bin>`.

The first-season TianGong payload passed as 4 fragments / 3,863,742 bytes. A protocol-777 connection through
ViaVersion received all four fragments consecutively, followed by the recipe-update packet. Decoding those received
bytes with the received enchantment registry order produced 5288 recipes, including 1593 marker results with zero
name mismatches. The real 26.3 client with JEI 31.18.0.117 then found “增强型工作台” and opened its JEI recipe page.

Not covered: Fabric 1.21.10 (773; the encoder writes it, but no 1.21.10 decoder exists here, so 773 is not in the
verified list), search markers inside 1.21.x payloads (not verified, so 1.21.x payloads carry none), the registry data
packet through other Via registry-rewriter chains, and real modded game clients outside the 26.3 combination above.
