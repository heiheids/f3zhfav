# 静默失败全集：症状 → 根因 → 诊断 → 修法

最耗时的不是报错，是**什么都没发生**。这一章按症状归类，因为你遇到问题时手里只有症状。

每一条都给出**当时是怎么定位的** —— 下次遇到新坑，方法比答案更值钱。

---

## 归类的第一步：分清两条路

任何「不生效」先分成互斥的两支，否则会在两条路上一起来回猜：

```
A. 代码根本没被执行     → 打一行日志在方法首行；一帧/一次都没有 = 没调用
B. 执行了，但结果不对   → 打中间值（坐标 / 距离 / 计数 / 状态 / 分支名）
```

**加一行日志是 5 秒的事，靠推理区分是 5 小时的事。**

> 真实教训：某个「数字被物品图标盖住」的 bug 试了 4 轮绘制顺序和坐标都没解决，
> 最后反编译原版发现是 `z=200` 的层级问题。前 3 轮全部浪费在修一个没被执行的假设上。

---

# A. 命名 / 常量错

数值或名字对不上，代码逻辑完全正确，只是永远不相等。

## A1. 按键完全没反应 —— SDL 常量 vs GLFW 常量 `[实机]`

**症状**：按键绑定注册正常、界面正常，就是按了没反应。不报错、不崩溃。

**根因**：26.3 起客户端跑在 SDL 上（26.1/26.2 仍是 GLFW），输入事件携带的是 **SDL** 常量。

| 键 | GLFW（≤1.21.x，及 26.1/26.2） | SDL（26.3+） |
|---|---|---|
| Tab | 258 | **9** |
| Enter | 257 | **13** |
| Enter（小键盘） | 335 | `0x40000058` |
| ↑ | 265 | `0x40000052` |
| ↓ | 264 | `0x40000051` |
| F10 | 298 | 45 |

**诊断**：在事件入口无条件打出 `key()` / `scancode()` 的**原始值**，看玩家按 Tab 时到底是什么数字。
看到是 `9` 的一瞬间就明白了。

**修法**（两种，推荐第二种）：

```java
// 稳妥写法：两套常量都匹配
private static final int[] KEY_TAB   = {258, 9};
private static final int[] KEY_ENTER = {257, 13};

// 更彻底：根本不要碰键码。用 KeyMapping.consumeClick()，让原版帮你翻译。
while (OPEN_SETTINGS.consumeClick()) { minecraft.gui.setScreen(new SettingsScreen()); }
```

> 铁律：**能用 `KeyMapping.consumeClick()` 就不要自己比键码。** 后者完全规避这个坑，
> 而且按键可被玩家在「按键绑定」界面里改。

## A2. 鼠标点击全丢 `[实机]`

**症状**：界面上所有按钮都点不动。

**根因**：SDL 鼠标键是 **1-based**（左键 = 1）。代码写 `buttonInfo().button() != 0` 就把所有点击都过滤了。

**诊断**：同上，打原始值。看到左键是 `1` 的瞬间就明白了。

**修法**：匹配 `!= 1`（并保留 0 的兼容）。

## A3. `找不到符号 X` + `位置: 类 Y` `[实机]`

**判据**：这条错误说明**类找到了**，问题在**成员名**。
不要再去改包名 —— 见过因此白折腾半小时包名。

**根因**：版本间枚举常量/方法名不同。两个高频实例：

- 1.21.1 的 `ItemInteractionResult` **没有 `PASS`**，用 `PASS_TO_DEFAULT_BLOCK_INTERACTION`。
- 1.21.1 没有 `SoundEvents.SHEARS_SNIP`（只有 `SHEEP_SHEAR`）。

**诊断**：`javap` 列一遍常量：

```bash
python scripts/api_probe.py <jar> net.minecraft.world.ItemInteractionResult
python scripts/api_probe.py <jar> net.minecraft.sounds.SoundEvents -p | grep -i shear
```

## A4. 同名参数在不同版本/不同 API 里单位不同 `[实机]`

**症状**：线宽设了但线还是极细，像虚线。

**根因**：1.21.1 的线宽单位是「格」（`0.11` 格 ≈ 2 像素）；26.3 的 gizmo 线宽单位是**屏幕像素**
（`0.11` 像素 = 断续的点）。照抄旧值差 20 多倍。

**诊断**：查默认值量级 —— `GizmoStyle.DEFAULT_WIDTH = 2.5F`、`Gizmos.line` 默认 `3.0F`。
差这么多倍，看一眼就知道该取 1~4 像素。

> 推广：**同名参数在不同版本/API 里语义可能完全不同。**
> 移植时逐个问「这个数字的单位是什么」。

## A5. 颜色字节序写反 `[实机，踩了两次]`

**症状**：设成淡天蓝 `0xFF9CC6F0`，渲染出橙粉色。

**根因**：某工程的 HUD 像素格式是 `0xAABBGGRR`（A 最高、R 最低），与直觉的 ARGB 相反。
`0xFF9CC6F0` 按 ABGR 解析 = R=F0 G=C6 B=9C。

**诊断**：先做小实验确认字节序，别猜。用户截图一贴就能看出红蓝互换。

**修法**：正确值 `0xFFF0C69C`；写颜色常量时**在旁边注明字节序**；取通道也要按同一约定
（`c & 0xFF` 是红，`(c >>> 16) & 0xFF` 是蓝）。

> 注意：这是**特定工程**的像素格式，不是 MC 通用约定。MC 的 GUI 颜色是 ARGB。
> 教训是「不要假设」，不是「MC 用 ABGR」。

---

# B. 方法 / 入口没被调用

代码写得对，位置也放对了，但那条路径从来没走过。

## B1. 26.x 覆写 `render` 不被调用 `[字节码]`

**症状**：界面一片空白，日志一声不吭；能编译、能过所有静态检查。

**根因**：26.x 是**提取式渲染**（26.1 起就是，不是 26.3 才有）。
调用的是 `extractRenderState`，不是你覆写的 `render`。

```
1.21.x:  Screen#render(GuiGraphics, int, int, float)
26.x:    Renderable#extractRenderState(GuiGraphicsExtractor, int, int, float)
         Screen#extractRenderState(...)  （实现并覆写它）
```

