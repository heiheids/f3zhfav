# 跨版本 / 跨加载器移植

> **先判代际，再动代码。** 判错了会做 4 遍架构级重写；判对了只改 17 行 API。
>
> 版本坐标（Loom / ModDevGradle / loader / fabric-api 的具体版本号）在
> `minecraft-mod-dev` skill 的 `version-matrix.md` 里。**本文件不重复那张表**，
> 只讲「这个版本的代码该写成什么样」和「搬的时候哪一层要换」。

---

## 一、判代际

```
上一代：1.20.x / 1.21.1 / 1.21.11      无 gizmo，立即式 GUI，GLFW 输入
新一代：26.1 / 26.2 / 26.3             有 gizmo，提取式 GUI，26.3 起 SDL 输入
```

**关键结论：26.1 / 26.2 / 26.3 是同一代。** 它们之间的差异只有个位数，
而它们和 1.21.1 之间的差异是架构级的。

按「1.21.1 → 26.1 → 26.2 → 26.3」逐级移植会做 4 遍架构级重写。
正确做法是**在 26.3 上做好一次，然后平移到 26.1/26.2**。

实际情况：整个 26.1 + 26.2 的移植，业务逻辑零改动，只改了 17 行 API 调用。

### 四条硬分界线（逐条用真实 jar 核过，容易记错）

| 分界 | 位置 | 常被记错成 | 怎么核 |
|---|---|---|---|
| `ResourceLocation` → `Identifier` | **1.21.11** | 26.1、1.21.9 | Mojang 映射里的声明计数 |
| 取消混淆 + Java 25 + 构建脚本变形 | **26.1** | 1.21.11 | 该版本 json 有没有 `client_mappings` 条目 |
| 提取式 GUI（`GuiGraphicsExtractor`）+ gizmo | **26.1** | 26.3 | `--has net.minecraft.client.gui.GuiGraphicsExtractor` |
| SDL 输入（GLFW 常量失效） | **26.3** | 26.1 | `--package` 搜 `SDLEventHandler` |

实测边界（`scripts/api_probe.py --has`，三个版本逐个跑过）：

| 类 | 26.1 | 26.2 | 26.3 |
|---|---|---|---|
| `net.minecraft.gizmos.Gizmos` | ✅ | ✅ | ✅ |
| `net.minecraft.client.gui.GuiGraphicsExtractor` | ✅ | ✅ | ✅ |
| `net.minecraft.client.gui.GuiGraphics` | ❌ | ❌ | ❌ |
| `com.mojang.blaze3d.platform.SDLEventHandler` | ❌ | ❌ | ✅ |

> ⚠ **不要把「26.3 的改动」通通算到 26.3 头上。**
> 提取式 GUI 与 gizmo 在 **26.1** 就已经落地，26.3 只是继续重组 `Gui` 与改名。
> 以为「26.1 还是立即式 GUI」会导致整层判断错位 —— 这正是本 skill 反复强调
> 「不要凭印象，去问 jar」的原因。

⚠ **1.21.11 仍然混淆。** 改名与取消混淆是两件独立的事。

证据（Mojang 自家 ProGuard 映射的声明计数）：

| MC | 映射文件 | `…resources.ResourceLocation` | `…resources.Identifier` |
|---|---|---|---|
| 1.21.8 | 有 | 2281 | 0 |
| 1.21.9 | 有 | 2384 | 0 |
| 1.21.10 | 有 | 2384 | 0 |
| **1.21.11** | 有 | **0** | **2451** |
| 26.1 | **无** | — | （游戏本身未混淆） |

### 判代际的最快手段

```bash
python scripts/api_probe.py <jar> --package gizmos
```

有 `net.minecraft.gizmos` 就是新代。答案：26.1 / 26.2 / 26.3 都有。

---

## 二、两代之间的核心差异

