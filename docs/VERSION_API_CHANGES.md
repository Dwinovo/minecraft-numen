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
CraftingMenu.slotChangedCraftingGrid 没有提示参数,它自己向 RecipeManager 按料查:VanillaAccessImpl 经 mixin/CraftingHint 递提示,CraftingMenuHintMixin 在那一次查询上换成点名的那条(格子对得上才换)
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
场景出图的视图旋转照本代 `GameRenderer.renderLevel` 的算法:先俯仰后偏航,偏航多转半圈(`new Matrix4f().rotationXYZ(xRot, yRot + π, 0)`)。
拿 `Camera.rotation()` 的共轭当视图旋转是 1.21 的约定,在本代出的图朝反方向。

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
放错目录不报错，标签只是永远是空的。配方目录同样是复数 `data/<命名空间>/recipes/`(GameTest 的 `numen_gametest` 配方)。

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

### 联动插件：本分支带 curios、litematica、polymorph，不带 tlm、ysm、kubejs、ftbquests、jei、kaleidoscope

- `curios`：maven.theillusivec4.top 有 `8.1.0+1.20.6`；Curios 8 的 `ICuriosItemHandler` 没有槽位停用（9.x 才有），格子在就是启用的，`CurioGearSlot` 去掉停用判断。
- `litematica`：Fabric 上是 Modrinth 的 Litematica `0.18.3`（`h226Yxd4`，MaLiLib `WOM5o7Zn`），读子区域尺寸的方法是 `getAreaSize(String)`（返回 `BlockPos`），`0.19` 起改名 `getAreaSizeAsVec3i`，同一份数据（`Projections`）。
  NeoForge 上是移植 Forgematica，最低版本 `0.1.4`（不参与编译）。
- `polymorph`：`0.52.0+1.20.6`（NeoForge 版 `3XAwKo9y`），两个加载器都接；取玩家选的配方是 `PolymorphApi.common().getRecipeData(body)`（返回 `Optional`）。
- `tlm`：Modrinth 上车万女仆没有 1.20.6 的构建（只有 1.16.5、1.18~1.20.1、1.21.1 各代）。
- `ysm`：YSM 没有 1.20.6 的构建（Modrinth 上只有 1.20/1.20.1/1.21/1.21.1/26.1.2）。
- `kubejs`：`kubejs-neoforge 2006.7.0-build.25` 的 `KubeJSPlugin` 在 `dev.latvian.mods.kubejs` 包下，且没有 `afterScriptsLoaded`：
  "每次服务端脚本加载完换一批插件"没有挂点。
- `ftbquests`：maven.ftb.dev 的 `ftb-quests-neoforge` 有 2004.x（1.20.4）与 2111.x，没有 2006.x。
- `jei`：1.20.6 上 JEI 最新是 `18.0.0.66`，没有联动读配方成分用的 `IIngredientSupplier`。
- `kaleidoscope`：CurseForge 项目 1309203 全部文件只有 1.21.1 与 1.20.1。

因此 `settings.gradle` 只 include `plugins:curios`、`plugins:litematica`、`plugins:polymorph`；`gradle.properties` 只留这三个的版本键；`plugins/minecraft/{neoforge,fabric}` 的 `Builtin`、
`jar` 块与 `check` 依赖只列保留的（Fabric 侧是 litematica 与 polymorph）；`neoforge.mods.toml` 没有 `numen_tlm.mixins.json`，`fabric.mod.json` 没有 `jei_mod_plugin`；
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
渲染那几处（场景出图、四边形、准星）编译与无头 GameTest 照不到，要开真客户端看。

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
_待移植时填写_