实测 26.3 的 `Screen` **已经不存在** `render(GuiGraphics, …)` 这个重载 ——
`Renderable` 接口上只有 `extractRenderState`。

⚠ 所以有两种失败形态，不要混淆：

- 从 1.21.x 搬过来的 `@Override public void render(GuiGraphics ...)`：**方法名存在但签名不匹配 →
  编译失败**（`@Override` 报错）。这个还算友好。
- **真正危险的是**：写了个名字/签名「看起来对」的方法（比如参数写错一个类型，
  或者用的是自己的基类辅助方法），**编译过了但没人调用** → 空白屏、零报错。

**判据**：界面上什么都不出现，日志一声不吭 → 先怀疑这个。

**诊断**：方法首行打日志，一帧都没有 = 没被调用。

**修法**：重写 `extractRenderState`；背景单独重写 `extractBackground`。

**配套坑（同一位置）**：重写 `extractRenderState` 时**忘了调 `super`** → 界面只剩标题，
一个控件都不画。因为默认实现负责遍历 `renderables`。

```java
@Override
public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    super.extractRenderState(g, mouseX, mouseY, partialTick);   // ← 漏了就是空白界面
    g.text(this.font, Component.literal("hi"), 10, 40, 0xFFFFFFFF);
}
```

## B2. 客户端入口类根本没被加载 `[实机]`

**症状**：没有按键、没有界面、没有任何日志，也没有报错。

**根因**：Fabric 的客户端入口点必须声明在 `fabric.mod.json` 的 `entrypoints.client` 里。
写在单独的 `<id>-client.entrypoints.json` 里 —— **26.x 的非 remap Loom 不合并这个文件**。

**诊断**：入口类构造函数里打日志。不出现 = 没加载，不用往下查了。

**判据**：jar 里出现游离的 `*-client.entrypoints.json` 就是这个 bug 的可靠症状。
`scripts/jar_check.py` 会直接报出来。

**修法**：写进 `fabric.mod.json`。

## B3. 「写了但没接线」` [实机，同一工程出现 3 次]`

**症状**：喇叭图标永远红叉 / 内容画到面板外 / 物品名永远是原始 ID。不报错、不崩溃、测试全绿。

**根因**：三处都是同一类 ——

- `onGossip(...)` 全工程无人调用
- `listScroll` 字段只被赋值、从未被读取
- `applyItemNameResolver(...)` 只在构造点调用，重建点漏了

**诊断**（三招，任选）：

1. **把字段声明挖掉，断言剩余代码仍出现该字段名** → `xxxIsActuallyUsed`
2. 看日志有没有该方法特有的输出（一条 `ITEMNAME` 都没有 = 压根没被调用）
3. 契约类是否已删除（`gossipTrackerIsGone`）

**修法**：凡是「状态由事件驱动」的功能，都必须有接线检查。
**写入路径不存在时，读取方永远拿到默认值** —— 而默认值通常看起来像「功能没生效」。

## B4. 事件挂错 NeoForge 总线 `[字节码]`

**症状**：整个游戏启动失败（不是某个功能不生效）。异常抛在 `modloading-worker` 线程，
只有一行 FATAL 汇总能看出来：

```
IllegalArgumentException: IModBusEvent events are not allowed on the common NeoForge bus!
Use a mod bus instead.
```

**根因**：NeoForge 有两条总线。注册期事件实现 `IModBusEvent`，必须挂 mod bus。

**诊断**：`javap` 看那个事件类是否 `implements net.neoforged.fml.event.IModBusEvent`。
**不要凭事件名的直觉分类** —— 记录这个坑的人自己刚写完这条教训就又犯了一次。

**修法**：

| 总线 | 事件（举例） |
|---|---|
| mod bus（注册期） | `RegisterGuiLayersEvent`、`RegisterKeyMappingsEvent`、`RegisterPayloadHandlersEvent`、`EntityRenderersEvent`、`FMLCommonSetupEvent` |
| game bus（运行期） | `ServerTickEvent.Post`、`ClientTickEvent.Post`、`PlayerLoggedInEvent`、`EntityJoinLevelEvent`、`LivingDeathEvent`、`RenderLevelStageEvent`、`ScreenEvent.Init.Post` |

**只能靠脚本卡住**：扫所有 java 建「方法名 → 首参事件类型」索引，再扫所有
`addListener(Class::method)` 回查，命中 `IModBusEvent` 清单时断言调用方必须是 `modBus`。
**然后故意改回 gameBus，验证它会 FAIL。**

## B5. 渲染事件选在 `consumers()` 为 null 的阶段 `[字节码]`

**症状**：一帧都没画，无报错。

**根因**：1.21.1 Fabric 的世界渲染事件有两条契约：

```
consumers() 非 null  =  BEFORE_ENTITIES ≤ stage ≤ BEFORE_BLOCK_OUTLINE
matrixStack() 非 null =  AFTER_ENTITIES 及之后
```

代码里一句「防御性」的 `if (buffers == null) return;` 每次都命中。

**诊断**：核对 javadoc 契约原文，不要「看起来更合理」。
第一次修错常见路径：改到 `AFTER_TRANSLUCENT` —— 它排在 `BEFORE_DEBUG_RENDER` 之后，依然 null。

**修法**：两条契约取交集 = **`AFTER_ENTITIES` 是唯一可用**。

完整阶段顺序：

```
START → AFTER_SETUP → BEFORE_ENTITIES → AFTER_ENTITIES → BEFORE_BLOCK_OUTLINE
     → BLOCK_OUTLINE → BEFORE_DEBUG_RENDER → AFTER_TRANSLUCENT → LAST → END
```

`BEFORE_DEBUG_RENDER` 的 javadoc 明说「直接立即画到 framebuffer」→ 不是给 `MultiBufferSource` 用的。

> 元教训：**防御性 null 判断会掩盖设计错误。**
> 问自己：「这个 null 是不可能发生的边界，还是设计错误的征兆？」
> 若是后者，加判断只是让 bug 更晚被发现。

## B6. 事件对象根本没被触发（同名不同义）`[字节码]`

**症状**：事件注册成功、无报错，处理器一次都没跑。

**根因**：**同名事件在不同版本里语义位置不同。** 实例：

