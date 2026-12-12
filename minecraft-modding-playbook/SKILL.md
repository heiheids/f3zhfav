---
name: minecraft-modding-playbook
description: 写、调、移植 Minecraft 模组的实战手册，专治「编译通过但功能不工作」。覆盖 26.x 提取式渲染与 gizmo、SDL 输入常量、HUD 投影、NeoForge 双总线、payload 网络、跨版本判代际、分层验证与反验证、Windows 编码与 Gradle 陷阱。触发词：Minecraft 模组 / Fabric / NeoForge / Mixin / Loom / ModDevGradle / 1.21.1 / 26.1 / 26.2 / 26.3 / gizmo / 按键没反应 / 界面空白 / 渲染不出来 / 移植 / 不生效但不报错 / 无异常退出。
whenToUse: 接手或新建一个 Minecraft 模组工程、加一个会画东西或收输入的功能、把模组搬到另一个游戏版本或另一个加载器、诊断"没反应/看不见/数字不对"、交付前自检。
---

# Minecraft 模组实战手册

这不是教程，是**结论集**。

这里只收两类东西：**会静默失效的坑**，和**能验证结论的方法**。
凡是报错型的错误，编译器自己会教你，不占篇幅。

> 判据（决定一段话该不该留在这里）：
> 如果它既不能抄成代码，也不能抄成命令，还不能当判据查表 —— 删掉。

材料来源：7 个真实工程（1.20.1 → 26.3，Fabric + NeoForge 双加载器）的实战记录。

**证据等级**（用在 `silent-failures.md` 与 `refuted.md` 的逐条结论上）：

```
[实机]  真机跑过    >  [字节码] 反编译确认  >  [文档] 官方说明  >  [推断] 无直接证据
```

**没有标等级的，是「用本 skill 的工具当场可复现」的**（跑一次 `api_probe.py` / `javap`
就能验，或一条命令就能看到）—— 这类在 `client-rendering.md` / `porting.md` /
`networking-events.md` 里占多数，因为它们的正确性由 `scripts/api_probe.py` 保证，
不必逐条标注。

**标了 `[未验证]` / 在 `refuted.md` 的「已知未验证清单」里的，不要当结论用。**

---

## Rule 0 — 不要重新推导已经写下来的东西

按成本递降走，**一有答案就停**：

1. **工程根目录有 `mod_context.md` 吗？** 有就是答案：mod id、加载器、MC 版本、Java 版本、
   构建坐标、已验证/未验证清单。没有就补一份（模板见 `references/architecture.md`）。
2. **有 `minecraft-mod-dev` skill 吗？** 版本坐标矩阵、Loom/ModDevGradle 版本、混淆分界线、
   官方参考工程 URL 在那边。**本 skill 不重复那张表**，只讲「这个版本的代码该写成什么样」。
3. **本 skill 的 `references/` 里有对应章节吗？** 先看下面的「五类不生效」索引归到哪一类，
   再看「文件表」决定读哪个文件。
   **用 grep 搜版本号或 API 名，不要通读** —— 通读一个 300 行的文件比 grep 一次贵 50 倍。
4. **类名/签名的问题，问 jar，不要问网页。** 见「工具」一节。
5. 以上都没有，才上网。优先 `raw.githubusercontent.com` 上的官方模板与 primer，不要搜教程。

两条禁令：

- **不要每个会话开头重跑环境探测。** 机器的 JDK/Gradle/实例路径是按机器而不是按会话的。
- **不要用「我记得 26.x 是这样的」写代码。** 相邻版本会静默改名
  （`collectPerFrameGizmos` → `collectPerFrameRenderThreadGizmos`，发生在 26.1 → 26.2），
  没有任何编译期提示。

---

## 十条铁律

前六条来自「编译通过、自检全绿、游戏里不能用」的那类事故 —— 它们占用了绝大部分调试时间。

1. **编译通过 ≠ 能跑；能跑 ≠ 跑对。** 渲染与输入类异常经常被上层吞成一条 warn。
2. **「不生效」先打原始值，再猜原因。** 在入口无条件打印 `key()`、`button()`、坐标、计数。
   看到原始值的那一瞬间，一半的坑自己现形。
