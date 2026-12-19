# F3中文翻译与收藏管理 / F3 Chinese Translation & Favorites Manager

Minecraft 26.3 / 26.4 / 26.4.1 客户端模组（NeoForge 与 Fabric 双加载器）。
Client-side mod for Minecraft 26.3 / 26.4 / 26.4.1 (NeoForge & Fabric).

## 功能 / Features

- 中文用户：F3+F6 调试选项页面每行选项下方追加一行中文名称翻译（英文用户不显示）。
  Chinese users see a Chinese name line under each option row of the F3+F6 debug options screen (hidden for English users).
- 每行左侧心形收藏标记：点击置顶该选项（"收藏置顶"分组），再点取消。
  A heart mark on the left of every row pins the option to the top ("Favorites (pinned)" group); click again to unpin.
- 语言自动检测（游戏语言代码以 zh 开头即显示中文行）；行内搜索、配置档、缩放按钮与原版一致。
  Language auto-detected; search, profiles and GUI scale buttons behave like vanilla.
- 收藏数据存于 `config/f3zhfav/favorites.txt`。
  Favorites are stored in `config/f3zhfav/favorites.txt`.

## 安装 / Install

按游戏版本选择对应 jar 放入 `mods` 文件夹（仅客户端，无前置模组）：
Pick the jar matching your game version and drop it into the `mods` folder (client-side only, no prerequisites):

| 游戏版本 Game version | NeoForge | Fabric |
|---|---|---|
| 26.3 | `f3zhfav-neoforge-26.3-1.0.2.jar` | `f3zhfav-fabric-26.3-1.0.2.jar` |
| 26.4 | `f3zhfav-neoforge-26.4-1.0.2.jar` | `f3zhfav-fabric-26.4-1.0.2.jar` |
| 26.4.1 | `f3zhfav-neoforge-26.4.1-1.0.2.jar` | `f3zhfav-fabric-26.4.1-1.0.2.jar` |

## 使用 / Usage

1. 在游戏中按 F3 再按 F6 打开调试选项页面。
   Press F3 then F6 in game to open the debug options screen.
2. 点击行左侧心形收藏/取消收藏。
   Click the heart on the left of a row to pin / unpin it.

详见 `docs/使用说明_中英.txt`（中英双语）与 `docs/技术说明.txt`。
See `docs/` for detailed bilingual usage and technical notes.

## 构建 / Build

`pwsh -File tools/build.ps1 -GameVer 26.4 -Deploy`（或 `-GameVer 26.3`）；
共享代码编译一次，按版本组装 NeoForge / Fabric 两个 jar（javac + jar，无 Gradle）。
共享源码树：`src/main/java`（26.4 API）、`src/v26.3/java`（26.3 API 平行树）、`src/fabric/java`（Fabric 入口与 Mixin）。

## 许可证 / License

MIT（见 [LICENSE](LICENSE)）。

作者 Author：黑山大叔
主页 Homepage：https://space.bilibili.com/19428259
GitHub：https://github.com/heiheids