| 维度 | 1.21.1 | 26.x |
|---|---|---|
| 标识符类 | `ResourceLocation` | `Identifier` |
| 构造 | `ResourceLocation.of(ns, path)` | `Identifier.fromNamespaceAndPath(ns, path)` |
| GUI 绘制 | 立即式 `GuiGraphics` | 提取式 `GuiGraphicsExtractor` |
| GUI 栈 | `PoseStack`（3D，`pushPose`/`translate(x,y,z)`） | `Matrix3x2fStack`（2D，`pushMatrix`/`translate(x,y)`） |
| 世界高亮 | 手拼 `RenderType` | `net.minecraft.gizmos` 包 |
| 穿墙 | `RenderType.debugLineStrip(w)` | `GizmoProperties#setAlwaysOnTop()` |
| 输入常量 | GLFW（Tab=258） | SDL（Tab=9，26.3 起） |
| 输入事件 | 裸 int | 包装对象 |
| 按键类别 | `String category` | `KeyMapping.Category`（record 包 `Identifier`） |
| 聊天 | `player.displayClientMessage` | `sendSystemMessage`（26.3） |
| 掉落物受伤 | `hurt(DamageSource, float)` | `hurtServer(ServerLevel, DS, float)` / `hurtClient(DS)` |
| 实体查询 | `Level#getEntity(int)` 只此一个 | 有 `Level#getEntity(UUID)` |
| `ClickEvent` | 类 | 接口（`ClickEvent$RunCommand` 等） |
| `HoverEvent` | 类 | 接口 |
| 注册表取值 | `Registries.X.get(id)` | `Registries.X.getValue(id)` |
| 时间 | `Level#getGameTime()` / `getDayTime()` 公开 | `getDefaultClockTime()` / `getOverworldClockTime()` |
| 打开界面 | `setScreen` | `setScreenAndShow` |
| 顶点 API | 1.21.1 用 `setUv()/setUv2()/setNormal()`；1.20 及更早用 `vertex(...).endVertex()` | 同 1.21.1 形状 |
| 客户端高度图 | 同 | 只有 `WORLD_SURFACE` / `MOTION_BLOCKING` / `MOTION_BLOCKING_NO_LEAVES` 可用 |

### 包名也整体改了

1.21.1 的实体类是**扁平包**结构：

```
net.minecraft.world.entity.monster.Zombie
net.minecraft.world.entity.npc.Villager
```

26.x 部分重排过：

```
net.minecraft.world.entity.npc.villager.Villager
net.minecraft.world.entity.animal.golem.IronGolem
```

**移植时不要假设包名不变，`javap` 查一下最省时间。**

26.3 还有一次包大调整：`com.mojang.blaze3d.*` **拆出**了一部分到
`com.mojang.renderpearl.{api,backend}.*`。

实测（`--package` 数类）：

| 包 | 26.1 | 26.3 |
|---|---|---|
| `com.mojang.blaze3d` | 249 | **147** |
| `com.mojang.renderpearl` | 0 | **249** |

⚠ 注意它**不是整体搬家**：26.3 里 `com.mojang.blaze3d.*` 仍然存在（147 个类，
`com.mojang.blaze3d.pipeline.RenderPipeline` 之类还在原位）。
所以这是**包拆分 + import 重写**，不是「全部改名」——
不要以为 `blaze3d` 前缀在 26.3 已经不合法了。改哪些由编译器逐个报出来。

---

## 三、26.1 / 26.2 / 26.3 之间的差异

下面每一格都用 `javap` 对真实 client jar 核过（26.1 / 26.2 / 26.3 三个 jar 逐个跑）。
**核过的意思是：表里写「无」的，是查过确实不在。**

> 这份表改过三轮，前两版都有错（一版把收集器改名算在 26.3，一版说 26.2 还有 `Gui#getChat()`）。
> 留下的教训：**任何「某方法在哪个版本」的说法，都要自己跑一次 `--diff` 再信**，
> 包括本 skill 写的。

