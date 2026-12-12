# 客户端渲染与输入

> **总纲：从「立即画」改成「描述这一帧」。**
> GUI 是提取渲染状态，世界空间是 gizmo 收集器 + 保留期，输入是 SDL（26.3 起），
> **HUD 与世界阶段的相机状态不是一回事。**
>
> 凡是 1.21.x 教程里的渲染写法，在 26.3 上基本都不能用。

---

## 一、世界坐标 → 屏幕：先查「投的是哪个点」

**价值不在公式，在排查顺序。** 一个投影功能改了四轮公式，真正错的是**输入坐标**与**数据来源阶段**。

### 决策树

```
├─ 世界渲染阶段（BEFORE_GIZMOS / SubmitCustomGeometryEvent / RenderFrameEvent.Pre）
│   └─ 相机可用 → 用 camera 的视图投影矩阵（配方 A）
├─ HUD 阶段（HudElementRegistry 回调）
│   └─ 相机不可信 → 用玩家 eye/look/fov（配方 B）
├─ 【先查这条】投影前确认「投的是哪个点」
├─ 身后判据：矩阵版 v.w <= 0；基向量版 depth <= MIN_DEPTH
└─ 失败也要画：退到固定兜底位置
```

### 配方 A：世界渲染阶段，零自由参数

```java
Matrix4f m = camera.getViewRotationProjectionMatrix(new Matrix4f());   // 必须拷贝
Vector4f v = new Vector4f(worldPos.subtract(camPos), 1);
m.transform(v);
if (v.w <= 1e-4F) return null;                    // 身后 ⇒ 除法会得到镜像假坐标
float screenX = ((v.x / v.w) * 0.5f + 0.5f) * guiWidth;
float screenY = (1 - ((v.y / v.w) * 0.5f + 0.5f)) * guiHeight;
```

⚠ **矩阵必须拷贝**（`new Matrix4f(...)`）：`Camera` 可能复用缓存矩阵，持引用会被下一帧原地改，
症状是「投影偶尔跳一下」，最难查。

### 配方 B：HUD 阶段，最终交付用这套

```
eye  = player.getEyePosition()
look = player.getViewVector(1.0F)
fov  = options.fov().get()              // 垂直 FOV，单位：度

right = normalize(-look.z, 0, look.x)   // 退化时回退 (1,0,0)
up    = right × look
depth = (target - eye) · look           // <= 0.001 视为身后

ndcX = ((target-eye)·right / depth) / (tan(fov/2) * aspect)
ndcY = ((target-eye)·up    / depth) /  tan(fov/2)
```

**水平方向要除 `tanHalf * aspect`** —— 原版 `fov` 是垂直的。

### 为什么 HUD 阶段不能用相机

**事实 A：相机状态跨阶段失效。** 同一帧在世界渲染阶段画得好好的紫框，
到 HUD 阶段从 `Camera` 取的数据已不能用。硬证据：

```
captureOk=true ageMs=15 … screen=null branch=fallback
```

快照抓到了、同帧，但矩阵变换后 `w<=0`。

**事实 B：`Camera.reset()` 的真实行为**（26.3 sources `Camera.java:503-508`）：

```java
this.level = null; this.entity = null;
this.attributeProbe.reset(); this.initialized = false;
```

它**只清 `level`/`entity`/`attributeProbe`/`initialized`，`position`/`rotation` 一个都没动**。

> 工程原先「reset 清空了相机」的推断是**错的**。这类「读了源码才发现自己记错」的条目要专门标注。

而 `Minecraft.getCameraEntity()` = `gameRenderer.mainCamera().entity()`，
`reset()` 把 `entity` 置 null ⇒ **必须有第二条判据兜底（「或」关系）**。

### 两者不互斥

**A 是「有可信相机时不要自己猜投影参数」，B 是「没有可信相机时改用永远有效的数据源」。**

### 真元凶（先查这条）

诊断日志 12 行全是 `branch=fallback`、`depth` 恒为负、`look.y` 恒正，
**但玩家看得见紫框** ⇒ 两者算的不是同一个点。

| 字段 | 含义 | 谁该用 |
|---|---|---|
| `cellX/cellY/cellZ` | **格点索引**（如 `(0,4,-1)`） | 只用于 `matches()` 判「玩家进的是不是这个泡」 |
| `x/y/z` | 泡的**世界坐标**（球心或核实过的空气点） | **紫框、聊天距离、屏幕标签**都用它 |

修法：把「该用哪个点」收成一个方法并写清原因；旧的两参构造**删除，只留一条路**。

回归钉子故意让格点与球心差很远：

```java
new Target(OVERWORLD, 0, 4, -1, 1000, -20, -2000);
// 断言 usesCenter=true notCell=true anchorOnCenter=true
```

> **「投影不出来」未必是投影的错 —— 先确认你投影的是不是那个点。**