3. **没有异常不等于成功。** 必须有数值日志 / 截图 / 断言，三者之一。
4. **断言必须能变红。** 改坏被测逻辑 → 目标断言变红且只有它变红 → 还原 → 复绿。
   从来没红过的断言约等于没有断言，而且更危险，因为它给了「已验证」的错觉。
5. **期望值写死数字**，绝不引用被测代码自己的常量（否则是 `gained == gained`）。
6. **每加一个 mixin，启动一次。** 开发期一律 `require = 1`（或 `defaultRequire: 1`）；
   `require = 0` 会让「目标写错」和「行为从未发生」无法区分。
7. **诊断/统计代码出 bug 的代价，只能是「这一窗口没数据」，不能是玩家退出游戏。**
   跑在 tick 循环里的非核心逻辑整体包 `try/catch/finally`，`finally` 里重置窗口状态。
8. **聚合键用值，不用对象身份。** `IdentityHashMap` + `BlockEntity#getType()` 会让分组数
   单调增长，最后从 tick 循环抛 NPE 崩服。
9. **节拍用单调递增的 tick 计数**（`server.getTickCount()`），不用世界时钟/维度时钟 ——
   下界与末地的 `has_fixed_time: true` 让它恒为 0，功能只在主世界正常。
10. **任何删除/移动之前，先打印解析后的绝对路径。** 用路径变量拼 `Remove-Item -Recurse` 曾
    一次删掉两个工程目录和两个交付包。

---

## 先判代际，再动代码

判错代际 = 多写 4 遍架构级重写。实际数据：26.3 → 26.2 只改 2 处、
26.3 → 26.1 是几组机械重命名，**业务逻辑零改动**；26.3 → 1.21.1 是渲染层整体重写。

```
上一代：1.20.x / 1.21.1 / 1.21.11      无 gizmo，立即式 GUI（render/GuiGraphics），GLFW 输入
新一代：26.1 / 26.2 / 26.3             有 gizmo，提取式 GUI（extractRenderState），26.3 起 SDL 输入
```

四条硬分界线（逐条用真实 jar 核过，容易记错）：

| 分界 | 位置 | 记错成 |
|---|---|---|
| `ResourceLocation` → `Identifier` | **1.21.11** | 26.1（错）、1.21.9（错） |
| 取消混淆 + Java 25 + 构建脚本变形 | **26.1** | 1.21.11 |
| 提取式 GUI（`GuiGraphicsExtractor`）+ gizmo | **26.1**（26.1 起就有） | 26.3（错） |
| SDL 输入（GLFW 常量失效） | **26.3** | 26.1（错） |

⚠ **1.21.11 仍然混淆。** 改名（1.21.11）与取消混淆（26.1）是两件独立的事。

⚠ **别把「26.3 的改动」全算到 26.3 头上。** 提取式 GUI 与 gizmo 在 **26.1** 就已落地
（26.1 的 jar 里有 `net.minecraft.client.gui.GuiGraphicsExtractor`、有 `net.minecraft.gizmos`、
没有 `GuiGraphics`）。真正的分界是：

- **26.1 → 26.2**：`Gui` 对象重组（`gui.screen()` / `gui.hud.getChat()`）+
  gizmo 收集器改名
- **26.2 → 26.3**：**SDL 输入** + `KeyEvent#scancode()` 删除、`keycode()`/`shortcutKey()` 加入

> 也就是说：**26.1 → 26.2 的改动面比 26.2 → 26.3 大**（GUI 重组 + 收集器改名），
> 26.2 → 26.3 只有 `KeyEvent` 一组访问器变化。

`26.1 / 26.2 / 26.3` 之间的差异只有个位数（见 `references/porting.md` 的完整表）；
**同一 MC 版本的 Fabric ↔ NeoForge 是同代**，只是注册方式不同，渲染/物品/方块 API 一致。

> 判代际的最快手段：`python scripts/api_probe.py <jar> --package gizmos`。
> 有 `net.minecraft.gizmos` 就是新代。答案：26.1/26.2/26.3 都有。