| 用途 | 26.1 | 26.2 | 26.3 |
|---|---|---|---|
| 当前界面（读） | `minecraft.screen`（public 字段） | `gui.screen()` | `gui.screen()` |
| 切换界面（**跨 26.x 通用**） | `minecraft.setScreenAndShow(x)` | 同左 | 同左 |
| 切换界面（另一写法） | `minecraft.setScreen(x)` | **`gui.setScreen(x)`** | `gui.setScreen(x)` |
| 聊天组件 | `gui.getChat()` | **`gui.hud.getChat()`** | `gui.hud.getChat()` |
| gizmo 收集器 | `collectPerFrameGizmos()` | **`collectPerFrameRenderThreadGizmos()`** | `collectPerFrameRenderThreadGizmos()` |

⚠ **26.1 的 `Gui` 上既没有 `screen()` 也没有 `setScreen()`** —— 实测只有 `getChat()` /
`getDebugOverlay()` 那几个。把 `gui.setScreen(...)` 写进 26.1 分支会编译失败。
26.1 走 `minecraft.screen` / `minecraft.setScreen(...)`；26.2 起才搬到 `Gui` 上。

`KeyEvent` 的访问器差异：

| 方法 | 26.1 | 26.2 | 26.3 |
|---|---|---|---|
| `key()` / `modifiers()` / `input()` | 有 | 有 | 有 |
| `scancode()` | 有 | 有 | **已删除** |
| `keycode()` | 无 | 无 | 有 |
| `shortcutKey()` | 无 | 无 | 有 |

> ⚠ 另一个常见误记：以为「26.2 的 `Gui#getChat()` 还在，只是推荐走 `hud`」。
> 实测 26.2 的 `Gui` 公开成员里**没有 `getChat()`**，只有 `Hud` 有。
> 这就是「不要凭印象改，先 javap」的例子 —— 这份表本身前后改过三轮。

```bash
# 自己核一遍 —— 比读任何文档都可靠
python scripts/api_probe.py <jar261> --diff <jar262> net.minecraft.client.gui.Gui
python scripts/api_probe.py <jar262> --diff <jar263> net.minecraft.client.input.KeyEvent -p
python scripts/api_probe.py <jar261> --diff <jar262> net.minecraft.client.renderer.LevelRenderer
```

### 实际改动量

| 移植 | 改动数 | 具体是什么 |
|---|---|---|
| **26.3 → 26.2** | **1 处** | `event.keycode()` → `event.scancode()` |
| **26.3 → 26.1** | **3 处** | 上面 1 处 + `gui.screen()` → `minecraft.screen` + `gui.hud.getChat()` → `gui.getChat()` |

`minecraft.setScreenAndShow(...)` 三个版本都在，**保持不动即可**。
换界面那行如果写的是 `gui.setScreen(...)`，搬到 26.1 要改成 `minecraft.setScreen(...)`（多 1 处）。

**业务逻辑零改动。**

⚠ 注意收集器改名的方向：**26.1 = `collectPerFrameGizmos()`，
26.2 与 26.3 都是 `collectPerFrameRenderThreadGizmos()`**。
改名发生在 **26.1 → 26.2**，不是 26.2 → 26.3。这条很容易记反（材料里也记反过），
实测三个 jar 逐个 `javap` 过。

### 陷阱：`neoforge.mods.toml` 的 `loaderVersion`

26.3 的模板写 `loaderVersion = "[12,)"`，但：

| 版本 | 实例里的 FancyModLoader |
|---|---|
| 26.1 | 11.0.5 |
| 26.2 | 11.0.16 |
| 26.3 | 12.x |

把 26.3 的工程直接拿去 26.2 用，会被**拒绝加载**：

```
Language loader javafml version 11.0 is incompatible with [12,)
required by jar(mods/tracker-26.2-neoforge-1.0.0.jar)
```

