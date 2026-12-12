# 网络、事件与元数据

> 网络是**最不依赖加载器**的一块：payload record 是原版的、`StreamCodec` 是原版的，
> 只有注册方式不同。
>
> 事件是最依赖加载器的一块：NeoForge 有两条总线，挂错直接崩启动。

---

## 一、payload 形状（26.3）

`CustomPacketPayload$Type` 是**只包一个 `Identifier` 的 record**，codec 在注册时挂上。

```java
public record LegacySyncPayload(List<DeathSnap> deaths) implements CustomPacketPayload {

    public static final Identifier LEGACY_SYNC_ID =
            Identifier.fromNamespaceAndPath(MOD_ID, "legacy_sync");

    // Type 只带一个 id
    public static final CustomPacketPayload.Type<LegacySyncPayload> TYPE =
            new CustomPacketPayload.Type<>(LEGACY_SYNC_ID);

    // codec 在注册时挂上去；write 返回 void，构造函数吃缓冲区
    public static final StreamCodec<FriendlyByteBuf, LegacySyncPayload> STREAM_CODEC =
            CustomPacketPayload.codec(LegacySyncPayload::write, LegacySyncPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
```

### 缓冲区类型：由你声明，但必须与注册入口一致

`CustomPacketPayload.codec(...)` 的签名是泛型的，实测 26.3：

```
static <B extends io.netty.buffer.ByteBuf, T extends CustomPacketPayload>
       StreamCodec<B, T> codec(StreamMemberEncoder<B,T>, StreamDecoder<B,T>)
```

所以**缓冲区类型不是固定的**，你写什么就是什么 —— 但**必须与注册入口要求的类型一致**：

| 目标 | 注册入口要求的缓冲区 | 服务端发包 | 客户端发包 |
|---|---|---|---|
| 1.21.1 NeoForge | `FriendlyByteBuf` | `PacketDistributor.sendToPlayer` | `PacketDistributor.sendToServer` |
| 26.3 Fabric | `ByteBuf`（宽泛即可） | `ServerPlayNetworking.send`（+ `canSend`） | `ClientPlayNetworking.send`（+ `canSend`） |
| 26.3 NeoForge | **`RegistryFriendlyByteBuf`** | `PacketDistributor.sendToPlayer` | `ClientPacketDistributor.sendToServer` |

> ⚠ **这三行是本文件最容易踩错的地方，因为它决定「codec 能不能注册进去」。**
>
> - 26.3 **Fabric** 的 `PayloadTypeRegistry` 接受 `StreamCodec<? super ByteBuf, T>` ——
>   写 `StreamCodec<FriendlyByteBuf, T>` 会被消耗成 `ByteBuf`，**能编译**。
> - 26.3 **NeoForge** 的 `PayloadRegistrar` 要求 `StreamCodec<? super RegistryFriendlyByteBuf, T>` ——
>   写 `StreamCodec<FriendlyByteBuf, T>` **编译不过**（`FriendlyByteBuf` 不是
>   `RegistryFriendlyByteBuf` 的超类型）。
>
> 所以要「一份代码两端用」，把 codec 声明成 `RegistryFriendlyByteBuf` 并在 Fabric 侧
> 显式上转；或者干脆每个加载器各写一份 codec 常量。**别指望同一个泛型参数两边都过。**

⚠ **26.3 的 `PacketDistributor` 只有服务端方法，没有 `sendToServer`。**
客户端必须用 `net.neoforged.neoforge.client.network.ClientPacketDistributor`。

### 26.3 NeoForge 的泛型见证不能省

```java
public static final StreamCodec<RegistryFriendlyByteBuf, Sync> CODEC =
        ByteBufCodecs.STRING_UTF8.<RegistryFriendlyByteBuf>mapStream(b -> b)   // ← 见证必须有
                .map(Sync::new, Sync::json);
```

不写 `.<RegistryFriendlyByteBuf>` 会报「不存在类型变量 O 的实例」这种唬人错误，
实际只是泛型不匹配。

### 用 JSON 字符串当载荷

```java
public record Sync(String json) implements CustomPacketPayload {
    public static final StreamCodec<ByteBuf, Sync> CODEC =
            ByteBufCodecs.STRING_UTF8.map(Sync::new, Sync::json);
}
```

