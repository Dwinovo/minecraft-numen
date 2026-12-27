# Minecraft 版本间 API 变动记录（移植手册）

Numen 采用**分支即版本**模型：每个受支持的 MC 版本一条分支（`1.21.1`、`1.21.4`、…、`26.1.2`），
Fabric + NeoForge 同源。向上移植（把低版本分支的代码搬到高版本）时，绝大多数改动是
**机械的映射/签名替换**——本文件逐版本记录这些 MC/loader API 变动，作为移植配方。

> 规则：每完成一档移植（`A → B`），把这一档碰到的**每一个** API 变动追加到对应小节。
> 宁可啰嗦：一条记录省下的是下一个人（或下一个 MC 版本）重新踩坑的时间。

约定：
- ❗ = 编译期会直接报错的破坏性变更；🔁 = 行为/语义变化需留意；📦 = 构建/依赖（gradle.properties 等）。
- 代码示例用 `旧 → 新`。

---

## 版本阶梯

`1.20.1 → 1.20.2 → 1.20.4 → 1.20.6 → 1.21.1 → 1.21.4 → 1.21.5 → 1.21.8 → 1.21.10 → 1.21.11 → 26.1.2`

新架构（Numen API 拆分 + 调度器 + raw `NumenTool` + skill 体系）当前基线在 **`1.21.1`**，正逐档向上移植。

---

## 每档都要改的构建旋钮 📦

`gradle.properties`（Numen 与 api 各一份）：

| 键 | 含义 |
|---|---|
| `minecraft_version` | 目标 MC，如 `1.21.4` |
| `minecraft_version_range` | 如 `[1.21.4, 1.21.5)` |
| `neo_form_version` | NeoForm 数据版本（见 projects.neoforged.net/neoforged/neoform） |
| `fabric_version` | Fabric API，如 `0.117.0+1.21.4` |
| `neoforge_version` | 如 `21.4.123` |
| `fabric_loader_version` | 一般跨小版本不变 |

loader 依赖 build.gradle 里的 `numen-api-*-<mc>` 坐标也要同步成目标 MC 版本（api 须先发对应版本到 maven）。

> 下载 MC 用国内镜像（BMCLAPI），否则容易卡死/断流。

---

## 1.21.1 → 1.20.6（向下，本分支的那一档）

构建旋钮 📦：

| 键 | 1.21.1 | 1.20.6 |
|---|---|---|
| `minecraft_version` | `1.21.1` | `1.20.6` |
| `minecraft_version_range` | `[1.21.1, 1.21.2)` | `[1.20.6, 1.21)` |
| `neo_form_version` | `1.21.1-20240808.144430` | `1.20.6-20240627.102356` |
| `fabric_version` | `0.116.7+1.21.1` | `0.100.8+1.20.6` |
| `fabric_loader_version` | `0.18.1` | `0.16.10` |
| `neoforge_version` | `21.1.233` | `20.6.139` |
| `neoforge_loader_version_range` | `[4,)` | `[2,)`（FML 是 javafml 3，写 `[4,)` 的话开发服务器起不来） |
| `curios_version` | `9.x+1.21.1` | `8.1.0+1.20.6` |
| `litematica_version` / `malilib_version` | 随 1.21.1 | `0.18.3` / `0.19.2` |

另有 `build.yml` 的触发分支、两份 `numen-api` README 里的版本号与 maven 坐标随分支名。Java 仍是 21；NeoForge 20.6 的 NeoForm 运行时依赖
`log4j-api:2.11.+`（动态版本），离线模式解析不了，NeoForge 侧的运行要在线。

### 反向 MC delta

1.20.6 在 1.21 之前：组件系统、`StreamCodec`、`CustomPacketPayload.Type` 已是 1.21 那一族的形态，渲染、附魔、配方、`ResourceLocation` 还是老的。

**`ResourceLocation` 的工厂本代都没有**❗——`fromNamespaceAndPath`、`parse`、`withDefaultNamespace` 一律写成公开构造器
`new ResourceLocation(...)`；`tryParse`、`tryBuild` 本代就有，不动。新代码也是这一条。

**附魔不是数据驱动的**❗——没有 `Holder<Enchantment>` 键、`EnchantmentEffectComponents`，`Enchantments.*` 就是 `Enchantment` 本体：
```java
ItemStack.enchant(Holder, int)               → ItemStack.enchant(Enchantments.X, int)   // 测试夹具不再经注册表取 Holder
ItemEnchantments.getLevel(Holder)            → getLevel(Enchantment)；keySet() 给 Holder 时取 value()
EnchantmentHelper.modifyDamage(…)            → base + EnchantmentHelper.getDamageBonus(stack, target.getType())
效率挖速：MINING_EFFICIENCY 属性              → eff * eff + 1（eff = getItemEnchantmentLevel(Enchantments.EFFICIENCY, item)）
冰霜行者/精准采集：Holder 键集遍历            → getItemEnchantmentLevel(Enchantments.FROST_WALKER / SILK_TOUCH, stack)
```

**四个属性本代不存在，收进一处**❗——`sneaking_speed`、`water_movement_efficiency`、`oxygen_bonus`、`submerged_mining_speed` 是 1.21 才有的属性，
本代原版在用到的地方直接读附魔。Numen API 的公开类 `entity/BodyEnchantments`（进瘦 api jar，`numen-api-common.gradle` 的 apiJar 白名单里有它）
照本代原版的读法换算成与那些属性同一条曲线的值：潜行 `clamp(0.3 + 迅捷潜行加成, 0, 1)`、水下移动 `min(3, 深海探索者)/3`、氧气加成 = 水下呼吸等级、
水下挖掘 `水下速掘 ? 1 : 0.2`。`Controls`（潜行减速）、寻路 `Snapshots`（身体快照）与 `Steering`（水下推进）、`DigTime`（水下挖掘）都问它，不各写一遍。
挖掘效率本代只来自手上那件的效率附魔，`DigTime.efficiency(工具)` 按等级 L 加 `L² + 1`。

**战斗类签名**❗：
```java
CombatRules.getDamageAfterAbsorb(self, dmg, src, armor, tough) → getDamageAfterAbsorb(dmg, src, armor, tough)
Item.getAttackDamageBonus(Entity target, float dmg, DamageSource src) → getAttackDamageBonus(Player attacker, float dmg)
CrossbowItem.getChargeDuration(stack, entity) → getChargeDuration(stack)
LivingEntity.onEquippedItemBroken(…) 本代没有 → 覆写 broadcastBreakEvent(EquipmentSlot)，在 shrink 之前调，那一格里此刻放的就是碎掉的那件
```

**配方**❗——泛型是 `Recipe<C extends Container>`，没有 `CraftingInput` / `SingleRecipeInput` / `SmithingRecipeInput`：
```java
匿名配方 Recipe<CraftingInput>                    → Recipe<Container>
cr.assemble(CraftingInput.EMPTY, ra)              → cr.getResultItem(ra)
sm.assemble(new SmithingRecipeInput(E,E,E), ra)   → sm.assemble(new SimpleContainer(3), ra)   // 别换 getResultItem：本代 SmithingTrimRecipe.getResultItem 是带纹饰的铁胸甲预览
切石机按料查配方 getRecipesFor(type, new SingleRecipeInput(s), level) → getRecipesFor(type, new SimpleContainer(s), level)（StonecutterApi）
CraftingMenu.slotChangedCraftingGrid 少最后一个提示参数：IVanillaAccess.recomputeCraftingResult、CraftingMenuAccessor、CraftOps 一起去掉它
```

**渲染是旧顶点链与旧缓冲**❗（编译期报错，运行要真客户端看）：
```java
vc.addVertex(pose,…).setColor(c).setNormal(pose,…)  → vc.vertex(pose.pose(),…).color(c).normal(pose,…).endVertex()
Tesselator.begin(mode, fmt) / buffer.addVertex(…).setUv(…) / BufferUploader.drawWithShader(buffer.buildOrThrow())
  → Tesselator.getInstance().getBuilder() + begin(mode, fmt) / buffer.vertex(…).uv(…).endVertex() / BufferUploader.drawWithShader(buffer.end())   // Quads
Gui.renderCrosshair(GuiGraphics, DeltaTracker) → renderCrosshair(GuiGraphics, float partialTick)                                           // MixinGuiCrosshair
```
场景出图（`ClientScenePainter`）的区块层：本代没有 `MeshData` 与 `RenderType.draw`。缓冲从 `SectionBufferBuilderPack.builder(layer)` 取（预分配好的），
`begin(QUADS, BLOCK)` 开写，半透明层 `setQuadSorting(VertexSorting.DISTANCE_TO_ORIGIN)`，`endOrDiscardIfEmpty()` 得 `BufferBuilder.RenderedBuffer`；
画的时候 `layer.setupRenderState()` → `BufferUploader.drawWithShader(mesh)` → `layer.clearRenderState()`；用完放缓冲和 pack。流体平移的包装
（`Shifted`）实现本代的 `VertexConsumer`（`vertex/color/uv/overlayCoords/uv2/normal/endVertex/defaultColor/unsetDefaultColor`）。
头顶气泡的手性跟本代名牌走：`renderNameTag` 是 `scale(-0.025F, -0.025F, 0.025F)`，气泡 `poseStack.scale(-SCALE, -SCALE, SCALE)`，层次的 z 随之翻成负。
只翻 Y 会镜像整个空间、面被背面剔除，结果是"有框没字"。

**连接断开收 `Component`**❗——`ServerCommonPacketListenerImpl` 只有 `disconnect(Component)`，`ServerGamePacketListenerImpl.onDisconnect(Component)`
（没有 `DisconnectionDetails`）：`MixinServerCommonPacketListener` 挂这一个，`CompanionFactory` 退出时传 `Component.translatable("multiplayer.disconnect.quitting")`，
`FakeConnection`、`OwnerLine`、`TestBody` 去掉 `disconnect(DisconnectionDetails)` 覆写。

