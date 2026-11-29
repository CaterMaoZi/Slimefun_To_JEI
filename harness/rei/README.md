# REI offline harness

Proves, before a release, that what the `rei` target sends is read by each client version's own Minecraft code the way
REI reads it. The display-sync body is a byte payload, so the plugin sends it only to the client protocols listed
under `rei-display-sync` in `src/main/resources/compat/verified.yml`, and a protocol may only be listed there after
`SyncCheck` passed on it for the release build (docs/DESIGN.md §12.2). The recipe-book entries are vanilla packets
(ViaVersion / ViaBackwards translate them), so `BookCheck` is evidence, not a gate.

Nothing here is part of the plugin jar or the Gradle build. Only the official Mojang server jars and the libraries
bundled in them are executed. REI, Architectury and ViaBackwards are **not** run: the few lines of their code the
checks need (Architectury's payload framing and split header, REI's `DisplaySyncPacket` codec, REI's client display
fillers, ViaBackwards' `RecipeStorage` slot rules) are rewritten in the harness from the decompiled sources listed in
`research/rei.md` §10, and every rewrite names its source.

| file | what it checks |
|---|---|
| `SyncCheck.java` + `Names.java` | the empty `roughlyenoughitems:sync_displays` body (`ReiPackets.emptyDisplaySync()`, 12 bytes), written the way Paper writes a custom payload (identifier + raw bytes). (1) **Client without REI**: the vanilla `ClientboundCustomPayloadPacket.GAMEPLAY_STREAM_CODEC` reads it as `DiscardedPayload` and consumes the body (Fabric API falls back to exactly this codec for unknown ids). (2) **Client with REI**: the channel registered the way Architectury 12+ registers every REI payload (`ByteBufCodecs.BYTE_ARRAY`), the `SplitPacketTransformer` header 3 (= whole payload), REI's `DisplaySyncPacket.STREAM_CODEC` rebuilt on the version's own `idMapper` / `ByIdMap.continuous(…, ZERO)` / `collection` / `LONG` / `StreamCodec.composite`: SET, 0 displays, version 0, nothing left over. (3) REI's encoder on the same codecs writes exactly the plugin's 12 bytes. Runs on Mojang-named 26.x jars directly and on obfuscated 1.21.x jars through Mojang's published mapping file (`Names` resolves every Mojang name, never guesses). |
| `BookCheck.java` | 26.x only (needs Mojang names at compile time). Runs the plugin's own `ReiBook` / `ReiNms` on the server classes (only the item-stack factory is the harness's; the plugin builds stacks through Bukkit) on **every recipe of the jar** plus the generic samples of `tools/harness/client`, with search markers loaded from the generated search pack by the server's registry loader. Writes the add packets (256 entries each) with `ClientboundRecipeBookAddPacket.STREAM_CODEC`, reads them back, turns every entry into what REI 26.x shows (`ClientsidedCraftingDisplay`, cooking fallback by station, stonecutter, smithing, `EntryIngredients.ofSlotDisplay`) and compares it with the recipe slot by slot (items in order, names, counts, result, station, category, time, experience). Search copies: the result's stored enchantments equal, and hash like, the book the creative tab lists for the marker (`EnchantmentHelper.createBook`) — REI compares enchanted books by that hash — with the real item's name, machine line and item model; locked variants show nine named black wool. ViaBackwards rules: no tag slot anywhere, composites of item stacks only, furnace categories that pick the right legacy serializer, stonecutting / smithing only for protocol 775+. Remove and ghost packets round-trip; ids unique and in the target's range; flags 0; no crafting requirements. |
| `run.sh` | extracts each bundler into the work folder, compiles and runs the checks, prints `### overall: PASS` only when every check of every version passed |

## Running

`JAVA_HOME` must be Java 25. Build the plugin first (`./gradlew build`) and pass `build/classes/java/main`. Server jars
are the official bundlers from Mojang's version manifest (`downloads.server`); for 1.21.x also pass that version's
`downloads.server_mappings` file after an `@`.

```bash
harness/rei/run.sh build/classes/java/main /tmp/rei-work \
    26.3=<26.3 server.jar> 26.2=<26.2 server.jar> 26.1.2=<26.1.2 server.jar> \
    1.21.11=<1.21.11 server.jar>@<1.21.11 server.txt> 1.21.10=… 1.21.8=… 1.21.6=… 1.21.5=… 1.21.4=… 1.21.3=…
```

## Results (2026-11-29, plugin classes of the commit that adds the seven detail levels; first run: the REI commit)

Server jars (official, checked against Mojang's sha1; sha256 prefix): 26.3 bundler `d052f14d7a173734`, 26.2
`cdacdfb25898de5e`, 26.1.2 `cd47e7c38328f647`, 1.21.11 `f83b8e093865806f`, 1.21.10 `5bb64dc47379903e`, 1.21.8
`2349d9a8f0d4be2c`, 1.21.6 `08abf384c48afb9e`, 1.21.5 `ae7681dadce21b6b`, 1.21.4 `1066970b09e9c671`, 1.21.3
`e153b89b02c0839c`.

| check | versions (protocol) | result |
|---|---|---|
| display sync | 26.3 (777), 26.2 (776), 26.1.2 (775) | PASS: discarded by a client without REI; SET / 0 displays / version 0, all bytes consumed with REI; REI's encoder writes the same 12 bytes |
| display sync | 1.21.11 (774), 1.21.10 (773), 1.21.8 (772), 1.21.6 (771), 1.21.5 (770), 1.21.4 (769), 1.21.3 (768), obfuscated jars + Mojang mappings | PASS, same checks |
| recipe-book entries | 26.3 | PASS: 1714 vanilla copies (827 shaped, 408 shapeless, 351 stonecutter, 116 furnace, 12 smithing) and 5 search copies (4 with locked variant), 8 add packets, largest 19 340 bytes; 35 715 checks |
| recipe-book entries | 26.2, 26.1.2 | PASS: 32 131 / 30 893 checks |

Mutation runs (not kept): an `APPEND` sync type in the plugin's bytes fails `SyncCheck` on 26.3 and 1.21.4; a marker
book at level 2 fails the creative-tab hash check of every search copy in `BookCheck`.

Byte-level facts behind the verified list beyond these jars: the REI `DisplaySyncPacket` codec is the same in every
decompiled REI 17.0.807 – 26.3.824 build (Fabric and NeoForge), and Architectury's `BufCustomPacketPayload` /
`SplitPacketTransformer` framing is the same in every build from MC 1.20.5 on (research `rei.md` §4.2, §4.5).

Not covered by this harness (needs a real client, docs/DESIGN.md §12.3): REI actually skipping its local recipe
fallback after the sync, the "Enchanted Book" collapsible group, NeoForge's one WARN line for the unknown payload on
clients without REI, and ViaBackwards turning the entries into legacy recipe lists for 1.20–1.21.1 clients. On the
isolated test servers a 26.1 REI test client received the display sync and the copies (1511 vanilla copies, 158 search
copies) as intended.