- 26.3 的 `EntityTickEvent.Post` 根本不触发（1.21.1 会）
- `ScreenEvent.Render.Post` → `afterExtract` 是语义位移，不是改名
- `PlayerList.remove` 在不同版本被调用的时机不同

**诊断**：不要看事件名，看它**在哪个方法里被 post**。
反编译原版那个方法，找 `EventHooks.fire...` / `NeoForge.EVENT_BUS.post(...)` 的位置。

**修法**：换事件；或改用 mixin 注入确定的调用点。

---

# C. 声明缺失

代码和逻辑都对，只是那一行「注册」没写。这类最隐蔽，因为**没有任何反馈**。

## C1. mixin 配置没在加载器元数据里声明 `[实机]`

**症状**：mixin 静默不生效，无任何报错。

**根因**：mixin 配置必须在元数据里声明，否则**永远不应用**：

```jsonc
// fabric.mod.json
"mixins": ["mymod.mixins.json"]
```
```toml
# neoforge.mods.toml
[[mixins]]
config = "mymod.mixins.json"
```

**诊断**：解压 jar 查元数据；mixin 是否真加载看日志里有没有 mixin 行。

**修法**：补上。`jar_check.py` 会同时检查「声明了但文件不在」和「文件在但没声明」。

## C2. 拆源集后客户端 mixin 配置漏声明第二份 `[实机]`

**症状**：客户端钩子永不应用（`ChatScreen`、`KeyMapping` 的 mixin 静默失效）。

**根因**：Fabric 用 `loom.splitEnvironmentSourceSets()` 拆了源集，客户端 mixin 要放进
`src/client/resources` 的**独立配置**，带 `"environment": "client"`，而且**两份都要在
`fabric.mod.json` 里声明**。漏第二份 ⇒ 静默。

反过来，把客户端目标放进公共配置 ⇒ 专用服务端会去加载它 ⇒ `NoClassDefFoundError`。

## C3. `compatibilityLevel` 低于目标 Java `[实机]`

**根因**：26.x 要 `"compatibilityLevel": "JAVA_25"`。
不匹配给的是「mixin 不生效」这种迷惑现象，不是明确错误。

## C4. `@Shadow` 没有 refMap — 惰性类第一次加载才崩 `[实机]`

**症状**：平时全好，打开某个界面才崩：

```
BootstrapMethodError: Mixin transformation of net.minecraft.class_492 failed
InvalidMixinException: @Shadow field field_2776 was not located. No refMap loaded.
```

**根因**：`@Shadow` 需要 refmap（named→intermediary 对照表），Loom 1.18 默认不再生成。
而且那个 Mixin 注入的是 `init()`，只有第一次开界面才加载并变换该类 ——
**单元测试与启动验证都发现不了**。

**修法**：不用 `@Shadow`，改用 AW 开放字段后强转读取。
**编译期即可验证，不依赖会静默失效的机制。**

## C5. Access Widener 指向了错误的类 `[实机]`

**根因**：AW 必须指向**真正声明该字段的类**。`leftPos` 等 4 个字段声明在
`AbstractContainerScreen` 而非 `MerchantScreen`。

**症状**：指错了**不会报错**，只当成「这个类没这个字段」而忽略 → 放宽没生效。

**配套坑**：签名要写泛型擦除后的类型：

```
accessible method net/minecraft/client/gui/screens/Screen addRenderableWidget
    (Lnet/minecraft/client/gui/components/events/GuiEventListener;)Lnet/minecraft/client/gui/components/events/GuiEventListener;
```

## C6. 元数据占位符没展开 `[实机]`

**症状**：游戏启动即退出，无异常。日志：

```
File mods\xxx.jar is not a valid mod file
ParsingException: Invalid bare key: '${mod_id}'
之后满屏 "Cowardly refusing to send event ... to a broken mod state"
```

**根因**：手工打包时把带 `${...}` 的模板原样写进了 jar，只有 Gradle 的 `processResources` 会展开。

**修法**：不要手工改模板。从已知能跑的旧 jar 取**已展开**的元数据只替换版本号。
打包加两道校验：TOML/JSON 可解析 + 不含 `"${"`。`jar_check.py` 已内置。

**相关**：`neoforge.mods.toml` 必须在 `src/main/templates/META-INF/`，不是 `resources/`。
改错那份，jar 里就留着字面量 `${...}`。

## C7. NeoForge 出现第二个 `@Mod` 入口 `[实机]`

**症状**：其中一个模组「根本没启动」，而且不报错。

**根因**：NeoForge 不会因为类上有 `@Mod` 就补一条 mod 记录。合并两个模组时，
最可能的后果是第二个 id 完全不启动。

**修法**：只保留主入口 `@Mod`，其它改普通类 + `static initialize(IEventBus)`；
所有 `@EventBusSubscriber(modid = ...)` 统一指向合并后的 id。
**先搜索全部 `@Mod` / `@EventBusSubscriber`**，不要只改入口文件。

## C8. `DeferredRegister` 声明在使用它的字段之后 `[实机]`

**症状**：启动即 NPE：`Cannot invoke "DeferredRegister.register(...)" because "ITEMS" is null`。

**根因**：Java 静态字段按声明顺序初始化。上面的初始化表达式立刻调下面的辅助方法时，注册器还是 null。

**修法**：注册器**必须是类第一个字段**。

## C9. 注册器从未挂到 `modBus` `[实机]`

**症状**：字段能读、日志正常、编译通过，第一次 `.value()` 时
`Trying to access unbound value: ...`。

**根因**：`DeferredRegister` 声明了但没调 `EFFECTS.register(modBus)`，holder 永远 unbound。

**诊断**：这是最隐蔽的一类 —— 只能静态搜索每个 `DeferredRegister` 是否都有对应的
`register(modBus)` 调用。把「注册器必挂总线」写进施工清单。

## C10. 静态初始化器里读延迟持有者 `[实机]`

**症状**：`Trying to access unbound value: ResourceKey[...]`。

**根因**：NeoForge 两阶段注册，`FMLCommonSetupEvent` 之后 holder 才绑定。

**修法**：

```java
modBus.addListener(MyMod::onCommonSetup);
private static void onCommonSetup(FMLCommonSetupEvent event) {
    event.enqueueWork(MyMod::bindBlockEntityTypes);   // 此刻 holder 才已绑定
}
```

