# 游戏机制：从字节码读出来的真实数字

> **不要查 wiki。** 按 wiki 实现的判定在真实工程里有 4 处实质错误：
> 多出来的条件、语义错位、参与者条件、数值精度。
>
> 这一章的数字全部从源码常量或实机日志核实过。凡是标 `[字节码]` 的，
> 都是从反编译出来的常量读的。
>
> **数据驱动的部分（掉落表 / 配方 / 交易）先翻 jar 的 `data/` 目录 JSON，别反编译 Java。**

---

## 一、怎么读数字

```bash
# 结构
python scripts/api_probe.py <jar> <类> -p
# 实现（常量在这里最直观）
python scripts/api_probe.py <jar> <类> -c
```

`javap -c` 里常量直接以 `ldc2_w 24000l` / `bipush 8` / `iconst_3` 出现 ——
**找门槛数字用这招最快**。

成本对比：翻一次字节码约 10 分钟；写错一个门槛后返工约 1 轮对话（含用户实机测试）。

---

## 二、掉落物与消失

| 事实 | 值 | 来源 |
|---|---|---|
| 原版掉落物消失时间 | 6000 tick（5 分钟 @ 20 tps） | `ItemEntity#tick` 里 `age >= 6000` |
| `age` 是否同步到客户端 | **否** | 反编译确认 |
| 消失判定位置 | 服务端 `ItemEntity#tick` | — |

**关键推论**：`age` 不同步，所以任何「倒计时」功能都必须是**服务端权威**的。
客户端只负责渲染服务端推过来的数字。

**白送的好处**：区块卸载时实体会停止 tick，**倒计时自动冻结**，不需要额外写逻辑。

### 物品拾取与合并

| 版本 | 受伤方法 | 合并方法 |
|---|---|---|
| 1.21.1 | `hurt(DamageSource, float)` | 无 `tryToMerge` |
| 26.x | `hurtServer(ServerLevel, DamageSource, float)` / `hurtClient(DamageSource)` | 有 `tryToMerge` |

`Mob#pickUpItem(ItemEntity)` 两代都在，可用来捕获「怪物捡起掉落物」。

---

## 三、漏斗与物流

| 事实 | 值 | 来源 |
|---|---|---|
| 吸入间隔 `MOVE_ITEM_SPEED` | 8 tick | `HopperBlockEntity` |
| 容器容量 | 5 格 | `HOPPER_CONTAINER_SIZE` |
| 64 物品 = 1 小时 | 72000 tick（20 t/s × 3600 s） | 定义 |
| 铁傀儡掉落 | `iron_ingot`，`uniform(3,5)` → 期望 4 个 | `data/…/loot_table/entities/iron_golem.json` |

**漏斗只有在区块实体 tick 时才搬运物品** → 「会 tick 的已加载区块」才是功能范围。

### 扫描范围：不要取「玩家附近」

**症状**：远处/强制加载的机器完全不工作。

**根因**：按玩家 24 格「优化」，而刷铁机常建在远处并靠 chunk loader 加载；
玩家站旁边只是为了观察。

**修法**：范围 = **所有会 tick 的已加载区块**（不在 tick 范围的漏斗本来就静止）。

```java
// 26.3
level.getChunkSource().chunkMap.forEachBlockTickingChunk(chunk -> { ... });
// 1.21.1 没有它 → 视距范围 + getForcedChunks() 并集，再 getChunkNow 取区块
```

⚠ 不要用 `getChunk()`（它会同步加载 → 玩家跑到哪加载到哪 → 区块雪崩）。
用 `getChunkSource().getChunkNow(cx, cz)`，没有就跳过。

⚠ 循环里查方块实体用 `getBlockEntity(pos, EntityCreationType.CHECK)` ——
普通的 `getBlockEntity(pos)` **会创建**方块实体。

### 节流按「吞吐量」而不是「时间」

**症状**：漏斗闲着也照样全量扫描，开销与实际工作量无关。

**根因**：把「每吸 2 次清一次」实现成「每 2 tick 清一次」。

**修法**：挂到吸入事件上，**漏斗不动就完全不做事**。

### 周期必须**严格小于**间隔（相位问题）

**症状**：漏斗里总有 1 个刚吸进来的物品。

**根因**：

```
tick 8  清理（还空）→ 漏斗吸 1 → 残留 1
tick 16 同理
```

清理跑在漏斗更新**之前**。