改成 `[11,)` 就好。**这是真实缺陷，不是环境问题。**

`scripts/jar_check.py --loader 11` 会在打包后直接报出来。

---

## 四、逐版本破坏性变更（静默型）

规则：**每条都是「真的会弄坏构建或功能」的改动，不是 changelog。**
应用目标版本**及其以下所有行**。

> 完整清单在 `minecraft-mod-dev` 的 `references/pitfalls.md` 与 NeoForged primer 里。
> 这里只保留**编译器抓不到的静默型**。

### [1.20.5 / 1.20.6] Data Components 取代 NBT

```java
// 之前
stack.getOrCreateNbt().putString("k", "v");
// 之后
stack.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(nbt));
stack.getOrDefault(DataComponentTypes.ENCHANTMENTS, ItemEnchantments.EMPTY);
```

**静默型**：`AbstractBlock` 可覆写方法 `public` → `protected`（加 `@Override` 编译失败，这个会报）。
DFU `optionalFieldOf` 默认变严格（以前静默跳过的坏字段现在抛异常）。

### [1.21] 数据包目录名单数化

```
advancements → advancement      recipes → recipe
loot_tables  → loot_table       tags/blocks → tags/block
```

**`tags` 目录本身仍是复数。**

⚠ **写错不报错，数据根本不加载。** 这是最典型的静默失败。

### [1.21.2 / 1.21.3] 强制注册键

```java
RegistryKey<Item> key = RegistryKey.create(Registries.ITEM, Identifier.of(MOD_ID, "my_item"));
Item.Settings s = new Item.Settings().useBlockPrefixedTranslationKey().registryKey(key);
```

漏了 → **启动 NPE**：`NullPointerException: Item id not set` / `Block id not set`。
编译期看不出来。

### [1.21.11] `ResourceLocation` → `Identifier`

见第一节。构造器自 1.21 起是 `protected`，工厂形态：

```java
Identifier.fromNamespaceAndPath(ns, path)   // 另有 of(...) / tryParse(...)
```

### [26.1] 取消混淆、Java 25、构建脚本四改

```groovy
// 混淆（≤1.21.11）                          // 未混淆（≥26.1）
id 'net.fabricmc.fabric-loom-remap'          id 'net.fabricmc.fabric-loom'
mappings loom.officialMojangMappings()        // 整行删除，加了反而报错
modImplementation "…fabric-loader:…"          implementation "…fabric-loader:…"
tasks: remapJar                              tasks: jar
```

**静默型**：`modImplementation` / `remapJar` 在 26.x 可能不报错，产出「静默错误」的 jar。

另一个静默型：**`ItemStack` 不能再在世界加载前创建** —— 很多 API 改返回
`ItemStackTemplate`，世界启动前碰组件会抛。这会打断静态初始化器里的物品处理与部分 datagen。

`fabric` 这个 mod id 不存在了 —— `fabric.mod.json` 必须依赖 `fabric-api`。

### [26.3] 客户端「描述这一帧」

- GUI 变成提取渲染状态；**26.3 的 `Screen` 上没有 `render(GuiGraphics, …)` 这个重载了** ——
  `Renderable` 接口只有 `extractRenderState`。从 1.21.x 搬过来的 `@Override render(...)`
  会编译失败（这算友好）；危险的是写了「看起来对」的方法却没人调用 → 空白屏、零报错
- `Minecraft#setScreen` 没了，也没有 `Minecraft.screen` 字段
- `HudRenderCallback` 没了（26.1 移除）→ `HudElementRegistry`
- `WorldRenderEvents` 不存在 → `LevelRenderEvents` / `LevelExtractionEvents`
- gizmo 是**保留式**的（见 `client-rendering.md`）
- **跑在 SDL 上**：GLFW 数字**静默无效**
- `KeyBindingHelper` → `KeyMappingHelper`
- 燃料/可堆肥/酿造燃料变成物品组件
- 自定义文本输入控件必须在焦点变化时通知 `TextInputManager`