**收益**：日志可读、不必逐字段维护 codec。
**代价**：单包有上限 → 大对象按 `part/parts` 分片（实测 80 名村民/包）。

---

## 二、注册

```java
// Fabric
PayloadTypeRegistry.playC2S().register(TYPE, CODEC);
PayloadTypeRegistry.clientboundPlay().register(S2C.TYPE, S2C.CODEC);
ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) -> { … });
```

```java
// NeoForge（走 MOD 总线 —— 见下一节）
@EventBusSubscriber(modid = MOD_ID)
public final class Networking {
    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");   // "1" 是网络版本号
        registrar.playToClient(S2C.TYPE, S2C.CODEC, (payload, ctx) -> { });
        registrar.playToServer(C2S.TYPE, C2S.CODEC, (payload, ctx) -> { });
    }
}
```

**NeoForge 注册器是分阶段的**：除 `playToClient` / `playToServer` 还有
`configurationTo*`、`commonTo*`、`playBidirectional`、`commonBidirectional`，
**没有「一个方法包打天下」的 `register`**。

---

## 三、四个必踩的坑

### 1. 网络线程模型不同（最容易咬人）

**Fabric 的接收器跑在网络线程；NeoForge 默认把处理器包到主线程**（`MainThreadPayloadHandler`）。

- NeoForge 处理器**不需要** `context.enqueueWork(...)` —— 从 Fabric 搬过去要**删掉**它
- 反过来，**Fabric 处理器必须自己调度世界访问**
- 真想留在网络线程用 `registrar.executesOn(HandlerThread.NETWORK)`

### 2. `registrar.optional()` 不是可选项

默认缺失非 `optional` 载荷**会让连接失败**。**给已发布模组加载荷是破坏性变更。**

### 3. 载荷形状变了就要升网络版本号

`registrar("1")` 是网络版本：NeoForge↔NeoForge 连接要求所有载荷版本一致。

### 4. 物理两侧都要注册 codec

只在客户端源集注册 → 专用服务端失败。

---

## 四、联机兼容：必须做能力判断

```java
if (ClientPlayNetworking.canSend(WATCH_ID)) {
    // 才发请求
}
```

在**没装模组的服务器**上，功能要能优雅降级，而不是抛异常。这是模组能否在公共服务器上用的分水岭。

玩家追踪的降级方式：从「任意距离可见」退化为「只在实体同步范围内可见」。

---

## 五、远距离数据必须服务端推送

**客户端只在实体同步范围内才持有该实体的对象。** 超出范围后，远端玩家的实体在客户端被销毁。

所以任何「跟随实体」的标记会**静默消失** —— 不报错，就是不见了。

**结论：远距离追踪必须有一半在服务端。**

实际做法：

```
1. 客户端 → 服务端 tracker:player_watch：告诉服务端「我在关注这几个 UUID」
2. 服务端每 10 tick（每秒 2 次）推 tracker:player_position：维度 + 三个 double
3. 渲染时优先用活的实体（位置平滑），取不到再回落到同步来的坐标
```

`PUSH_INTERVAL = 10` 是「平滑」和「带宽」之间的折中：20 Hz 太费，1 Hz 会看出来跳。
2 Hz 配合客户端插值刚好够。

### 客户端拿不到的字段

`ItemEntity.age` **不同步** —— 客户端拿到的是自己从 0 数的值。
任何「剩余时间」类功能必须服务端算、发给客户端。

**好处是白送的**：区块卸载时实体会停止 tick，倒计时自动冻结，不需要额外写逻辑。

同类：`foodLevel` 是 private 且无访问器 → 只能反射；**读失败必须显示「未知」，不能编数字**。

---

## 六、配置阶段（1.20.2+）

配置阶段任务：

```java
ServerConfigurationConnectionEvents.CONFIGURE → handler.addTask(new MyTask(cfg))
                                              → handler.completeTask(KEY)
```

⚠ **每次发送前 `canSend(handler, TYPE)`，每个任务都要 `completeTask(KEY)`。**
漏守卫**或**漏 `completeTask` = **客户端卡在连接界面（挂起，不是异常）**。