### 可见降级：不要静默不画

投影失败时画在固定兜底位置（屏幕下方居中），断言覆盖
`behindFallback` / `nullFallback` / `offScreenFallback` —— 三种都必须退到兜底。

### 自检要用原版同一套数学

- 走矩阵路线：用 JOML `Matrix4f.perspective(...)` 钉「NDC 方向正确」
- **别用自造基向量测自己的公式**（自洽但可能整体偏）
- 走基向量路线：铺真值表 —— eye 在原点朝 -Z，正前方→正中、身后→null、+X→右、-X→左、
  +Y→上、FOV 变大→偏移变小

### 光栅化常用数值

```
每格像素      tanHalfFov    = tan(radians(fov)/2)
              pixelsPerBlock = (screenHeight/2) / (tanHalfFov * max(0.25, distance))
              pixelSize      = worldSize * pixelsPerBlock   （必须有上下限）

NDC → 屏幕     screenX = (ndcX*0.5+0.5) * guiWidth
              screenY = (0.5-ndcY*0.5) * guiHeight
              有效条件 clip.w > 1e-4 且 |ndcX|<=1 且 |ndcY|<=1

实体锚点      anchorY = lerp(partialTick, yo, getY()) + box.maxY + gap(≈0.42)
              不要用 getY() + 固定高度（鸡 0.7 / 铁傀儡 2.7 / 末影龙 8）
```

实测（70° FOV、480 高、世界宽 1.35 格）：2 格 116px / 4 格 58px / 8 格 29px / 16 格 15px。

### 插值与亚像素

标记「一格一格」跳，通常是三个独立原因叠加，要逐个消：

1. **锚点用 tick 位置（20 Hz）** → 实体位置按 `partialTick` 插值
   `Mth.lerp(partialTick, entity.xo, entity.getX())`
2. **HUD 绘制坐标是 int**，`42.7` 变 `42/43`，比插值粒度更粗
   → 用 pose 平移补小数部分（26.3 `Matrix3x2fStack`，1.21.1 `PoseStack`）
3. **手算针孔投影缺修正** → 见下

26.3 取 partialTick：`delta.getGameTimeDeltaPartialTick(false)`。

### 不要自己用 eye + options.fov() 重建针孔投影

世界相机含 **view bobbing、冲刺/水下/受伤 FOV 修正、第三人称相机后移、渲染距离**等修正，
手算全都没有。

验证方法：**站着不动 / 边走边看 / 冲刺 / 第三人称**四种状态截图，标记都应贴合。

---

## 二、世界空间：26.x 的 gizmo

26.x 提供了 `net.minecraft.gizmos` 包，官方给「调试用的世界标注」准备的正规通道，
比自己拼 RenderType 简单得多，而且天然支持窗口文字（billboard）。

```java
Gizmos.cuboid(aabb, GizmoStyle.strokeAndFill(0x80FF00FF, 2.0f, 0x30FF00FF));
Gizmos.line(from, to, 0xFFFF4040);
Gizmos.billboardText("label", pos, TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(0.85f))
      .setAlwaysOnTop();          // 穿墙
```

- `GizmoStyle`：`stroke(int)` / `stroke(int, float width)` / `fill(int)` / `strokeAndFill(int, float, int)`
- `GizmoProperties`：`setAlwaysOnTop()`（穿墙）、`fadeOut()`、`persistForMillis(int)`
- 穿墙是**独立的一遍绘制**：`LevelRenderer$FinalizedGizmos` 把结果分成
  `alwaysOnTopPrimitives()` 与 `standardPrimitives()`
- `TextGizmo$Style` **只有 `color` / `scale` / `adjustLeft` 三个字段**，没有背景/描边参数
- 线宽单位是**屏幕像素**（`GizmoStyle.DEFAULT_WIDTH = 2.5F`，`Gizmos.line` 默认 `3.0F`）

### 提交时机

| 加载器 | 怎么提交 |
|---|---|
| Fabric 26.3 | `LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> { ... })` |
| NeoForge 26.3 | 两说，见下 |

`BEFORE_GIZMOS` 由 Fabric 的 `LevelRendererMixin.beforeCollectGizmos` 注入在 `submitFeatures` 里、
紧接 `finalizeGizmoCollection()` 之前 —— **收集器还开着**，这就是在那里调 `Gizmos.*` 有效的原因。

#### NeoForge「画 gizmo」挂哪个事件：两份材料说法不同（都跑通过，别当冲突）

| 说法 | 依据 | 做法 |
|---|---|---|
| A `SubmitCustomGeometryEvent` | 该事件在 `LevelRenderer#submitFeatures` 里、紧接 `finalizeGizmoCollection()` 之前 posted；且 `collectPerFrameRenderThreadGizmos()` 是 public | 事件里开 collector → 调 `Gizmos.*` → 关 |
| B `RenderFrameEvent.Pre` | 原版 `Minecraft#renderFrame` 的 `ClientHooks.fireRenderFramePre(...)` 就写在 `try (levelRenderer.collectPerFrameRenderThreadGizmos())` 里面 | 直接调，不用自己管 collector |

