# Security policy

SlimeFunToJEI handles packets from players (JEI's "+" transfer and cheat packets, clicks on recipe-book entries) and
sends payloads where a single wrong byte disconnects a client. Please report these problems **privately**:

- any way to create, duplicate or delete items, or to move items outside the player's own inventory and crafting grid;
- any way for one player to disconnect or crash other players or the server;
- any way to make the plugin write files outside its own folders.

## How to report

Use GitHub's private vulnerability reporting: open the repository's **Security** tab and choose **Report a
vulnerability** ([direct link](../../security/advisories/new)). Please include the plugin version, the server
software and version, the client version and loader, and the steps to reproduce.

Do not open a public issue for these problems before a fixed release is available.

Normal bugs (a recipe that looks wrong, a feature that is off) can go into a normal issue.

## Supported versions

Only the latest release receives fixes.

---

# 安全策略

能复制或删除物品、能把物品移出玩家自己的背包和合成格、能让其他玩家断线或让服务器崩溃、能让插件在自己的文件夹以外写文件的问题，
请**私下报告**：打开仓库的 **Security** 页面，选择 **Report a vulnerability**（[直接链接](../../security/advisories/new)），
写明插件版本、服务端及版本、客户端版本和加载器，以及复现步骤。修复版本发布之前，请不要公开提交 issue。只有最新版本会得到修复。