---

## 七、NeoForge 双总线

```
mod 总线（Bus.MOD）  注册与生命周期
game 总线（默认）     玩法
```

**挂错不报错，只是永不触发。**

### 判据：不要凭事件名的直觉分类

```bash
python scripts/api_probe.py <neoforge-universal.jar> <事件类> -p | grep IModBusEvent
```

看那个事件类是否 `implements net.neoforged.fml.event.IModBusEvent`。

> 记录这个坑的人，**自己刚写完这条教训就又犯了一次**。所以只能靠脚本卡住。

### 常见的两栏

| mod bus（注册期） | game bus（运行期） |
|---|---|
| `RegisterGuiLayersEvent` | `ServerTickEvent.Post` |
| `RegisterKeyMappingsEvent` | `ClientTickEvent.Post` |
| `RegisterPayloadHandlersEvent` | `PlayerLoggedInEvent` / `PlayerLoggedOutEvent` |
| `EntityRenderersEvent.RegisterRenderers` | `EntityJoinLevelEvent` |
| `FMLCommonSetupEvent` | `LivingDeathEvent` |
| `RegisterMenuScreensEvent` | `PlayerInteractEvent.EntityInteract` |
| | `RenderLevelStageEvent.*` |
| | `ScreenEvent.Init.Post` |

### 挂错的症状

**整个游戏启动失败**（不是某个功能不生效）。异常抛在 `modloading-worker` 线程，
只有一行 FATAL 汇总能看出来：

```
IllegalArgumentException: IModBusEvent events are not allowed on the common NeoForge bus!
Use a mod bus instead.
```

**修法**：`gameBus.addListener(HUD::onRegisterLayers)` → `modBus.addListener(...)`。

### 26.3 的 `@EventBusSubscriber` 没有 `bus()`

只有 `value()`（`Dist[]`）与 `modid()`，按 `IModBusEvent` 自动分流。
**老代码里的 `bus = …Bus.MOD` 在 26.3 编译不过。**

### 客户端专用事件

必须从客户端类注册，或用 `value = Dist.CLIENT`，否则**专用服务端加载即崩**。

类从未被加载时（例如只被客户端路径引用），`@EventBusSubscriber` **也不会注册**。

### 双总线检查脚本（这种错误只能靠脚本卡住）

```
① 扫所有 java，建「方法名 → 首参事件类型」索引
② 再扫所有 addListener(Class::method) 回查
③ 命中 IModBusEvent 清单时，断言调用方必须是 modBus
④ 故意改回 gameBus，验证它会 FAIL
```

④ 是关键 —— 见 `verification.md` 的「断言必须能变红（反验证）」一节。

---

## 八、元数据模板

```jsonc
// Fabric —— src/main/resources/fabric.mod.json
{
  "schemaVersion": 1,
  "id": "examplemod",
  "version": "${version}",
  "environment": "*",
  "entrypoints": {
    "main":   ["com.example.ExampleMod"],
    "client": ["com.example.ExampleModClient"]
  },
  "mixins": ["examplemod.mixins.json"],
  "depends": {
    "fabricloader": ">=0.19.5",
    "minecraft": "~26.3",
    "java": ">=25",
    "fabric-api": "*"
  },
  "accessWidener": "examplemod.accessWidener"
}
```

```toml
# NeoForge —— src/main/templates/META-INF/neoforge.mods.toml（构建期展开）
modLoader = "javafml"
loaderVersion = "${loader_version_range}"
license = "${mod_license}"

[[mods]]
modId = "${mod_id}"
version = "${mod_version}"
displayName = "${mod_name}"
description = '''${mod_description}'''

[[dependencies.${mod_id}]]
modId = "neoforge"
type = "required"
versionRange = "[${neo_version},)"
ordering = "NONE"
side = "BOTH"

[[mixins]]
config = "examplemod.mixins.json"     # mixin 在这里声明，不在 mod json 里
```

### 两个静默陷阱

1. **NeoForge 元数据在 `src/main/templates/` 而不是 `resources/`。**
   改错那份，jar 里就留着字面量 `${...}` → 游戏报
   `ParsingException: Invalid bare key: '${mod_id}'` 后直接退出。