**其它小项**❗：
- `MinecraftServer#getServerDirectory` 返回 `File`：`.toPath()`。
- `Pig.equipSaddle(SoundSource)` 只收一个参数；`ServerPlayer.changeDimension` 要 `ITeleporter`（没有 `DimensionTransition`）。
- `AABB` 没有 `getMinPosition` / `getMaxPosition`，读 `minX…maxZ`。
- 1.21 的实验性内容 `MaceItem` 本代已随包，`instanceof MaceItem` 照常编译；工具材质标签本代只有 `stone`，别的 `stack.is(tag)` 恒 false，不必改代码。

### 加载器差异

**`@EventBusSubscriber` 默认挂游戏总线**❗🔁（编译不报错，运行才崩）——订阅 `GatherDataEvent`、`RegisterEvent` 这类模组总线事件的类写明
`bus = EventBusSubscriber.Bus.MOD`：`numen-api/neoforge` 与 `plugins/minecraft/neoforge` 的 `data/DataGenerators`；新增这类订阅都要照写。
NeoForge 20.6 的 userdev 运行类型只有 client/data/gameTestServer/junit/server，没有 `clientData`，构建脚本里按这个写。
`ModItemTagsProvider` 因为 20.6.139 的 `common/data` 下没有 `ItemTagsProvider`，自己写。

**MixinExtras**——NeoForge 20.6.139 与 fabric-loader 0.16.10 自带 0.4.1，有 `@WrapMethod` 与 `@WrapOperation`，不内嵌。
`PlayerListRespawnMixin` 用 `@WrapOperation` 加 `@Local(argsOnly = true)`，不依赖 `PlayerList.respawn` 的参数个数（本代是 `respawn(ServerPlayer, boolean)`，
1.21 起多一个 `RemovalReason`），两个加载器在本代原样可用。

**标签目录是复数**🔁——`tags/blocks`、`tags/items`（1.21 起单数）。`InitTag` 注释、`TagManager.getTagDir(key)`（pathing 夹具 `Vanilla`）按本代写；
放错目录不报错，标签只是永远是空的。

**Fabric GameTest 结构目录是 `gametest/structures`**❗（运行才崩）——fabric-gametest-api 1.x 读复数目录，2.0（1.21）起才是 `structure`。

**语音声音**——本代 `SoundInstance#getStream` 在 NeoForge 打过补丁的 jar 里有，`NeoEntityVoiceSound` 的 `@Override` 编译通过；原版本代同样没有。

### GameTest

- 框架是注解式（`@GameTestHolder` / `@PrefixGameTestTemplate` / `@GameTest`）；`StructureTemplateManager` 的 `.snbt` 源只在 `SharedConstants.IS_RUNNING_IN_IDE`
  为真时登记，NeoForge 的 `runGameTestServer` 里是真的，通路直接可用。`GameTestHelper#absolutePos` 以结构方块位置为基准，坐标不用挪。
- 模板 SNBT 的 `DataVersion` 要盖成本代的 **3839**：向下移植没有数据修复器；palette 里的方块名要核（本代已是 `short_grass`），错了不报错，该长草的地方变空气。
- 本代原版测试服务器不关火刻（1.21 起 `TEST_GAME_RULES` 才有 `doFireTick=false`）：Numen API 的 GameTest 夹具里的 `GameTestServerRulesMixin` 在
  `GameTestServer` 静态初始化后补上这一条，所有套件一份规则。
- `a_dimension_change_is_acknowledged` 去末地：本代 `changeDimension(ServerLevel)` 去下界要读 `portalEntrancePos`，不经门是空指针；去末地落点固定
  （`ServerLevel.END_SPAWN_POINT`）。`a_body_alone_in_a_dimension_keeps_ticking_and_moving` 用 `teleportTo(ServerLevel, …)` 放进封好的下界房间。
- `WorldBorder.isWithinBounds(BlockPos)` 本代是"这一格与边界相交就算界内"，所以 1.21 起的"站得进那一排而那一排不在界内"在本代构造不出来：该用例不适用，本分支没有它。
- 干净的 worktree 先跑 `datagenAll` 再 `runGameTestServer`：蓝图的 `numen:safe_block_entity_data` 与垫路的 `numen:scaffolds` 是 datagen 生成的标签，生成物不进 git，
  不跑就会挂一批看着像寻路回归的用例。

### 单测夹具

`SynchedEntityData` 本代已是 `Builder` 组装并校验"每个 id 都已定义"，与 1.21.x 同形，夹具原样成立。`VanillaItemDescribersTest` 的附魔直接用 `Enchantments.X`。

### 联动插件：本分支带 curios、litematica，不带 tlm、ysm、kubejs、ftbquests、jei、kaleidoscope

- `curios`：maven.theillusivec4.top 有 `8.1.0+1.20.6`；Curios 8 的 `ICuriosItemHandler` 没有槽位停用（9.x 才有），格子在就是启用的，`CurioGearSlot` 去掉停用判断。
- `litematica`：1.20.6 这一条线是 `0.18.3`（MaLiLib `0.19.2`），读子区域尺寸的方法是 `getAreaSize(String)`（返回 `BlockPos`），`0.19` 起改名 `getAreaSizeAsVec3i`，同一份数据（`Projections`）。
  NeoForge 侧没有 Litematica 可接（非官方移植 Forgematica 在 Modrinth 上只有 1.21.1 的构建）。
- `tlm`：Modrinth 上车万女仆没有 1.20.6 的构建（只有 1.16.5、1.18~1.20.1、1.21.1 各代）。
- `ysm`：YSM 没有 1.20.6 的构建（Modrinth 上只有 1.20/1.20.1/1.21/1.21.1/26.1.2）。
- `kubejs`：`kubejs-neoforge 2006.7.0-build.25` 的 `KubeJSPlugin` 在 `dev.latvian.mods.kubejs` 包下，且没有 `afterScriptsLoaded`：
  "每次服务端脚本加载完换一批插件"没有挂点。
- `ftbquests`：maven.ftb.dev 的 `ftb-quests-neoforge` 有 2004.x（1.20.4）与 2111.x，没有 2006.x。
- `jei`：1.20.6 上 JEI 最新是 `18.0.0.66`，没有联动读配方成分用的 `IIngredientSupplier`。
- `kaleidoscope`：CurseForge 项目 1309203 全部文件只有 1.21.1 与 1.20.1。

因此 `settings.gradle` 只 include `plugins:curios`、`plugins:litematica`；`gradle.properties` 只留这两个的版本键；`plugins/minecraft/{neoforge,fabric}` 的 `Builtin`、
`jar` 块与 `check` 依赖只列保留的（Fabric 侧只有 litematica）；`neoforge.mods.toml` 没有 `numen_tlm.mixins.json`，`fabric.mod.json` 没有 `jei_mod_plugin`；
CONTRIBUTING 与 `gametest.yml` 只留 `plugins:minecraft` 的命令。

### 端到端

协议客户端 MCProtocolLib 按协议号分线，1.21 的构建连本代服务端被拒：用 `protocol:1.20.6-2-20240610.212238-11`，它依赖的 `com.github.GeyserMC:mcauthlib` 只在 JitPack，
`plugins/minecraft/common/build.gradle` 给它单开一个只放这一个模块的仓库。

### 不适用的条目

`1.21.1 → 1.21.4` 与之后各档里的条目（注册表 `get` → `getValue`、`PlacementInfo`、渲染状态化、gametest 数据驱动化、`CompoundTag` getter 的 Optional 化……）在本代不存在，不要照搬；
1.20.x 三档为"没有组件系统"做的降级改写（NBT 键白名单、`ItemStack.of`、去掉 `HolderLookup.Provider` 参数线）也不适用——本代 `DataComponents`、`ItemStack.parse(registries, tag)` 都在。

### 实录（对齐 1.21.1@605aaadb4）

编译：两个加载器的 `classes testClasses gametestClasses testFixturesClasses`，及 `e2eClasses benchClasses benchmarkClasses fixturesClasses clientClasses` 全过。
单测 3718 个、0 跳过、0 失败。`datagenAll` 后默认整套 GameTest：NeoForge 与 Fabric 各 `All 434 required tests passed`，慢批（NeoForge）32 条全过，
`e2eTest` 4 个类 5 个用例全过；`releaseJars` 的外层 jar 只有 `com/dwinovo/**` 的类、没有 `java/lang/ProcessBuilder`，内嵌的是 commonmark、sqlite-jdbc 与 `numen_minecraft`。
渲染那几处（场景出图、四边形、准星）只验过编译与无头 GameTest，需要真客户端看一眼。

---

## 1.21.1 → 1.21.4

来源：老架构 `v0.0.2-1.21.1-beta` ↔ `v0.0.2-1.21.4-beta` 的纯 MC delta（约 30 个 java 文件）。
新架构里文件路径/包名已变（`tulpa`→`numen`、工具类移入 `numen/tools`），但**API 替换内容一致**。

### 注册表查询 ❗
按 `ResourceLocation` 取值的方法整体重命名：
```java
BuiltInRegistries.ITEM.get(id)         → BuiltInRegistries.ITEM.getValue(id)
BuiltInRegistries.ENTITY_TYPE.get(id)  → BuiltInRegistries.ENTITY_TYPE.getValue(id)
// 同理 BLOCK、MOB_EFFECT 等所有 BuiltInRegistries.* 的 get(ResourceLocation)
```
波及（新架构对应类）：`CollectItems`、`DropItems`、`EatItem`、`Equip`、`Hunt`、
`InteractAt`、`InteractEntity`、`ScanBlocks`、`PlaceBlock`、`MineBlock` 等所有按 id 取 Item/EntityType 的工具与 task。

### registryAccess 查注册表 ❗
```java
registryAccess().registryOrThrow(Registries.STRUCTURE)  → registryAccess().lookupOrThrow(Registries.STRUCTURE)
```
波及：`GetSelfStatusTool`（结构感知）、`LocateBiome*`、任何 `registryOrThrow`。