**诊断手法**：搜项目里所有 `.get()` / `.value()` 调用点，逐个问「此刻 holder 绑定了吗」。

---

# D. 画了但看不见

## D1. 远距离标记完全不显示 —— 被远平面裁掉 `[实机]`

**症状**：近处正常，远处什么都看不到。不报错。

**根因**：世界空间几何受相机远平面裁剪。一个 10000 格外的目标，无论用什么 RenderType / gizmo，
都在视锥之外，**根本不会被光栅化**。

**解法**：沿视线方向锚定到固定距离。

```java
double NEAR_LIMIT      = 24.0;   // 超过这个距离就锚定
double ANCHOR_DISTANCE = 12.0;   // 锚定后画在 12 格处

Vec3 direction = target.subtract(eye).normalize();
Vec3 drawAt    = eye.add(direction.scale(ANCHOR_DISTANCE));
```

屏幕位置和朝向仍然正确（方向一致）、视口尺寸正确（距离恒定），但永远不会被裁掉。
这两个常量被五个「指向某处」的功能复用，可以直接照抄。

**诊断（关键，容易自己骗自己）**：**测试目标必须真的在视锥内。**

> 曾经把目标放在玩家**脚下 40 格**测「远距离标记」，什么都测不出来 ——
> 那个位置既在视锥外（垂直向下通常看不到），又贴着地面。
> 正解：**前方 6 格、下方 4 格**，这样地形会遮挡它，能同时测出穿墙和可见性。

## D2. 标记位置偏了 / 跟着相机跑 —— 相机平移做了两次或零次 `[实机]`

**判据**：

- **26.x 的 gizmo 吃世界坐标，引擎自己减相机。** 你不要自己减。
- **1.21.1 的 `AFTER_ENTITIES` 姿态栈是单位阵，必须自己减。**
- **1.21.1 的 `BEFORE_ENTITIES` 已经含相机平移，不要再减。**

**诊断**：打印你提交的坐标，和 `camera.position()` 对比。
如果差值等于相机位置，说明你多减了一次。

## D3. 穿墙的没穿墙

- **26.x**：检查有没有 `.setAlwaysOnTop()`
- **1.21.1**：检查是不是用了 `RenderType.lines()`（写深度）而不是 `debugLineStrip()`（不写）

## D4. 出现重影 / 残影 —— gizmo 是保留式的 `[实机]`

**症状**：附着在**移动**实体上的线/标记同时出现 2~3 份，间距 = 实体在保留窗口内移动的距离。
**静止目标看起来完美**，所以极易误判成「自己的端点算错了」。

**根因**：每个 gizmo 变成带 `startTimeMillis` / `expireTimeMillis` 的保留实例，
`drainGizmos()` 把**尚未过期**的全部再画一遍。

**诊断（改写任何代码之前先做这个）**：在渲染回调里打一行带每秒计数的日志，
例如 `draw-calls/s=60 lines/s=60 relations=1`。

> **如果每帧只提交一条、屏幕上仍是三条，多出来的是历史副本 —— 你的代码是对的，问题在提交之后那一层。**
> 别在业务代码里找。

**修法（按代价排序）**：

1. **接受它** —— 目标不动时（方块上的准星、死亡点、路径点）根本看不出来
2. **缩短移动中的几何体** —— 只在实体附近画 2~3 格指针，残影间距随线段一起变小
3. **改成即时/提交式绘制** —— 物理上不可能有历史副本，但要重写绘制层

⚠ **不要花几小时调 `persistForMillis` 或端点更新率**，两者都不是原因。实测改返回值上的属性
到不了真正被 drain 的实例（渲染路径在 gizmo 加入时就已经定好过期时间）。

## D5. 文字/图标被盖住 —— 问题在 z 层级，不在绘制顺序 `[字节码]`

**症状**：自己 `drawString` 的数字被物品图标压住。怎么调绘制顺序都没用。

**根因**：原版画物品装饰时做了 `pose.translate(0, 0, 200.0f)`。你的文字在 z=0，天然在下面。

**诊断**：反编译原版，看字节码里的常量。**调绘制顺序无效时，就是 z 问题。**

**修法**：不要自己画，改传文本给原版接口：

```java
g.itemDecorations(font, stack, x, y, String.valueOf(count));   // 26.3
// 1.21.1 叫 renderItemDecorations（多了个 render 前缀）
```

原版接口自带 z 抬升、右对齐、阴影。

⚠ 方法名在 26.3 改过：`renderItemDecorations` → **`itemDecorations`**。
名字变了但没有提示，只有编译失败时才发现。

**触发条件**（字节码）：`count == 1 && text == null` 才跳过 —— **传了 text 就一定画**。

**试错轨迹（4 轮全错，值得记）**：改绘制顺序 → 坐标错位；改 `renderSlotContents` → 坐标加两次；
修坐标系 → 位置对了但仍被遮；**第 4 轮反编译才找到 z=200**。

## D6. 文字背景压不住文字 `[字节码]`

**根因**：`GuiGraphics` / `GuiGraphicsExtractor` 把批量填充与文字分两批：
**所有 `fill()` 先画，所有 `text()` 后画**。所以「先 fill 再 text」的调用顺序不影响结果 ——
文字必然在所有填充之上。

**修法**：背景在 fill 批里先提交即可（它会自然在下方）；反过来「想让文字在填充下面」做不到。

## D7. 面板写死尺寸 —— 小窗口/高 GUI 缩放下掉出屏幕 `[实机]`

**症状**：`GUI scale 4` + `1280×720` 下标签按钮看不见、开关被左右裁；左上角坐标为负。

**根因**：面板写死 `400×300`，而该组合下 GUI 空间只有 `320×180`。

**修法**（三条一起用）：

```java
int panelW = Math.min(PREFERRED_W, this.width - 16);
int panelH = Math.min(PREFERRED_H, this.height - 16);
int y = Math.max(28, (this.height - totalHeight()) / 2);
if (hintY > firstButtonY() + totalHeight() + 2) drawHint();   // 提示只在压不到按钮时画
```

**render 与控件布局必须共用同一套函数**，否则改一处漏一处。

## D8. 按钮画得出来但点不动 `[实机]`

**根因**：`Screen` 内部维护三张表：`children` / `renderables` / `narratables`。
`children().add(button)` 只进一张。