### [26.4-snapshot] 深度采不到（硬天花板）

如果目标是 26.4-snapshot-7：**主目标深度无法作为纹理被采样**（4 条路线全部实机失败）。
所以 SSAO / 真景深 / 体积光 / 水面折射做不了 —— 不是参数问题、不是用法问题。

详见 `refuted.md`。

---

## 五、移植路径：从最新的出发，往旧版本平移

**不要从 1.21.1 出发。**

原因：1.21.1 那一支为了绕开「无 gizmo」，重写了整个渲染层
（多出 `WorldPainter` / `PointHighlight` / `WorldLabel` 三个文件）。
26.x 有 gizmo，这些代码是纯负担，**搬过去就得删**。

实际验证过的迁移路径：

```
26.3 Fabric                    （业务逻辑最全，最新）
    ├── 26.3 NeoForge          （只换加载器胶水层）
    ├── 26.2 NeoForge          （+1 处 API）
    ├── 26.1 NeoForge          （+16 处 API）
    └── 1.21.1 NeoForge        （架构级重写渲染层，工作量最大，最后做）
```

### 「加载器胶水层」指且仅指这些

- 模组入口与初始化时机
- 事件注册（Fabric `LevelRenderEvents` vs NeoForge `RenderLevelStageEvent`）
- 网络 payload 注册（Fabric `PayloadTypeRegistry` vs NeoForge `PayloadRegistrar`）
- 按键注册（`KeyMappingHelper` vs `RegisterKeyMappingsEvent`）
- 资源/元数据（`fabric.mod.json` vs `neoforge.mods.toml`）

**其余（模块、状态、渲染算法、投影数学、配置）应原样保留。**

> **如果发现自己在重写渲染算法，说明判断错了代际。**

---

## 六、Fabric ↔ NeoForge（同一版本）

**三个结构性事实**：

1. Fabric 给你直接静态注册 + 回调接口；NeoForge 给你延迟注册 + 注解事件总线。
   两者都不是「原版的方式」—— 纯原版代码（`new Item(...)`、`Codec`、`StreamCodec`、
   数据组件、各类注册表）**本来就是加载器中立的，移植时不许重写**。
2. 两加载器用同一套原版类与同一套 Mojang 映射，所以玩法代码基本原样搬。
3. **工作量集中在构建布局、元数据、注册、事件/网络。**
   **先决定布局再写代码** —— 事后补双端拆分是最贵的错误。

### 概念对照

| 概念 | Fabric | NeoForge |
|---|---|---|
| 模组入口 | `entrypoints.main` → `ModInitializer#onInitialize` | `@Mod(MOD_ID)` 类，构造器 `(IEventBus, ModContainer)` |
| 客户端入口 | `entrypoints.client` → `ClientModInitializer` | `@EventBusSubscriber(value = Dist.CLIENT)` |
| 元数据 | `src/main/resources/fabric.mod.json` | **`src/main/templates/META-INF/neoforge.mods.toml`** |
| 注册 | `Registry.register(Registries.X, id, obj)` | `DeferredRegister` + `register(modEventBus)` |
| 事件 | `SomeCallback.EVENT.register(lambda)` | `@SubscribeEvent` + 双总线 |
| 网络载荷 | 同一个原版 `CustomPacketPayload` record | 同一个 |
| 载荷注册 | `PayloadTypeRegistry.clientboundPlay()` | `RegisterPayloadHandlersEvent` → `registrar.playToClient` |
| 客户端代码 | `src/client/java`（Loom 拆源集） | 单源集，`Dist.CLIENT` 自律 |
| 访问放宽 | Access Widener | Access Transformer |
| 数据生成 | `DataGeneratorEntrypoint`，任务 `runDatagen` | `GatherDataEvent`，任务 `runData` |
| 配置系统 | 无内建（Cloth Config 等） | 内建 `ModConfigSpec` |
| Mixin 配置 | `fabric.mod.json` 的 `"mixins"` | `[[mixins]]` in `mods.toml` |
| 客户端 tick | `ClientTickEvents.END_CLIENT_TICK` | `ClientTickEvent.Post` |
| 右键实体 | `UseEntityCallback` | `PlayerInteractEvent.EntityInteract` |
| 配置路径 | `FabricLoader.getConfigDir()` | `FMLPaths.CONFIGDIR` |
| 实体加载 | `ServerEntityEvents.ENTITY_LOAD` | `EntityJoinLevelEvent` |
| 往界面加控件 | `ScreenEvents.AFTER_INIT` + `Screens.getWidgets(s).add(w)` | `ScreenEvent.Init.Post` → `event.addListener(w)` |