2. **元数据里没声明的 mixin 配置永远不生效，且不报错。**
   两个加载器都一样。

`scripts/jar_check.py` 会同时检查这两条。

### `neoforge.mods.toml` 的 `loaderVersion`

26.3 模板写 `[12,)`，但 26.2 的实例里 FancyModLoader 是 `11.0.16` → **被拒绝加载**。
改成 `[11,)` 就好。**这是真实缺陷，不是环境问题。**

### 手写 toml 时的中文陷阱

Gradle 按 **ISO-8859-1** 解析 `gradle.properties`。任何非 ASCII 值从那里流进 toml，都会变成乱码。

```toml
# 好：字面量写死，UTF-8 正确
displayName = "追踪器 (Tracker)"

# 坏：从 properties 引用，中文会乱码
displayName = "${mod_name}"
```

> `ProcessResources.expand` 也会二次编码 → 别用 `expand`，
> 自己 `Files.readString(template, UTF_8)` → `String.replace` → `Files.writeString(target, UTF_8)`。

---

## 九、Mixin 工程纪律

```json
{
  "required": true,
  "package": "com.example.mixin",
  "compatibilityLevel": "JAVA_25",
  "mixins": ["ExampleMixin"],
  "client": ["ExampleClientMixin"],
  "injectors": { "defaultRequire": 1 }
}
```

### 三条硬规矩

#### 1. 开发期一律 `require = 1`（`defaultRequire`）

`require = 0` 会让「目标写错」和「行为从未发生」完全无法区分。

**诊断手法**：

```
临时改成 require = 1，重启。
  启动报 InvalidInjectionException → 目标名/签名错了，定位完成
  启动通过 → 钩子挂上了，问题在钩子内部逻辑
```

#### 2. 回调参数表必须与目标方法逐位同类型

**实测崩溃**：1.21.1 上照抄 26.3 写法：

```
InjectionError … but found (LevelReader, BlockPos, CallbackInfoReturnable)V
```

1.21.1 的 `WanderingTraderSpawner.hasEnoughSpace` 是 `(BlockGetter, BlockPos)`，
26.3 是 `LevelReader` → **运行期 FATAL，打死服务器线程**。

#### 3. 返回类型要对

目标是 `boolean` 就用 `CallbackInfoReturnable<Boolean>`，写错能编译、启动崩
`InvalidInjectionException: Invalid descriptor`。

⚠ **注意没有协变 bridge 的情况**：1.21.1 的 `ServerPlayer.changeDimension` 返回 `Entity`，
照 26.3 写 `ServerPlayer` 会匹配不上并炸启动。

```java
// 目标返回 boolean
@Inject(method = "hurt", at = @At("HEAD"), require = 1)
private void mod$onHurt(DamageSource src, float amount, CallbackInfoReturnable<Boolean> cir) { … }

// 目标返回 void
@Inject(method = "pickUpItem", at = @At("HEAD"), require = 1)
private void mod$onPickUpItem(ItemEntity item, CallbackInfo ci) { … }
```

### 注解选择

| 注解 | 用途 | 备注 |
|---|---|---|
| `@Inject` | 在方法头/尾插代码 | 最常用 |
| `@ModifyVariable` | 改局部变量/参数 | **返回点前没有局部变量槽的方法上会静默失效** |
| `@Redirect` | 替换一个调用 | **会和别的模组打架** |
| `@WrapOperation` | 包装一个调用 | **优先用它代替 `@Redirect`** |
| `@ModifyExpressionValue` | 改一个表达式的结果 | |

后两个来自 **MixinExtras**，Fabric 作为开发依赖自带（`io.github.llamalad7:mixinextras-fabric`）。
**不要自己打包 MixinExtras** —— 加载器提供。

### `@Shadow` 的替代

⚠ **`@Shadow` 需要 refMap，Loom 1.18 默认不再生成** → 惰性类第一次加载才崩
（`InvalidMixinException: @Shadow field … was not located. No refMap loaded.`）。

**修法：不用 `@Shadow`，改用 AW 开放字段后强转读取。** 编译期即可验证。

---

## 十、资源与数据文件的布局（26.x）