**修法**：用 `addRenderableWidget(button)`（一次加三张表）。
它是 `protected`，用 AW 开放（见 C5）。

## D9. 渲染层归错 —— 内容被盖住或按钮丢样式 `[实机]`

**症状演进**：① 内容被遮蔽（把 `super.render` 挪最前）→ ② 按钮没了样式（底板盖住按钮）。

**根因**：`Screen.render` 内部先 `renderBackground` 再遍历 `renderables`。
不透明面板底板属于**背景层**：

- 写在 `super.render` **之前** → 被它的 `renderBackground` 盖住
- 写在 **之后** → 盖住按钮

**修法**（分层，各归各位）：

```
背景层  renderBackground / extractBackground     ← 面板底板
控件层  super.render / super.extractRenderState  ← 按钮
内容层  自画（配合 scissor 裁剪）
提示层  tooltip
```

> **归错层，怎么调顺序都会有一个被盖住。**

## D10. 透明像素写成 `alpha=0` `[实机]`

**症状**：整块区域发白，露出后面的游戏画面（「地图变白」）。

**根因**：本意「什么都不画」，实际是「露出地板」。

**修法**：HUD 贴图关键区域必须不透明；需要「无数据」语义时用专门底色，别用透明。

## D11. UV 上下颠倒 / 镜像 `[字节码]`

**根因**：`v=0` 是纹理**顶部**（PNG 第一行），与 OpenGL 原点在左下相反。

**判据**：**「只有对称图形正常」是镜像错误的典型信号。** 骷髅对（对称）看起来对，
对钩与喇叭（不对称）就错。

**诊断**：用不对称测试图（箭头）验证方向。

**修法**：左上 `(u0,v0)` 左下 `(u0,v1)` 右下 `(u1,v1)` 右上 `(u1,v0)`。

## D12. 顶点格式不匹配 → setter 静默失效 `[字节码]`

**症状**：某些元素不显示/全黑，报错完全不提示漏了哪个 setter。

**根因**：顶点格式不含某元素时，`beginElement()` 返回 `-1` 并**静默跳过**。

| 绘制介质 | 顶点格式 | 必须设 |
|---|---|---|
| `text()` | `POSITION_COLOR_TEX_LIGHTMAP` | position / color / uv / **uv2** |
| `lines()` | `POSITION_COLOR_NORMAL` | position / color / **normal** |
| `debugQuads()` | `POSITION_COLOR` | 只有 position / color |

26.3 `submitCustomGeometry` 画带纹理的几何必须**四个 setter**，缺一个可能不显示或全黑：

```java
buffer.addVertex(pose, x, y, 0.0F).setColor(r, g, b, a).setUv(u, v)
      .setOverlay(OverlayTexture.NO_OVERLAY).setLight(FULL_BRIGHT).setNormal(pose, 0f, 0f, 1f);
```

## D13. 透明度低于 `0x80` → 等于没画 `[实机]`

**症状**：「范围框没了」。它其实画了；`0x30`（19%）再被 `alphaMultiplier` 乘一次 → 个位数百分比。

**修法**：调试绘制透明度不低于 `0x80`；「不糊屏」靠线宽/减少元素，**不靠压 alpha**。

## D14. billboard 矩阵做错 `[实机，错了 3 次]`

**症状演进**：① 完全看不见（转两次，四边形侧对镜头）→ ② 能看见但歪斜、侧看变一条线、
方向颠倒 → ③ 正确。

**根因**：手算 `Axis.YP.rotationDegrees(-camYaw) + XP.rotationDegrees(camPitch)` 多转了一次；
或用 `camera.rotation()` 的共轭。

**正解**（`PoseStack` 进入世界渲染时已含相机朝向逆变换，世界矩阵本身即相机空间）：

```java
pose.mulPose(camera.rotation());                 // 不取共轭
pose.scale(0.025f, -0.025f, 0.025f);             // Y 为负
```

**诊断**：**不要靠推理，去反编译原版里做同一件事的代码。**
`EntityRenderer.renderNameTag()` 就是标准答案。

## D15. 一组图标逐个旋转再逐个偏移 `[实机]`

**症状**：三个图标互相遮挡、侧看穿插。

**根因**：每次独立绘制各自 `mulPose(billboard)`，而横向 `translate(±step)` 在**世界坐标系**里做。

**修法**：先整组旋转，再在局部坐标里排布：

```java
pose.pushPose();
pose.mulPose(billboard);
pose.translate(-step, 0, 0); emit(0); emit(1);
pose.translate(+step, 0, 0); emit(2);
pose.popPose();
```

> 一般规律：**一组要「一起面向镜头」的东西，旋转必须提到组外做一次。**

## D16. 调线宽无效 —— core profile 钳制为 1.0 `[实机]`

**根因**：OpenGL core profile 把 `GL_LINES` 线宽钳制为 1.0（很多驱动的
`GL_ALIASED_LINE_WIDTH_RANGE` 就是 `[1,1]`）。`glLineWidth(2.0)` 要么被忽略，要么抛 `GL_INVALID_VALUE`。

**修法**：展开成四边形 billboard strip：

```java
// n = normalize(p2 - p1); v = 线中点 → 摄像机; s = v × n; 四角 = 两端点 ± s*(w/2)
```

⚠ 必须处理退化：视线与线平行时叉积为 0 → NaN 顶点 → 整批顶点数据可能被丢弃。
格式用 `debugQuads`。

## D17. HUD 抖动 —— partialTick 被丢弃 `[实机]`

**症状**：路径点标记以约 20 次/秒的节奏跳格。

**根因**：注册处 `(graphics, delta) -> render(graphics)` 把 `delta` 丢了，
内部硬编码 `getEyePosition(1.0f)` → 永远取 tick 边界，无帧间插值。

**诊断**：grep 硬编码 `1.0f` 的 `getEyePosition` / `getViewVector` —— 基本就是抖动 bug。

**修法**：

```java
// 注册处
HudElementRegistry.addLast(ID, (g, delta) ->
        render(g, delta.getGameTimeDeltaPartialTick(false)));
// 内部
Vec3 eye = cameraEntity.getEyePosition(partialTick);
```

加防御：越界或 NaN 退化到 `1.0`。残留 1 像素量化可接受。

## D18. 世界锚定的标记随玩家移动抖动 `[实机]`

