# SlimeFunToJEI

[English](README.md) | **简体中文**

一个 Paper 插件，把**粘液科技（Slimefun）配方**以及服务器上的其他所有配方显示到 **JEI**、**REI** 和**原版配方书**里。
服务器只需要装这个插件：不需要服务端模组，不需要资源包；玩家也只需要自己平时用的配方查看模组。

同时支持 **Slimefun 4**（官方版和 SlimefunGuguProject 汉化版）和 **Slimefun 5**，编译时不依赖任何一个版本。
没有安装粘液科技时，插件照样把服务器的原版配方和其他插件的配方发给 JEI。

> **状态：预发布（1.0.0 开发中）。** 发给 Fabric 版 JEI 的数据，已用 Minecraft 26.1.2、26.2、26.3 和 Fabric API
> 自带的解码代码离线读回验证；粘液科技适配层已对照 24 个粘液科技版本检查过。但**还没有用装了模组的客户端在游戏里实测**。
> 欢迎反馈哪些组合能用、哪些不能用（仓库里有专门的 issue 模板）。[兼容性](#兼容性)一节逐项列出了本版本对各客户端的支持情况。

## 目录

- [功能](#功能)
- [兼容性](#兼容性)
- [安装](#安装)
- [配置](#配置)
- [命令与权限](#命令与权限)
- [工作原理](#工作原理)
- [常见问题](#常见问题)
- [从源码构建](#从源码构建)
- [参与贡献](#参与贡献)
- [许可证](#许可证)

## 功能

从 Minecraft 1.21.2 起，服务器不再把完整配方表发给客户端。JEI 改为从各加载器专用的数据包里读取服务器配方，
而 Paper 不发这种数据包。所以在普通 Paper 服务器上，JEI 会提示服务器没有提供配方，服务器添加的配方全都看不到。
粘液科技的配方本来就不是原版配方，任何配方查看模组都从来没显示过它们。SlimeFunToJEI 自己按玩家、按客户端版本生成这些数据包。

### 在 JEI 里显示粘液科技配方

- **物品配方**：所有已启用、未隐藏且有配方的粘液科技物品。网格类机器（增强型工作台、魔法工作台、盔甲锻造台、
  古代祭坛、多方块结构）的配方保留 3×3 摆法；其他机器的配方显示为无序合成。
- **机器加工**：粘液科技机器的“输入 → 输出”配方，包括电力机器（如电动磨矿机）、多方块机器（如矿石粉碎机），
  以及其他在粘液科技指南里列出配方的机器。
- **第一行显示机器名**：结果物品名称下方第一行写明在哪里制作，例如“需在增强型工作台中制作”。
  JEI 和 REI 把所有配方都放进自带的原版分类（如“合成”），只有客户端模组才能新增“增强型工作台”这样的分类页，
  所以用这一行告诉玩家该用哪台机器。
- **未解锁**：玩家还没研究（或没有权限）的配方，合成网格里显示 9 个名为“未解锁”的黑色羊毛，不显示材料。
  结果物品照常显示，玩家仍能查到有哪些物品。玩家完成研究后，几秒内就会显示真实配方，不需要重新登录。
- **不支持合成**：没有任何机器能做出来的物品（生物掉落、地质资源等），网格里显示 9 个名为“不支持合成”的屏障，
  并写明获取方式。超过 3×3 的配方（部分附属的工作台）也这样显示，并附说明。
- **服务器全部配方**：原版配方和其他插件注册的配方也会发送（可分别关闭）。

所有文字都来自语言文件。插件自带英文和简体中文，也可以自己添加其他语言。

### 按名称搜索粘液科技物品

JEI 和 REI 只能列出客户端认识的物品。粘液科技物品其实是改了名字的原版物品，所以物品列表里没有它们，按名字也搜不到。
它们的配方虽然在 JEI 里，但被归在对应的原版物品下：比如以铁锭为底材的粘液物品，会出现在铁锭的配方里。

SlimeFunToJEI 的办法是在主世界里写一个小数据包：**每个粘液科技物品对应一个隐藏的“标记附魔”，附魔名就是物品名**。
JEI 和 REI 会为每种附魔列出一本附魔书，并且默认搜索物品提示文字，所以：

1. 在 JEI 搜索框里输入物品名，例如 `增强型工作台` 或 `Enhanced Crafting Table`，就会出现一本同名的附魔书。
2. 鼠标移到这本书上按 **R**（或左键点击）查看它怎么做，按 **U**（或右键点击）查看哪些配方用到它。
3. 配方界面里，结果看起来就是真实物品（模型、名称、说明文字都一样）。同一条配方也会以真实物品为结果再列一份。

注意：

- Minecraft 只在开服时加载附魔。插件第一次启动时写出数据包（之后被索引的粘液物品有变化时会重写），
  所以**下次重启服务器后才能搜到**。需要重启时，有 `slimefuntojei.notify` 权限的管理员会收到提示。
- 标记附魔无法获得，也无法附到物品上：它不适用于任何物品（铁砧附不上），不属于任何附魔标签
  （附魔台、战利品和村民交易都不会出现），也没有任何效果。
- 只有出现在至少一条配方里的物品才会被索引。
- 本版本中，名称搜索适用于 Minecraft 26.1.x–26.3 的 Fabric 版 JEI，且服务器需为 26.1.2、26.2 或 26.3。
  REI 也能列出这些附魔书，但在 REI 里查看它们的配方还在计划中。

### 原版配方书

粘液科技配方、机器加工和“不支持合成”条目也会加进工作台的配方书，作为**只读条目**：它们永远不会显示为可合成，
点击后只会在合成网格里显示虚影。服务器上不会注册任何配方。REI（1.21.2 及以上）以及 1.20–1.21.1 客户端上的
JEI / REI 也是从这些条目里拿到粘液科技配方的（见[兼容性](#兼容性)）。

### JEI 的“+”按钮（配方转移）

JEI 只有在认为服务器装了 JEI 时才启用“+”按钮。SlimeFunToJEI 自己处理 JEI 的转移数据包，所以“+”（以及 Shift + “+”）
可以把材料从玩家背包放进工作台或背包 2×2 合成格。

- 只会移动物品，绝不会生成或删除物品。每次转移先在副本上规划，确认每种物品的数量前后一致，出错时完整回滚。
- JEI 的作弊模式（给予物品、删除物品）一律拒绝，OP 也一样。
- 原版合成格只能合成原版配方和插件配方。粘液科技配方也可以用“+”摆好材料，但物品必须到第一行写的机器里制作。
- 其他插件可以通过 `RecipeTransferEvent` 取消转移（见[开发者接口](#开发者接口)）。

## 兼容性

### 粘液科技

| 粘液科技版本线 | 版本范围 | 状态 |
|---|---|---|
| Slimefun 4 官方版 | RC-27（2021）到当前 Dev 构建 | 支持 |
| Slimefun 4 SlimefunGuguProject 汉化版 | 2021.10 到 2026.1 | 支持 |
| Slimefun 5 | 5.0.1 到 5.3.3.x | 支持，包括 5.3.x 的服务端物品名称 |
| RC-27 之前的 Slimefun 4 / 2021.10 之前的汉化版 | | 尽量兼容（这些版本只能跑在 Minecraft 1.17 及以下，本插件本来就不支持那些服务端） |
| 改名的分支 | | 按包结构识别，通常可用 |
| 未安装粘液科技 | | 作为普通的“服务器配方 → JEI”插件工作 |

插件只通过反射访问粘液科技。单元测试会读取 24 个粘液科技版本的 class 文件（RC-26 到 Dev 1160、
汉化版 2021 到 2026.1、Slimefun 5 的 5.0.1 到 5.3.3.7），检查插件用到的每个类和方法都存在。这是静态检查，不是游戏内实测。

### 服务端

| 服务端 | 本版本 |
|---|---|
| **Paper 及其分支（Purpur、Leaf 等）26.1.x、26.2、26.3** | 主要目标，本版本的全部功能都可用。名称搜索需要 26.1.2 及以上。 |
| Paper 及其分支 1.21.11 | 配方书、REI、1.20–1.21.1 客户端、“+”转移。暂无 JEI 数据包（1.21.11 的数据包已能生成，但还没通过验证），也没有名称搜索。 |
| Paper 及其分支 1.21.3–1.21.10 | 应与 1.21.11 相同（启动时会逐项探测功能），未测试。 |
| Paper 1.20.6–1.21.1 | 能加载，但只输出一行说明日志，不启用任何功能。这些版本仍发送完整配方表，计划在 1.1 支持。 |
| Spigot、CraftBukkit、Paper 1.20.4 及更早、混合端（Arclight、Mohist 等） | 不支持。 |
| Folia | 尚未声明支持。代码只用 Folia 安全的调度器，测试通过后再声明。 |

需要 Java 21 或更高（Minecraft 26.x 服务端本身就需要 Java 25）。

### 客户端

服务器为 26.x 并装有 ViaVersion 和 ViaBackwards 时，玩家按客户端版本和配方查看模组能得到的效果：

| 客户端 | Fabric 版 JEI | NeoForge 版 JEI | Forge 版 JEI | REI（Fabric、NeoForge） | 原版 |
|---|---|---|---|---|---|
| 26.1.x、26.2、26.3 | **可用**，已离线验证，含名称搜索 | 计划中 | 不存在 Forge 版 JEI | 受限 [1][2] | **可用** |
| 1.21.11 | 计划中 [3] | 计划中 | 不存在 Forge 版 JEI | 受限 [1][2] | **可用** |
| 1.21.10 | 计划中 [3] | 计划中 | 不存在 Forge 版 JEI | **可用** [2] | **可用** |
| 1.21.5–1.21.9 | 无法实现 [4] | 计划中（1.21.5、1.21.7–1.21.9） | 不存在 Forge 版 JEI | **可用** [2] | **可用** |
| 1.21.4 | 不存在 Fabric 版 JEI | 计划中（仅登录时） | 不存在 Forge 版 JEI | 受限 [1][2] | **可用** |
| 1.21.2–1.21.3 | 不存在 JEI | 不存在 JEI | 不存在 JEI | **可用** [2] | **可用** |
| 1.20–1.21.1（经 ViaBackwards） | **可用** [5] | **可用** [5] | **可用** [5] | **可用** [5]（Forge 版 REI 只到 1.20.4） | **可用** |

1. REI 18.0.815（1.21.4）、21.11.816（1.21.11）和 26.x 各版本，会在玩家进服几秒后加载客户端自带的原版配方，
   随后丢掉服务器发来的配方书条目，其中也包括本插件的条目。阅读 REI 代码发现，在第一次配方更新之前发一个空的 REI
   显示同步包，就能关掉这个兜底。这个修复在计划中（`targets.rei.disable-local-fallback`）；本版本中，这些 REI
   版本可能在进服后不久丢失粘液科技配方。
2. 1.21.2 及以上的 REI 读取玩家的配方书，会显示本插件的条目和玩家已解锁的原版配方。未解锁原版配方的只读副本在计划中
   （`targets.recipe-book.vanilla-copies`）。
3. 编码器已经能写出 1.21.x 格式，但某个客户端版本必须先通过离线解码验证，才会收到 JEI 数据包（见[验证清单](#验证清单)）。
   1.21.10 的 Fabric 版 JEI 还需要 JEI 26.0.0.5+ 和 Fabric API 0.137.0+。
4. 1.21.5–1.21.9 的 Fabric 版 JEI（以及 1.21.10 中 26.0.0.4 及以前的构建）根本不读取服务器配方，
   而 Fabric API 在 1.21.10 之前也没有配方同步。这些版本可以用 REI。
5. ViaBackwards 会根据玩家的配方书条目，为这些客户端重建旧版完整配方表，所以各加载器上的配方查看模组都能看到本插件的只读条目。
   这一点来自阅读 ViaBackwards 的代码。在重建的配方表里，可放多种物品的格子只显示第一种；每发一批新条目，
   这些客户端上的 JEI 或 REI 都会重新加载一次。

JEI 的“+”按钮：

| JEI 版本 | “+” |
|---|---|
| Fabric、NeoForge 上的 JEI 18.x 及以上（Minecraft 1.20.6+） | **可用**（只要 JEI 有配方，见上表） |
| Forge 1.21.1 上的 JEI 19.x | 计划中 |
| JEI 15.x–17.x（1.20.1–1.20.4） | 计划中 |
| 1.20.1 的 Forge 或 NeoForge | 无法实现：那里的 JEI 只认 Forge 的登录握手，Bukkit 服务器做不到 |

任何服务器插件都做不到的事：

- 往 JEI 或 REI 的物品列表里添加新物品，或新增“增强型工作台”这样的配方分类页。这两件事都需要客户端模组。
  本插件用标记附魔书实现搜索，用提示文字第一行显示机器。
- 让 1.21 以下的客户端按名称搜到粘液科技物品（这些版本没有数据驱动的附魔）。
- 让 JEI 作弊模式给予或删除物品：本插件有意拒绝。

### ViaVersion、ViaBackwards 与代理端

- 请把 **ViaVersion**（旧版客户端还需要 **ViaBackwards**）**装在子服本身**。Via 不翻译 JEI 数据包的内容，
  所以插件借助 Via 的映射数据，自己把物品和数据组件的编号换成各客户端版本的编号。映射检查使用的是 ViaVersion 和 ViaBackwards 5.12.3。
- JEI 数据包只经过已验证的 Via 转换步骤，本版本为 26.1 ↔ 26.2 ↔ 26.3。因此 26.3 服务器可以为 26.1.x、26.2、26.3 的 Fabric 版 JEI 提供配方。
- 不装 Via 时只有与服务器同版本的客户端能进服，这些玩家的所有功能都正常。
- **BungeeCord / Velocity**：子服装了 Via 就没问题。如果 Via 只装在代理端，子服无法知道玩家真实的客户端版本，
  JEI 数据包会被关闭（编号错一个，玩家就会断线），配方书照常工作。见 `network.proxy-without-backend-via`。

### 与其他插件同时使用

- **不要和其他发送 JEI 配方数据包的插件一起用**（`fabric:recipe_sync`、`neoforge:recipe_content`，例如其他“JEI 桥接”插件），
  客户端会收到两份互相冲突的配方表。
- Geyser / Floodgate：基岩版玩家不会收到任何内容（基岩版没有 JEI，做不出来的配方书条目只会让人困惑）。
- 粘液科技的魔法护身符可能抽到标记附魔，插件会在内存中禁止这种情况（不修改 `Items.yml`）。其他从整个附魔注册表里随机抽附魔的插件，
  也可能抽到标记附魔（没有任何效果）。介意的话请关闭 `search-index`。
- 尚未测试与 ProtocolLib、packetevents 等其他 Netty 层数据包插件同时使用的情况。

## 安装

1. 使用受支持的服务端（Paper 或其分支，最好是 26.x），Java 21 及以上。
2. 从[最新发布页](../../releases/latest)下载 `SlimeFunToJEI-<版本>.jar`。每个发布都附带 `.sha256` 文件，
   可以用 `sha256sum -c SlimeFunToJEI-<版本>.jar.sha256` 校验下载的文件。
3. 把 jar 放进 `plugins/`。建议同时安装：粘液科技（任一受支持版本）；如果玩家用不同版本的客户端进服，再装 ViaVersion 和 ViaBackwards。
4. 启动服务器。插件会创建 `plugins/SlimeFunToJEI/`（`config.yml`、`lang/`），并把搜索索引数据包写到
   `<主世界>/datapacks/slimefuntojei_index/`。
5. **再重启一次**，让服务器加载搜索索引（26.1.2 及以上的服务器）。
6. 执行 `/slimefuntojei status`，确认各项功能已开启；没开启的会显示原因。

玩家只需要自己的配方查看模组，各加载器、各版本能用到什么见[客户端](#客户端)一节。26.x 的 Fabric 版 JEI 用当前任意版本的 JEI 和 Fabric API 都可以。

**更新插件**：替换 jar 后重启。`config.yml` 和 `lang/` 下的文件会保留，缺少的键使用默认值。

**升级 Minecraft 版本**：启动新版本之前，先删除 `<主世界>/datapacks/slimefuntojei_index/`；插件写出新数据包后，再重启一次。
旧版本写出的索引会在所有插件启动之前加载，格式可能和新版本不兼容。

**卸载插件**：删除 jar，再删除 `<主世界>/datapacks/slimefuntojei_index/` 并重启。数据包留着也无害，但只有插件运行时它才有用。

## 配置

配置文件是 `plugins/SlimeFunToJEI/config.yml`。每个键都有安全的默认值，删掉某个键就会恢复默认。
无法识别的键（拼写错误）会在控制台提示。`/slimefuntojei reload` 使修改生效；搜索索引相关的修改要到下次重启才生效。

标为“计划中”的键会被读取，但本版本还没有用到。

### `language`

| 键 | 默认值 | 说明 |
|---|---|---|
| `language.default` | `auto` | JEI、REI、配方书里的文字（“未解锁”“不支持合成”、机器行）以及命令消息使用的语言。`auto` 跟随粘液科技的默认语言（`zh-*` → `zh_cn`，其他 → `en_us`）。也可以填 `plugins/SlimeFunToJEI/lang/` 里的任一文件名（不带 `.yml`）。 |
| `language.per-player-messages` | `true` | 有对应语言文件时，命令消息使用执行者客户端的语言。 |

### `sources`

| 键 | 默认值 | 说明 |
|---|---|---|
| `sources.server-recipes.vanilla` | `true` | 发送原版配方。1.21.2 及以上的 JEI 只显示服务器发来的配方，关掉后 JEI 里就没有原版配方了。 |
| `sources.server-recipes.plugin-recipes` | `true` | 发送其他插件注册的配方。 |
| `sources.server-recipes.exclude-namespaces` | `[]` | 永不发送的配方命名空间，例如 `[someplugin]`。 |
| `sources.slimefun.enabled` | `true` | 是否读取粘液科技。 |
| `sources.slimefun.item-recipes` | `true` | 所有已启用、未隐藏的粘液科技物品的配方。 |
| `sources.slimefun.machine-recipes` | `true` | 粘液科技机器的“输入 → 输出”配方。 |
| `sources.slimefun.grid-recipe-types` | 5 种网格类型 | 以 3×3 有序配方发送的配方类型：`slimefun:enhanced_crafting_table`、`slimefun:magic_workbench`、`slimefun:armor_forge`、`slimefun:ancient_altar`、`slimefun:multiblock`。附属的网格类配方类型也加在这里。 |
| `sources.slimefun.unsupported-entries` | `true` | 为没有机器能制作的物品显示“不支持合成”条目。 |
| `sources.slimefun.display-only-input-machines` | `[]` | 机器 ID 列表。这些机器列出的配方没有真实输入（凭空产出），显示为“不支持合成”。 |
| `sources.slimefun.exclude-items` | `[]` | 永不显示的粘液科技物品 ID，可用 `*` 通配（如 `[DEBUG_*]`）。 |
| `sources.slimefun.exclude-addons` | `[]` | 附属插件名列表，这些附属的物品永不显示。 |
| `sources.slimefun.lock-unresearched` | `true` | 玩家未研究（或没有权限）的配方显示“未解锁”网格。 |
| `sources.slimefun.respect-locked-item-groups` | `false` | 玩家尚未解锁的锁定物品组里的物品也一并锁定。 |
| `sources.slimefun.build-delay-ticks` | `40` | 粘液科技注册完物品后，等待多少 tick 再生成配方数据。 |
| `sources.slimefun.registry-check-seconds` | `30` | 粘液科技物品数量变化时（附属晚注册）重新生成。`0` = 关闭。 |
| `sources.slimefun.per-player-language` | `false` | **计划中**：按每个玩家的 Slimefun 5 语言显示配方文字。 |

### `targets`

| 键 | 默认值 | 说明 |
|---|---|---|
| `targets.fabric-jei.enabled` | `true` | 向 Fabric 版 JEI 发送 `fabric:recipe_sync`。 |
| `targets.fabric-jei.brands` | `[fabric]` | 选中此目标的客户端标识（brand，不区分大小写，包含即匹配）。 |
| `targets.fabric-jei.protocols` | `default` | `default` = 所有已验证的客户端协议号；填列表（如 `[776, 777]`）可缩小范围，但不会加入未验证的协议号。 |
| `targets.neoforge-jei.*` | | **计划中**：NeoForge 版 JEI（`enabled`、`brands`、`protocols`、`config-phase-register`、`refresh-protocol-770`、`named-ingredients`）。 |
| `targets.recipe-book.enabled` | `true` | 原版配方书里的只读条目（也是 REI 和 1.20–1.21.1 客户端的配方来源）。 |
| `targets.recipe-book.vanilla-clients` | `true` | 也向原版客户端和标识未知的客户端发送条目。 |
| `targets.recipe-book.vanilla-copies` | `auto` | **计划中**：玩家未解锁的原版配方的只读副本（`off`、`legacy`、`auto`、`all`）。 |
| `targets.recipe-book.chunk-size` | `256` | 每个配方书数据包的条目数。 |
| `targets.recipe-book.legacy-chunk-size` | `2048` | 1.21.2 以下客户端每个数据包的条目数（这些客户端每收到一个包，JEI/REI 就重载一次，所以包要少而大）。 |
| `targets.recipe-book.skip-bedrock` | `true` | 不向基岩版玩家（Geyser / Floodgate）发送条目。 |
| `targets.rei.disable-local-fallback` | `true` | **计划中**：[客户端](#客户端)注 1 里说的空 REI 显示同步包。 |
| `targets.rei.search-copies` | `true` | **计划中**：以搜索标记书为结果的配方书副本，让 REI 对搜到的附魔书也能“查看配方”。 |
| `targets.allow-unverified-protocols` | `false` | **不安全**。也向未通过离线解码验证的客户端版本发送数据包。错一个字节玩家就会断线，仅供测试。 |

### `payload`、`network`

| 键 | 默认值 | 说明 |
|---|---|---|
| `payload.max-bytes` | `1000000` | 单个数据包的大小上限（客户端和代理端会拒绝超过 1 MiB 的自定义数据包；最大 `1040000`）。配方多到超限时，先省略细节（材料说明文字、头颅、附魔光效），再省略机器加工配方。 |
| `payload.refresh-cooldown-seconds` | `5` | 同一玩家两次刷新的最短间隔（每次刷新都会让该客户端的 JEI 重载）。 |
| `network.proxy-without-backend-via` | `block` | 在 BungeeCord / Velocity 后面且本服没装 ViaVersion 时：`block` = 不发 JEI 数据包（配方书照常）；`allow` = 把所有客户端都当作本服版本（只有所有玩家确实用这个版本时才可设置）。 |
| `network.max-via-steps` | `8` | 为一个客户端版本换算编号时，最多经过几步 ViaVersion / ViaBackwards 转换。 |

### `search-index`、`transfer`、`hints`、`debug`

| 键 | 默认值 | 说明 |
|---|---|---|
| `search-index.enabled` | `true` | 写出标记附魔数据包（见[按名称搜索](#按名称搜索粘液科技物品)）。 |
| `search-index.real-results` | `true` | 除了以标记书为结果的副本，每条配方也保留以真实物品为结果的版本。关闭后只有标记书有这条配方。 |
| `search-index.guard-talisman` | `true` | 不让粘液科技的魔法护身符抽到标记附魔（只在内存里修改）。 |
| `transfer.enabled` | `true` | JEI 的“+”按钮。 |
| `transfer.cooldown-ms` | `150` | 同一玩家两次转移的最短间隔。 |
| `transfer.pinned-items` | `[]` | “+”永不移动的粘液科技物品 ID（例如被其他插件固定在某个格子里的物品）。 |
| `hints.neoforge-sync-warning` | `true` | **计划中**（NeoForge 版 JEI）：每次登录告诉玩家一次，JEI 那条“服务器未提供配方”的提示可以忽略。 |
| `debug` | `false` | 记录每个玩家的判定过程。 |

### 语言文件

`plugins/SlimeFunToJEI/lang/en_us.yml` 和 `zh_cn.yml` 在第一次启动时复制出来，之后不会被覆盖。文件使用
[MiniMessage](https://docs.advntr.dev/minimessage/format.html) 格式，`<machine>` 这类占位符请原样保留。
缺少的键先回退到 jar 里同语言的文件，再回退到英文。要新增语言，复制一个文件并改名（如 `zh_tw.yml`），
再设置 `language.default: zh_tw`。`recipe.*` 下的键是配方查看模组里显示的文字：改 `recipe.locked-name` 可以重命名“未解锁”，
改 `recipe.crafted-in` 可以修改机器行，依此类推。

## 命令与权限

`/slimefuntojei`（别名 `/sf2jei`、`/sfjei`），支持 Tab 补全。

| 命令 | 权限 | 作用 |
|---|---|---|
| `/slimefuntojei` 或 `help` | `slimefuntojei.command` | 帮助。 |
| `/slimefuntojei status` | `slimefuntojei.command.status` | 服务端、粘液科技和 Via 的识别结果；每项功能是否开启及原因；每个客户端版本的上次构建结果；在线玩家的加载器、版本和收到的目标。 |
| `/slimefuntojei player <玩家>` | `slimefuntojei.command.player` | 某个玩家的识别结果：客户端标识、加载器、版本、客户端声明的通道，以及每个目标“已发送”或未发送的原因。 |
| `/slimefuntojei reload` | `slimefuntojei.command.reload` | 重新加载 `config.yml` 和语言文件，重启各服务并重建配方数据。 |
| `/slimefuntojei rebuild` | `slimefuntojei.command.reload` | 立即重建配方数据。 |
| `/slimefuntojei refresh <玩家\|*>` | `slimefuntojei.command.refresh` | 重新发送配方数据（即使没有变化）。 |
| `/slimefuntojei dump <目标> <协议号\|玩家>` | `slimefuntojei.command.dump` | 把实际发送的数据包字节和一份 JSON 说明写到 `plugins/SlimeFunToJEI/dumps/`，用于报告问题和离线解码。 |

| 权限 | 默认 | 说明 |
|---|---|---|
| `slimefuntojei.admin` | OP | 所有命令和管理员提示。 |
| `slimefuntojei.command`（及 `.status`、`.player`、`.reload`、`.refresh`、`.dump`） | OP | 上表中的命令。 |
| `slimefuntojei.notify` | OP | 管理员提示，例如“搜索索引已更新，需要重启”。 |
| `slimefuntojei.sync` | 所有人 | 接收配方数据（JEI 数据包和配方书条目）。去掉此权限即可排除某个玩家。 |
| `slimefuntojei.transfer` | 所有人 | 使用 JEI 的“+”按钮。 |

## 工作原理

本节面向服主和贡献者，说明协议层面的做法。完整细节及每条结论的依据见 [`docs/DESIGN.md`](docs/DESIGN.md)（英文）。

### 1.21.2 起配方查看模组从哪里拿配方

| 来源 | 读取方 |
|---|---|
| `fabric:recipe_sync`（Fabric API 0.137.0+，Minecraft 1.21.10+） | Fabric 版 JEI |
| `neoforge:recipe_content`（NeoForge 21.4+，Minecraft 1.21.4+） | NeoForge 版 JEI |
| 原版配方书数据包 | 原版配方书、REI 17+ |
| 完整配方表（Minecraft 1.21.1 及以下） | 各加载器上的 JEI、REI 等 |

Paper 不发送前两种。SlimeFunToJEI 的做法：

1. **收集**：在主线程读取所有 Bukkit 配方（原版数据包配方和插件配方），并通过反射适配层读取粘液科技的物品配方和机器加工配方。
   适配层根据粘液科技插件的主类判断是 Slimefun 4 还是 Slimefun 5 的包结构。Slimefun 5.3+ 在服务端只存物品 ID，
   在自己的数据包处理器里按玩家翻译名称，而这个处理器不管本插件的数据包，所以适配层自己渲染这些名称。
2. **编码**：在异步线程里，为每个在用的客户端版本编码一次。每条可锁定的配方编码两份（正常和“未解锁”），
   每个玩家的数据包只是把每条配方的对应版本拼起来。如果超过 `payload.max-bytes`，就逐级省略细节。
3. **发送**：通过 Netty 处理器（`slimefuntojei`，位于 Paper 的 `packet_handler` 之前），在每个原版配方更新包之前写入 JEI 数据包。
   已阅读代码的各个 JEI 构建启动方式不同，这个顺序对它们都适用。配方书条目紧跟在原版配方书之后发送。
4. **刷新**：每 2 秒检查一次每个玩家的研究进度（粘液科技的研究事件只当作提示，因为有些解锁方式不触发事件），
   每 30 秒检查一次权限。有变化时，玩家先收到新的数据包，再收到一次配方更新包，让 JEI 重新加载。冷却时间（5 秒）限制刷新频率。

### 数字编号与验证清单

JEI 数据包里是物品和数据组件的数字编号，而 **ViaVersion 不翻译自定义数据包**。所以插件为每个客户端版本建立编号表：
与服务器同版本的客户端直接用服务器注册表，其他版本沿协议路径使用 ViaVersion/ViaBackwards 的映射数据。
每个换算出的编号都按名称核对；客户端不认识的物品直接丢弃，绝不猜测。标签一律展开成物品列表，因为客户端没有的标签会导致断线。

<a id="验证清单"></a>
**验证清单。** 错一个字节玩家就会断线。jar 里的 `compat/verified.yml` 列出了哪些客户端版本的数据包已**用该版本 Minecraft 自己的解码代码**读回通过
（离线工具在 [`tools/harness/`](tools/harness/README.md)），以及已检查过的 Via 转换步骤和数据包格式。
数据包只发给这些版本。`/slimefuntojei status` 会显示哪些版本已开启。`targets.allow-unverified-protocols` 可以绕过清单，仅供测试。

### 配方书条目

只读的 `RecipeBookAdd` 条目，ID 从 1,000,000 开始（服务器自己的配方 ID 很小），显示为不需要任何材料条件的工作台配方。
玩家点击这些条目时，插件拦截请求，回复一个虚影配方，服务器根本收不到。玩家的锁定状态变化时，先移除再重新添加变化的条目
（REI 不按 ID 去重）。对 1.21.2 以下的客户端，ViaBackwards 把这些条目转换成旧版完整配方表，1.20–1.21.1 的 JEI 和 REI 就是这样看到粘液科技配方的。

### 搜索索引

`<主世界>/datapacks/slimefuntojei_index/` 中每个被索引的粘液物品对应一个附魔，位于
`data/slimefuntojei/enchantment/zz_sf2jei/sf/<id>.json`：描述 = 物品名，不适用于任何物品，不属于任何标签，权重 1，最高 1 级，没有效果。
`zz_` 前缀让标记附魔排在所有原版附魔之后，原版附魔的网络编号不会变。数据包以原子方式写入，只在内容变化时写，
只针对验证清单里的数据包格式，并且不会碰其他数据包。在 JEI 数据包里，结果物品有标记附魔的配方会多一份以标记书为结果的副本，
外观与真实物品相同；材料格同时接受真实物品和标记书。

### 配方转移

插件注册 JEI 的上行通道（`jei:recipe_transfer` 及其变体），JEI 因此启用“+”。转移数据包按严格规则解码（大小、格子和数量上限，
不允许多余字节），并且只在原版工作台或玩家自己的 2×2 合成格中接受。规划器在副本上重现 JEI 服务端的算法，并证明每种物品的数量不变；
结果只写入规划好的格子，出错时完整回滚。作弊数据包一律回复“没有作弊权限”，并重新同步背包。

## 常见问题

#### JEI 提示“服务器未提供配方”，或者看不到粘液科技配方

执行 `/slimefuntojei player <玩家>`，看 JEI 那一行：
- *brand ...*：客户端没有报告 Fabric 标识（见 `targets.fabric-jei.brands`）；
- *protocol ... not verified*：本版本不向这个客户端版本发送 JEI 数据包（见[客户端](#客户端)）；
- *no permission slimefuntojei.sync*：该玩家被排除了。

还要确认玩家装了 Fabric API（Fabric 版 JEI 通过它读取配方）；群组服务器要在子服上装 Via；`/slimefuntojei status` 里 JEI 目标为开启状态。

#### 搜不到物品

索引在开服时加载：插件第一次写出索引后，以及每次收到“搜索索引已更新”提示后，都要重启一次。`/slimefuntojei status` 会显示搜索索引的状态
（例如在尚未覆盖的 Minecraft 版本上显示 “not written: data pack format ... is not verified”）。只有出现在配方里的物品才会被索引。
如果玩家关掉了 JEI 的提示文字搜索，在搜索内容前加 `#`。

#### 能用 `/minecraft:reload` 加载索引或让修改生效吗？

不能。附魔只在开服时加载，索引必须重启才生效。在 Paper 上，`/minecraft:reload` 还会丢掉其他插件用代码注册的配方，
直到这些插件重新注册（通常要等下次重启）。如果有人执行了，SlimeFunToJEI 会发现配方表变了，约 5 秒后重建数据。
也不支持重载插件（`/reload`、插件管理器），请重启服务器。

#### 玩家已经研究了，JEI 里还是“未解锁”

几秒内会刷新（每 2 秒检查一次，加上 5 秒冷却）。`/slimefuntojei refresh <玩家>` 可以强制刷新。其他插件不触发事件的解锁也会被定时检查发现。

#### 为什么 JEI 把粘液科技配方放在“合成”分类，而不是“增强型工作台”？

分类由客户端模组定义，服务器无法新增。结果物品名称下方第一行会写明机器。

#### REI 进服几秒后粘液科技配方消失了

这是 REI 18.0.815、21.11.816 和 26.x 各版本的本地配方兜底造成的（见[客户端](#客户端)注 1），应对措施在计划中。

#### NeoForge 版 JEI 什么都不显示

NeoForge 版 JEI 的支持在计划中，本版本还没有。经 ViaBackwards 进服的 NeoForge 1.20–1.21.1 客户端已经可以通过配方书看到配方。

#### 旧版客户端（1.20–1.21.1）卡顿，或 JEI 频繁重载

这些客户端每收到一批配方书条目，JEI/REI 就会重载一次。调大 `targets.recipe-book.legacy-chunk-size`（批次更少、更大），
或调大 `payload.refresh-cooldown-seconds`。

#### 玩家进服时被断开连接

这不应该发生，请提交 bug 报告。附上 `/slimefuntojei status`、`/slimefuntojei player <玩家>`（尽量在断线前执行）、
客户端日志以及 `/slimefuntojei dump fabric-jei <玩家>` 的结果。请保持 `targets.allow-unverified-protocols` 关闭。

#### 玩家能用 JEI 作弊吗？

不能。给予、删除和作弊模式数据包对所有人都拒绝，包括 OP。“+”只会移动玩家已有的物品。

#### 插件会修改粘液科技数据或世界吗？

不保存任何玩家数据。在插件文件夹以外，插件只写入搜索索引数据包（在它自己的文件夹里）。魔法护身符保护只在内存里修改粘液科技的设置。
插件不发起任何网络连接，也不收集任何统计数据。

### 开发者接口

`io.github.slimefuntojei.api.RecipeTransferEvent` 在“+”移动物品之前、在玩家所在线程上触发。取消它即可拒绝本次转移（新手教程、小游戏、锁定的背包等）：

```java
@EventHandler
public void onTransfer(RecipeTransferEvent event) {
    if (inTutorial(event.getPlayer())) event.setCancelled(true);
}
```

在你的 `plugin.yml` 里加上 `softdepend: [SlimeFunToJEI]`，并以 `compileOnly` 方式依赖本插件的 jar。

## 从源码构建

需要 JDK 21 或更高版本，别的都不用装：Gradle 由 wrapper 自带，粘液科技也不是构建依赖。

```bash
./gradlew build
```

插件 jar 位于 `build/libs/SlimeFunToJEI-<版本>.jar`。`build` 同时会运行单元测试。

| 参数 | 用途 |
|---|---|
| `-Pversion=1.2.3` | 设置版本号（发布流程会传入标签版本）。 |
| `-PpaperApi=<坐标>` | 针对其他 Paper API 编译，例如 `1.21.11-R0.1-SNAPSHOT`。 |
| `-PpaperApi=26.3.build.265-stable -PapiJvm=25` | 针对 Java 25 的 API 编译（需要 JDK 25），生成的 class 仍是 Java 21。 |
| `-PcompatDir=<目录>` | 存放粘液科技参考 jar 的目录，用于签名检查测试（不设置时跳过）。 |

jar 以 Paper API 1.20.6（能加载的最低版本）和 `--release 21` 构建。服务端内部全部通过反射和功能探测访问，
所以同一个 jar 能在所有受支持的版本上运行。CI 还会针对 Paper API 1.21.11 和 26.3 编译并测试。

离线验证工具（`tools/harness/`）不属于 Gradle 构建。它用官方 Minecraft jar 和 Fabric API 的解码代码读回导出的数据，`compat/verified.yml` 的条目就是由它得出的，
见[它的说明](tools/harness/README.md)（英文）。

### 发布

发布由 GitHub Actions 完成（[`.github/workflows/release.yml`](.github/workflows/release.yml)）：

1. 对候选版本运行验证工具，确认 `src/main/resources/compat/verified.yml` 与结果一致。
2. 在 [`CHANGELOG.md`](CHANGELOG.md) 中把 `## [Unreleased]` 改为 `## [x.y.z] - YYYY-MM-DD` 并提交。
3. 打标签并推送：`git tag vX.Y.Z && git push origin vX.Y.Z`。

工作流会检查标签格式，用 `-Pversion=x.y.z` 构建并测试，然后发布 GitHub Release，附上 jar、对应的 `.sha256` 文件，
并以更新日志中该版本的内容作为发布说明。带后缀的标签（如 `v1.1.0-beta.1`）会发布为预发布版本。

## 参与贡献

欢迎提交 bug 报告、兼容性报告（“在某某环境下能用”）和 Pull Request。请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。
能让玩家复制物品或让其他玩家断线的问题，请按 [SECURITY.md](SECURITY.md) 私下报告。

## 许可证

[Apache License 2.0](LICENSE)，另见 [NOTICE](NOTICE)。

SlimeFunToJEI 是独立项目，与 Slimefun、JEI、REI、Fabric、NeoForge、Minecraft Forge、PaperMC、ViaVersion、ViaBackwards、
Mojang Studios 及 Microsoft 均无关联，也未获得其认可。本项目不包含上述项目的任何代码，只在运行时通过反射访问粘液科技和服务端内部。