实测：20 个类复制 → 25 个编译错误，**全部属上表七类**。

### Access Widener vs Access Transformer

| | Fabric | NeoForge |
|---|---|---|
| 文件 | `mymod.accessWidener`（AW 格式） | `META-INF/accesstransformer.cfg`（AT 格式） |
| 声明处 | `fabric.mod.json` + `loom { accessWidenerPath }` | `mods.toml`，或 MDG 自动识别 |
| 语法 | `accessible class net/minecraft/world/level/Level` | `public net.minecraft.world.level.Level` |
| **传递性** | **有** —— 下游模组继承放宽 | **无** |

两种格式**不能机械互转**。依赖传递性放宽的话 NeoForge 没有等价物，只能逐个消费者处理。

> 具体案例：`RenderType.create` 的可见性。Fabric 靠 fabric-api 的传递性放宽；
> NeoForge 白拿它自己的 AT（在 `neoforge-…-universal.jar` 里逐字有那条）。
> **风险是安全失败** —— 上游撤了就是编译期报错，不是静默失效。

### NeoForge 延迟注册最容易错的四点

- `DeferredItem<T>` 是 `Supplier<T>`，**注册完成前读 `.get()` 拿不到东西**。
  别在静态初始化器里读。Fabric 那个字段就是对象本身，所以只有单向（Fabric→NeoForge）才会犯。
- 1.21.2+ **两个加载器**都要 registry key（Fabric 自己写，NeoForge 的
  `registerSimpleItem` 帮你写）。
- 方块物品：Fabric `new BlockItem(block, ...)` 注册进 `Registries.ITEM`；
  NeoForge `ITEMS.registerSimpleBlockItem(block)`。
- **注册器必须是类第一个字段**（静态初始化顺序）。

### 网络线程模型不同（这个方向最容易咬人）

**Fabric 的接收器跑在网络线程；NeoForge 默认把处理器包到主线程**
（`MainThreadPayloadHandler`）。

所以：

- NeoForge 处理器**不需要** `context.enqueueWork(...)` —— 从 Fabric 搬过去要**删掉**它
- 反过来，**Fabric 处理器必须自己调度世界访问**
- 真想留在网络线程用 `registrar.executesOn(HandlerThread.NETWORK)`

### 双端发布的四种形态

| 方案 | 形态 | 代价 | 何时用 |
|---|---|---|---|
| 两个独立工程 | 两仓库/分支，代码复制 | 每功能写两遍，漂移必然 | 一次性移植、极小模组 |
| **多模块 Gradle** | `common/` + `fabric/` + `neoforge/` | 一次性搭建，需薄平台抽象层 | 真模组的主流选择 |
| Architectury API | 同上但用跨平台 API | 多一个依赖、要学 API | 想写最少的每加载器胶水 |
| Sinytra Connector | NeoForge 里跑 Fabric 模组 | —— | **不是移植方案**，只适合自测 |

**薄抽象层**：`@ExpectPlatform public static Path configDir()`，平台侧同包同名 `PlatformImpl`。

规则：

