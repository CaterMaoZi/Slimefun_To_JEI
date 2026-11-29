# Offline harness: JEI on Forge ("+" channel families)

JEI on (Minecraft)Forge exists only up to 1.21.1 and Forge never got a recipe-sync payload, so there is no Forge payload
to decode: Forge clients get the recipe-book entries, which ViaBackwards turns into their legacy recipe list. What a
Bukkit server can still get wrong is the "+" handshake. `run.sh` proves it on the real JEI and Forge jars: the class
files are only **read** with ASM (constant pools, enum declarations, a few method bodies), never loaded or executed.

```bash
harness/forge/run.sh <refs-dir> build/classes/java/main <work-dir>     # runs fetch.sh first; prints "### forge: PASS"
```

`jars.txt` lists every jar with its Maven URL (checked against the published `.sha1`) and its family:
T1 `jei:channel` + ordinal, T2 `jei_to_server:*`, T3 `jei:*` ids, T3-Forge (all ten ids), FML (impossible), LOADER.

## Results (2026-11-29, plugin build of this commit)

58 checks, all ok (`CHANNELS OK`):

| jar | family | proven |
|---|---|---|
| JEI 15.75.0.243 Forge (1.20.1) | none | JEI on server only via `NetworkHooks.getConnectionData` (FML login handshake): "+" impossible from Bukkit |
| JEI 15.75.0.243 Fabric (1.20.1) | T1 | `PacketIdServer` ordinals 0–7 and `PacketIdClient` 0–1 = plugin constants; `jei:channel`, `jei:recipe_transfer_result_channel`; read order (2 booleans) |
| JEI 17.3.1.5 Forge (1.20.4) | T1 | ordinals 0–4, client 0; `jei:channel`; read order |
| JEI 17.3.1.5 NeoForge (1.20.4) | T2 | `jei_to_server:<enum name>` = plugin T2 ids, `jei_to_client:cheat_permission`, detection `isConnected(jei_to_server:delete_item)` |
| JEI 18.0.0.66 NeoForge (1.20.6) | T3 | its six `jei:*` ids ⊆ plugin ids, detection `jei:delete_player_item` |
| JEI 19.76.1.483 Forge (1.21.1) | T3-Forge | all ten child ids registered as incoming; detection `Channel.isRemotePresent` |
| Forge 52.1.21 (1.21.1) | loader | `NetworkInstance.isRemotePresent` = remote channels ⊇ **all** child ids |
| Forge 49.2.13 (1.20.4) | loader | `Channel.isRemotePresent` = remote channels contain the channel name |
| JEI 19.76.1.483 NeoForge / Fabric, 27.55.0.122 NeoForge, 31.23.0.130 NeoForge | T3 | ten `jei:*` ids = plugin ids; transfer codec `StreamCodec.composite` |

The common network classes of JEI 19.76.1.483 are byte-identical class files on Forge and NeoForge (39 of 39), so the
T3 body decoding already proven by the unit tests applies to Forge 1.21.1 unchanged.

## Not covered

- No real Forge client has been run ("+" round trip, cheat refusal) — live checks of `docs/DESIGN.md` §12.3.
- The ViaBackwards book → legacy recipe list conversion (the Forge recipe source) is not decoded here yet.
- JEI 16.x (1.20.2) and JEI 18.x on Forge (1.20.6) were not read; they are assumed to use T1 / T3.
