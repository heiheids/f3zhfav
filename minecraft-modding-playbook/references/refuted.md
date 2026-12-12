# 已证伪：不要再试的做法

> **被证伪的说法本身就是最有价值的防坑信息。**
> 所以这里不删，只标「为什么不通」和「什么条件下可能重开」。
>
> **动工前扫一眼这一页，能省掉整轮投入。**
>
> 证据等级：`[实机]` = 真机跑过；`[字节码]` = 反编译确认；`[文档]` = 官方说明。

---

## 一、渲染能力（26.4-snapshot-7 实机证伪）

**除非快照变更，否则不要再试。**

| 编号 | 做法 | 结果 |
|---|---|---|
| `NEG-DEPTH-001` | 自建 pass 绑主目标深度视图当 sampler | ❌ 被按 input attachment 拒绝 `[实机]` |
| `NEG-DEPTH-002` | 自建 `RenderPassLayout` + input attachment | ❌ 需 `subpassInput`，引擎方言不支持 `[实机]` |
| `NEG-DEPTH-003` | JSON `use_depth_buffer: true` 读深度 | ❌ 能编译能绑，采样恒 0 `[实机]` |
| `NEG-DEPTH-004` | 深度拷进自有纹理再采样 | ❌ 拷贝成功，绑定同样被拒 `[实机]` |
| `NEG-DEPTH-005` | 深度拷成 `R32_FLOAT` 再采样 | ❌ 源是深度格式时目标格式必须完全相同 `[字节码]` |
| `NEG-PIPE-001` | 自建 pass 采样任何纹理 | ❌ 同一条 input attachment 限制 `[实机]` |
| `NEG-PIPE-002` | `getCompiledPipelineNullable` 编自建管线 | ❌ 返回 null（引擎只为已注册管线预编译缓存）`[实机]` |
| `NEG-MATRIX-001` | JSON 链里 `#include <minecraft:projection.glsl>` 读 `ProjMat` | ❌ `Unable to find shader defined uniform (Projection)` `[实机]` |
| `NEG-LUT-001` | PNG 走 `TextureInput` 做 3D LUT | ❌ `sampler3D` 被拒（3D textures not supported）`[实机]` |
| `NEG-CLOCK-001` | 地形管线用 `GameTime` / `GlintAlpha` 做时间动画 | ❌ 两块 uniform 实测不推进 `[实机]` |
| `NEG-CLOUD-001` | 天空着色器做随视角移动的体积云 | ❌ 只有 `ModelViewMat * Position`，拉远到天空盒尺度后视角旋转几乎不改采样点 `[实机]` |
| `NEG-ALPHA-001` | 用主目标 alpha 通道当天空遮罩 | ❌ 天空与地形 alpha 都接近 1，无区分度 `[实机]` |
| `NEG-POST-001` | 用后处理「提亮」黑暗场景 | ❌ 纯黑处像素本来就接近 0，抬 gamma 只是盖一层灰 `[实机]` |
| `NEG-BIOME-001` | 模组 jar 内 `data/.../worldgen/biome/*.json` 改群系水色 | ❌ 不覆盖原版群系，实测仍是 `#3f76e4` `[实机]` |
| `NEG-WATER-001` | 换 `water_still.png` 改水色主色 | ❌ 纹理只是细节层，最终色 = 纹理 × 群系水色 `[实机]` |
| `NEG-WAVE-001` | 顶点位移 + 程序化 32 帧波纹贴图做水波 | ❌ 无时钟 + 图集更新成本高，玩家反馈「很卡、效果不好」`[实机]` |
| `NEG-SHADER-001` | 覆盖 `minecraft:core/blit_screen.fsh` 做后处理 | ❌ 看不出变化（26.4 末帧 blit 可能不走这条路径）`[实机]` |
| `NEG-INPUT-001` | 自己轮询 `InputConstants.isKeyDown(int)` | ❌ 收 SDL scancode，GLFW 键码永远读不到；且玩家不可见不可改 `[字节码]` |
| `NEG-HARNESS-001` | 用 `System.nanoTime()` EMA 做档位成本对比 | ❌ 见 `verification.md` 的「测量协议」`[实机]` |

### 深度这条线的完整推理链（值得记住形状，不只记住结论）

```
路线A  自建 pass + setUniform("DepthSampler", main.getDepthTextureView())
   → IllegalArgumentException: TextureView that is not a RenderPass attachment
     cannot be bound as an input attachment

路线B  自建 RenderPassLayout（color+depth）+ subpass 声明 input attachment
   → ShaderCompileException: Uniform type in shader does not match expected type
     需要 subpassInput / subpassLoad，而引擎着色器全是 #version 330
     （全量检索官方 shader，subpassInput 命中 0）

路线C  JSON use_depth_buffer:true，着色器里 texture(DepthSampler, uv).r 当灰度
   → 链能编译、能进 applied，但整屏全黑、深度恒 0；连天空（应为 1.0）都是黑的

路线D  先 copyTextureToTexture 拷进自有纹理再绑
   → 拷贝成功无异常，绑定时被一字不差的同一条 input attachment 报错拒绝
```

