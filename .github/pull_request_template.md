## What does this change?

<!-- One focused change per pull request. 每个 PR 只做一件事。 -->

## How was it tested?

<!-- Unit tests, harness runs (tools/harness), test server, client versions and loaders.
     单元测试、离线验证工具、测试服、客户端版本和加载器。 -->

## Checklist

- [ ] `./gradlew build` passes.
- [ ] Nothing creates, gives, deletes or duplicates items; transfers still conserve every item.
- [ ] `compat/verified.yml` only changed together with a passing harness run (named in the comment).
- [ ] No code copied from decompiled Slimefun, JEI, REI, loader or Minecraft sources.
- [ ] New player-facing texts are in both `lang/en_us.yml` and `lang/zh_cn.yml`.
- [ ] `CHANGELOG.md` (`## [Unreleased]`) and both READMEs are updated where behaviour, configuration or compatibility changed.