加一个物品/方块时，**资源文件缺一个就「静默不显示」** —— 没有报错，只是看不见。
这一节是「最小可用清单」，不是完整参考。

### 26.x 的资源路径

```
assets/<modid>/
  lang/en_us.json                    语言（见下一节）
  items/<item_id>.json               26.3 起需要：物品定义层（ITEM 模型入口）
  models/item/<item_id>.json         模型本体（与上一行是两个文件）
  textures/item/<item_id>.png        贴图
  blockstates/<block_id>.json        方块状态 → 模型
  models/block/<block_id>.json       方块模型
  textures/block/<block_id>.png
  sounds.json                        自定义音效（可选）
pack.mcmeta                          资源包格式号（1.21.9+ 仍在，值随版本变）
```

⚠ **26.x 的 `items/<id>.json` 是新增的一层**，与 `models/item/<id>.json` **成对存在**：

```jsonc
// assets/mymod/items/my_item.json   ← 26.x 新增，1.21.x 没有这层
{ "model": { "type": "minecraft:model", "model": "mymod:item/my_item" } }
```
```jsonc
// assets/mymod/models/item/my_item.json
{ "parent": "minecraft:item/generated", "textures": { "layer0": "mymod:item/my_item" } }
```

**只写 `models/item/` 不写 `items/`** → 物品**能注册、能拿到，但显示为紫黑块或模型缺失**，
而且**不一定报错**。这是 26.x 上「物品做出来了但看不见」的第一原因。

### 数据文件路径（全部单数，见 `porting.md` 的「逐版本破坏性变更」）

```
data/<modid>/
  loot_table/blocks/<block_id>.json
  loot_table/entities/<entity_id>.json
  recipe/<recipe_id>.json
  tags/item/<tag_id>.json            ← 是 item，不是 items
  advancement/<id>.json
  worldgen/...
```

**目录名写错不报错，数据根本不加载。**

### 一个物品的最小注册（Fabric 26.3）

```java
public static final RegistryKey<Item> MY_ITEM_KEY =
        RegistryKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(MOD_ID, "my_item"));

public static final Item MY_ITEM = Registry.register(
        Registries.ITEM, MY_ITEM_KEY,
        new Item(new Item.Settings().registryKey(MY_ITEM_KEY)));   // ← key 漏了 → 启动 NPE
```

| 加载器 | 注册方式 | 易错点 |
|---|---|---|
| Fabric | `Registry.register(Registries.ITEM, key, item)` | **必须自己传 `registryKey`**（1.21.2+），漏了 `NullPointerException: Item id not set` |
| NeoForge | `DeferredRegister.Items.ITEMS.registerSimpleItem("my_item", ...)` | 帮你写 key；但**注册器必须是类第一个字段**，且静态块里不能 `.get()` |

### 自查清单（加完一个物品/方块）

```
[ ] items/<id>.json 与 models/item/<id>.json 成对存在
[ ] textures/item/<id>.png 存在，且尺寸是 16 的倍数
[ ] lang 里同时有 en_us 与 zh_cn 的 item.mymod.my_item
[ ] pack.mcmeta 的 pack_format 与本版本匹配
[ ] 方块：blockstates + models/block + textures/block 三者齐
[ ] 战利品表路径是 loot_table/blocks/（单数）
[ ] 打包后解压 jar 确认这些文件都在（不是只在源码树里）
```

> **「打包后解压 jar 确认」这一步不能省** —— 资源目录写错（比如放进 `src/main/java`
> 而不是 `src/main/resources`）时，源码树里看得见、jar 里没有。

---

## 十一、语言文件：两套，别只做一套

这是「原版 UI 显示原始键名」的根源。

| 来源 | 谁读 | 症状 |
|---|---|---|
| `assets/<modid>/lang/<code>.json` | 原版 `Component.translatable` | **只有原版 UI 元素坏**（按键绑定界面显示 `key.mod.settings`） |
| 模组自定义目录（如 `mod_lang/`） | 自家 `Lang.t()` | **只有自绘界面坏** |

**诊断判据：看症状范围。**

- 只有原版 UI 元素坏 → 缺标准语言文件
- 只有自绘界面坏 → 缺自定义文案

**修法：两套都交。**