---

## 五类「不生效」，先归到哪一类再查

这是本 skill 的核心索引。**先归类，再翻文档**，不要因为症状熟悉就直接改代码。

| 类 | 典型症状 | 去哪查 |
|---|---|---|
| **A. 命名/常量错** | 按键没反应、鼠标点击全丢、字段找不到符号 | `silent-failures.md` §A |
| **B. 方法/入口没被调用** | 界面空白、功能完全无反应、日志一行不报 | `silent-failures.md` §B |
| **C. 声明缺失** | mixin 不生效、客户端入口不加载、事件不触发 | `silent-failures.md` §C |
| **D. 画了但看不见** | 标记不显示、被裁、被遮、重影、位置漂移 | `silent-failures.md` §D |
| **E. 数据链断** | 数字大 N 倍、分组数一直涨、下界失效、存盘丢失 | `silent-failures.md` §E |

不属于上面五类的三种，也先看清楚再动手：

| 现象 | 去哪查 |
|---|---|
| **点了某个按钮/滑块，进程直接退出**（无异常、无 crash-report、无 hs_err） | `client-rendering.md` 的「⚠ 崩溃：在控件回调里改界面尺寸」 |
| **启动即退，日志里有 `Invalid bare key` / `${...}`** | `silent-failures.md` C6 + `networking-events.md` 的「元数据模板」 |
| **`Duplicate mod id` 启动失败** | `silent-failures.md` F2 |

归类技巧：**问「这段代码被执行了吗」和「执行了但结果不对吗」是两条完全不同的排查路径。**
加一行日志就能分开；不分开就只能在两条路上一起来回猜。

---

## 文件表

| 路径 | 什么时候读 |
|---|---|
| `references/silent-failures.md` | **首先读这个**。按症状组织：症状 → 根因 → 诊断手法 → 修法。含五类静默失败全集 |
| `references/client-rendering.md` | 要在世界里画东西、写 Screen/控件、做 HUD、处理键鼠输入、世界坐标转屏幕 |
| `references/porting.md` | 把一个工程搬到另一个 MC 版本或另一个加载器；判代际；加载器胶水层对照 |
| `references/verification.md` | 交付前；设计断言；搭自动取证；解释「为什么测试全绿但功能是坏的」；**要不要用 GameTest** |
| `references/networking-events.md` | 加客户端↔服务端通讯；注册 payload；NeoForge 双总线；元数据声明；**资源/数据文件布局（加物品方块必读）**；语言文件 |
| `references/game-mechanics.md` | 需要真实游戏数字（刷铁、繁殖、掉落物、漏斗、寻路）；不要查 wiki，这里的数是从字节码读的 |
| `references/build-and-encoding.md` | 构建报错、中文路径、编码乱码、Gradle 缓存、手工打包、部署旧 jar |
| `references/architecture.md` | 设计多开关功能的模组；跨 4 个版本还要维护得动；单文件职责怎么分 |
| `references/refuted.md` | **动工前先扫一眼**。已被实测证伪的做法，含「为什么不通」——避免重复投入 |
| `scripts/api_probe.py` | 查 jar 里有什么类/方法/签名；两版本 diff（移植时最有用） |
| `scripts/jar_check.py` | 打包后自检：元数据、占位符、mixin 声明、语言键、类加载 |
| `scripts/self_test.py` | 改过上面两个脚本后跑一次，证明检查真的会响 |

---

## 四条工作流

### A. 加一个「画东西 + 收输入」的功能

```
判代际（上表）
  → 读 client-rendering.md 对应小节（世界空间 / HUD / Screen / 输入）
  → 先写「最小可观测版本」：画一个矩形 / 打一行日志 / 按一次键计数 +1
  → 验证它真的出现了（截图或日志），再往里填业务
  → 按 verification.md 的日志契约留三行锚点
```

**不要**一次写完整个功能再启动。渲染类问题一旦叠加，定位成本是乘法不是加法。

### B. 修「功能不生效」

