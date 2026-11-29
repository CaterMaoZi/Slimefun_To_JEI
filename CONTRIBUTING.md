# Contributing to SlimeFunToJEI

Thank you for helping! Issues and pull requests are welcome in English or Chinese (欢迎使用中文或英文).

## Reporting problems

- **Bug reports** and **compatibility reports** have issue templates. The most useful attachments are the output of
  `/slimefuntojei status` and `/slimefuntojei player <name>`, the server log from startup, and the exact versions of
  the server, Slimefun, ViaVersion / ViaBackwards, the client loader, Fabric API and JEI / REI.
- A report that a combination **works** is just as useful: nothing has been tested with real modded game clients yet,
  so every confirmed combination helps.
- Problems that let players duplicate or delete items, or disconnect other players, go through [SECURITY.md](SECURITY.md),
  not public issues.

## Development setup

- JDK 21 or newer; `./gradlew build` compiles and runs the unit tests. See "Building from source" in the README for
  the extra Gradle properties.
- Test servers, payload dumps and reference jars belong in the git-ignored folders `run/`, `dumps/`,
  `compat-cache/`, `tools/harness/work/`, `tools/harness/refs/`, `harness/*/work/` and `harness/*/refs/` (or anywhere
  outside the repository). Never commit third-party jars.
- The offline harnesses live in two roots: `tools/harness/` (Fabric JEI, Via steps, search pack) and `harness/`
  (`neoforge/`, `rei/`, `forge/`). Each folder's README says what it proves and how to run it.
- `docs/DESIGN.md` explains the architecture, the evidence behind each protocol decision and the planned work.

## Rules for code changes

1. **Never create, give, delete or duplicate items.** No recipe is registered on the server; display-only entries
   exist only in packets; the transfer only moves items and must keep every item count the same.
2. **Bytes only where verified.** A payload may only go to a (target, client protocol) pair listed in
   `src/main/resources/compat/verified.yml`. Add an entry only after the matching harness check (`tools/harness/` or
   `harness/`) passed for the build you are changing, name the run in the comment above the entry and update the
   results table of that harness README. Never edit the list to "make it work".
3. **Never break the connection.** Netty handlers must not throw. A failed feature probe switches that feature off with
   one log line; it does not disable the plugin.
4. **No Slimefun compile dependency.** Slimefun is reached through reflection (`source.slimefun`). New members go into
   the adapter's name tables and into `SlimefunSignatureTest.REQUIRED` (by name) or, when the adapter looks them up with
   exact parameter types, into `SlimefunSignatureTest.EXACT` (by descriptor).
5. **Licences.** Slimefun is GPL-3.0, and JEI, REI, Fabric, NeoForge and Minecraft have their own licences. You may read
   decompiled code to learn names and formats, but **never copy decompiled code into this repository**. The project is
   Apache-2.0 and contains only original code.
6. **Server-neutral.** Nothing specific to one server (its items, menus or texts) belongs in this plugin.
7. **Texts go into language files.** Every player-facing text needs a key in both `lang/en_us.yml` and
   `lang/zh_cn.yml`. A unit test checks that both files have the same keys. Console logs stay in English.
8. Tests: pure logic (`model`, `encode`, transfer planner, search pack, config) gets unit tests. Encoder changes need
   golden-byte tests and a fresh harness run.

## Pull requests

- Keep each pull request focused on one change and describe how you tested it (unit tests, harness, test server,
  client versions).
- Update `CHANGELOG.md` under `## [Unreleased]`, and the README (both languages) when behaviour, configuration or
  compatibility changes.
- Contributions are accepted under the Apache License 2.0 (see section 5 of the [LICENSE](LICENSE)).

## Translations

Copy `src/main/resources/lang/en_us.yml` to a new file named after the Minecraft locale (for example `de_de.yml`),
translate the values and keep every placeholder in angle brackets. Server owners can also use a translated file
without a pull request: put it into `plugins/SlimeFunToJEI/lang/` and set `language.default`.