**判断顺序**：

1. 先按 **B**（代码最少）
2. 若 B 下抛 `IllegalStateException`（该版本此时段不在收集窗口），改按 **A**：
   `try (var ignored = levelRenderer.collectPerFrameRenderThreadGizmos()) { … }`
3. **两种都别用 `ExtractLevelRenderStateEvent`** —— 它在 `LevelExtractor#extract` 里触发，
   而把主线程 gizmo 倒进渲染器的 `extractGizmos()` 在**它之前**就执行完 ⇒ **晚一帧**
   （表现为「框比实体慢半拍」，快速平移最明显）

> 这一招（打开 public 收集器）是**五个穿墙渲染器移植时函数体一行没改**的原因。

### 收集器是 ThreadLocal

`Gizmos` 把收集器放在 `ThreadLocal` 里；没有收集器时 `addGizmo` 抛：

```
IllegalStateException("Gizmos cannot be created here! No GizmoCollector has been registered.")
```

收集器只在这几个点装上：

- `Minecraft.collectPerTickGizmos()`（客户端 tick）
- `LevelRenderer.collectPerFrameRenderThreadGizmos()`（渲染线程，每帧）
- `LevelExtractor.collectPerFrameMainThreadGizmos()`（主线程抽取）
- `IntegratedServer.processPacketsAndTick`（集成服务端 tick）
- `GameTestServer.initServer`

三条推论：

1. **不能在任意线程或普通 HUD 回调里加 gizmo**
2. **单人档在服务端 tick 里也能发 gizmo** —— 这是客户端钩子拿不到时的退路
3. `billboardText` 在某工程实测「屏幕上什么都没有」⇒ **文字类需求优先 HUD，
   不要先赌世界空间文字**

### 三个必踩的坑

| 坑 | 判据 | 详见 |
|---|---|---|
| **保留式** → 移动目标出现 2~3 份 | 每帧只提交一次而屏幕多条 = 历史副本，代码是对的 | `silent-failures.md` D4 |
| **远平面裁剪** → 远处标记完全不画 | 目标在视锥内吗？超过 24 格锚定了吗？ | `silent-failures.md` D1 |
| **坐标是绝对的** → 不要自己减相机 | 差值等于相机位置 = 多减了一次 | `silent-failures.md` D2 |

---

## 三、世界空间：1.21.1 的 RenderType

1.21.1 没有 gizmo，必须自己开 buffer。两个核心难点：

### 1. 姿态栈在 `AFTER_ENTITIES` 是「单位阵」

`getPoseStack()` 返回的矩阵**不含相机平移**。提交 `(x, y, z)` 会按世界原点画。

```java
Camera camera = minecraft.gameRenderer.getMainCamera();
Vec3 cam = camera.position();
pose.translate(-cam.x, -cam.y, -cam.z);
```

反查验证：`LevelRenderer#renderEntity` 内部传的是 `d0 - camX`（`d0` 是实体世界坐标），
即引擎自己也在这里做减法。

### 2. 穿墙靠换 RenderType，不是靠关深度测试

```java
RenderType.lines()               // 写深度 → 墙后的线被挡住
RenderType.debugLineStrip(2.0)   // 不写深度、不做深度测试 → 画在一切之上
```

两者顶点格式不同（`debugLineStrip` 带法线/位置布局），**必须分开开 batch**。

### 渲染阶段契约（见 `silent-failures.md` B5）

唯一同时满足「有 consumers」和「有 matrixStack」的阶段是 **`AFTER_ENTITIES`**。

---

## 四、HUD

```java
// Fabric 26.3
HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "my_hud"),
        (graphics, delta) -> { /* GuiGraphicsExtractor */ });
```

- `HudElement#extractRenderState(GuiGraphicsExtractor, DeltaTracker)`
- `HudRenderCallback` 在 26.1 已移除
- 尺寸用 `minecraft.getWindow().getGuiScaledWidth()/Height()`（GUI 单位，不是物理像素）
- 本地提示（不发服务器）：`minecraft.gui.hud.getChat().addClientSystemMessage(component)`
- **`LocalPlayer#displayClientMessage` 在 26.3 不存在** → 用 `sendSystemMessage(...)`

### HUD 与世界的区别

| | 世界空间（gizmo） | HUD |
|---|---|---|
| 坐标系 | 世界坐标 | GUI 单位 |
| 相机状态 | 可信（当帧矩阵） | **不可信** |
| 保留行为 | 保留式，有残影 | 立即模式，无残影 |
| 世界锚定元素 | 会随镜头 tick 抖动 | 可用矩阵投影，每帧平滑 |