**修法**：周期必须严格小于间隔（`8/4 = 2 tick`），每个吸入周期内清 ≥2 次。

> **「周期 ≤ 间隔」是不够的，要「周期 < 间隔」。差一个等号，现象完全不同。**

---

## 四、村民繁殖

| 事实 | 值 | 来源 |
|---|---|---|
| 食物点门槛 `BREEDING_FOOD_THRESHOLD` | 12 | 字节码 |
| `canBreed()` | `foodLevel + countFoodPointsInInventory() >= 12 && !isSleeping() && getAge() == 0` | 字节码 |
| 求爱运行上限 | 350 刻，超过即放弃 | 字节码 |
| 出生时刻 | 开始 + `275 + rand(50)` → 落在 275~325 刻 | 字节码 |
| 距离判定 | `distanceToSqr <= 5.0`（约 2.24 格） | 字节码 |
| 繁殖冷却 | 6000 刻（父方） | 字节码 |
| 婴儿成长起点 | `age = -24000`（约 20 分钟） | 字节码 |
| 找空床 | `PoiTypes.HOME`、半径 48、每床 `maxTickets=1`，且要求 `navigation.createPath(pos,1).canReach()` | 字节码 |
| HOME 记忆丢失 | 超过 16 格时被夜间 `ValidateNearbyPoi` 校验丢弃 | 字节码 |

**`age` 符号语义**：`<0` 婴儿（绝对值 = 剩余成长刻）/ `>0` 冷却中 / `==0` 可繁殖。

**`foodLevel` 是 private 且无访问器** → 只能反射；**读失败必须显示「未知」，不能编数字**。

> 「床很远就不生」的真实机制就是 HOME 记忆被丢弃 —— 不是玄学。

### 食物点来源变了（最容易照抄错）

| 版本 | 取法 | 来源 |
|---|---|---|
| 1.21.1 | `Villager.FOOD_POINTS` 静态表，值 = `FOOD_POINTS.get(item) * count` | 字节码 |
| 26.3 | `stack.get(DataComponents.VILLAGER_FOOD).nutrition() * count` | 字节码 |

`countFoodPointsInInventory()` 是 private，逻辑可从字节码完整读出：
遍历 `SimpleContainer.getItems()` 取 `VILLAGER_FOOD` 组件累加 `nutrition * count`。

`VillagerFood` 是 record，只有 `nutrition()` 一个字段。

### 床位与 POI

| 版本 | API |
|---|---|
| ≤1.21.1 | `PoiManager#getFreeTickets` |
| **26.3** | **已删除** → `getDebugPoiInfo(BlockPos)` → `DebugPoiInfo`（**可直接为 null，不是 Optional**），取 `freeTicketCount()` |

床/POI 计数：`getCountInRange(predicate, pos, radius, Occupancy.ANY|HAS_SPACE)`，返回 `long`。

### 作息：从代码搬到了数据包

**26.3 没有 `Brain#getSchedule()`。** 作息在
`data/minecraft/timeline/villager_schedule.json`：

```
ticks  10    idle
       2000  work
       9000  meet
       11000 idle
       12000 rest
```

运行时取值：

```java
level.environmentAttributes().getValue(EnvironmentAttributes.VILLAGER_ACTIVITY, pos);
// 婴儿用 BABY_VILLAGER_ACTIVITY
```

⚠ **WORK 需要 `JOB_SITE`、MEET 需要 `MEETING_POINT` 记忆；缺失时 Brain 回落 IDLE**
→ 「日程是 work、实际是 idle」属**正常**行为。

**判断「现在能不能求爱」必须用生效活动，不能用日程活动。** `[推断]`

**预测「还有多久到下一个空闲期」在 26.3 已无权威答案**（数据包可改）——
内置快照必须注明「数据包被改过时会不准」。`[推断]`

---

## 五、铁傀儡刷新