**根因**：标记用玩家每 tick 的位置当锚点（20 Hz），镜头每帧更新（60~240 Hz）。

**修法**：把标记改画在 **HUD** 上，用相机自己的视图投影矩阵投影 —— 见
`client-rendering.md` 的「世界坐标 → 屏幕」一节。

---

# E. 数据链断

功能在跑，数字/状态是错的。

## E1. 数字大了一百多倍 —— 采样计数当成了并发数 `[实机]`

**症状**：一堆 288 个掉落物显示成 `x34560`。看起来像灾难，其实是显示错误。

**根因**：每 5 tick 采样一次，600 tick 的窗口采样 120 次 → 288 × 120 = 34560。

**诊断（通用的「单位成本反算」）**：算「每个单位多少时间/多少字节」，看它是否落在合理量级。

> `34560` 次反算 ≈ 每个物品 24 µs，正好是 `ItemEntity#tick()` 的正常量级
> → 确认真实数量是 288。

**任何「数字大得离谱」的统计都可以用这招验证。**

**修法**：`count` 必须是**平均并发数量**，不是原始采样计数。

## E2. 分组数单调增长 —— 用对象身份当聚合键 `[实机]`

**症状**：

```
groups: 627 → 835 → 1431 → 1632   （一直涨）
```

涨到一定程度后抛 `NullPointerException: Cannot load from long array because ... getValue() is null`，
**而且这个异常是从服务端 tick 循环里抛出来的，直接把游戏崩了**。

**根因**：`BlockEntity#getType()` **不保证每次返回同一个 String 实例**。
用 `IdentityHashMap` / `==` 做 key，每采样一次就多一个键。

**诊断**：**观察分组数是否稳定。** 同一窗口内它应该是稳定值。单调增长 = 聚合键用了引用相等。

**修法**（三层，第 3 条最重要）：

1. key 改成注册表 id 字符串（值相等）
2. 循环里加 null 保护
3. `report()` 整个包进 `try/catch/finally`

```java
try {
    produceReport();
} catch (Throwable t) {
    LOGGER.warn("report failed, skipping this window", t);
} finally {
    resetWindow();   // 一定要重置，否则下一个窗口带着坏状态继续
}
```

**回归信号**：`groups=` 在多个窗口之间应该**稳定**。在涨就是聚合键又坏了。

## E3. 倒计时「每 N tick 减 1」—— 把调用次数当时间 `[实机，慢 20 倍]`

**症状**：`/tick sprint 6D` 后进度条纹丝不动。

**根因**：144000 tick 只被调用 7200 次（每 20 tick 一次），每次减 1 → 只推进 7200 tick = 10%。
速率慢 20 倍。

**诊断**：一次算术就够 —— 总 tick ÷ 调用间隔 vs 总时长。

**修法**：时间戳差值模型。

```java
private int totalTicks, elapsedTicks;
private long anchor = -1L;                    // 当前段起点；-1 = 停表

public int remainingTicks(long now) {
    int done = elapsedTicks;
    if (anchor >= 0L && now > 0L) done += (int) (now - anchor);
    return Math.max(0, totalTicks - done);
}
```

同步时 `saveAdditional` / `loadAdditional` / `getUpdateTag` **三个都要带这三个值**。

## E4. 哨兵值参与算术 → 整型溢出，闸门永不放行 `[实机]`

**症状**：HUD 永远停在「等待服务器数据…」，什么都不画。日志里有前面几步，但没有「扫描=N 名」。

**根因**：

```java
long last = LAST_SCAN.getOrDefault(uuid, Long.MIN_VALUE);
if (now - last < gate) continue;      // now - Long.MIN_VALUE 溢出仍为负 → 恒 < gate
```

**诊断**：写 20 行 `main` 打印几个时间点的 `now - last`，全为负 —— 用这个证明根因，不靠猜。

**修法**：**表达「没有」用 `null` / `Optional` / 布尔量，不要用哨兵值。**

```java
Long last = LAST_SCAN.get(uuid);
if (last != null && tickNow - last < gate) continue;
```

**同一坑的第二处**：自动保存永不触发（`lastSave = Long.MIN_VALUE`）→
用 `boolean savedOnce` 表达「从未」，初值不参与减法。

## E5. 用维度时钟做节拍 → 下界/末地静默失效 `[字节码]`

**症状**：主世界完全正常；进下界扫一次后再也不扫。

**根因**：`the_nether` 的 `dimension_type` 没有 `default_clock` 且 `has_fixed_time: true`
→ `getDefaultClockTime()` 恒为 0 → `0 - 0 < gate` 恒成立。

**诊断**：读 jar 内 `data/minecraft/dimension_type/*.json` 核对字段。
**「只在非主世界复现」是关键线索。**

**修法**：**节拍一律用 `server.getTickCount()`（单调递增）**；
世界时钟只用于显示「现在游戏内几点」。

## E6. 客户端「数据是否过期」用世界时间 `[实机]`

**症状**：进下界后永远显示「（数据已停止更新）」。

**修法**：记录收包的**墙钟** `System.currentTimeMillis()`，阈值 = 刻数 × 50 ms。

> 推论：跨进程/跨机器的时间判断只能用「本地收到的时刻」，不能用报文里的游戏时间。

## E7. 窗口是 600 tick，不是 30 秒 `[实机]`

**根因**：20 tps 下是 30 秒，60 tps 下只有 10 秒。报告头里的「最近 N 秒」硬编码 30 →
在快 tick 的服务器上肉眼可见。

**修法**：凡是要显示「多少秒」，用墙钟（记录 `windowStartMillis`）计算。

**相关**：`MSPT` 这个指标在 tick 率不是 20 时没有意义。
一个玩家在 60 tps 下，每 tick 的时间预算是 16.7 ms 而不是 50 ms。
**拿绝对值当门槛，等于假设所有人都在 20 tps。**

## E8. 缓存会被整体替换的引用 `[实机]`

**症状**：功能数据永远是 0，但调用点、开关、API 全都正常。

**根因**：`State` 先 `new StatsRecorder()`（A），`loadStats()` 把字段换成 B；
`HopperDestructor` 构造时抓住了 A → 继续往 A 记账、界面读 B。