⚠ **标准语言文件是全局命名空间，只能放带模组前缀的键。**
把 `ui.done` / `st.none` 写进去会和别的模组撞键，症状是「某处文案莫名变了」，极难定位。

### 中文键：最隐蔽的脏数据

**症状**：`en_us.json` 里 23 条键为中文、值为英文（`"求爱中": "courting"`）。

**根因**：这些中文串其实是 Java 里 `LABELS` 的回退文案，**从来不是语言文件的键**；
按中文键查询永远查不到。

**诊断**：搜代码里有没有 `Lang.t("中文")` 调用 —— 一处都没有 ⇒ 纯脏数据。

**修法**：直接删。删后 `zh_cn` 与 `en_us` 各 269 键完全对齐。

> **教训：第一反应「猜一个映射表搬到正确键名下」是猜测不是修复。
> 先查代码是否真的引用。**

### 占位符：`{0}` vs `%s`

**症状**：界面显示 `{0} 小时 {1} 分`，数字永远是 0。

**根因**：`String.format` 只认 `%s` / `%d`；`{0}` 是 .NET / MessageFormat 语法，原样输出。
**而且没有格式符时 `String.format` 只忽略多余参数，错误静默通过。**

**修法**：写新格式键前先看同一文件里已有的怎么写 —— **照抄旁边那行就不会错**。

`Component.translatable` 走 `String.format` 的 `%s`，不是 MessageFormat 的 `{0}`。

### 配置/统计文件必须容错

**症状**：玩家手改坏一格 → 模组完全不工作 / 出现「某村民失败 0 次」的荒谬条目。

**修法**：

```
未知键忽略
认不出的布尔/数字保留默认
坏行只跳过那一行
超范围夹到上限
统计文件任何一段解析失败丢弃整条记录
```

> **错的统计比没有统计更误导人。**

### 语言文件键集必须双向对齐

**症状**：切英文显示 `ironfarm.cond.slept`。

**修法**：双向比对并列出缺哪些键（做成测试）。**脏键只在换语言时才暴露。**

### 多语言的三个分类（别把字符串全塞进一个 JSON）

| 类别 | 放哪 | 为什么 |
|---|---|---|
| 客户端界面文本 | 自己的语言表，可手动切换 | 跟模组设置走 |
| 服务端产生的消息 | `Component.translatable` 跟随游戏语言 | 否则破坏多人服务器按玩家语言显示消息的机制 |
| 原版数据名（音效等） | **保持原命名空间**，不跟着 mod id 改 | 跟了就是「没有声音但不报错」 |

### 一个界面只能有一个语言来源

**症状**：切英文后只有标题变英文，其余中文（或反之）。

**根因**：`Component.translatable` 跟「游戏语言」，自家 `Lang.get` 跟「模组设置里的语言开关」。

**修法**：界面所有文本统一走模组 `Lang`（`tr` 包装）。

**相关**：`ItemStack.getHoverName()` 走游戏语言 → 物品名不跟随模组语言。
需要时按模组语言自建「注册名→名字」表，用 `item.getDescriptionId()` 查表，查不到兜底 `getHoverName()`。

### 中英并排的正确做法

```java
public static String bi(String key, Object... args) {
    String zh = getIn(ZH_CN, key, args), en = getIn(EN_US, key, args);
    return zh.equals(en) ? zh : zh + " " + en;   // 相同则只显示一次，避免「开 ON / 开 ON」
}
```

文案拆成「标签 + 取值」两段，取值词条本身带中英（`"tier.HIGH": "高 HIGH"`）。

缺翻译兜底：`Lang` 找不到 key 会原样返回 key → 检测 `startsWith("fx.")` 就告警一次，
并降级成 `short_name` 去下划线（否则界面裸着显示 `light_low`）。

### 长文档不要塞进语言文件

**症状**：缩进/空行/表格全丢；改一句要改两处；双份维护。

**修法**：「内容」放资源（`assets/<modid>/conditions/zh_cn.txt`），「标签」放语言文件。

配套测试：`chineseDocMatchesRootCopy` —— 资源副本必须与根目录那份完全一致
（改一处忘同步，玩家看旧版，**无任何报错**）。