| 事实 | 值 | 来源 |
|---|---|---|
| `golemSpawnConditionsMet(now)` | `LAST_SLEPT` 必须 present，且 `now - lastSlept < 24000`（一个游戏日） | 字节码 |
| `wantsToSpawnGolem(now)` | `golemSpawnConditionsMet(now) && !brain.hasMemoryValue(GOLEM_DETECTED_RECENTLY)` | 字节码 |
| 邻居计数 | `getEntitiesOfClass(Villager, inflate(10,10,10))` → `filter(wantsToSpawnGolem)` → `limit(5)` | 字节码 |
| 门槛 | 恐慌路径 3，闲聊路径 5 | 字节码 |
| 节奏 | `VillagerPanicTrigger.tick` 每 100 tick；`Villager.gossip` 每 1200 tick 最多一次 | 字节码 |
| 记忆超时 `GolemSensor` | **599**（不是 600） | 字节码 |
| 生成尝试 | `trySpawnMob(10, 8, 6)` = attempts / hRange / vRange | 字节码 |
| 感知范围 | `Sensor.TARGETING_RANGE = 16` | 字节码 |
| 生成点概率分母 | **17×17 = 289「列」**，不是 3757「格」 | 字节码 |

### 四处「按 wiki 实现会错」的地方

| 说法 | 实际 |
|---|---|
| 「30 秒内附近无村民召唤成功」是条件 | **这条根本不存在** |
| `GOLEM_DETECTED_RECENTLY` = 「别人召唤过」 | 是「**该村民自己看到过**铁傀儡」 |
| 参与者需要恐慌或闲聊 | **不要求**，只看 `wantsToSpawnGolem` |
| 记忆超时 600 | **599** |

> 差一个 tick 会让「刚好 30 秒」的边界判定反过来。

**按格数算概率会显著低估**：289 列全合法是 1.0，按格数只有 0.55。

### 恐吓源半径（`VillagerHostilesSensor`，共 11 种）

| 半径 | 生物 |
|---|---|
| 8 格 | drowned / husk / vex / zombie / zombie_villager |
| 10 格 | vindicator / zoglin |
| 12 格 | evoker / illusioner / ravager |
| 15 格 | pillager |

**凋灵不在恐吓源表里，不构成恐慌源。**

### 「能吓到」≠「适合当恐吓源」

机器能否持续，取决于这几个属性：`sunlightImmune` / `disarmable` / `canBeContained` /
`breaksBlocks` / `killsVillagers`。`[推断]`

- 僵尸会烧死
- 掠夺者不卸弩会射杀村民与傀儡
- 恼鬼穿墙
- 凋灵拆家

---

## 六、时间与维度时钟（事故高发）

| 事实 | 值 | 来源 |
|---|---|---|
| 26.3 `Level#getGameTime()` / `getDayTime()` | **不再公开** | 字节码 |
| 替代 | `getDefaultClockTime()`（维度时钟）、`getOverworldClockTime()` | 字节码 |
| `dayTime` | `Math.floorMod(getDefaultClockTime(), 24000)` | 字节码 |
| `the_nether` | 无 `default_clock` 且 `has_fixed_time: true` → **恒为 0** | 字节码 |
| `the_end` | 有 `default_clock`，但同样 `has_fixed_time: true` | 字节码 |

**结论（这是本 skill 的铁律 9）**：

- 维度时钟只能用于**展示**「现在游戏内几点」
- 「多久一次」的**节拍只能用单调递增的 tick 计数**（`server.getTickCount()`）
- 跨进程时间判断只能用**本地墙钟** `System.currentTimeMillis()`，阈值取「刻数 × 50 ms」

详细事故见 `silent-failures.md` E5 / E6。

---

## 七、世界生成：确定性是硬约束

### 用坐标哈希，不用 `Random`

世界生成是**纯函数**（区块会卸载后重新生成、多线程任意顺序），共享随机数流会让同一结构
「一会儿有箱子、一会儿没有」⇒ **世界接缝**。

```java
double p = (hashCellPublic(seed, cx, cy, cz, SALT) >>> 11) * 0x1.0p-53;
```

53 位无符号整数 → `[0,1)`（double 尾数正好 53 位）。

### 哈希用三维，salt 要登记

同水平位置不同高度的结构共用 `(cx, cz)` ⇒ **二维哈希让整列「要么全有、要么全没有」**。

每规则独立 salt 并记进注释。**撞了会让两条规则变成同一判据，而且不报错。**

### 阶段顺序：TERRAIN 会被更晚的 FEATURES 覆盖

**实测**：TERRAIN 阶段放的箱子 1259 个里 1 个最后那格是**基岩** ⇒ 挪进 `decorate()` 后 `missing=0`。

`decorate` 内部也有顺序：**箱子必须在「小地牢 / 掏空与去建筑化」之前放** ——
箱子是保留物，先放进来才被保留，且后续步骤会顺手在它周围挖半径 5 的空气球；
放最后反而被已填实的基岩埋住。

### 区块局部性