- **保持薄**
- 加载器专用类型（`DeferredItem`、`ModConfigSpec`）**只能待在加载器模块里**
- `@ExpectPlatform` 要求实现类同包且名为 `PlatformImpl`，**包名或类名写错是运行期
  `NoClassDefFoundError`，不是构建失败**
- 不想引 Architectury 就用 `ServiceLoader` 接口或手写 `Platform` 单例，零依赖

### 先抽这三个接口再谈复用

实测回报：抽完 `PacketSender`（服务端怎么发包）/ `ClientSender`（客户端怎么发包）/
`ConfigDirs`（配置目录从哪来）之后，**4000 行的服务端逻辑与三个界面一行没改**就跑在两个加载器上；
26.3 的两个分支 28 个文件里 17 个完全共用。

---

## 七、移植的具体纪律

### 1. 只复制确实跨版本相同的文件

**纯逻辑的 `Block` / `BlockEntity`** 可以整文件搬。
客户端/入口/注册**一律手工 edit**。

**移植后立刻编译。** 冒出 200 个「找不到符号」说明整文件复制错了，不是小问题。

### 2. 用唯一代码片段做锚点，绝不用行号

两个分支行数不同，行号完全不可靠。见过代码被插进 `use()` 而不是 `appendHoverText()`。

### 3. 先 grep 同版本现成范例，绝不凭记忆翻译

真实事故：1.21.1 的 `openMenu` 少传数据写入器 → 客户端 `buf` 为 null 崩溃。
而同项目另一个类里早写着正确写法，注释还专门说了这件事。

### 4. 移植前先写探针类试调目标 API

编译即知，用完立刻删。比「抄过去再看报错」快且不污染主代码。

### 5. 一次只改一个变量

同时改两处，结果不对时无法归因，甚至两错相抵。

### 6. 用脚本化替换 + 断言，而不是手改

```python
# 差异收敛成少量固定替换（import、注册调用、包根）
# 每次 replace 都断言「锚点存在」，替换后断言「旧 API 已消失」
if old not in text: raise SystemExit("MISSING anchor")
assert "HudElementRegistry" not in text
```

结果：不会出现「编译通过但功能没接上」的静默失败。

> 手改三个工程时最容易漏的就是**注册那一行** —— 代码在但没被调用。

### 7. 「同名事件但语义位置不同」要查注入点

不要看事件名，看它**在哪个方法里被 post**。反编译原版那个方法，找
`EventHooks.fire...` / `NeoForge.EVENT_BUS.post(...)` 的位置。

实例：26.3 的 `EntityTickEvent.Post` 根本不触发；`ScreenEvent.Render.Post` → `afterExtract`
是语义位移而不是改名。

### 8. 签名必须从「补丁后的源码」读，不能从原版 named jar 读

原版 jar 里的方法签名可能是被加载器/AT 改过之前的样子。
NeoForge 用 `build/moddev/artifacts/minecraft-patched-<ver>.jar`；Fabric 用 Loom 产物。

### 9. 不要按单源集批量复制到双源集分支

Fabric 双源集（`src/client` + `src/main`），NeoForge 只有 `src/main`；
从 Fabric 派生的特化分支两者都有。

**移植前先确认目标分支的实际目录结构**，不要假设。否则造出重复类。

### 10. 归档完整性：只留 `src/` 等于留了个半成品

必须连 wrapper、构建脚本、`.gitignore` 一起留，并跑一次「从零构建 + 自检」。

归档常见五处缺失：

```
中文注释的 gradle.properties
缓存里不存在的插件/目标版本
写死 1.0.0 的元数据
中文键脏数据
缺图标
```

---

## 八、如何快速摸清一个陌生版本的 API

**不要靠记忆，也不要靠教程**（1.21.x 的教程对 26.x 基本是错的）。