```
① 先确认代码被执行了（方法首行打日志，一帧都没有 = 没调用）→ 跳 B 类
② 执行了但结果不对 → 打中间值（坐标、距离、计数、状态）
③ 中间值对但屏幕不对 → 跳 D 类（裁剪/遮挡/层级/残影）
④ 数据本身不对 → 跳 E 类（哨兵/时钟/缓存/聚合键）
```

**不要跳过 ①。** 前两轮修改可能完全正确，只是从来没被执行到 —— 这是最常见的浪费。

### C. 移植到另一个版本

```
判代际 → 决定「平移」还是「重写」
  → 只换加载器胶水层（入口/事件/网络注册/按键/元数据）
  → 其余原样保留；如果发现自己在重写渲染算法，说明判错了代际
  → 类加载检查 → 启动到 modules ready → 进世界 → 视觉/数值确认
```

**从最新的那一支出发，往旧版本平移。** 从旧往新会为了绕开缺失 API 而多写一层，
那层代码在新版本是纯负担。

### D. 交付前

```
build → jar_check.py → 断言全绿（且反验证过）→ 真机进世界截图 → 标注未验证项
```

**未真机验证的改动必须写清楚。** 「编译通过」不能冒充「生效」；
把「未验证」写明白，比假装全测过省钱得多。

---

## 工具

三个脚本都只用 Python 标准库。`api_probe.py` 需要 JDK 的 `javap`；`jar_check.py` 的类加载
探针需要 `java`/`javac`（不提供 classpath 时会自动跳过那一项）。

```bash
# 这个类在这个版本里长什么样
python scripts/api_probe.py <jar> net.minecraft.client.gui.Gui

# 某个包/关键词下有哪些类（判「这个版本到底有没有这个 API」）
python scripts/api_probe.py <jar> --package gizmos
python scripts/api_probe.py <jar> --package net.minecraft.gizmos   # 点号包名也接受

# 两版本同一类的公开成员 diff —— 移植时最有用
python scripts/api_probe.py <jar261> --diff <jar262> net.minecraft.client.gui.Gui

# 存在性判定，可进 CI：0 = 有，1 = 没有
python scripts/api_probe.py <jar> --has net.minecraft.gizmos.Gizmos

# 看字节码实现（判断参数真实语义，比读文档可靠）
python scripts/api_probe.py <jar> net.minecraft.world.entity.Entity -c
```

```bash
# 打包后自检（元数据、未展开占位符、mixin 声明、语言键、类加载）
python scripts/jar_check.py build/libs/mymod.jar --loader 12 --classpath cp.txt

# 从一个真实实例生成 classpath 清单（探针要用玩家实际会跑的库版本）
python scripts/jar_check.py --make-classpath "<实例>/.minecraft/libraries" -o cp.txt

# 改过脚本之后：证明每条检查都会响
python scripts/self_test.py
```

`jar_check.py` 的退出码：`0` 干净、`1` 有问题、`2` 参数或环境问题。

**核对一套说法的优先级**：游戏 jar（26.x 未混淆，`javap` 直接读）> Mojang 映射（混淆版本）>
加载器官方模板/发布帖 > NeoForged primer > Stonecutter 变更索引 > 教程与 wiki。
**教程只能当线索去验证，永远不能当来源。**

---

## 效率规则

- **不要猜 API 签名。** 一次 `javap` 是 5 秒；一次「猜错 → 编译 → 改 → 再编译」是 5 分钟。
- **一次只改一个变量。** 同时改两处，结果不对时无法归因，甚至两错相抵。
- **改完立刻编译/验证，不要攒。** 攒 12 个文件的复制粘贴 = 200 个编译错误。
- **用唯一代码片段做锚点，绝不用行号。** 两个分支行数不同，行号完全不可靠。
- **含中文的文件优先用编辑工具，不用 shell 拼字符串。** PowerShell 的 `Set-Content -Encoding UTF8`
  会写 BOM，`Get-Content` 会按 GBK 读 UTF-8 —— 详见 `build-and-encoding.md`。
- **不要在工程目录之外建临时目录。** 会被当成垃圾清掉，连工程一起删过。
- **`references/` 用 grep，不要通读。**