写方块前必须检查：

```java
if ((x >> 4) != chunkPos.x() || (z >> 4) != chunkPos.z()) return;
```

否则结构横跨多区块时**每个覆盖它的区块各放一个箱子**。

同源约束：

- **`WorldGenRegion` 会静默丢弃越界写**（源码注释直接写着 `return false; // ← 静默丢弃`）
- 0 玩家专用服务端里**区块不会自己加载**，`getBlockState` 前必须先 `getChunk(cx,cz)` **同步**加载

### ProtoChunk 里的方块实体要自己补

```java
level.setBlock(pos, chestState, 2);
BlockEntity be = chunk.getBlockEntity(pos);
if (!(be instanceof RandomizableContainerBlockEntity)) {
    be = new ChestBlockEntity(pos, chestState);
    chunk.setBlockEntity(be);              // ← 关键，漏了就不存在
}
((RandomizableContainerBlockEntity) be).setLootTable(TABLE);
((RandomizableContainerBlockEntity) be).setLootTableSeed(hashCellPublic(...));
```

写法照原版地牢补刷怪笼那段（**先问一遍、没有再建**）。

---

## 八、关键常量速查

```
掉落物消失            6000 tick
默认 tick 率          20 tick/s；1 游戏日 = 24000 tick；1 小时 = 72000 tick
漏斗吸入间隔          8 tick；容量 5 格
村民食物门槛          12；求爱上限 350 刻；出生 275~325；冷却 6000；婴儿 -24000
铁傀儡记忆超时        599（不是 600）
铁傀儡邻居门槛        恐慌 3 / 闲聊 5；感知 16
生成点概率分母        289 列
恐吓半径              8 / 10 / 12 / 15
关系扫描半径          64.0 格
折跃门搜索            16 区块（256 格），仅已加载
玩家位置推送间隔      10 tick（2 Hz）
卡顿窗口              600 tick（20 tps 下 30 秒，60 tps 下 10 秒）
卡顿采样              每 5 tick 一次，窗口内 120 次
调试绘制透明度下限    ≥ 0x80
gizmo 线宽            1~4（单位：屏幕像素）
锚定渲染              NEAR_LIMIT 24 / ANCHOR_DISTANCE 12
```

---

## 九、设计教训

### 多个开关机制相同时，共享实现

村民兴趣点 / 僵尸仇恨 / 末影龙仇恨，三个功能语义上是「从一只生物画一条线到它挂念的东西」。

实现上是**同一套机制**的三个开关：共享 `RelationCollector`（服务端扫描）、
`RelationNetworking`（同一种 payload）、`RelationRenderer`（同一种画法），
区别只在 `kind` 字段。

> **判据：当多个开关的实现代码会有 80% 重复时，让它们共享实现，只让开关本身不同。**
> 否则三份代码会各自漂移，改一个 bug 要改三遍。

### 实体类别判定顺序（顺序错就归类错）

```java
1. 注册表 id 含 "golem"                    → 傀儡（铁/雪/铜傀儡没有共同父类，只能靠 id）
2. instanceof Enemy                        → 怪物
3. id 含 "villager" 或 "trader"            → 村民
4. instanceof Animal                       → 动物
5. 其它                                    → 不显示
```

⚠ **`Enemy` 必须排在 `villager` 之前**，否则僵尸村民会被分到村民。

```java
BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());   // → Identifier(26.3) / ResourceLocation(1.21.1)
```

### 血条这类元素必须限制数量与距离

范围 48 格、同屏最多 48、超出按距离取最近；不画自己、不画已死亡、不画隐身。

**raid / 养殖场上百实体时逐帧全画会明显掉帧。**

实测参数：世界宽度 1.35 格（中号）；宽高比 0.11；文字比例 0.16；
像素宽度 10~200；高度 3~22；文字缩放 0.5~2.0。

### 掉落/方块搜索的设计原则

1. **按距离排序取最近 N 个**，不要全部遍历
2. **复活方柱**这类可视化要限制数量和高度
3. 搜索半径给用户可调，默认保守

### 玩家复活点的正确取法

`ServerPlayer#getRespawnPosition()` + `getRespawnDimension()`，但要注意：
**未设置过重生点时返回 null / 默认偏移**，不要直接算距离。

### 玩家 NBT 是可靠的，但要注意时机

`saveAdditional` / `loadAdditional` / `getUpdateTag` **三处都要改**。
详见 `silent-failures.md` E20。