### 配方系统 ❗（改动最大）
1. RecipeManager 入口换名：
   ```java
   level.getRecipeManager().getRecipes()  → level.recipeAccess().getRecipes()
   ```
2. 通用配料获取走 `PlacementInfo`（1.21.1 没有此类）：
   ```java
   // 判空：
   cr.getIngredients().isEmpty() || allMatch(Ingredient::isEmpty)
     → PlacementInfo info = cr.placementInfo();
       info.isImpossibleToPlace() || info.ingredients().isEmpty()
   // 遍历配料：
   recipe.getIngredients()  → recipe.placementInfo().ingredients()
   ```
3. 单输入配方（熔炼/切石）直接 `.input()`：
   ```java
   sc.getIngredients().get(0)        → sc.input()                 // StonecutterRecipe
   cookingRecipe.getIngredients().get(0) → cookingRecipe.input()  // AbstractCookingRecipe
   ```
4. shaped 配方网格类型变了（gap 由 `Ingredient.EMPTY` 变 `Optional.empty()`）：
   ```java
   NonNullList<Ingredient> cells = shaped.getIngredients();
   cells.get(i).isEmpty() ? "." : describe(cells.get(i))
     → List<Optional<Ingredient>> cells = shaped.getIngredients();   // row-major
       cells.get(i).map(LookupRecipeTool::describe).orElse(".")
   ```
   需 `import net.minecraft.world.item.crafting.PlacementInfo;`
波及：`LookupRecipeTool`（主要）。

### Client / UI 渲染（待移植时逐条补全）
老分支这一档还改了下列客户端文件，多为渲染签名（GuiGraphics / 文本测量 / 颜色）调整，
移植到新架构的 `client/` 时按编译错误对照补：
`NumenScreen`(老 `TulpaScreen`)、`Dropdown`、`ProviderDropdown`、`FlatEditBox`、
`SimpleButton`、`PathVizRenderer`、`NumenToasts`。
<!-- TODO: 实际移植时把每个渲染 API 变动写到这里 -->

### 其它
`BlockDigger`、`NavSnapshot`、`CachedNavView`、`ScanBlocksJob`、`EquipCompanionTask`、
`ShootCompanionTask`、`EatCompanionTask`、`InteractAtTaskRecord` 有零星签名微调（各 1–4 行）。
<!-- TODO: 移植时确认并记录 -->

---

## 1.21.4 → 1.21.5
<!-- 来源：v0.0.2-1.21.4-beta ↔ v0.0.2-1.21.5-beta（约 16 文件）。移植时填写。 -->
_待移植时填写_

## 1.21.5 → 1.21.8
<!-- 约 24 文件 -->
_待移植时填写_

## 1.21.8 → 1.21.10
_待移植时填写_

## 1.21.10 → 1.21.11
_待移植时填写_

## 1.21.11 → 26.1.2
_（升级链的完整配方在各上行分支的本文件里；本分支是从 1.21.1 向下分出的）_

---

# 向下移植（↓ 低于 1.21.1）

新架构基线在 1.21.1;往下是把 1.21.1 的新 API **改回**旧 API。参考物同样是老架构 tag diff,
方向取 `git diff v0.0.2-1.21.1-beta v0.0.2-1.20.x-beta` 的 `+` 侧(即 1.20.x 的写法)。

## 1.21.1 → 1.20.6 ✓（已验证,双 loader 编译 + 出包通过）

构建旋钮:MC `1.20.6` / range `[1.20.6, 1.21)` / NeoForm `1.20.6-20240627.102356` /
Fabric `0.100.8+1.20.6` / **Fabric loader `0.16.10`** / NeoForge `20.6.139`。Java 仍 21;fabric/build.gradle 仍 remap loom(不动)。

### 反向 MC delta
```java
// ResourceLocation 工厂 → 公开构造器(1.20.6 构造器是 public;工厂是 1.21+)。大量文件(payload/screen/entity)：
ResourceLocation.fromNamespaceAndPath(ns, path) → new ResourceLocation(ns, path)
//   注意全限定写法要修正为 new net.minecraft.resources.ResourceLocation(...)（别写成 net.minecraft.resources.new …）
// 配方 assemble → getResultItem（1.20.6 无 CraftingInput/SingleRecipeInput/SmithingRecipeInput）：
cr.assemble(CraftingInput.EMPTY, ra) → cr.getResultItem(ra)
cook/sc.assemble(new SingleRecipeInput(ItemStack.EMPTY), ra) → .getResultItem(ra)
sm.assemble(new SmithingRecipeInput(EMPTY,EMPTY,EMPTY), ra) → sm.getResultItem(ra)
//   删掉那三个 crafting.*Input import。
// VertexConsumer 旧链式（PathVizRenderer）：
vc.addVertex(pose,…).setColor(c).setNormal(pose,…)
  → vc.vertex(pose.pose(),…).color(c).normal(pose,…).endVertex()
// FakeConnection：删 disconnect(DisconnectionDetails) 重写（1.21+ 才有）+ 其 import；保留 disconnect(Component)。
```

> ⚠ **NeoForge publish 需在线**:1.20.6 的 NeoForm runtime 依赖 `log4j:2.11.+`(动态版本),
> `--offline` 解析不了 → publish 用**在线**(非 MC 下载,只拉 maven 制品)。

## 1.21.1 → 1.20.4（向下，本分支的那一档）

**分水岭：NeoForge → Forge、Java 21 → 17。** 本分支以 1.21.1 为基线，只留 MC 1.20.4 / Forge 49 / Java 17 逼出来的差异。
`neoforge` 子项目对应这里的 `forge`（`numen-api/forge`、`plugins/minecraft/forge`），Fabric 照旧。

构建旋钮 📦：

| 键 | 1.21.1 | 1.20.4 |
|---|---|---|
| `java_version` | `21` | `17` |
| `minecraft_version` / `_range` | `1.21.1` / `[1.21.1, 1.21.2)` | `1.20.4` / `[1.20.4, 1.21)` |
| `fabric_version` / `fabric_loader_version` | `0.116.7+1.21.1` / `0.18.1` | `0.92.1+1.20.4` / `0.15.3` |
| `neo_form_version`、`neoforge_*` | 有 | 删；换成 `forge_version=49.0.31`、`forge_version_range`、`forge_loader_version_range` 均 `[49,)` |
| `curios_version` | `9.5.1+1.21.1` | `7.4.3+1.20.4` |
| `ftb_quests_version` / `ftb_library_version` / `ftb_teams_version` | `2101.1.36` / `2101.1.36` / `2101.1.9` | `2004.2.3` / `2004.2.5` / `2004.1.2`（另需 `architectury_version=11.1.17`） |
| `jei_version` | `19.70.0.468` | `17.3.1.5` |
| `litematica_version` / `malilib_version` | `0.19.61` / `0.21.10` | `RfB4COWa`（Modrinth 版本号）/ `0.18.1`，只 Fabric |

另有 `build.yml` 与 `.github/workflows` 的触发分支、两份 `numen-api` README 的版本号与 maven 坐标、
`e2e` 的 MCProtocolLib（协议号按版本分线）随分支名。`version` 不动。
联动插件只带 curios、ftbquests、jei、litematica（Fabric）；tlm、ysm、kubejs、kaleidoscope 没有 1.20.4 构建，整目录不带，`bench/game` 也不带（它依赖 NeoForge 的无头服务器）。

### 构建机制 ❗
- **Gradle wrapper 9.2 → 8.7**：loom 与 ForgeGradle 6 要在 Java 17 上跑。
- `common` 类模块：NeoForge moddev（NeoForm）→ **Sponge VanillaGradle**（`org.spongepowered.gradle.vanilla`）；`buildSrc/numen-common.gradle` 加 Sponge 仓库。
  Mixin 编译期按官方名写，平台层的 mixin AP 在 Forge 侧显式挂（`mixin 0.8.5`），**Forge 49 没有 MixinExtras**：只用普通 Mixin（成对的 HEAD/RETURN `@Inject`、带注入方法参数的 `@Redirect`），不用 `@WrapOperation`/`@Local`。
- Fabric：`fabric-loom-remap` → `fabric-loom` + `officialMojangMappings()`。
- Forge：**ForgeGradle 6** + `org.spongepowered.mixin`；`buildSrc` 的 `numen-loader`/`numen-e2e-forge`/`numen-plugin-gametest-forge` 取代 neoforge 那几份。
  - 生成资源目录 `src/generated/resources` 由 `numen-api-loader.gradle`/`numen-loader.gradle` 统一加，Forge 的 build.gradle 不再重复登记（否则 processResources 报重名）。
  - Forge 的开发运行靠每个模组一份 dev jar（`devJar`/`gametestDevJar`）拼类路径；commonmark、gfm-strikethrough、sqlite-jdbc 走 `minecraftLibrary`（GameTest 运行脚本里也要挂 sqlite）。
  - mixin refmap 与增量编译不相容：Forge 模块 `compileJava` 关增量，jar 加绞索（有 `*.mixins.json` 而没有 refmap 就判死）。
  - **每条碰 Forge 模块的 gradle 命令要加 `-Dnet.minecraftforge.gradle.check.certs=false`**（否则校验 libraries.minecraft.net 证书失败）。
- 发行物：`releaseJars` 的 Forge 产物是 jarJar 的 `numen-forge-1.20.4-<version>-all.jar`；内嵌只有 commonmark、gfm-strikethrough、sqlite-jdbc 与 `numen_minecraft`，`jarJar` 要 `transitive = false`（否则把整个 Forge/MC 依赖图打进去）。
- e2e 的 `e2e` 源码集要把 `main` 的编译与运行类路径并进来（它用到 Minecraft 的类）。