**结论：屏幕空间的标记一律用 HUD，不要用世界 gizmo。**

### HUD 位置不要写死成 `guiH - N`

原版 UI 已经占了这些区域：

| 元素 | 位置 |
|---|---|
| 效果图标 | 从 `guiH-52` 起向上，每行 25 像素 |
| 动作栏提示 | `guiH-72` 一带 |
| 血条 / 饱食度 | `guiH-39` 一带 |

按当前效果行数动态避让，或至少留足余量并实测。

### HUD 文字清晰度

CJK 字形来自 GNU Unifont，每字 **16×16 点阵**。放大倍率 = 放大位图，这是原版机制。

**整数倍清晰 / 非整数发虚的根因**：图集最近邻采样。

- 整数 N 倍：源像素 → 屏幕正好 N×N 方块，边界对齐
- 非整数：源像素边界对不齐屏幕像素边界，1px 竖线有的占 2 px 有的占 3 px，
  而「一」（U+4E00：16 行里只有一行 `FFFE`）这种整字只有 1px 高的笔画可能被整条跳过 → **断笔**

**换 TTF 就清晰是误解**：TTF 也在资源重载时栅格化进图集，与位图字形走**完全相同**的管线
（`GlyphRenderTypes.createForGrayscaleTexture` → `RenderTypes.textGrayscale` →
`RenderPipelines.GUI_TEXT_GRAYSCALE`）。游戏没给 TTF 任何特殊待遇。

- 显示像素 = `size × guiScale`，烘焙像素 = `size × oversample` → 约掉 size
- **只要 `oversample >= guiScale` 就清晰**

```json
{ "providers": [ { "type": "ttf", "file": "mypack:font/x.ttf", "size": 11, "oversample": 3 } ] }
```

治本方案按代价排序：

1. **整数档位**（零成本）
2. **高分辨率中文字体资源包** —— 覆盖 `include/unifont.json`，**别动 `default.json`**，否则英文一起变
3. MSDF（Caxton）—— 与 Iris 不兼容，开光影时世界内文字不显示；内置字体一般无中文

排查「文字模糊」先排除**二次缩放**：Windows 显示缩放 125%/150%；渲染优化模组/光影的渲染分辨率
低于 100%；光影后期（FSR/DLSS/锐化）作用到 UI 层。

---

## 五、GUI：提取渲染状态

### 对照表

| 1.21.x | 26.3 |
|---|---|
| `GuiGraphics` | `net.minecraft.client.gui.GuiGraphicsExtractor` |
| `Screen#render(GuiGraphics,int,int,float)` | `Screen#extractRenderState(GuiGraphicsExtractor,int,int,float)` |
| `AbstractWidget#renderWidget(...)` | `#extractWidgetRenderState(...)`（protected abstract） |
| `drawString` / `drawCenteredString` | `text(...)` / `centeredText(...)` |
| `renderItemDecorations(...)` | **`itemDecorations(...)`**（去掉了 `render` 前缀） |
| `blitSprite(Identifier, ...)` | `blitSprite(RenderPipeline, Identifier, ...)`，管线常量在 `RenderPipelines` |
| `Minecraft#setScreen` / `Minecraft.screen` | `minecraft.gui.setScreen(...)` / `minecraft.gui.screen()` |
| `renderBackground(...)` | `extractBackground(...)` |
| `PoseStack`（3D，`pushPose`/`translate(x,y,z)`） | `Matrix3x2fStack`（2D，`pushMatrix`/`translate(x,y)`） |
| `ResourceLocation` | `Identifier` |

`GuiGraphicsExtractor` 实测方法：
`fill` / `fillGradient` / `outline` / `text(...)` / `centeredText` / `enableScissor` / `disableScissor` /
`pose():Matrix3x2fStack` / `guiWidth()` / `guiHeight()`

### 文字重载的纠错（一条流传很广的错误说法）

| 方法 | 5 参 | 6 参（带 `boolean dropShadow`） |
|---|---|---|
| `text(Font, String\|FormattedCharSequence\|Component, x, y, color)` | 有 | **有** |
| `centeredText(Font, String\|Component\|FormattedCharSequence, x, y, color)` | 有 | **没有** |

**所以 `text(...)` 有阴影参数，`centeredText(...)` 没有。** 曾经的失败极可能是把 `false`
传给了 `centeredText`。

> 教训：跨版本照抄 API 要压住，但**也别把错误结论记进 skill**。

### 三个真花时间的点

1. **覆写 `render` 能编译、永远不被调用** → 空白屏、零报错（`silent-failures.md` B1）
2. **自绘控件必须实现两个方法**：`extractWidgetRenderState(...)` **和**
   `updateWidgetNarration(NarrationElementOutput)`。后者极易漏，且**只在补上前者之后**才报错。
   直接调 `defaultButtonNarrationText(output)` 收工。