**根因链（可复核）**：

1. 深度纹理本身没问题：`format=D32_FLOAT`、`usage=15`（COPY_SRC/DST/TEXTURE_BINDING/
   RENDER_ATTACHMENT）→ `sampleable=true`，且非 MSAA
2. `PostPass#texture(Map)` 里 `use_depth_buffer` 时绑的就是同一个
   `RenderTarget#getDepthTextureView()`。官方能读到，区别在于它通过 framegraph 的 `FramePass`
   建立读依赖，而 `RenderPass.setUniform` 被当作 input attachment 校验
3. 绑定阶段按「视图是否带深度切面」分类，一律走 input attachment 校验，
   与该视图来自哪个纹理无关
4. input attachment 需要 `subpassInput`，引擎方言不支持 → **闭环堵死**

**结论**：26.4-snapshot-7 的公开 API 下，主目标深度无法作为纹理被采样。
SSAO、真景深、体积光、水面折射**不是参数问题、不是用法问题**。

**继续攻的成本排序**：

1. `FrameGraphBuilder` + 自建 `FramePass` 建立读依赖（**唯一未试方向**，成本中等）
2. 亮度梯度的屏幕空间近似（易变脏边，不建议默认开）
3. **等快照更新后重测路线 C**（最省力）

---

## 二、游戏机制里被证伪的说法

| 说法 | 实际 | 证据 |
|---|---|---|
| 「30 秒内附近无村民召唤成功」是铁傀儡条件 | **这条根本不存在** | `[字节码]` |
| `GOLEM_DETECTED_RECENTLY` = 「别人召唤过」 | 是「**该村民自己看到过**铁傀儡」 | `[字节码]` |
| 参与者需要恐慌或闲聊 | 不要求，只看 `wantsToSpawnGolem` | `[字节码]` |
| 铁傀儡记忆超时 600 | **599** | `[字节码]` |
| 生成点概率分母是「格」 | 是「**列**」（17×17 = 289） | `[字节码]` |
| 沼泽深浅绿块是 bug | 原版 `GrassColorModifier` 就是硬二选一，周期约 44 格 | `[字节码]` |
| `BlockEntityType#getDescription()` 可用 | 26.3 没这个 API，走原版 `block.<ns>.<path>` 语言键 | `[字节码]` |

---

## 三、跨版本说法里被证伪的

| 说法 | 实际 |
|---|---|
| `ResourceLocation` 在 26.1 / 1.21.9 改名 | 在 **1.21.11** |
| 1.21.11 未混淆，因为它用了 `Identifier` | 1.21.11 **仍然混淆**；改名与去混淆是两件事 |
| NeoForge 支持 1.20.1 | **不支持**，那是 Forge 的地盘 |
| 26.x 用 `ItemGroupEvents` | 改名 `CreativeModeTabEvents` |
| 26.x 里 `HudRenderCallback` 还能用 | 已移除（26.1）→ `HudElementRegistry` |
| Yarn 是 Fabric 默认 | 过时 —— Mojang 映射是默认，Yarn 在 1.21.11 后停 |
| 26.3 的 `text(...)` 没有阴影参数 | `text` 有 6 参重载，`centeredText` 没有 |
| `ServerEntityEvents.ENTITY_LOAD` 在 26.3 没了 | 还在（模块号被误读） |
| 1.21.1 的锻造模板 17 个 | 实际 19 个 |
| `Camera.reset()` 清空了相机状态 | 只清 `level`/`entity`/`attributeProbe`/`initialized` |

---

## 四、UI / 输入里被证伪的做法

| 做法 | 为什么不行 |
|---|---|
| 改 `Options` 实现分数缩放 | `Options.guiScale()` 是 `OptionInstance<Integer>`，只接受整数档位。正解：自持精确倍率 float，在 `Window` 层拦截 |
| 自己用 `eye + options.fov()` 重建针孔投影 | 必然漂移（缺 view bobbing、冲刺/水下/受伤 FOV 修正、第三人称相机后移、渲染距离） |
| 在控件回调里改界面尺寸 | **进程直接退出**，无异常、无 crash-report |
| 把两个旧 `Screen` 叠起来做选项卡 | widget 互相覆盖、标题/Done 重复 |
| 依赖 `AbstractSliderButton.dragging` 判断松手 | 26.3 是 `private`，且易误提交 |
| 以为换 TTF 就任何尺寸都清晰 | TTF 同样栅格化进图集，与位图同管线；只要 `oversample >= guiScale` 就清晰 |
| MSDF（Caxton）+ Iris 光影 | 开光影时世界内文字不显示 |
| 用屏幕空间的 gizmo 做 HUD 投影 | 保留式渲染会拖影 |
| 先调 `text()` 再调 `fill()` 指望背景压住文字 | `fill` 与 `text` 是两批，文字永远在上 |
| 靠「调绘制顺序」解决数字被图标盖住 | 那是 `z=200` 的层级问题，怎么调都没用 |
| 给移动目标画长线并指望没有残影 | gizmo 是保留式的；缩短成 2~3 格指针或改即时提交 |
| 调 `persistForMillis` 消除残影 | 实测改返回值上的属性到不了真正被 drain 的实例 |