### Forge 平台层（numen-api/forge）
`ForgePlatformHelper`（`ModList`/`FMLPaths`/`FMLEnvironment`）、`ForgeNumenConfig`（`ForgeConfigSpec`）、`ForgeBlockCapabilityReader`（`ForgeCapabilities`，null + 6 面）、
`ForgeBlockMeshing`、`ForgeEntityPairing`、`ForgeNetworkChannel`、客户端 `NumenForgeClient`、`ForgeVoicePreviewSound`、datagen；入口、`META-INF/mods.toml`、`META-INF/services`。
- **网络：一条载荷一条 Forge 频道，全部可选。** 每个载荷 id 是一条 `EventNetworkChannel`（`ChannelBuilder.named(id).networkProtocolVersion(1).optional().eventNetworkChannel()`），
  线上和另两个加载器一样：频道名是载荷 id，内容是 `payload.write` 的字节；非 Forge 的原版协议客户端（e2e 的机器人）用 `minecraft:register` 登记同名频道就能收发。
  频道在模组构造时建好（Forge 在配置阶段按那时存在的频道报给对端）。`optional()` 让装着我们的客户端照样进没装的服务器，也让没装我们的客户端过得了 Forge 自己的握手，
  与 1.21.1 的语义一致（对端没有这条频道就放行，有就要同版）。
- **客户端必装：Forge 自己的频道声明，不排步骤、不挂 mixin。** 凭据 `numen:installed` 是一条只在 `requireOnClient` 里建的频道，保持 `ChannelBuilder` 的默认（只认本版本、对端必须有），再 `.optionalClient()`；别的载荷频道都是 `.optional()`。源码证据（forge-1.20.2-48.0.49）：
  - 服务端收到客户端的频道表（`ForgePacketHandler.handleChannelVersions`，配置阶段 `forge:handshake` 的消息 2）用 `NetworkRegistry.validateChannels(表, fromClient = ctx.isServerSide())`，`fromClient` 时拿的是每条频道的 `clientAcceptedVersions`：默认 `exact(版本)`（只收 `PRESENT` 且版本一致），缺这条频道就把它列进 `MismatchData`（消息 6）发给对端，随后 `Connection.disconnect("Connection closed - mismatched mod channel list")`；
  - 客户端验服务端的频道表用的是 `serverAcceptedVersions`；`ChannelBuilder.optionalClient()` 设的正是它（`ACCEPT_VANILLA` 或 `ACCEPT_MISSING` 或默认），所以装着我们的客户端进没装我们的服务器、进原版服务器（`canConnectToVanillaServer` 也看它）照样放行。`ChannelBuilder` 里这两个方法的文档对"客户端/服务端"的说法与注册表的用法是反的，以注册表为准，e2e 实测；
  - 没有 Forge 标记的原版客户端：`ServerLifecycleHooks.handleServerLogin` 里 `acceptsVanillaClientConnections()` 看每条频道的 `clientAcceptedVersions` 接不接 `VANILLA`，凭据频道不接，登录时就被拒；
  - 拒绝时说话的是 Forge 的握手，我们的 `refusal`（`numen.disconnect.client_required`）在 Forge 上用不上；协议版本不对仍由 common 的 Hello 判。
  - GameTest：拒绝的逻辑是 Forge 的，没有单独的用例；e2e 的 `JoinTest` 让机器人扮模组客户端、不报凭据频道，断言服务端点名的频道恰是 `numen:installed`、被拒的不在 `list` 里；机器人怎么扮见下一条。
- **e2e 的机器人扮 Forge 48 的模组客户端**（`ForgeConfigurationHandshake`）：握手包主机名后缀 `\0FORGE`（`NetworkContext.processIntention`，不带版本号即 `NET_VERSION = 0`）；服务端在配置阶段排上 `RegisterChannelsTask`（发 `minecraft:register`）、`ModVersionsTask`、`ChannelVersionsTask`、`SyncRegistriesTask`、`SyncConfigTask`，
  消息都在配置阶段频道 `forge:handshake` 上，载荷是 `[消息号 varint][消息体]`，消息号是 `NetworkInitialization.PLAY` 登记消息的顺序（0 确认、1 模组表、2 频道表、3 注册表清单、4 注册表数据、5 配置文件、6 频道对不上）。机器人对 1 回空模组表、对 2 回频道表
  （非 `numen:` 的照抄服务端的，`numen:` 的只列它登记了的）、对 3 与 4 回消息 0（带原来的令牌）、对 5 不回。服务端不剥掉 Forge 连接的指令树里的 Forge 参数类型，MCProtocolLib 读它会数组越界，机器人只略过出自 `CommandParser.from` 的这一种错。

### 网络层降级 ❗（最大的一块）
1.20.4 没有 `StreamCodec`/`RegistryFriendlyByteBuf`/`CustomPacketPayload.Type`/`ByteBufCodecs`。所有载荷与通道换成这一代的形状：
```java
record Xxx(...) implements CustomPacketPayload {
    static final ResourceLocation ID = ...;
    public ResourceLocation id() { return ID; }
    public void write(FriendlyByteBuf buf) { ... }
    static Xxx read(FriendlyByteBuf buf) { ... }       // 当解码器
}
FragmentPayload.idOf(Wire) / decoderOf(Wire)           // 取代 TYPE/STREAM_CODEC
SeatPayload.TO_SERVER / TO_CLIENT 是 ResourceLocation；idOf / decoderOf
Fragments.packets(wire, payload) / Fragments.crossed(wire, decoder, payload)
ConsentRequestPayload / ConsentReplyPayload 暴露 requestId()
```
`ItemStack` 用 `writeItem/readItem`；`Scene` 的场景快照自己写在 `FriendlyByteBuf` 上（生物群系与维度类型用 `registryOrThrow(...).asHolderIdMap()` 的 `writeId/readById`，NBT 用 `writeNbt/readNbt`，维度键用 `writeResourceKey`）。

### 物品没有数据组件，是 NBT ❗
```java
DataComponents.X / stack.get(...)           → stack.getTag() / getTagElement("BlockEntityTag") / getOrCreateTag()
ItemStack.isSameItemSameComponents          → isSameItemSameTags
Stacks.code：SHA-256 哈希 item id + String.valueOf(stack.getTag())（registries 参数留着，不用，调用面与 1.21.1 一致）
物品描述（VanillaDescribers）：display/lore、Enchantments、StoredEnchantments、容器 BlockEntityTag.Items 与 tag.Items、
  药水 PotionUtils.TAG_POTION / TAG_CUSTOM_POTION_EFFECTS（值是 "custom_potion_effects"，不是 "CustomPotionEffects"）、旗帜 Patterns、头颅 SkullOwner、蜂箱 Bees
炉子的内容：saveWithoutMetadata()
旗帜花纹：BannerBlockEntity.getPatternCount(stack)；GameTest 夹具里是 Patterns 短哈希 + 染料序数
```
### MC API 降级
```
ResourceLocation 工厂（fromNamespaceAndPath/parse/withDefaultNamespace）→ new ResourceLocation(ns, path)
附魔不是数据驱动：Enchantments.* 是 Enchantment 本体；等级用 EnchantmentHelper 查
药水/信标：MobEffect 本体（不是 Holder<MobEffect>），BeaconApi/ClientPackets.setBeacon(Optional<MobEffect>, Optional<MobEffect>)
her().registryAccess() → her().level().registryAccess()；HolderLookup.Provider → RegistryAccess（RecipeBook.collect 等）
chunk.status.ChunkStatus → chunk.ChunkStatus；MapId → String id，getFreeMapId 返回 int
GameEvent：gameEvent(GameEvent, …)；Level 没有 potionBrewing；NeoForge 的四个日夜方法不存在
tickRateManager().tickrate()（Navigation）；WalkNodeEvaluator.isBurningBlock（VanillaTouch）
CommonListenerCookie.createInitial(profile)（没有"转服而来"的布尔）；ServerCommonPacketListenerImpl 存在，disconnect 只有 Component 一种
PlayerList.load 返回可空 CompoundTag；SavedData save/load 不带 HolderLookup.Provider
chat.chatType().resolve(registryAccess)（FakeClient）；RosterLegacy 的 DataResult.error(Supplier)、getOrThrow(false, 回调)
MerchantOffer 是这一代的构造；TradeApi 用 ItemStack.isSameItemSameTags；AnvilApi 用 her.getAbilities().instabuild
BlockWriter 去掉 applyComponentsFromItemStack；寻路 Steering 的水下移动效率走 BodyCompat.waterMovementEfficiency（min(depthStrider,3)/3.0）
getAttribute()/getBase()/getModifiers()（SceneEntities）；Mth.clamp 取代 Math.clamp
```
渲染（客户端）：区块层与场景出图用旧顶点链，`vc.vertex(pose.pose(),…).color(c).normal(pose,…).endVertex()`；
`ClientScenePainter`/`SceneLabels` 用 `RenderSystem.getModelViewStack()` 的 `PoseStack`（pushPose/setIdentity/mulPoseMatrix/translate/popPose），
光照用 `Lighting.setupLevel/setupNetherLevel(modelView.last().pose())`。

### Java 17 ❗
- 模式匹配 `switch`（类型模式）→ `if/else instanceof` 链，覆盖 agent、ai、lua、script 与 numen-api 各处；`sealed` 仍可用。
- `Math.clamp` → `Math.max/min` 或 `Mth.clamp`；`List.getFirst()/getLast()` → `get(0)`/`get(size-1)`（`Pair.getFirst()` 是 Mojang 的 `Pair`，不动）。
- **没有虚拟线程**：`Executors.newVirtualThreadPerTaskExecutor()` → 守护的平台线程 / `NumenIo.executor()` / 缓存线程池（`LoopHost`、`ServerSeats`、`ClientSeats`、Lua 的脚本线程、测试与夹具里的执行器）。
- 回答者(`describe`)里:`MobEffectInstance.getEffect()` 直接给 `MobEffect`(不是 `Holder`),id 走 `BuiltInRegistries.MOB_EFFECT.getKey`;属性遍历 `for (Attribute a : BuiltInRegistries.ATTRIBUTE)`、id 走 `getKey`;`canInteractWithBlock` 没有,写 `BodyCompat.canReachBlock`;物品数据是 NBT(`BlockEntityTag`、`display`、`SkullOwner`、`PotionUtils`、`EnchantedBookItem`),没有数据组件。
- 上行分片的频道 id 是 `ResourceLocation`(`FragmentPayload.TO_SERVER_ID`、`message()` 是消息号);`CustomPacketPayload` 取 `id()`(没有 `type()`、`TYPE`)。
  语义不变：主线程不等脚本、一次一个任务、阻塞的宿主函数就在脚本自己的线程上等。