3. **别在 graphics 对象上存每帧可变状态** —— 提取调用一帧内可能发生多次，
   而且可能在「绘制路径」之外。一切都从自己的状态推。

```java
public class MyScreen extends Screen {
    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.centeredText(this.font, Component.literal("hi"), this.width / 2, 16, 0xFFFFFFFF);
        g.text(this.font, Component.literal("left"), 10, 40, 0xFFAAAAAA);
        g.fill(10, 50, 110, 51, 0x40FFFFFF);            // 1px 细线
    }
}

public class Toggle extends AbstractWidget {
    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(), 0xFF565656);
    }
    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        this.defaultButtonNarrationText(output);
    }
    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) { /* 翻状态 */ }
}
```

Tooltip：`g.setTooltipForNextFrame(font, List<Component>, Optional<?>, mouseX, mouseY)`。

### 设置界面不暂停游戏

```java
@Override
public boolean isPauseScreen() {
    return false;
}
```

单人游戏里开着菜单时，掉落物的倒计时还在继续走。对「边看菜单边观察世界」的工具这是正确行为
—— 否则玩家一开菜单，所有计时都冻结，**测出来的东西全是假的**。

> 展示实时数据的设置页必须返回 `false`，否则「数据不刷新」看起来像你的 bug。

### 别把界面叠在自己身上

入栈前守卫 `if (!(current instanceof MyScreen))`。

### 选项卡式界面：不要把两个旧 Screen 叠起来

**错误做法**：在新 Screen 里 `new` 两个旧 Screen 分别调 `render`。

- 旧 Screen 的 init/render 生命周期不会自动跑
- widget 互相覆盖
- 两个旧 Screen 各有标题/语言按钮/Done，叠起来必然重复

**正确做法**：

```
一个外壳 Screen 管公共框架（标题、选项卡栏、语言按钮、Done）
SettingsTab 接口只描述 init / render / mouseScrolled / mouseClicked / mouseReleased / keyPressed
实现类保留原页面布局
控件经 host.addTabWidget 加入当前 Screen，切页时 clearWidgets 统一清理
语言切换与窗口缩放都走 rebuildWidgets 重新 init 当前页
```

三条配套纪律：

- **不要在 tab 里长期持有已从 Screen 移除的 widget 并继续绘制**
- **隐藏控件不仅要 `visible=false`，还要 `active=false`**，否则还能被点到
- **滚动时控件位置要跟着行移动**，原版 Screen 不会帮你做

### 选项卡数量变化会挤掉后面的按钮

标签宽度 = 可用宽度 / 标签数，但最小宽度常量太大时，加语言按钮占位后总和超宽。
把最小标签宽度降到 36，语言按钮宽度按 `width/4`（不是 `width/3`），
并给 tabGaps 预留 `(n-1)*GAP`。**在最小窗口（321 GUI 宽）下四个标签都要能看见且可点击。**

### 行高自适应

```java
行高   = clamp(可用高度/行数, ROW_MIN, ROW_MAX)
放不下 → 启用滚动（maxScroll = blockHeight - viewHeight）
内容区统一 enableScissor 裁剪，半截行不要溢出到提示区
描述行只在 rowHeight >= 32 时才显示
```

### 拖动型控件不能依赖 `AbstractSliderButton.dragging`

26.3 里它是 `private`。自己维护 `held/released` + `consumeRelease()` 状态机，
**只在 `consumeRelease()` 返回 true 时提交值**，避免「任意一次释放都提交」。

> 真实事故：因此把 `1.5` 写进配置（根本没拖滑块）。

### ⚠ 崩溃：在控件回调里改界面尺寸会让游戏直接退出

**症状**：点某个档位按钮，游戏瞬间退出。**无异常、无 crash-report、无 hs_err**，
日志停在最后一条自定义 log 后就没了。

**根因**：同一次点击内发生两次界面重建 ——

1. `options.guiScale().set(level)` 的 `onValueUpdate` 回调 → `resizeGui()` → 重建当前 Screen
2. 代码里又显式调了一次 `resizeDisplay()`

第一次重建把正在响应点击的控件从控件表里摘掉，第二次在空窗口上继续重建。

**正解**：所有尺寸变更「先记录、下个客户端 tick 统一应用一次」：

```java
GuiScaleApplier.requestApply();
// 下一 tick
GuiScaleApplier.applyIfPending();
```

**绝不调 `options.guiScale().set()`，也不在控件回调里 resize**；
合并突发，一 tick 内连点多个档位只重建一次。

**验证**：连续快速点击 5 个档位，进程必须存活；日志显示只应用一次。

### 分数缩放（26.3 必须拦三个点，缺一个就错位）