---

## 五、数据 / 缓存里被证伪的做法

| 做法 | 为什么不行 |
|---|---|
| 用 `Math.floor` 最近邻做放大/旋转采样 | 必然马赛克；要双线性且采样点偏移 0.5 |
| 双线性里平均 alpha | 实心区变半透明；应取 max |
| 调色板满盘返回索引 0 | 索引 0 是「无数据」= 丢像素；应退回最近色 |
| 用 `getChunk()` 做扫描 | 区块雪崩；用 `getChunkSource().getChunkNow` |
| 在循环里 `getBlockEntity(pos)` | 会**创建**方块实体；用 `EntityCreationType.CHECK` |
| 扫描范围取「玩家附近」 | 远处/强制加载的机器完全不工作 |
| 用定时轮询刷新代替脏标记 | 空闲也烧性能；清了标记要放在工作完成**之后** |
| 用 `close()` 首选 `interrupt()` 停 IO 线程 | 打断 `FileChannel.force()` 会丢最后一批数据；先 `running=false` + `join(3000)` |
| 把 `DynamicTexture` 的 boolean 当 mipmap | 它是 `NativeImage.useStbFree`（内存分配方式） |
| 用方块粒子材质当方块颜色 | `grass_block` 会给你 `dirt` 的棕色 |
| 只取贴图平均色 | 树叶/草是灰阶贴图，必须乘 tint；水必须单独取群系水色 |
| 用 `OCEAN_FLOOR` 高度图要「水底面」 | 客户端拿不到；只能自己扫柱 |
| 在 HUD 贴图关键区域写 `alpha=0` | 不是「什么都不画」，是「露出后面的游戏画面」 |
| 按 ARGB 写颜色或取通道（某工程） | 它的像素是 `0xAABBGGRR`，红蓝会互换 |

---

## 六、工具链 / 流程里被证伪的做法

| 做法 | 为什么不行 |
|---|---|
| 用 PowerShell `Get-Content` / `Set-Content` 处理含中文的源码 | 会破坏全角引号 / 加 BOM / GBK 双重编码 |
| 用中文注释作匹配锚点 | 文件一坏就再也匹配不上 |
| 用 `-replace` 处理类名/路径 | 那是正则；用 `.Replace()` |
| 在工程目录之外建临时目录 | 会被用户当垃圾清掉，连工程一起删过 |
| 把构建日志堆在工程根目录 | 曾 161 个 txt / 8.8 MB |
| 手工 zip 打包沿用模板元数据 | `Invalid bare key '${mod_id}'`，游戏启动即退 |
| 保留第二个 `@Mod` 入口 | 最可能根本不启动且不报错 |
| 依赖 `ChainValidator` 保护坏链 | 卸载发生在加载阶段，兜不住 |
| 用时间戳判断资源包是否需要刷新 | jar 内文件时间永远「更旧」→ 永不刷新 |
| 删资源包里的文件来「恢复原版」 | `FilePackResources` 的文件索引快照会失效 → 重载崩溃 |
| 在成品画面上抬 gamma 当「提亮」 | 造不出细节，只是灰雾；要抬 lightmap 下限 |
| 在天空着色器里做随视角移动的云 | 拿不到相机朝向 |
| 用 wall-clock EMA 比档位成本 | 得到反物理数据 |
| 在 `gradle.properties` 里写中文路径 | 按 ISO-8859-1 解析 → 乱码目录 |
| 把风格化效果（移轴/径向模糊/描边）放进画质档位 | 玩家会觉得「景物很近也被强行模糊」 |
| 让断言期望值引用被测常量 | 本质是 `gained == gained`，永远绿 |
| 用测试帮手直接设状态 | 绕过真实判定路径，造出假绿 |
| 断言「源码里存在某段文本」 | 同名调用会满足它 |
| 只测「上车之后 tick」 | 真实时序是先 `addFreshEntity`、再 `tick`、再 `startRiding` |
| 因为环境限制就把自检项判失败 | 沙漠群系 `isRainingAt` 恒 false，应显式跳过并说明 |
| 整文件跨支复制 | 200 个编译错误 |
| 跨支按行号插入 | 两文件行数不同，行号完全不可靠 |
| 凭记忆把 26.3 写法翻译到 1.21.1 | 先 grep 同版本范例 |
| 把纯逻辑放在客户端类里 | 服务端加载会连带解析客户端类型而崩溃 |
| 给 `EntityType` 加 `.noSave()` | `startRiding` 会因 `canSerialize()` 为 false 直接返回 false |
| 用 `EntityType.createNothing` 建可骑乘实体 | 工厂返回 null，客户端重建必然失败 |
| 以为「视觉上不可见」就不用注册渲染器 | 原版对每个实体都查渲染器，null 即 NPE |
| 在静态块里 `.get()` / `.value()` | `FMLCommonSetupEvent` 之前 holder 都是 unbound |
| 把 `DeferredRegister` 声明在使用它的字段后面 | 静态初始化顺序给你 null |
| 以为注册器不挂 `modBus` 会报错 | 它静默，只在第一次取值时炸 |
| 用 `IdentityHashMap` 当分组键 | `getType()` 不保证同一实例 → 分组数单调增长 → NPE 崩服 |
| 用哨兵值参与算术 | `Long.MIN_VALUE` 溢出 → 闸门永不放行 |
| 用维度时钟做节拍 | 下界/末地 `has_fixed_time: true` → 恒 0 |
| 以为「周期 ≤ 间隔」够用 | 要「周期 **<** 间隔」，差一个等号现象完全不同 |
| 在 `renderBg` 和 `renderSlotContents` 里用同一套坐标基准 | 一个是全局、一个是局部 |
| 用 `glLineWidth(2)` 加粗 | core profile 钳制为 1.0 |
| 用 `createNothing` / 造实体时省掉宽限期 | 座位实体在 `addFreshEntity` 与 `startRiding` 之间被 tick 到会自毁 |