- `lua/build.gradle`、`ui/build.gradle` 等纯 JVM 模块 `options.release = 17`。

### 联动插件
- `curios`（`curios_version=7.4.3+1.20.4`）、`ftbquests`（2004.x，maven.ftb.dev）、`jei`（17.3.1.5，没有 `IIngredientSupplier` 之类 18+ 才有的接口；用 VanillaGradle 编译，`evaluationDependsOn(':numen-api:common')` 读 `apiJar`）、`litematica`（只 Fabric）。
- `plugins/minecraft/forge` 的 `Builtin` 只开 curios、ftbquests、jei；Fabric 开 litematica 与 jei。

### 测试与 GameTest
- `SkyAccess`：标这个注解的 GameTest 不放屏障顶（`GameTestSuites.function(...)` 登记到 `SKY` 集，`StructureFenceMixin` 读），飞行/滑翔类用例需要。
- 结构模板 `.snbt` 的 `DataVersion` 取 1.20.4 的（3700 一档）。
- 夹具里的 MC 形态一律按本代：NBT 物品、旗帜短哈希、`Enchantments.FISHING_SPEED`、`Mth`。
- e2e：`HeadlessOwner`、`HandshakeTest` 用 `FriendlyByteBuf`/`ID`/`decoderOf`；MCProtocolLib 取 1.20.4 那条线。

### 产物
`releaseJars` 之后外层 jar 只有 `com/dwinovo/**` 的类，内嵌库只有原样的第三方库与 `numen_minecraft`，无重定位、无 `ProcessBuilder`；语言文件与 1.21.1 键集一致。

## 1.21.1 → 1.20.2（向下，本分支的那一档）

**分水岭：NeoForge → Forge、Java 21 → 17。** 本分支以 1.21.1 为基线，只留 MC 1.20.2 / Forge 48 / Java 17 逼出来的差异。
`neoforge` 子项目对应这里的 `forge`（`numen-api/forge`、`plugins/minecraft/forge`），Fabric 照旧。与 1.20.4 一档相比,载荷、配置阶段、物品 NBT、Java 17 的写法相同,下面只写这一代自己的东西。

构建旋钮 📦：

| 键 | 1.21.1 | 1.20.2 |
|---|---|---|
| `java_version` | `21` | `17` |
| `minecraft_version` / `_range` | `1.21.1` / `[1.21.1, 1.21.2)` | `1.20.2` / `[1.20.2, 1.21)` |
| `fabric_version` / `fabric_loader_version` | `0.116.7+1.21.1` / `0.18.1` | `0.91.0+1.20.2` / `0.15.0` |
| `neo_form_version`、`neoforge_*` | 有 | 删；换成 `forge_version=48.0.49`、`forge_version_range`、`forge_loader_version_range` 均 `[48,)` |
| `curios_version` | `9.5.1+1.21.1` | `6.1.0+1.20.2` |
| `jei_version` | `19.70.0.468` | `16.0.0.2` |
| `polymorph_version` | `3WDycUwh`（1.0.6） | `OQP0nLJU`（0.50.0） |
| `litematica_version` / `malilib_version` | `0.19.61` / `0.21.10` | `JkhAnNEE`（Modrinth 版本号）/ `0.17.0`，只 Fabric |

另有 `.github/workflows` 的触发分支、两份 `numen-api` README 的版本号与 maven 坐标随分支名；e2e 的 MCProtocolLib 取 `1.20.2-1`。`version` 不动。
联动插件只带 curios、jei、litematica（Fabric）、polymorph；tlm、ysm、kubejs、kaleidoscope、ftbquests 没有 1.20.2 构建，整目录不带，`bench/game` 也不带（它依赖 NeoForge 的无头服务器），所以没有联动跑批。

### 构建机制 ❗
- **Gradle wrapper 8.7**（loom 与 ForgeGradle 6 要在 Java 17 上跑）；`common` 类模块用 Sponge VanillaGradle，Fabric 用 `fabric-loom` + `officialMojangMappings()`，Forge 用 ForgeGradle 6 + `org.spongepowered.mixin`（`buildSrc` 的 `numen-loader`/`numen-e2e-forge`）。
- **Forge 48 不带 MixinExtras**：引擎经 `jarJar` 内嵌 `mixinextras-forge`，用到它的模块声明 `mixinextras-common`；`PlayerListRespawnMixin` 用 `@Redirect`（独占，javadoc 写明）。
- **Forge 的开发运行仍认 `MOD_CLASSES`**：每个模组是一个源码集，在 `plugins/minecraft/forge` 的 `run.mods { }` 里登记（`${mod_id}`、`numen`、GameTest 的 `numen_gametest`），不做 dev jar；
  同仓的源码集没有 MANIFEST，运行参数 `--mixin.config numen.mixins.json` 并关 refmap（`mixin.env.disableRefMap`）；commonmark、gfm-strikethrough、sqlite-jdbc 走 `minecraftLibrary`。
  发行物的 mixin 配置由 `mods.toml` 的 mixins 项接手。
- mixin refmap 与增量编译不相容：Forge 模块 `compileJava` 关增量，jar 加绞索（有 `*.mixins.json` 而没有 refmap 就判死）。
- **每条碰 Forge 模块的 gradle 命令要加 `-Dnet.minecraftforge.gradle.check.certs=false`**（否则校验 libraries.minecraft.net 证书失败）。
- 发行物：`releaseJars` 的 Forge 产物是 jarJar 的 `numen-forge-1.20.2-<version>-all.jar`；内嵌只有 commonmark、gfm-strikethrough、sqlite-jdbc 与 `numen_minecraft`，`jarJar` 要 `transitive = false`。
- e2e：`e2e` 源码集并进 `main` 的编译与运行类路径；原版钉死的库取本版的（netty 4.1.97.Final、gson 2.10.1、slf4j-api 2.0.7），MCProtocolLib 要的更新，同一条类路径上只能用原版这一份。

### Forge 平台层（numen-api/forge）
- **网络：一条载荷一条 Forge 频道，全部可选。** 每个载荷 id 是一条 `EventNetworkChannel`（`ChannelBuilder.named(id).networkProtocolVersion(1).optional().eventNetworkChannel()`），
  线上与另两个加载器一样：频道名是载荷 id，内容是 `payload.write` 的字节；原版协议客户端（e2e 的机器人）用 `minecraft:register` 登记同名频道就能收发。频道在模组构造时建好。
- **客户端必装：配置阶段问。** Forge 48 的 jar 里有这些（核过）：`NetworkContext.getRemoteChannels()` 是对端的频道表（由对端的 `minecraft:register` 填，不分 Forge 客户端还是原版协议）、
  `ConfigurationTaskContext`（`finish` 放行）、`ServerConfigurationPacketListenerImpl` 的私有 `addOptionalTasks` 与任务队列。
  - 凭据 = 一条普通频道（两端都建）；任务排在 `addOptionalTasks` 末尾（`ConfigurationProofMixin`，TAIL 追加），那一步（`ClientProofTask`）发 `ClientboundPingPacket`，
    等 `ServerboundPongPacket`（`ConfigurationPongMixin` 挂 `handlePong` HEAD）：对端按序处理，pong 回来时它此前的 register 都已到，才看频道表；mixin 里先 `PacketUtils.ensureRunningOnSameThread`。
  - 缺凭据就 `listener.disconnect(refusal)`（语言键 `numen.disconnect.client_required`），齐了就 `finish`。没有必装要求时不排这一步。
  - GameTest `ForgeHandshakeTests` 驱动这一步；e2e 的 `JoinTest`/`HandshakeTest` 与 1.21.1 同一份。
- 其余平台类同 1.20.4 一档：`ForgePlatformHelper`、`ForgeNumenConfig`、`ForgeBlockCapabilityReader`、`ForgeBlockMeshing`、`ForgeEntityPairing`、`NumenForgeClient`、`ForgeVoicePreviewSound`、datagen、`META-INF/mods.toml`。

### 网络层、物品、Java 17
同 1.20.4 一档：载荷是 `ID + id() + write(FriendlyByteBuf) + 静态 read`（`FragmentPayload.idOf/decoderOf`、`SeatPayload`），物品是 NBT（`Stacks.code` 哈希 id + `getTag()`），
模式匹配 `switch`、`Math.clamp`、`getFirst()`、虚拟线程在 Java 17 上换成等价写法（`Mth.clamp`、`get(0)`、`NumenIo.executor()`/守护平台线程）。

### 这一代自己的 MC API 差异
```
合成器（Crafter 方块、CrafterMenu、ServerboundContainerSlotStateChangedPacket）这一代没有：没有 minecraft.crafter 函数，也没有它的用例
Level.tickRateManager() 没有：Navigation/Navigator 的日志不写 tps；SceneLevel 不覆写 tickRateManager
NbtIo.readCompressed(Path, NbtAccounter) → readCompressed(File)；writeCompressed(tag, Path) → writeCompressed(tag, File)（CompanionFactory、存档读写）
ServerCommonPacketListenerImpl 存在；CommandContext 的回执是 ResultConsumer（Echo.onCommandComplete）
没有 Commands.validateParseResults 与 ContextChain：CommandApi.validate 照原版 CommandDispatcher.execute 的查法自己查（没读完的输入、解析抛的错、没有可执行的指令）
Blocks.SHORT_GRASS → Blocks.GRASS；FlowerPotBlock.getPotted() → getContent()
SectionBufferBuilderPack.close() → discardAll()；ClipContext 只能从实体取碰撞上下文，不带实体时不能传 null（原版空指针，只有 Forge 的补丁把 null 换成 CollisionContext.empty()）：SceneLabels.sighted 照 BlockGetter.clip 用 traverseBlocks 自己走
authlib 5.0.47：MinecraftSessionService.getTextures(GameProfile, boolean)；MissingException() 不带参数；没有 MinecraftProfileTextures
Curios 6.1.0：CuriosApi.getSlots()、getItemStackSlots(stack, body)
```
渲染（客户端）：旧顶点链（`vc.vertex(pose.pose(),…).color(c).normal(pose,…).endVertex()`），`ClientScenePainter`/`SceneLabels` 用 `RenderSystem.getModelViewStack()` 的 `PoseStack`。