`Options.guiScale()` 是 `OptionInstance<Integer>`，**只接受整数档位**。
要分数缩放必须自持精确倍率：

1. `Window#setGuiScale`（`@Inject` HEAD cancellable：`guiScale = max(1, round(exact))`，
   `guiScaledWidth = ceil(fbWidth/exact)`，然后 `ci.cancel()`）
2. `GuiRenderer#draw` 的 `Projection.setupOrtho(1000, 11000, width/guiScale, height/guiScale, true)`
   → 两个 `@ModifyArg` 改第 2、3 个 float 参数
3. `enableScissor` 内部把 GUI 坐标乘 int `guiScale` → `@Inject` HEAD cancellable 用 double 重实现

1.21.1 只需改一个入口：`MixinMinecraft` 拦 `resizeDisplay()`。

**必须自己限幅**：`maxScale = min(8.0, fbWidth/320, fbHeight/180)`（保证至少 320×180 逻辑分辨率）。

### 通过 Mixin 往别人的界面里加控件

```java
// Fabric 1.21.1
ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
    if (screen instanceof InventoryScreen) Screens.getWidgets(screen).add(myWidget);
});
// NeoForge
ScreenEvent.Init.Post → event.addListener(myWidget);
```

⚠ 26.3 Fabric 没有 `ScreenEvent.Init`；`ScreenEvents.AFTER_EXTRACT` 等是**按界面实例注册**
（`afterExtract(screen)`），写成 `AFTER_EXTRACT.register(...)` 直接编译不过。

---

## 六、输入

### 事件从裸 int 变成包装对象

| 旧签名（1.21.x） | 新签名（26.x） | 取值 |
|---|---|---|
| `keyPressed(int key, int scancode, int mods)` | `keyPressed(KeyEvent)` | `key()`、`isEscape()` |
| `charTyped(char c, int mods)` | `charTyped(CharacterEvent)` | `codepointAsString()` |
| `mouseClicked(double x, double y, int button)` | `mouseClicked(MouseButtonEvent, boolean)` | `x()`、`y()`、`buttonInfo().button()` |
| `mouseScrolled(double,double,double)` | `mouseScrolled(double,double,double,double)` | 四参 |

`KeyEvent` 的访问器随版本变化（`javap` 逐版本核过）：

| 方法 | 26.1 | 26.2 | 26.3 |
|---|---|---|---|
| `key()` | 有 | 有 | 有 |
| `scancode()` | 有 | 有 | **已删除** |
| `keycode()` | **无** | **无** | 有 |
| `modifiers()` | 有 | 有 | 有 |
| `input()` | 有 | 有 | 有 |
| `shortcutKey()` | **无** | **无** | 有 |

⚠ **26.3 里 `scancode()` 已被删除，不是「还有」。** 26.3 的 `KeyEvent` 是
`record (key, keycode, modifiers)` + `input()` / `shortcutKey()`。

往旧版本移植：`event.keycode()` → `event.scancode()`（26.1/26.2 有 `scancode()`，没有 `keycode()`）。
另一个方向（旧→26.3）没有等价物，要么用 `key()`，要么走 `KeyMapping.consumeClick()`。

### 常量：GLFW vs SDL

**见 `silent-failures.md` A1 —— 这是本 skill 里最划算的一条。**

### 按键处理要返回 `true` 才算「消费掉」

**症状**：给某个界面加了 `keyPressed`，上下键就是不动（或者动了又同时触发了其它东西）。

**根因**：`keyPressed` 的返回值决定「这个键被处理了吗」。返回 `false` 等于没处理 ——
事件会继续往下传（给父类、给其它监听），你的逻辑可能被执行了但**结果被覆盖**，
或者根本没轮到你。

```java
@Override
public boolean keyPressed(KeyEvent event) {
    if (matches(event, KEY_UP))   { select(-1); return true; }   // ← true = 我消费了
    if (matches(event, KEY_DOWN)) { select(+1); return true; }
    return super.keyPressed(event);                              // ← 不认识的键交还给父类
}
```

两条配套规矩：

- **认识的键返回 `true`，不认识的必须 `return super.keyPressed(event)`** ——
  吞掉所有键会让 Esc 关不掉界面。
- **浮层式功能（提及列表、自动补全）不要靠 `keyPressed` 抢键**：先让原版把字符吃进去，
  再在渲染阶段根据输入框内容推导建议，最后只在「用户确实按了上/下」时消费。
  这样「没在补全状态下按上/下」仍然走原版行为。

**诊断**：在 `keyPressed` 首行打日志 + 打返回值。日志里有、效果没有 = 返回值或覆盖顺序的问题。

### 字符输入：窄到 EditBox 才能拦到

**`Screen` 和 `ChatScreen` 都不重写 `charTyped`**。字符输入走的是 `Screen` → 当前聚焦控件 的路径。