```bash
# 用 skill 自带的工具（推荐，能 diff）
python scripts/api_probe.py <jar> net.minecraft.client.input.KeyEvent
python scripts/api_probe.py <jar> --package gizmos
python scripts/api_probe.py <jar261> --diff <jar262> net.minecraft.client.gui.Gui

# 或直接 javap
javap -classpath minecraft-patched-26.2.0.88.jar net.minecraft.client.gui.Gui
```

输出直接告诉你有哪些方法、什么签名。**比翻文档快十倍，而且不可能错。**

### 找 patched jar

- **NeoForge**：`<workspace>/<proj>/build/moddev/artifacts/minecraft-patched-<ver>.jar`
- **Fabric**：`.gradle-home` 里的 loom 产物

### 查「某个版本到底有没有这个 API」

```python
import zipfile
z = zipfile.ZipFile("minecraft-patched-26.2.0.88.jar")
hits = [n for n in z.namelist() if "gizmos" in n]
print(len(hits), hits[:5])
```

用来确认「26.1 到底有没有 `net.minecraft.gizmos` 包」（答案：有）极其有效。

### ⚠ 混淆版本的 jar 里是混淆名

`grep ResourceLocation client.jar` 在 1.21.8 上**永远命中不了** —— 那里它是 `ame`。

**正确方法是求交/取并集**：有映射的类看混淆名在不在 jar，无映射的类看真名在不在 jar。

> 相关：Mojang 映射不是「发行了哪些类」的完整清单。每个混淆版本有 300~700 个类没被混淆、
> 以真名留在 jar 里却没出现在 `client_mappings`（实测：1.21.8 jar 里有
> `com/mojang/blaze3d/vertex/VertexFormat.class`，映射查无此类）。
> **永远不要用映射判断「类 X 是否存在」，要读 jar。**

### ⚠ 离线类索引数据库只索引游戏 jar

Fabric API / NeoForge 的类**永远查不到**。`HudElementRegistry`、`LevelRenderEvents`、
`SubmitCustomGeometryEvent` 会一律报 `ABSENT in every indexed version`。

**「查不到」≠「不存在」** —— 加载器 API 只能 `javap` 读它自己的 jar。

---

## 九、从零开始一个新版本的检查清单

1. 判断代际，**别急着写代码**
2. 用 `javap` 抽查 5~10 个关键 API，确认代际判断
3. 从最接近的既有实现复制整个工程
4. 替换加载器胶水层（入口、事件、网络、按键、元数据）
5. 构建 → 类加载检查 → 启动到 `N modules ready`
6. 启动到 `payload channel(s) registered`
7. 进世界，截图/行为验证
8. 把版本号、`loaderVersion`、依赖范围全部对齐到目标实例

> **第 2 步花的时间，会在第 5 步之后成倍省回来。**

### 升级已有工程的 MC 版本（八步）

1. 读 `mod_context.md` 拿当前坐标
2. 取新坐标（表，或官方参考工程）
3. **枚举并阅读每一个中间版本的 primer。**
   1.21.1 → 26.3 要跨 1.21.2、1.21.4、1.21.5、1.21.6、1.21.8、1.21.9、1.21.11、26.1、26.2，
   每个都有自己的 primer。**只读最新的那份，中间的改动就漏了。**
4. 只改 `gradle.properties`
5. 按 pitfalls 逐条应用破坏性变更
6. 若跨 **1.21.10 → 1.21.11**，预期 `ResourceLocation` → `Identifier`；
   若跨 **1.21.11 → 26.1**，按上面「构建脚本四改」重写，并预期 `ItemStackTemplate` 变化
7. `./gradlew build`；缓存损坏用 `--refresh-dependencies`
8. 再追**编译器抓不到的静默破坏**：被重写方法里的 mixin 目标、datapack 目录与形状、渲染顺序假设

> 26.x 尤其要读 `client-rendering.md` —— 客户端重写让 `render` 覆写、gizmo 标记、
> 按键判断**全都不报错地失效**，编译器在这里帮不上忙。