### GameTest
- 场地起点：原版 `GameTestServer.startTests` 把它写死在 `(0, -60, 0)`，我们经 `GameTestServerOriginMixin` 钉在 `GameTestOrigin.DEFAULT`（`-PgametestOrigin` 可换）。
- 区块刻的洗牌是进程级随机数的 `Collections.shuffle`，`ChunkTickShuffleMixin` 换成固定种子。
- 原版只钉场地起点周围固定几格区块、不围栏：`StructureChunksMixin` 把整块场地的区块钉住并生成完，围一圈屏障（四面墙加顶，标了 `SkyAccess` 的不加顶；`GameTestSuites.function` 登记到 `SKY`）。
- `GameTestHelper.getBounds()` 是私有的，用 `TestBounds`；结构模板 SNBT 的 `DataVersion` 是 3578。
- 夹具里的 MC 形态按本代：NBT 物品、旗帜短哈希、`Enchantments.FISHING_SPEED`、`Mth`；皮肤会话桩按 authlib 5.0.47。

### 产物
`releaseJars` 之后外层 jar 只有 `com/dwinovo/**` 的类，内嵌库只有原样的第三方库与 `numen_minecraft`，无重定位、无 `ProcessBuilder`；语言文件与 1.21.1 键集一致。

### 这一轮(0.1.8)新增的差异
- **合成提示**:`CraftingMenu.slotChangedCraftingGrid` 没有提示配方参数,`VanillaAccessImpl` 经 `mixin/CraftingHint` 递点名的配方,
  `CraftingMenuHintMixin`(`@WrapOperation`)在原版那一次查询上换成它;Forge 上带 MixinExtras mixin 的模块都要 `mixinextras-common` 的 compileOnly 与 annotationProcessor。
- **合成与配方数据**:`ItemStackLinkedSet.createTypeAndTagSet()`;数据包的配方目录是复数 `recipes/`,结果写 `"item"`;带 NBT 的料同一份 JSON 里写
  `forge:partial_nbt`(Forge)与 `fabric:nbt`(Fabric)。