想拦截「用户正在输入什么字符」，最窄的钩子是 `EditBox#charTyped(CharacterEvent)`：

```java
@Inject(method = "charTyped", at = @At("HEAD"), require = 1)
private void mod$onCharTyped(CharacterEvent event, CallbackInfoReturnable<Boolean> cir) {
    // 注意返回 boolean，所以是 CallbackInfoReturnable<Boolean>
}
```

### 一条用血换来的 UI 设计原则：永远不要劫持用户输入的字符

第一版玩家追踪做成了：检测到 `@` 就吞掉这个字符，弹出一个独立的选人界面。

**后果**：`@` 这个字符在任何场景下都打不出来了 —— 包括玩家就是想打一个邮箱地址。

后来改成：**字符永远原样进入输入框**，提及列表只作为「聊天界面上的浮层」存在
（`MixinChatScreen` 挂 `extractRenderState` / `keyPressed` / `mouseClicked`，
逻辑委托给 `MentionInput`）。

额外的好处：建议状态每帧从输入框的文本**重新推导**，所以不存在「卡在某个模式里」的可能
—— 没有模式，就没有模式残留。

> 推广：任何「拦截输入」的功能都要问一句「如果玩家此刻想做的就是正常输入呢」。
> **叠加式（overlay）几乎总是比吞掉式（consume）安全。**

### 自定义文本输入控件必须通知 `TextInputManager`

在焦点变化时通知（`Minecraft#onTextInputFocusChange` 或 `textInputManager()`），
否则 SDL 后端失步。

### 按键绑定（26.3）

```java
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

public static final KeyMapping.Category CATEGORY =
        KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));

public static final KeyMapping OPEN = KeyMappingHelper.registerKeyMapping(
        new KeyMapping("key." + MOD_ID + ".open", InputConstants.KEY_K, CATEGORY));
```

- `KeyBindingHelper`（1.21.x）→ **`KeyMappingHelper`**（26.3）
- 分类从 `String` 变成包 `Identifier` 的 `KeyMapping.Category` **record**
- 语言键：`key.category.<命名空间>.<路径>`
- 消费：`while (OPEN.consumeClick()) { … }`，放在 `ClientTickEvents.END_CLIENT_TICK`

**NeoForge 按键绑定的两个必需步骤**（只做第 1 步：代码能用，但玩家看不到、改不了键）：

1. 构造 —— 构造器自己登记进静态表和派发表
2. **追加进 `Options#keyMappings`**（按键绑定界面遍历这个数组列条目）：

```java
@Mixin(Options.class) @Mutable @Accessor("keyMappings")
void setKeyMappings(KeyMapping[] mappings);
```

验证：`KeyMapping.click(OPEN.getDefaultKey())` 走**完整派发链路**后检查计数器，
不要直接 `setScreen`（那验证不了注册）。

---

## 七、加载器钩子对照（渲染 API 是原版的，两加载器完全一样）

差别只在钩子名 + `Dist` 自律。

| 用途 | Fabric 26.3 | NeoForge 26.3 |
|---|---|---|
| HUD 层 | `HudElementRegistry.addLast(id, HudElement)` | `RegisterGuiLayersEvent`（`registerAboveAll`） |
| 画 gizmo（穿墙） | `LevelRenderEvents.BEFORE_GIZMOS` | ⚠ 两说，见第二节 |
| 客户端 tick | `ClientTickEvents.END_CLIENT_TICK` | `ClientTickEvent.Post` |
| 按键 | `KeyMappingHelper.registerKeyMapping(...)` | `RegisterKeyMappingsEvent` |
| 客户端包处理器 | `ClientPlayNetworking.registerGlobalReceiver(TYPE, ...)` | `RegisterClientPayloadHandlersEvent` |
| 客户端指令 | `ClientCommandRegistrationCallback` | `RegisterClientCommandsEvent` |
| 模组列表里的配置界面 | Mod Menu 入口点 | `ModContainer` 上的 `IConfigScreenFactory` |

---

## 八、「渲染代码被忽略」排查清单（11 条）

按命中率排序。

1. 该覆写的是 `extractRenderState`，你写的是 `render`？（空白屏、零报错；
   注意 26.3 的 `Screen` 已无 `render(GuiGraphics,…)` 重载，`@Override` 正确时会编译失败，
   编译通过说明你写的是「另一个没人调用的方法」）
2. 自绘控件实现了 `updateWidgetNarration` 吗？
3. mixin 配置在 `fabric.mod.json` / `mods.toml` 里声明了吗？（静默不生效）
4. 客户端 mixin 在带 `"environment": "client"` 的独立配置里、且**两份都声明**了吗？
5. 在收集器窗口外加了 gizmo？（`IllegalStateException`，或根本看不见）
6. 目标超出远平面？（世界 gizmo 被裁）
7. 移动标记出现 2~3 份？（保留期）
8. 在 SDL 版本上拿 GLFW 常量比输入？
9. **NeoForge 的 `neoforge.mods.toml` 写了 `[[mixins]]` 吗？**
   漏了不报错就是不生效。（实测后果：服务端能起、大部分断言 PASS，但活塞能推基岩）