**诊断**：查对象生命周期，找「整个替换」的那一行。无任何报错，数据静静写进垃圾对象。

**修法**：`new HopperDestructor(this::stats)`（Supplier，每次现取）。

## E9. 多创建点只初始化一处 —— 死代码幻觉 `[实机]`

**症状**：换语言/重载配置后功能用默认值。

**根因**：字段初始化里注入 resolver；`applySettings()` 因 `loadedLocale` 初值 `null` 使比较恒 `true`
→ 启动 100% 重建，**构造函数里的初始化是死代码**。

**诊断**：某段初始化「必定会在启动后立刻被覆盖」→ 它就是死代码，只给人「已经处理了」的错觉。

**修法**：抽工厂方法 `createUiModel()`，重建点显式调 `applyItemNameResolver(uiModel)`。

## E10. UNKNOWN 退化成失败（三态坍塌）`[实机]`

**症状**：多人游戏里每只村民都画红叉，而那台机器可能完全正常 → 玩家会去拆一台没坏的机器。

**根因**：用单一 `NEVER` 常量同时表示「从未发生」和「读不到」。

**修法**：三态 + 第四态：

- `OK`（数据完整且满足）/ `BAD`（数据完整且不满足）/ `UNKNOWN`（数据不可得，灰/问号）
- 必要时加「黄色 = 个体条件满足但群体/生成点还差」，否则「什么都对就是不刷」会显示成红叉

所有 `withXxx` 复制方法**必须原样带上「数据已知」标志位**，漏一个就把「不可得」悄悄变回「从没发生」。

> **红色误报 < 绿色误报。绿色误报的破坏力更大。**
> 「记忆读不到」比「睡眠读不到」更危险 —— 前者会产生错误的绿勾。

## E11. 缓存数组越界静默返回兜底值 `[实机，最曲折的一次]`

**症状**：某版本上沙子、羊毛、黑曜石全渲染成灰色，另一版本正常。

**根因**：`cache = new int[BLOCK_STATE_REGISTRY.size()]` 构造时一次定死；
表建好后注册表又长出新方块（模组方块客户端初始化阶段才注册）→ id 越界 → `return FALLBACK`，
**不写日志、不缓存**。

**诊断（关键手法）**：加无条件诊断日志，发现**关键矛盾**：

```
colour diag 0 次 / colour fallback 0 次 / water colour diag 4 次 且 base=#808080
```

既没走诊断也没走兜底日志却返回了兜底色 ⇒ **代码根本没执行到 compute**。

**修法**：越界时 `ensureCapacity(id + 1)`；`cache` / `tintFlag` 从 `final` 改为可重新赋值。

> 教训：**前两轮的修改（遍历所有四边形、`MapColor` 兜底）代码本身是对的，
> 但完全没被执行到。** 兜底路径必须可观测。

## E12. 「数据没更新」—— 把整条链路列出来逐层确认 `[实机]`

不更新的可能断点有五个，逐层确认，任何一层缺失整条链路就断：

```
写入端有没有真写 → 有没有发通知 → 接收端有没有收到 → 读取路径有没有缓存 → 缓存有没有失效机制
```

真实案例（小地图不跟随地形变化）三层同时有问题：

1. 重合成条件只判位置/朝向/缩放，玩家站着不动永远不重算
2. `if (payload.isEmpty() && readOnly) refreshIfChanged(...)` —— 只有读不到内容才查文件变化，
   已存在的瓦片永远返回内存缓存
3. 大地图关闭时 `setWriteListener(null)` 把**唯一**监听器清了，小地图再也没机会收到通知

**修法**：通知改多播（`CopyOnWriteArrayList`）；加 `tilesDirty` 脏标记；
`refreshIfChanged` 必须放在 `container(...)` **之前**（那里会把旧句柄放进缓存）。

## E13. 单监听器互相挤掉 `[实机]`

**修法**：多播静态回调，逐个 `try/catch`：

```java
private static final List<BiConsumer<Integer,Integer>> LISTENERS = new CopyOnWriteArrayList<>();
for (var l : LISTENERS) { try { l.accept(a, b); } catch (Throwable ignored) { } }
```

## E14. 调色板满盘返回索引 0 → 像素丢失 `[实机]`

**根因**：索引 0 的语义是「无数据」（透明），满盘返回 0 等于丢像素。

**修法**：满盘退回**最近色**。但先确认是否真会满 —— 实测 LOD0 的 155 张瓦片最坏 255 色，
0 张超 256。

## E15. 双线性里平均 alpha → 实心区变半透明 `[实机]`

**修法**：alpha 取**最大值**，不平均。
采样点还要偏移 `0.5`（方块格覆盖 `[n, n+1)`，中心在 `n+0.5`）。
无数据角的权重要归零后归一化；`total <= 1e-9` 退回单点采样。

## E16. 群系 tint 被按区块缓存 → 永久色带 `[实机]`

**症状**：地图上出现**区块对齐**的色带，之后再也不更新。

**根因**：草/叶色走 `BlockTintCache`，按区块缓存；`biomeBlendRadius = 2` 时采样相邻区块，
块加载不全时整块 tint 偏移，随后被指纹记录，再也不会重采。

**诊断**：色带边界是否严格对齐区块边界。

**修法**：`ClientLevel.calculateBlockTint(pos, resolver)` 是 `public` 且绕过 `BlockTintCache`；
用 `UncachedTintGetter` 包一层 `ClientLevel`，`getBlockTint` 直接转调。

## E17. 方块取色用了「破坏粒子材质」`[实机]`

**症状**：草地渲染成棕色斑块。

**根因**：`getParticleMaterial(state)`（26.3）/ `getParticleIcon(state)`（1.21.1）
是**破坏粒子**材质，`grass_block` 返回 `dirt`（棕色 `#866043`）。

**诊断**：在关键路径打 sprite 名与平均色 —— 日志里看到 `sprite=dirt` 才定位。

**修法**：取顶面四边形贴图。降级顺序：
顶面 → 侧面（十字形植物无顶面四边形）→ 粒子材质 → `MapColor` → 兜底灰。

**配套坑**：只取贴图平均色**不乘 tint** → 树叶/草渲染成灰色（`oak_leaves #909090`）。
用 `BakedQuad.MaterialInfo.isTinted()`（26.3）/ `BakedQuad.isTinted()`（1.21.1）
判断哪些面着色 —— **模型自己清楚，比去 `BlockColors` 碰运气查准确**。