- **安卓数据库驱动(#238)**:同 1.20.4 一节;Forge 侧 `jarJar(project(':db:sqlite-jdbc'))`,开发运行走 `minecraftLibrary project(...)`。
- **联动最低版本**:Curios 6.1.0、Polymorph 0.50.0、JEI 16.0.0.2、Litematica 0.16.1;Forge 开 curios、polymorph、jei,Fabric 开 polymorph、litematica、jei。

## 1.20.2 → 1.20.1 ✓（最老支持版；Forge/Java17;双 loader 编译 + 出包通过）

构建旋钮:MC `1.20.1` / range `[1.20.1, 1.21)` / Fabric `0.92.1+1.20.1` / loader `0.15.11` / Forge `47.2.30`。
1.20.1 **早于 1.20.2 的 configuration phase 和 sprite GuiGraphics**,所以多处 API 回退(基本全在 api,core 少量)。

### api ❗
```java
// GuiCompat shim（新文件）：1.20.1 的 GuiGraphics 没有 blitSprite(ResourceLocation,…)（sprite blit 是 1.20.2+）。
//   自己按 PNG 头读尺寸 + mcmeta nine_slice 拼 blit。所有 g.blitSprite(sprite,…) → GuiCompat.blitSprite(g, sprite,…)（24 处/6 屏）。
//   附带 1.20.1 屏幕回退：skin 用 ResourceLocation、mouseScrolled 3 参、renderEntityInInventory 锚点式。
// config-phase 回退：
new NumenPlayer(server, level, profile, ClientInformation.createDefault()) → new NumenPlayer(server, level, profile)
placeNewPlayer(conn, player, CommonListenerCookie.createInitial(profile)) → placeNewPlayer(conn, player)   // 2 参
CompanionRegistry: 去 SavedData.Factory → getDataStorage().computeIfAbsent(::load, ::new, "numen_companions")
FakeConnection: 换 1.20.1 版本体（send(Packet, PacketSendListener) 两参,无 runOnceConnected/flushChannel）
// mixin 换目标：ServerCommonPacketListenerImpl（config-phase 类，1.20.1 没有）→ ServerGamePacketListenerImpl；改 mixins.json
// Forge 网络：Forge 47.x classic —— NetworkRegistry.newSimpleChannel（不是 ChannelBuilder）+ registerMessage + NetworkEvent.Context
```

### ❗ 最大的坑:`CustomPacketPayload` 1.20.1 不存在
`net.minecraft.network.protocol.common.custom.CustomPacketPayload` 是 1.20.2 configuration-phase 引入的,1.20.1 没有。
api 引入 mod-local 接口 `com.dwinovo.numen.network.NumenPayload`(`ResourceLocation id()` + `write(FriendlyByteBuf)`),
把 api 的 13 个 payload + `INetworkChannel` + 两端通道 + **core 的 3 个 net payload**(ExecuteTool/TaskResult/CancelTasks)
的 `implements CustomPacketPayload` 全换成 `implements NumenPayload`(`id()/write()/static read()` 不变)。

### core ❗
```java
// 除上面的 payload → NumenPayload 外：
// RecipeHolder 1.20.1 不存在,getRecipes() 直接返回 Recipe<?>（QueryExtraTools）：
for (RecipeHolder<?> h : mgr.getRecipes()) { Recipe<?> r = h.value(); … }
   → for (Recipe<?> r : mgr.getRecipes()) { … }   // 去掉 import RecipeHolder
```

### 1.20.1 落地实录(2026-08 并仓迁移新踩的坑,1.20.2/1.20.4 分支照抄)❗
```groovy
// ① 同仓 api 的 mixin 在 Forge 开发运行里不会自动注册：api 以源码集进运行,
//    没有 mod jar 的 MixinConfigs MANIFEST 项 → BoatAccessor 等运行期根本没打进去
//    （表现为 Boat cannot be cast to BoatAccessor,载具/穿门两条 GameTest 挂）。
//    core/forge 每个 run 显式挂（发行物不受影响,api jar MANIFEST 已带 MixinConfigs,jarJar 进 core）：
minecraft.runs.configureEach {
    args '--mixin.config', 'numen_api.mixins.json'
    args '--mixin.config', 'numen_api.forge.mixins.json'
}
```
```groovy
// ①c mixin AP 与增量编译不相容：增量轮次不重跑 AP，refmap 丢失且 jar 静默不带；开发期全程 disableRefMap 照不出，生产 SRG 直接拒启。修法：api/forge、core/forge 两处 compileJava options.incremental=false + jar doLast 绞索（有 mixins.json 必有 refmap，缺了判死）。
// ①b FG6 双输出共目录的任务竞态：api/forge 把 classes+resources 重定向进同一个
//    build/sourcesSets/main，跨项目 classpath 的 builtBy 只挂 compileJava →
//    :core:forge:compileJava 与 :api:forge:processResources 写/读同目录无依赖边，
//    Gradle 8 验证器看调度顺序间歇性报 implicit_dependency 把构建直接判死。
//    产出侧一行治好所有消费方（api/forge/build.gradle 重定向块之后）：
tasks.named('compileJava') { dependsOn tasks.named('processResources') }
```
```java
// ② GameTest 夹具的三个 1.20.1 数据形态（1.21 形态写进去就是静默空数据）：
//    旗帜花纹：Patterns 短哈希 + 染料序数（不是 patterns + 注册名/颜色名）
layer.putString("Pattern", "ts"); layer.putInt("Color", 14);   // stripe_top / 红
//    物品 NBT 的数量是 byte "Count"（int "count" 读出来是空叠）：
stack.putByte("Count", (byte) 1);
//    潜影盒内容在 tag.BlockEntityTag.Items（不是 components.minecraft:container）,
//    自定义名在 tag.display.Name。
// ③ 1.20.1 空花纹也会写出 Patterns:[] —— 断言"花纹存活"必须查列表非空,光查键名会假绿：
!saved.getList("Patterns", Tag.TAG_COMPOUND).isEmpty()
```

---

## 对齐 1.21.1 之后的 Java 17 一代(1.20.1 先做,1.20.4 / 1.20.2 同一套写法)

0.1.5 这一轮对齐到 1.21.1 的 19c8710b0:整树换成 1.21.1(模块按模组 id 分:`numen-api/`、`numen/`、`numen/pathing`、纯 JVM 模块、
`plugins/`),再把这一代的平台差异逐处回放。每处 API 差异只在一个地方适配。1.20.1 上要改的东西,按类别:

### 构建
- 加载器是 Forge 47(ForgeGradle 6,`numen-api/forge`、`numen/forge`)与 Fabric(Loom 1.6,官方映射);common 与只写原版的联动(ysm、jei)用
  VanillaGradle。Forge 的成品是 SRG 名:`compileJava` 关增量(mixin 注解处理器在增量轮次不重跑,refmap 会静默丢掉),jar 里查 refmap。
- Numen API 在 Forge 上随 Numen 的 `jarJar` 发;它与内嵌库(commonmark、mcp 的第三方库)都挂在 `numen/forge` 的 jarJar 上(ForgeGradle 的 jarJar
  只认坐标,嵌不进别的项目的 -all)。
- 联动的 GameTest 跑批共用 `buildSrc/numen-plugin-gametest-forge.gradle`:运行类路径同本体一样带上 mcp 的重定位 jar;
  `forge.enabledGameTestNamespaces` 设成套件名(我们用例的模板命名空间),目标模组自带的 GameTest(车万女仆有一条)不跑。
- 端到端起服层是 `numen-e2e-forge.gradle`(ForgeGradle 的 `e2e` 运行配置)。ForgeGradle 6 在自己的 afterEvaluate 里把 userdev 的
  server 配置挂成 `server` 的父配置并当场按名字顺序只并一层,`e2e` 挂 `server` 当父配置拿不到主类(还会带上 GameTest 的东西),
  所以在那之后把 userdev 那份直接并进 `e2e`;运行任务的参数、类路径在任务动作里才拼,起服任务用 `RunConfigGenerator` 的同几个方法拼出同一条命令放到后台。
- 这一代没有的:`:bench:game`(只在 NeoForge 分支)、KubeJS 联动(KubeJS 6 没有 1.21 那套插件接口)、Paper 端(Paper 1.20.x 没有
  插件引导阶段装标签的接口)。
- mcp 的重定位 jar 用 Shadow 8.3.9(Shadow 9 要 Gradle 9,ForgeGradle 6 与 Loom 1.6 只到 Gradle 8),任务写法与 1.21.1 相同;8.3 这一线
  合成的清单不加 `Multi-Release`,不需要 `addMultiReleaseAttribute`。Forge 47 读声明了 Multi-Release 却没有多版本目录的 jar 直接起不来
  (snakeyaml-engine 就是这样),所以它也打进重定位 jar。
- Gson、slf4j 对着这一代游戏自带的版本编译与单测(1.20.1:Gson 2.10、slf4j 2.0.1)。
- 开发运行(游戏、数据生成、GameTest)也用 Java 17:Loom 的运行任务不跟着工具链走,`numen-common`/`numen-api-common` 给所有
  `JavaExec` 指定这一代的工具链。
- 根项目一处写齐 ForgeGradle、MixinGradle、VanillaGradle 的版本:子项目继承父项目的构建脚本类路径(`:plugins:ysm` 用 VanillaGradle、
  它的子项目 `:plugins:ysm:gametest` 用 ForgeGradle),各写各的话 srgutils 有两份,子项目里 ForgeGradle 初始化就崩。
- Forge 47 的事件总线变换器给每个新加载的类按线程上下文加载器查父类。外接大脑端点的内嵌 Tomcat 默认另建一个上级是系统加载器的
  应用类加载器、处理请求时换成线程上下文加载器,在模组加载器下它找不到类,专用服一起端点就刷几十行 EVENTBUS 错误;端点停了
  Reactor 的工作线程还带着作废的它。`McpEndpoint` 给上下文的加载器就是加载端点的那个(各版本同一写法)。

### 语言 / 线程(Java 17)
```java
switch (x) { case A a -> … }          →  if (x instanceof A a) { … } else if …   // 模式 switch、record 解构
x instanceof T t   // x 的静态类型就是 T  →  先判空再用            // Java 17 不许
Math.clamp(v, lo, hi)                  →  Mth.clamp(v, lo, hi)
list.getFirst()                        →  list.get(0)
Thread.ofVirtual().name(n).start(r)    →  守护平台线程(缓存线程池)
```
没有虚拟线程时语义不变:服务端主线程永远不等 Lua;一段程序的执行体占一条守护线程(`ServerPrograms`),阻塞的宿主函数就在脚本自己的线程上等。

### 网络(没有 `CustomPacketPayload` 与配置阶段)
- 载荷实现 `NumenPayload`(`id()` + `write(FriendlyByteBuf)`,静态 `read`);`INetworkChannel` 按 `ResourceLocation` 登记解码器。
- Forge 47 只有一条 `SimpleChannel`(`numen_api:main`),所有载荷装进 `Envelope(id, bytes)` 多路复用,包头开销记在 `Wire.FRAMING = 64`;
  `canSend` 问 `isRemotePresent`。Fabric 一种载荷一条频道,客户端进游戏后才发 `minecraft:register`,开场在频道登记那一刻发(Fabric 的 `NumenMod`:`S2CPlayChannelEvents.REGISTER` → `PlayerSessions.channelReady`)。
  登入那一刻 `canSend` 还是假;漏了这一处,客户端进服后收不到开场,同伴召出来了它也不知道。
- 客户端报语言(`ServerboundClientInformationPacket`)在进游戏之后,原版服务端不记它:平台服务 `IClientLanguage`,模组上由
  `ServerPlayerLanguageMixin` 在 `updateOptions` 记下。
- GameTest 里扮主人客户端的连接:Forge 用 `NetworkHooks.appendConnectionData` 挂上与服务端同一张频道表(`ForgeMockConnection`),
  Fabric 替他发 `minecraft:register`(`FabricMockConnection`);下行的包经各自通道的解码表读回。

### 身体与世界 API
- 没有属性的:方块/实体交互距离、潜行速度、重力 → `numen-api` 的 `BodyCompat`(数值与后来的属性默认值一致,算法照这一代原版);
  `EntityDimensions` 没有眼高 → `BodyStats` 带 `standingEye`。迈步高度:身体构造后 `BodyCompat.walkLikeAPlayer` 设回 0.6。
- 物品 NBT 而不是组件:成书的字(`WrittenBookItem.TAG_*`)、潜影盒里的东西(`BlockEntityTag.Items`)、旗帜花纹(`BannerBlockEntity.getPatternCount`)、
  附魔表(`EnchantmentHelper.deserializeEnchantments`)、自定义名(`hasCustomHoverName`)。放置时物品带给方块实体的只有 `BlockEntityTag`
  (`BlockItem.updateCustomBlockEntityTag`),自定义名由方块的 `setPlacedBy` 接。
- 配方:`Recipe<?>.getId()`,没有 `RecipeHolder`;食物 `Item.getFoodProperties()`,一口的饱和度 = 营养 × 系数 × 2。
- 信标:`BEACON_EFFECTS` 是 `MobEffect[][]`,效果是 `MobEffect` 不是 `Holder`。
- 盔甲架:`getScale()` 已含小号的 0.5,没有 `getAgeScale`。
- 跨维度:`changeDimension(ServerLevel)`(落点由目的维度定)与 `/tp` 走的 `teleportTo(ServerLevel, …)`,没有 `DimensionTransition`。
- 合成器(crafter)这一代没有:它的窗口与 `numen.gui.toggle` 不在。
- 聊天栏流式行:私有 `addMessage(内容, 签名, 刻, 标签, 只重排)` 不记日志地入栏(没有 `addMessageToDisplayQueue`)。

### mixin
- Forge 48 不带 MixinExtras(它的 userdev `config.json` 库表里没有),Fabric 的加载器(0.16.10 起)带。1.21.1 上用到它的地方这一代照写
  (`@WrapOperation`、`@WrapMethod`、`@ModifyExpressionValue`、`@Local`):Forge 上由 `numen-api/forge` 把 `mixinextras-forge` 0.5.3 经 `jarJar`
  内嵌进发行 jar(别的模组也内嵌了就由加载器挑高的一份;开发运行里是 `minecraftLibrary`),编译期 common 与联动按 `mixinextras-common` 0.5.3 编译;
  Fabric 的加载器定在 0.18.1。这一代的写法与 1.21.1 逐字相同。
- 同伴语音的取数:Forge 的补丁把 `SoundEngine.play` 的取数改成调 `SoundInstance.getStream` 钩子,由子类覆写(`ForgeEntityVoiceSound`);Fabric 与 1.21.1
  相同,fabric 模块的 `MixinSoundEngine` 用 `@WrapOperation` 包住 `SoundBufferLibrary.getStream` 那一处(不独占,fabric-sound-api 也在这里换取数)。
- 玩家连接唯一的下行出口是 `ServerGamePacketListenerImpl.send(Packet, PacketSendListener)`(`MixinServerGamePacketListener`)。

### 客户端画面(编译与无头测试都照不到,要开真客户端看)
- 准星:`Gui.renderCrosshair(GuiGraphics)` 只有一个参数(1.20.6 才多一个 `float`)。`MixinGuiCrosshair` 的注入签名多写一个参数,编译与 GameTest 都过,Fabric 客户端启动即崩。
- 看一眼的视图旋转照这一代 `GameRenderer.renderLevel` 的算法:先俯仰后偏航,偏航多转半圈(`new Matrix4f().rotationXYZ(xRot, yRot + π, 0)`)。拿 `Camera.rotation()` 的共轭当视图旋转是 1.21 的约定,在这一代出的图朝反方向。
- 不属于谁的视线(`SceneLabels.sighted`):`ClipContext` 只能从一只实体取碰撞上下文,给 `null` 原版空指针(Forge 的补丁把 `null` 换成空上下文,所以只在 Fabric 上抛)。照 `BlockGetter.clip` 的走法用 `BlockGetter.traverseBlocks` 自己一格格问,上下文给 `CollisionContext.empty()`。

### 数据与目录
- 这一代数据包的目录是复数:标签 `tags/blocks`、`tags/items`;Fabric 的 GameTest 结构模板放在 `data/<命名空间>/gametest/structures/`。
  写成 1.21 的单数,编译、打包都不报,开服读不到(natural 标签读不到,挖地形方块一律成了"来历不明")。

### GameTest
- 套件经原版 `@GameTestGenerator`(`GameTestSuites`)报到,Forge 经 `RegisterGameTestsEvent`、Fabric 经 `fabric-gametest` 入口登记;
  `TestFunction` 是这一代的类与构造。结构模板 SNBT 的 `DataVersion` 是 3465。
- 这一代原版只钉场地起点周围几格区块、不围栏:`StructureChunksMixin` 在 `GameTestInfo.spawnStructure` 之后钉住整块场地、就地生成周围两圈,
  并照高版本围上屏障;这一代 `@GameTest` 没有 `skyAccess`,要去顶的用例标 `@SkyAccess`。
- 原版写死的不同:场地起点写死 `(0, -60, 0)`(改的是交给 `runTestBatches` 的参数);区块刻洗牌用的是 `Collections.shuffle(List)`(进程级、
  种子不定的随机数);开批是 `GameTestBatchRunner.runBatch`;测试服的固定规则只关了刷怪与天气,`GameTestServerRulesMixin` 补上随机刻 0
  与关火刻(1.21.1 原版自带)。
- Forge 47 的服务端入口在 GameTest 模式下拿 `server.properties` 建好的世界直接 `new GameTestServer(...)`,不经 `GameTestServer.create`:
  测试世界成了普通地形,夹具挂在 `create` 上的清空世界目录、数据包维度、种子都不生效。numen-api/forge 的开发期小模组里
  `ForgeGameTestWorldMixin`(只在 Forge 跑批的运行配置里挂)把那一处换回 `create`。
- 这一代原版给新玩家挑出生点(`ServerPlayer.fudgeSpawnLocation`)用当场新建、种子不定的随机数,扮主人的玩家每次开服落脚不同,
  身边走刻的区块跟着变、世界随机数就错开:测试夹具 `ServerPlayerSpawnMixin` 按玩家在这一批里的编号定种子。
- 这一代原版的 `GameTestInfo` 每次按坐标去世界里取场地的结构方块(它就在场地原点那一格),用例在原点铺地面后范围成了 null,
  收场时清场空指针、服务器崩;`GameTestStructureBlockMixin` 照 1.21.1 用 `spawnStructure` 记下的那个。
- Forge 的 `StructureUtils` 补丁按模板名的路径(不带命名空间)在模板目录里找 SNBT;原版与 Fabric 开发期找不到时拿整个名字(带冒号)
  拼路径,Windows 上直接抛 `InvalidPathException`,所以 Fabric 的模板一定要放进数据包。
- 因这一代的差异改过的用例场景:`an_advancement_reward_arrives_as_an_event` 用 bullseye(这一代没有 blowback,奖励 50 点经验);
  `a_dimension_change_is_acknowledged` 去末地(去下界会落在传送门里,站在门里冷却每刻重置);
  `a_body_alone_in_a_dimension_keeps_ticking_and_moving` 用 `teleportTo` 去下界的指定落点;成书、潜影盒、旗帜、信标、村民交易的场景数据换成 NBT 写法;
  `a_rotated_shape_is_built_as_vanilla_rotates_it` 的六向朝向格用发射器(这一代没有合成器,唯一带 `orientation` 的拼图方块不可建造)。

### 联动
- tlm、curios、kaleidoscope、ftbquests:只在 Forge 上接(同前)。jei:Forge 与 Fabric 都接(JEI 15)。litematica:Fabric 上对着
  Litematica 0.15.4(只发在 Modrinth)编译,Forge 上的目标模组是 Forgematica(模组 id `forgematica`,包与类同 Litematica),
  目标模组 id 由宿主交给联动。
- ftbquests(FTB Quests 2001):书没有 `getTeamData(玩家)`,队伍进度经 `TeamProgress` 问 FTB Teams;Forge 的专用服务器把 FTB 标了
  `OnlyIn` 的取名方法删掉,服务端那本书的名字由 `QuestNames` 照 FTB 的规则自己算(物品任务项、物品奖励、类型显示名)。
- tlm:这一代车万女仆没有按坐标播语音的口,不做模型语音(没有 `MaidVoice`);外观同步走自己的 `SimpleChannel`(`Outfit`/`OutfitClient`)。
  它的祭坛配方类型叫 `altar_crafting`,由 `RecipeType.simple` 造出、没进注册表:配方书的类别取注册表名,没登记的取类型自己报的名字(`RecipeBook.categoryOf`)。
- 端到端的协议客户端是 MCProtocolLib 1.20-2(1.20.1 的协议;它依赖的认证库与 NBT 库在 JitPack)。

### 1.20.4(Forge 49 / Fabric 0.15.3):在 1.20.1 一代写法之上,这一代自己的差异
以对齐好的 1.20.1 为底,只改这一代与 1.20.1 不同的地方;1.20.1 那些差异里 1.20.2/1.20.3 起已经消失的,照回 1.21.1 的写法。
- **构建(Forge 49 的开发运行)**:FML 只把"自带 `META-INF/mods.toml` 的类路径根"当模组,`MOD_CLASSES` 合并多个源码集的做法没有了;
  一个模组的类不在同一个根里,就由应用类加载器加载(碰到原版类就是两份 `ServerPlayer`),兄弟模块的 jar 又以自动模块的身份与模组的同名包冲突。
  所以开发运行里每个模组是一个 jar,官方名:`numen-api/forge` 的 `devJar`(内容同发行 jar)与 `gametestDevJar`,`numen/forge` 的 `devJar`/
  `gametestDevJar`(本体、平铺的寻路模块,带 GameTest 的再加夹具与用例),联动跑批的 `gametestDevJar`(再加联动本身与它的用例)。
  运行配置的类路径换成空源码集 `devRun`/`gameTestRun`(原版、Forge、库与这几个 jar),`numen-api/forge` 的运行时类路径里排除纯 JVM 模块的 jar;
  mcp 的重定位 jar 已平铺在 Numen API 的 jar 里,不再另作库。
- Gson 2.10.1、slf4j 2.0.7;插件:Curios 7.4.3、FTB Quests 2004.2.3(Library 2004.2.5、Teams 2004.1.2、Architectury 11.1.17)、JEI 17.3.1.5、
  Litematica 0.17.4(MaLiLib 0.18.1);车万女仆、森罗厨房、YSM 没有 1.20.4 的构建,Forgematica 只有 NeoForge 1.20.4 的版本:这几个联动不带。
- **网络**:`CustomPacketPayload`(`write` + `id()`)是原版的,载荷直接实现它,1.20.1 的 `NumenPayload` 删掉;还没有载荷类型与 `StreamCodec`,
  手写 `write`/`read` 照旧。Forge 49 的频道是 `ChannelBuilder.named(numen_api:main).optional().simpleChannel()`,一条 `Envelope` 多路复用;
  读下行包时 SimpleChannel 的消息序号是 varint,载荷是 `DiscardedPayload`。`canSend` 问 `player.connection.getConnection()`。
- **配置阶段**:`ServerPlayer` 构造带 `ClientInformation`、`placeNewPlayer` 带 `CommonListenerCookie.createInitial(profile)`(单参);连接的协议
  编解码挂在 channel 属性上,假连接(`FakeConnection`、`OwnerLine`、`TestBody` 的 `Wire`)自己种。客户端语言原版就记(`clientInformation().language()`),
  `IClientLanguage` 一套删掉。玩家连接的下行出口与断开在 `ServerCommonPacketListenerImpl`(`MixinServerCommonPacketListener`,`disconnect(Component)`)。
- **世界 API**:`SavedData.Factory(新建, 读, 数据修复类型)` 与 `save(CompoundTag)`;`AdvancementHolder`、`RecipeHolder`(配方输入仍是 `Container`,
  合成台重算没有配方提示);`CommandResultCallback`、`Commands.validateParseResults`/`ContextChain`、`NbtIo.readCompressed(Path, NbtAccounter)`、
  `ServerPacksSource.createVanillaPackSource()`;`Blocks.SHORT_GRASS`;`FlowerPotBlock.getPotted()`。
- **客户端**:`GuiGraphics.blitSprite` 与 GUI 精灵在(`GuiCompat` 与 `GuiIconsAccessor` 删掉,心与鸡腿用 `hud/heart/*`、`hud/food_*`);`PlayerSkin`;
  `mouseScrolled` 带横向滚动;`renderBackground(g, x, y, t)`;`MutableComponent.withColor`。
- **GameTest**:原版取场地起点又是随机一处(y = -59),起点照 1.21.1 用 `@ModifyVariable` 换;区块刻洗牌是 `Util.shuffle(list, 世界随机数)`,
  原版已经钉住整块场地的区块(`ChunkTickShuffleMixin`、`StructureChunksMixin` 照 1.21.1),只缺屏障:`StructureFenceMixin` 在
  `GameTestInfo.prepareTestStructure` 之后照高版本 `encaseStructure` 围(包围盒从结构方块之上算,四周向外一格、顶比包围盒高一层);
  `GameTestHelper.getBounds()` 是公开的(`TestBounds` 删掉),AABB 还没有 `getMinPosition`。场地的结构方块原版仍按坐标去世界里取
  (`GameTestStructureBlockMixin` 照旧);出生点散布仍是 `RandomSource.create()`(`ServerPlayerSpawnMixin` 照旧);固定规则仍只关刷怪与天气
  (`GameTestServerRulesMixin` 照旧);`@GameTest` 没有 `skyAccess`(`SkyAccess` 照旧)。模板一律经 `StructureTemplateManager` 取,
  测试模板目录这个来源只在 `IS_RUNNING_IN_IDE` 时登记:`StructureTemplateTestDirMixin` 在测试服里照样登记。结构模板 SNBT 的 `DataVersion` 是 3700。
- Forge 49 的 GameTest 用例过滤(`forge.enabledGameTestNamespaces`)按批次名(等于这个名字或以它加分隔符开头),联动跑批的批次名就是套件名。
- 端到端的协议客户端是 MCProtocolLib 1.20.4-1(有配置阶段:品牌包到了报语言,ping 回 pong;它的 pom 指着已经没有的 Adventure 4.15.0 快照,
  用 Adventure 的 BOM 取同版正式发行);JEI 17 没有 `getRecipeIngredients`,配方的格位由 `createRecipeLayoutDrawable` 排出来读;
  Litematica 0.17 用 `getAreaSize`。FTB Quests 2004 没有 `Quest.isSearchable` 与 `TeamData.getCannotStartReason`(用 `isVisible`,
  `QuestBook.cannotStartReason` 点名还没完成的前置任务),服务端那本书的 JSON 标题按 FTB 的顺序先试 `Component.Serializer`(`QuestNames`)。