10. **客户端入口点写在哪？** 26.x 非 remap Loom **不合并**
    `src/client/resources/*-client.entrypoints.json` ⇒ 快捷键/设置页全没有、日志一字不报
11. 世界空间文字（`billboardText`）在这个版本能显示吗？
    某工程实测「看不见」⇒ 文字优先 HUD

---

## 九、看不到客户端时怎么观测（无头开发环境）

客户端起不来时，所有客户端结论只能靠两条腿：**用户日志** + **能跑纯函数的自检**。

### 日志写法：照抄演进，别从 v1 开始

| 阶段 | 写法 | 问题 |
|---|---|---|
| v1 | **每秒最多一行** INFO：快照是否成功 / 快照年龄 / 相机位置 / **矩阵对角线** / 锚点 / 投影结果 / **走了哪条分支** | 定位极有效（一轮定案），长期装会刷日志（≈3600 行/小时） |
| v2（推荐） | **状态元组翻转时才打**：`detached\|相机实体类名\|是否玩家\|服务端标记\|标记是否已收到\|旁观\|enforce`，任一项变化写一行；离开世界清空快照 | 诊断力不丢（要查的都是**跳变**）；若看到刷屏 ⇒ 状态在来回跳，**那本身就是线索** |

硬规矩：

- 临时诊断代码在注释里标「临时」，定位完**删掉**
- 日志必须能看出**最终走哪条分支**（`branch=attached` / `fallback`），
  否则分不清「算对了没画」与「根本没算」
- 读日志前**先确认装的是不是新版**（比对实例 `mods` 里 jar 的 sha256，必要时反编译已安装 jar）

### 可自动化的部分

- 「自动开屏」开关（`-Dmy.debugOpenScreen=true` + 客户端 tick 延时约 60 帧），
  切屏前打 `client.gui.screen()` —— 把「进游戏→按键→眯眼看」变成一行可检索日志
- 渲染循环类问题用**限速计数**（每秒一次、最多约 10 行）而不是逐帧日志
- 界面验证走模拟按键（`KeyMapping.click`）而不是直接 `setScreen`

### 「卡死」探针

守护线程，帧回调每次打点，超时 dump 全部线程栈：

```java
private static volatile long lastBeat = System.currentTimeMillis();
private static int dumps;                     // 限制次数，避免刷屏

public static void beat() { lastBeat = System.currentTimeMillis(); }

// start(): daemon 线程 loop()，每 2 秒检查，超过 8 秒没有 beat
// → 先重置 lastBeat，再 if (dumps++ < 3) 输出 Thread.getAllStackTraces()
```

要点：

- **只读状态、不持锁**
- **一定要限制 dump 次数**
- **在帧回调最开头打点**（早于任何功能判断），否则 OFF 状态会误报

参数：轮询 2000 ms / 阈值 8000 ms / 最多 3 次。

### 从线程栈读出结论

```
"Render thread" state=WAITING
  CompletableFuture.join()
  ServerChunkCache.getChunk(ServerChunkCache.java:138)
  Level.getChunk → StructureManager.startsForStructure
  swiftmap: ClientChunkCapture.recordStructures(:974) → drainCaveQueue(:548)
```

读法：

1. 找**最深的、不是 JDK/原版**的帧 → 责任方在哪个模组
2. 确认栈里有没有自己的包名
3. `join()` 无超时 + 服务端 `Can't keep up` → 互相等待，不会自愈

### 两种「无异常退出」

| 形态 | 现象 | 判读 |
|---|---|---|
| A | 进程立即结束，无 crash-report、无 hs_err | 元数据非法、Mixin 类不存在、启动期静态初始化异常被吞 |
| B | 进程一直活着、窗口「未响应」 | 渲染线程阻塞；Render thread 日志停止，Server thread 还在跑 |

判读顺序：看最后一条 **Render thread** 日志 → 看之后还有没有别的线程日志 → 判断哪一类。

### 服务端 tick 与客户端帧是两套时钟

- 最后一条 Render thread 日志之后还有大量 Server thread 日志 → **客户端卡住**
- 两者同时停在同一条 → 可能是一起被强杀
- `Can't keep up! Running 90924ms or 1818 ticks behind` → 服务端严重落后

### 沙箱复现无效的判定

**证伪方法**：拿已知能用的旧版本在同样环境跑一遍；如果它也同样失败，
那是环境问题（LWJGL native/路径/显卡），不是代码问题。

> **先做「已知良品」的对照实验，再怀疑自己。**