---

## 七、需要定期重测的（版本可能打开能力）

| 项 | 为什么 |
|---|---|
| 三条深度路线（`NEG-DEPTH-001~004`） | **最可能被官方打开的能力** |
| JSON 链能否拿到 `Projection`（`NEG-MATRIX-001`） | 同上 |
| 即时/提交式画线（`SubmitNodeCollector`） | 消除残影的第三方案没跑通 |
| `persistForMillis` 是否仍然无效 | 另一个工程没复测（高亮框是静止目标） |
| 文字类需求能否用 `billboardText` | 某工程实测「看不见」，可能与本快照有关 |

**快照升级后，回顾整张 `NEG-*` 表**：是否有条目因版本变化而失效。

---

## 八、已知未验证清单（别当结论用）

以下是材料里明确标了「未验证 / 推测」的，**做 skill 时必须保留这个标记**：

1. NeoForge gizmo 钩子 `SubmitCustomGeometryEvent` vs `RenderFrameEvent.Pre`
   （两份材料各自声称实测；判断顺序见 `client-rendering.md` 的「世界空间：26.x 的 gizmo」一节）
2. 26.3 即时/提交式画线（`SubmitNodeCollector`）—— 消除残影的第三方案没跑通
3. `persistForMillis` 无效、残影具体条数（另一工程没复测）
4. 1.21.1 是否接受带 `#` 的标签写法（某工程用不带 `#` 且生效）
5. 「把 `DIM-1` 改名备份让探针重新生成」—— 上游口述，工作区无记录
6. 「可见降级」在复杂 HUD 上够不够用（只验过单个数字退到屏幕下方居中；
   3 个以上同时失败会不会互相遮挡未验）
7. 60 tps（改 tick 率）下的时间窗口（「600 刻」= 10 秒而非 30 秒；
   **所有「每 N 秒」文案必须按实测时长显示**）
8. NeoForge 26.3 各 patch 差异（只验过 `26.3.0.86` 与 `26.3.0.67-beta`）
9. `StreamCodec.composite(...)` 在 26.3 是否可用（某工程用
   `CustomPacketPayload.codec(write, ctor)`）
10. Iris 着色器包开启时 `setAlwaysOnTop()` 的表现
11. 1.21.1 / 1.20.1 的「era Loom」世代；**Loom 1.18.x 的最低 Gradle 未文档化**；
    NeoForge 1.21.6/1.21.7 的 neo 版本；NeoForge 1.21.9–1.21.11 精确 patch

---

## 九、资料内部冲突的处理原则

**不判谁「错」，判「哪个结论在什么条件下成立」**，
并把不成立的一方标成「已证伪」，而**不是删掉** —— 因为被证伪的说法本身就是最有价值的防坑信息。

同理：

> **`Never silently promote an UNVERIFIED value into a build file.`**