**水的特例**：水贴图接近灰白，且水在 `BlockColors` 里没有 block tint。
真正让它变蓝的是**群系水色** → 必须单独处理，显式取 `Biome#getWaterColor()`。

## E18. Gson 反射 private record → 存盘静默失败 `[实机]`

**症状**：存/读档静默失败，日志只有一条 `JsonIOException`；界面数据永远是初始值。

**根因**：Gson 反射 private record 抛 `IllegalAccessException`。

**修法**：DTO 一律用 record 且**不能 private**。

## E19. 全量快照与增量包混在同一通道 `[实机]`

**症状**：数据忽多忽少、偶发丢条目。

**根因**：客户端把增量包当全量替换。

**诊断**：两侧都打计数 —— 「本包 X 名 / 现有 Y 名」。

**修法**：客户端必须**合并**而不是替换。

## E20. 新增持久化状态只改了一半 `[实机]`

**症状**：不关游戏一切正常；关游戏/换世界 → 数据全丢。

**根因**：字段、持有者、UI、测试都改了，`StatsCodec.write/read` 一个字都没提它。

**诊断**：纯内存测试抓不到 → 必须 `write(a) → read(b) → 断言 b == a`。

**修法**：新增任何跨会话状态必须同时改**三处**：数据类 / 序列化（write + read）/ 往返测试。

配套五条断言（本项目验证过的组合）：

```
xxxSurvivesRoundTrip
fileContainsXxxLines
oldFileWithoutXxxStillLoads
malformedXxxLineIsSkipped
xxxStartTimeIsPersisted
```

---

# F. 工具链与流程类静默失败

## F1. 「改了代码但游戏里没效果」`[实机]`

**排查顺序**（不要跳步）：

1. **这个文件真的被引用吗**（不是死文件）
2. **产物真的更新了吗** —— 解压 jar 看有没有新 class / 新 lang key
3. 反编译看实际行为
4. **最后**才怀疑自己的逻辑

> 语言键问题先解压 jar 确认 lang 里有没有那个键，比读代码快 10 倍。

**相关**：部署后 jar 哈希不变 —— Gradle `Copy` 任务会「跳过未变化文件」。
用 `Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING)` 强制覆盖。

## F2. 两个同 mod id 的 jar → 游戏直接启动失败 `[实机]`

**症状**：`Duplicate mod id: ironfarm`。不是「选新的」，是直接失败。

**修法**：部署前先按**前缀**删旧 jar（`ironfarm-fabric-*.jar`，不是按当前版本号），再复制；
部署后比对 `Get-FileHash`。

## F3. 「还是不对」先确认新版本真的加载了 `[实机]`

**症状**：`mods` 目录已是 `0.52.0`，但最新日志还停在旧版本记录 —— 0.52.0 从未成功启动过。

**诊断顺序**：

```
日志里的 Found mod file "xxx-0.52.0.jar"
  → 日志 mtime vs mods 目录 mtime
  → 崩溃报告时间戳
  → 是否有正常退出记录（Stopping! → Clearing ModLoader）
```

> 「重新生成」不等于「用新代码重新生成」。
> 验证链每一环（服务端 jar、世界数据、镜像）都要同版本。

## F4. 日志戛然而止的归因 `[实机]`

**诊断步骤**：

1. 与成功日志比「同一位置之后还有什么」（成功会到 `Created window`）
2. 统计历史日志的结尾模式
3. 确认自己代码那时还没执行
4. **查 `<clinit>`** —— 静态初始化有副作用时，类加载本身就会执行代码

> **只看「崩溃日志里没有我的 mod 字样」是不够的。**
> `javap -p -c` 反编译 `<clinit>` 确认无副作用；找自己第一条日志相对崩溃点的位置。

附注：崩溃后 workdir 里 0 字节的 `.abnormal` 是启动器记录「上次非正常退出」，
不是崩溃原因本身。

## F5. 崩溃排查第一步永远是读 crash-report 的 `Caused by` 链 `[实机]`

**症状**：用户说「打开漏斗崩溃」，崩溃栈里却是 `class_492`（`MerchantScreen`）。

**教训**：**不要只按用户字面描述找代码。**

## F6. 全局替换破坏代码结构 `[实机]`

**症状**：小地图完全消失 / 编译报「未命名类」/ 缩进被破坏。

**根因**：删掉了 `this.textureId = Identifier...` 整行；替换留下多余的 `}` 使类提前闭合；
16 空格缩进被改。

**纪律**：

- 改完**一个文件**就验证，不要攒一堆再检查
- 改完统计花括号深度（应为 0）并重新读取改动区域
- 用 `.Replace()`（字面量）而不是 `-replace`（正则）处理类名/路径
- 替换前把 old / new 各自 `Write-Output` 出来比一眼 —— 防止 `Replace('X','X')`

## F7. 用中文做匹配锚点 `[实机]`

**症状**：文件被破坏后中文变乱码，edit 的 `old_string` 再也匹配不上。

**修法**：锚点只用 ASCII 代码行。

---

# 附录：一句话清单

按遇到问题的频率排序。

1. 编译通过 ≠ 能跑；能跑 ≠ 跑对。
2. 先打原始值，再猜原因。
3. 先确认代码**被执行了**，再怀疑代码**写得对不对**。
4. 每加一个 mixin，启动一次；开发期 `require = 1`。
5. 没变红的断言等于没断言。
6. 异常被吞了就等于没测。
7. 报表代码出 bug，不该崩游戏。
8. 分组数应该稳定；在涨就是聚合键错了。
9. 表达「没有」用 `null`/`Optional`/布尔量，不用哨兵值。
10. 节拍用 `getTickCount()`，不用世界时钟。
11. 同名参数在不同版本里单位可能完全不同。
12. z 层级问题调绘制顺序是没用的。
13. 归错渲染层，怎么调顺序都会有一个被盖住。
14. 相机平移做两次或零次 —— 先数清楚。
15. 日志证明只提交一次而屏幕上有三份 → 问题在提交之后那一层。
16. 兜底分支不打日志就是排查盲区。
17. 「改了没效果」先查产物，再查逻辑。
18. 删东西之前，先打印路径。
