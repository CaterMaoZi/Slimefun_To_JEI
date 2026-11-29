# Offline harness

Proves, before a release, that the bytes SlimeFunToJEI sends decode exactly as the client of each version decodes
them. The plugin only sends payloads to client versions listed in `src/main/resources/compat/verified.yml`, and an entry
may only be added there after the matching check below passed for the release build. See `docs/DESIGN.md` §12.2.

Nothing here is part of the plugin jar or of the normal Gradle build. Reference jars are downloaded into `refs/`
(git-ignored) and checked against published checksums; runs write only to `work/` (git-ignored).

Only official Mojang jars, loader jars (Fabric API, NeoForge) and the server / ViaVersion / ViaBackwards jars that the
test servers run are executed. JEI and REI jars are only read (decompiled for reference), never executed.

Planned layout:

| folder | check | `verified.yml` key it feeds |
|---|---|---|
| `client/` | decode `fabric:recipe_sync` / `neoforge:recipe_content` dumps with the client version's real codecs | `fabric-jei`, `neoforge-jei`, `neoforge-named-ingredients`, `search-markers` |
| `via/` | ViaVersion / ViaBackwards `MappingData` per step against both versions' real registries | `via-steps` |
| `search/` | the server's registry loader accepts the generated search-index pack; marker order; registry packet through Via | `datapack-formats`, `search-markers` |
| `backwards/` | recipe-book add packets through ViaBackwards 1.21.2→1.21, decoded with 1.21.1 classes | (L path evidence) |
| `server/` | every reflective member resolves on each Tier-1 server jar; our packets encode as intended with the server's codecs | (server tier evidence) |

Inputs come from `/slimefuntojei dump <target> <protocol|player>` (payload bytes plus a JSON sidecar).
