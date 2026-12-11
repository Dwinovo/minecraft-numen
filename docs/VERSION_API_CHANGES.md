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

新架构（numen-api 拆分 + 调度器 + raw `NumenTool` + skill 体系）当前基线在 **`1.21.1`**，正逐档向上移植。

---

## 每档都要改的构建旋钮 📦

`gradle.properties`（core 与 api 各一份）：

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

## 1.21.1 → 1.21.4

本分支(`1.21.4`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异处与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。下面逐类记 1.21.2 ~ 1.21.4 的差异与当前的写法。

### 注册表 ❗
- `BuiltInRegistries.X.get(ResourceLocation)` → `getValue(id)`;`registry.get(id)` 现在返回 `Optional<Holder.Reference>`。
- `registryAccess().registryOrThrow(key)` → `lookupOrThrow(key)`;`getHolderOrThrow` → `getOrThrow`;`Registry.getTag(TagKey)` → `get(TagKey)`;`Registry.getTagNames()` → `getTags()`(流里每项是 `HolderSet.Named`,键取 `key()`);`Registry.asLookup()` 没了(注册表自己就是 `HolderLookup`)。
- `RegistryDataLoader.load` 吃 `List<RegistryLookup<?>>`;`Structure.generate` 首参要 `Holder<Structure>`;`DirectionProperty` 没了,朝向属性是取值为 `Direction` 的 `EnumProperty`。

### 配方 ❗
- `level.getRecipeManager()` → `level.recipeAccess()`(`ServerLevel` 上是 `RecipeManager`,客户端是 `RecipeAccess`);`byKey` 吃 `ResourceKey<Recipe<?>>`(`ResourceKey.create(Registries.RECIPE, id)`);`RecipeHolder.id()` 是 `ResourceKey`,要字符串得 `.id().location()`(直接 `toString()` 编得过、值错)。
- 配料表一律 `placementInfo().ingredients()`,摆不进格的是 `isImpossibleToPlace()`;`Ingredient.getItems()` → `items()`(`Stream<Holder<Item>>`);`Ingredient.EMPTY` 没了(shaped 的空格位是 `Optional.empty()`);锻造三个槽是 `Optional<Ingredient>`,认东西用 `Ingredient.testOptionalIngredient`。
- 熔炼 / 切石 `input()`、`cookingTime()`(`AbstractCookingRecipe` 继承 `SingleItemRecipe`)。
- `Recipe.getResultItem` 没了:配方书与探针(`RecipeBook`、`RecipeProbe`)读配方的展示 `recipe.display()` 里产出那格 `result().resolveForFirstStack(ContextMap)`(`SlotDisplayContext`),模组配方同样走这条。
- 服务端按类型取配方没有公开口:`recipeAccess().getRecipes()` 全表走一遍再筛。
- 切石机:菜单的可选项是 `getVisibleRecipes()`(`SelectableRecipe.SingleInputSet`),按料选是 `level.recipeAccess().stonecutterRecipes().selectByInput(stack)`;每项产物是 `recipe().recipe().orElseThrow().value().assemble(new SingleRecipeInput(stack), registries)`,按钮号就是它在 `entries()` 里的序号(`StonecutterApi`)。
- `CraftingMenu.slotChangedCraftingGrid` 的关卡参数是 `ServerLevel`(`CraftingMenuAccessor` 的 `@Invoker` 描述符要跟)。

### 高度、方向、物品
- `getMinBuildHeight()` → `getMinY()`;`getMaxBuildHeight()`(不含端)→ `getMaxY()`(含端),要"不含端"的写 `getMaxY() + 1`;`getMinSection` → `getMinSectionY`;自家的视图接口与单测夹具的 `LevelHeightAccessor` 实现一并改。
- `Direction.getNormal` → `getUnitVec3i`;`getNearest(double×3)` → `getApproximateNearest`;`getNearest(int×3)` 补兜底参 `Direction.NORTH`。
- `Entity.spawnAtLocation(stack)` → `spawnAtLocation(serverLevel, stack)`;`ItemCooldowns.isOnCooldown(Item)` → `(ItemStack)`;`Item.getDescription()` → `getName()`;`BlockEntity.onlyOpCanSetNbt()` 挪到 `BlockEntityType`;`Block.getCloneItemStack` 的公开入口在 `BlockStateBase`。
- `PotionContents` 多一个 `customName` 分量(第四参 `Optional<String>`);`Enchantments` 的 `Holder` 取法是 `registry.getOrThrow(key)`。
- `EntityType.create(level)` 补 `EntitySpawnReason`(蓝图放实体与用例里生成用 `STRUCTURE`,照原版 `StructureTemplate` 与 `GameTestHelper.spawn`;客户端还原场景里的实体用 `LOAD`,照 `ClientPacketListener`)。
- `Level.neighborChanged(pos, block, @Nullable Orientation)` 取代旧的来源坐标参(`BlockWriter` 传 `null`)。
- 实体受伤:`hurt` → `hurtServer(ServerLevel, DamageSource, float)`(`NumenPlayer`,单测里继承 `Entity` 的假实体也要实现);`Entity` 抽象方法随之多一个;`doHurtTarget(level, target)`、`kill(level)`。
- 鞘翅"没坏"是 `!stack.nextDamageWillBreak()`(`ElytraItem` 没了)。
- 船族拆层级:`Boat` → `AbstractBoat`(木筏、箱船同属),`BoatAccessor` 的目标与驾驶判断都用 `AbstractBoat`;每种木船各自一个 `EntityType`(`OAK_BOAT` 等),没有 `new Boat(level, x, y, z)`。
- `InteractionResult` 是密封接口:挥不挥手是 `result instanceof Success s && s.swingSource() == SwingSource.SERVER`。

### 玩家与服务端
- ❗ `ServerPlayer.hasClientLoaded()`:为假时服务端不收动作包与玩家指令,玩家也不受伤。原版靠客户端发 `ServerboundPlayerLoadedPacket`。`FakeClient` 收到下行 `ClientboundGameEventPacket.LEVEL_CHUNKS_LOAD_START` 记下,加入与重生流程走完就报"加载好了"(重生要等连接换上新身体再报),换维度这类中途发来的照传送编号晚一刻回。
- `ClientboundPlayerPositionPacket.getId()` → `id()`;`MinecraftServer.tell` → `schedule`;`ServerPlayer.getPermissionLevel` 是 public;`shouldInformAdmins` 不再对外,问 `commandSource().shouldInformAdmins()`;`Level.getGameRules` 只在 `ServerLevel` 上;`LocalPlayer.sendSystemMessage` → `displayClientMessage(c, false)`。
- `teleportTo(level, x, y, z, yaw, pitch)` → `teleportTo(level, x, y, z, Set<Relative>, yaw, pitch, setCamera)`;`changeDimension(DimensionTransition)` → `teleport(TeleportTransition)`。
- 中键取物没有"指名背包第几格"的包:`ClientPackets.pickItem` 照原版找到格以后的三步写(选中快捷栏格并对换、发 `ClientboundSetHeldSlotPacket`、`inventoryMenu.broadcastChanges()`),创造模式凭空取一叠是 `Hotbar` 里的 `packets.pickNew(stack)`。
- `ClientInformation` 多一个 `particleStatus`(`ParticleStatus.ALL`)。

### 客户端渲染(无头测试看不到,只能真机看)
- `GuiGraphics.setColor` 没了,画下去的东西先攒进缓冲、`flush()` 才真画。整块画面的不透明度走 `GuiAlpha.set(g, alpha)`(先 flush 再设 `RenderSystem` 着色器颜色);`Sprites` 的着色走 `blitSprite(RenderType::guiTextured, …, argb)` 的顶点色并在贴完 flush;`MixinGuiCrosshair` 压暗准星同理。
- `blitSprite` / `blit` 补 `RenderType::guiTextured` 首参(`blit(RenderType, tex, x, y, float u, float v, destW, destH, regionW, regionH, texW, texH)`);`PlayerFaceRenderer.draw` 的 `ResourceLocation` 版补 `(hat=true, upsideDown=false, tint=-1)`。
- `LevelRenderer.renderLineBox` → `ShapeRenderer.renderLineBox`。
- 🔁 `GuiGraphics.enableScissor` 自己把矩形经位姿换成界面像素(1.21.1 不认位姿,要自己换算):`Scissors.enable` 直接交给它,再换一遍会裁错。
- 输入:`Input` → `ClientInput`(不可变的 `net.minecraft.world.entity.player.Input` 记按键 `keyPresses`,整条重建);`KeyboardInput.tick()` 不再收潜行参数。
- 玩家模型的气泡挂在 `LivingEntityRenderer`(`MixinLivingEntityRenderer`):1.21.2+ 的 `PlayerRenderer` 不再自己实现 `render`,注旧签名无头测试照不出、真机必炸。
- `ToastComponent` → `ToastManager`(`getToastManager()`;`ToastComponentAccessor` 的目标随之换,类名未动)。
- 看一眼的画图(`ClientScenePainter`、`SceneLabels`、`SceneLevel`、`SceneEntities`)与矢量贴图(`ui/mc` 的 `Layer`、`Quads`、`VectorTextures`):
  - `RenderSystem.setShader(GameRenderer::getPositionTexShader)` → `setShader(CoreShaders.POSITION_TEX)`;`FogRenderer.setupNoFog()` → `RenderSystem.setShaderFog(FogParameters.NO_FOG)`;`RenderSystem.applyModelViewMatrix()` 没了(顶点缓冲直接读 `getModelViewStack()`)。
  - `RenderSystem.setProjectionMatrix(m, VertexSorting)` → `(m, ProjectionType)`(`PERSPECTIVE` / `ORTHOGRAPHIC`);`RenderSystem.clear(mask, onOsx)` → `clear(mask)`。
  - `TextureTarget(w, h, depth, onOsx)` → `(w, h, depth)`;`RenderTarget.clear()`、`resize(w, h)` 不再带 OSX 参。
  - `NativeImage.getPixelRGBA/setPixelRGBA`(ABGR)→ `getPixel/setPixel`(ARGB)。
  - `TextureManager.getTexture(id)` 没有缺省回退,也不在资源重载时丢掉动态贴图:`VectorTextures` 的缓存只在缩放变了或超上限时整批释放;动态贴图设 `setClamp(true)`。
  - `EntityRenderDispatcher.render` 去掉朝向参(`render(entity, x, y, z, partialTick, pose, buffers, light)`)。
  - `SceneLevel` 继承 `Level`:构造器不再有 profiler 供应器;要实现 `recipeAccess()`、`fuelValues()`、`getSeaLevel()`、`explode(…)`(场景里全是空答);NeoForge 加的抽象方法 `dragonParts()` 用原始类型返回、不写 `@Override`,公共代码不引加载器的类(与昼夜速度那四个方法同法)。

### NeoForge
- datagen:run type `data()` → `clientData()`;`GatherDataEvent` → `GatherDataEvent.Client`,且 `@EventBusSubscriber` 要写明 `bus = MOD`(FML 6 不按事件类型挑总线);`BlockTagsProvider` 构造器去掉 `ExistingFileHelper`。
- 服务端重载监听:`AddReloadListenerEvent` → `AddServerReloadListenersEvent.addListener(键, 监听)`。
- MixinExtras:`@WrapMethod` 要 ≥ 0.4;NeoForge 21.4.123 自带 0.4.1,Fabric loader 自带 0.5.0,够用,不内嵌。

### 构建与依赖 📦
- `gradle.properties`:`minecraft_version=1.21.4`、`[1.21.4, 1.21.5)`、`neo_form_version=1.21.4-20241203.161809`、Fabric API `0.117.0+1.21.4`、NeoForge `21.4.123`。
- 运行时库跟游戏走:Gson 2.11.0、slf4j-api 2.0.16。Gson 2.11.0 的 POM 依赖 `error_prone_annotations`,进了开发期类路径会和 NeoForge 带的那份在模块层撞名(NeoForge 的 runData 与 GameTest 服务器起不来),所以声明时排除、不传递(`ai`、`store`、`mcp` 三处)。
- e2e 的客户端协议库是 MCProtocolLib `1.21.4-…`(`ClientNetworkSessionFactory`、`ParticleStatus.ALL`)。
- Litematica / MaLiLib 的 masa maven 坐标按 MC 版本分,build.gradle 里的后缀用 `${minecraft_version}`。

### GameTest
- `GameTestHelper.absolutePos` 从内容原点起算(1.21.1 从内容下面一格的结构方块起算)。模板不动,由测试夹具的 `GameTestHelperOriginMixin` 把换算坐标的四处(`absolutePos`、`relativePos`、`absoluteVec`、`relativeVec`)起点换回结构方块,场地与坐标都与 1.21.1 一模一样。给模板垫层的做法实测与 1.21.1 不等价(地板变两层或地板下的空格没了)。
- 冻结注册表拒绝直写标签:夹具(`ThrowawayTagTestSupport`、`GateTerrainTest`、pathing 的 `Vanilla`)改走 `Registry#prepareTagReload(new TagLoader.LoadResult<>(key, tags)).apply()`,它整体换掉标签集,所以"清空"也写成空 map。
- `DimensionDataStorage.save()` → `saveAndJoin()`;`EntityType.create(level)` 补 `EntitySpawnReason`;木船 `EntityType.OAK_BOAT` + `moveTo`。
- 寻路 `StrideControl`:脚已经不比落点低就不再起跳(1.21.4 上日式小屋用例稳定复现;共用代码里的缺口,不是 1.21.4 的物理差异)。

### 插件
本分支带 Curios(NeoForge,`10.0.1+1.21.4`)、Litematica(Fabric `0.21.7` / MaLiLib `0.23.5`;NeoForge 上是 Forgematica)、JEI(`20.0.0.4`,只有 NeoForge 构建,所以只接 NeoForge)。车万女仆、YSM、森罗物语没有 1.21.4 版;FTB Quests 的 maven 没有 2104;KubeJS 的 maven 从 2101 直接到 26.1:都不带。JEI 20 的类别类型是 `IRecipeType`,配方的工作台查 `createCraftingStationLookup`。

---

## 1.21.4 → 1.21.5 ✓（已验证，双 loader 编译 + 出包通过）

构建旋钮：MC `1.21.5` / range `[1.21.5, 1.21.6)` / NeoForm `1.21.5-20250325.162830` /
Fabric `0.119.6+1.21.5` / NeoForge `21.5.97`。

### 通用（common）

**世界明暗判断** ❗（`GetWorldInfoTool`）：
```java
level.isDay()   → level.isBrightOutside()
level.isNight() → level.isDarkOutside()
```

**Inventory 选中槽** ❗ — 字段 `selected` 私有化，改读写方法（`BlockDigger`、`Equip/Hunt/Mine/Shoot` task）：
```java
inv.selected        → inv.getSelectedSlot()
inv.selected = slot → inv.setSelectedSlot(slot)
```

**SavedData → SavedDataType** ❗ — 存档数据走 codec 化的 `SavedDataType`（`CompanionRegistry`，在 api）：
```java
// 删 save()/load() 重写 + SavedData.Factory，改成：
import net.minecraft.world.level.saveddata.SavedDataType;
private static final SavedDataType<T> TYPE = new SavedDataType<>(
        "numen_companions", T::new, CODEC, DataFixTypes.SAVED_DATA_RANDOM_SEQUENCES);
getDataStorage().computeIfAbsent(FACTORY, "name") → computeIfAbsent(TYPE)
// 仍 extends SavedData；不再需要 HolderLookup/CompoundTag/NbtOps import
```

**CompoundTag codec 化 NBT** ❗（`NumenPlayer`）：
```java
output.putUUID(KEY, uuid)                        → output.store(KEY, UUIDUtil.CODEC, uuid)
if (input.hasUUID(KEY)) x = input.getUUID(KEY)   → input.read(KEY, UUIDUtil.CODEC).ifPresent(v -> x = v)
```

### NeoForge loader
**事件总线合并** — 1.21.5 把 mod-bus 与 game-bus 合并。旧的「构造器分别向 modBus / NeoForge.EVENT_BUS
注册」**仍可编译可用**，只是 `@EventBusSubscriber(bus=…)` 的 `bus` 属性标记为 deprecated-for-removal
（仅警告）。为最小改动本档未改写为 `@EventBusSubscriber`，留待将来必要时再做。

### 未触及（新架构无需改，记录备查）
老分支这一档还改过：`SmithingRecipe.baseIngredient()`（1.21.4 Optional → 1.21.5 直接 Ingredient）、
9 字段 payload 改回 `StreamCodec.composite`（1.21.4 上限 8）、`GetOwnerStatusTool` 的 `EntityReference`。
新架构当前实现未用到这些点，故本档未改；后续相关代码若改动碰到，再按此补。

### 0.0.9 功能面二次移植追加（2026-07 全量对齐时新碰到的）

**物品类扁平化** ❗ — `SwordItem`/`DiggerItem` 等工具子类被删，武器身份改数据组件（`ToolSet.isWeapon`）：
```java
item instanceof SwordItem || item instanceof AxeItem || ... → itemStack.has(DataComponents.WEAPON)
// AxeItem/TridentItem/MaceItem 类还在,但 SwordItem 没了;统一走 minecraft:weapon 组件最稳
```

**Inventory 结构重构** ❗ — 盔甲/副手迁入 `EntityEquipment`，主背包列表私有化：
```java
inv.items                      → inv.getNonEquipmentItems()   // 36 格主背包(含快捷栏)
inv.offhand.set(0, stack)      → inv.setItem(Inventory.SLOT_OFFHAND, stack)  // 经槽位映射进 equipment
new Inventory(player)          → new Inventory(player, entityEquipment)      // 与实体共享同一实例
// 测试里 Unsafe 裸构 ServerPlayer 时,LivingEntity.equipment 字段也要反射种上同一实例,
// 否则 getOffhandItem()(读实体 equipment)与背包写入(写 Inventory 的 equipment)不同源
```

**MobEffects 字段改名** ❗（`ToolSet` 药水修正）：
```java
MobEffects.DIG_SPEED → MobEffects.HASTE
MobEffects.DIG_SLOWDOWN → MobEffects.MINING_FATIGUE
```

**世界明暗判断**（0.0.9 里在 `PerceptionTools`）：`isDay/isNight → isBrightOutside/isDarkOutside`（同上节）。

**（api 仓）shader 体系再地震** ❗ — 1.21.2–1.21.4 的 `ShaderProgram`/`CompiledShaderProgram`/JSON
配置整体移除，改代码定义的 `RenderPipeline`（`RenderPipeline.builder()` 声明 GLSL 位置/uniform/混合/
顶点格式），懒编译零注册（NeoForge `RegisterShadersEvent` 已删）；自定义 uniform 只能在裸
`RenderPass` 上 `setUniform`，GUI 内需 `g.flush()` 后对主 RenderTarget 自开 pass 绘制，scissor 用
`RenderSystem.SCISSOR_STATE` 手动继承（`RoundRect` 全重写，shader json 删除、GLSL 原样复用）。

**（api 仓）`DynamicTexture` 构造器** ❗ — 新增调试名首参：`new DynamicTexture(img)` →
`new DynamicTexture(() -> "label", img)`（`SkinTextures`）。

### 0.1.1 功能面移植追加（1.21.4 的十个提交搬到 1.21.5 时新碰到的）

**gametest 整套改数据驱动** ❗❗ — 本档最大的一刀，注解入口<b>全部删除</b>：
`@GameTest` / `@BeforeBatch` / `net.neoforged.neoforge.gametest.@GameTestHolder` /
`@PrefixGameTestTemplate` 都没了。用例改成 `minecraft:test_instance` 注册表里的条目
（结构、超时、环境收进 `TestData`），批次前置改成"测试环境"`TestEnvironmentDefinition.setup`。
移植办法（登记层是独立模块 `:gametest`，核心、寻路模块、评测的用例共用，不发布、不进发行 jar）：
```
@NumenTestHolder(命名空间) / @NumenTest(template/timeoutTicks/batch) / @BeforeBatch / @AfterBatch
                                                   ← 与旧注解同形状，用例方法体不动
@NumenTestGenerator + TestCase                     ← 评测按选中的场景现算用例（旧 @GameTestGenerator）
NumenTestInstance extends GameTestInstance         ← 按用例名到名册取回方法体
NumenTestEnvironment implements TestEnvironmentDefinition
                                                   ← 一个批次一个环境：setup 跑 @BeforeBatch，teardown 跑 @AfterBatch
GameTests（@EventBusSubscriber）：ModList 扫 @NumenTestHolder → RegisterGameTestsEvent 登记实例与环境
```
坑一：**不能用原版 `FunctionGameTestInstance`**——它按 `Registries.TEST_FUNCTION` 取用例体，
而该注册表在 `BuiltInRegistries` 引导时（`BuiltinTestFunctions::bootstrap` 一次跑完所有
loader）就冻结了，模组加载轮不上。
坑二：`TEST_INSTANCE` / `TEST_ENVIRONMENT` 在 `SYNCHRONIZED_REGISTRIES` 里，自定义实例
类型与环境类型的 `MapCodec` 必须经 `RegisterEvent` 注册进 `TEST_INSTANCE_TYPE` /
`TEST_ENVIRONMENT_DEFINITION_TYPE`，否则同步给客户端时找不到类型。
坑三：`GameTestHelper` 的断言/失败消息由 `String` 改成 `Component`
（`assertTrue(boolean, Component)`、`fail(Component)`）；`StructureUtils.testStructuresDir`
由 `String` 改成 `Path`。
**未变**：`absolutePos` 仍以 `getTestOrigin()` 为基准（与 1.21.4 同），所以 1.21.4 那套
"模板底部垫一层空气"的约定原样沿用，用例坐标一字不改；SNBT 模板照旧从
`testStructuresDir` 按 `ResourceLocation.getPath()` 取，命名空间不参与寻址。
模板里的 `DataVersion` 仍是 4189（1.21.4）——**向上移植不必重新盖版本号**，
`readStructure` 会走 `DataFixTypes.STRUCTURE.updateToCurrentVersion` 正向修到 4325
（1.21.5 的 `SharedConstants.WORLD_VERSION`）；反倒是硬盖成 4325 会跳过修数据器。

**`CompoundTag` / `ListTag` 读取全面 Optional 化** ❗（`BlueprintFormats`、`BlueprintStore`、
`BuildStates`、`BuildTaskRecord`、`BuildCompanionTask`）：
```java
tag.getInt(k)      → Optional<Integer>；要值用 tag.getIntOr(k, 默认)
tag.getCompound(k) → Optional<CompoundTag>；要值用 getCompoundOrEmpty(k)
tag.getList(k, 类型) → getList(k) 返 Optional<ListTag>；要值用 getListOrEmpty(k)（不再按元素类型筛）
tag.contains(k, TAG_X) → 没了，改判 tag.getX(k).isPresent()（缺键与类型不符同样是 empty，判据等价）
tag.getAllKeys()   → keySet()
Tag.getAsString()  → asString() 返 Optional<String>
ListTag.getInt(i)/getDouble(i) → getIntOr(i, 默认)/getDoubleOr(i, 默认)
```
**坑**：`getListOrEmpty` 不筛元素类型，旧代 `for (Tag t : getList(k, TAG_COMPOUND))` 直接强转
会 CCE，逐个 `instanceof` 挡一手（或用 `compoundStream()`）。

**`Inventory` 主背包列表私有化** ❗ — `inv.items` → `inv.getNonEquipmentItems()`；
副手 `inv.offhand.set(0, s)` → `inv.setItem(Inventory.SLOT_OFFHAND, s)`。

**`Entity.moveTo` → `snapTo`** ❗（同签名同语义；`CompanionFactory`、图纸实体落位）。

**`ServerLevel.onBlockStateChange` → `updatePOIOnBlockStateChange`** ❗❗ — 纯改名，签名与
`Level.setBlock` / `WorldGenRegion.setBlock` 两处调用点一字未动。**这条只在运行期炸**
（mixin 找不到目标 → `InvalidInjectionException`，编译期毫无征兆），跑一次 datagen 就能抓到。

**（api 仓）`TicketType` 改成不带泛型的 record** ❗ — `TicketType.create(名, 比较器, 超时)` 没了，
改 `new TicketType(超时, 是否入档, TicketUse)`；`chunkSource.addRegionTicket(型,pos,半径,值)` →
`addTicketWithRadius(型,pos,半径)`。票级算法两代一致（`ChunkLevel.byStatus(FULL) - 半径`），
重复添加同型同级票据照旧 `resetTicksLeft()`。`persist=false` 的票不入档
（`TicketStorage.packTickets` 只序列化 persist 的），因此**无需**注册进
`BuiltInRegistries.TICKET_TYPE`。

**（api 仓）`ClientInput` 两个冲量字段并成 `protected Vec2 moveVector`** ❗ —
`leftImpulse`/`forwardImpulse` 没了，包外写不进。转盘喂输入改成：屏幕算出向量返回、
`MixinKeyboardInput`（它继承 `ClientInput`）落盘。向量算法照抄原版 `KeyboardInput.tick`：
两轴冲量各取 ±1/0 后整体 `normalized()`。
**未变**：`PlayerRenderState.id` 还在（从 `EntityRenderState` 挪到了 `PlayerRenderState`，
`LivingEntityRenderer.render` 的 mixin 先 `instanceof PlayerRenderState` 再取 `id`，照旧可用）；
`ChatComponent.allMessages` / `refreshTrimmedMessages` 名字不变。

**（api 仓）`CompoundTag.getInt` 同样 Optional 化**（`CompanionFactory` 读 `playerGameType`）。

### 用例夹具的两处版本相关调整（都<b>只在运行期</b>现形）

**点击事件序列化换形状** ❗（`safe_block_entity_data_is_a_datapack_tag`）：
```
Style 里的键名  clickEvent → click_event
run_command 的参数  value → command
// 旧写法 {"text":"x","clickEvent":{"action":"run_command","value":"/give ..."}}
// 本代   {"text":"x","click_event":{"action":"run_command","command":"/give ..."}}
```
**坑**：旧形状不会解码失败，只是事件当未知字段被丢掉——组件照常解析成功、
`getStyle().getClickEvent()` 返回 null。于是"带点击事件的牌子必须拒收"这条用例
**以"没检测到威胁"的形式变红**；判据本身（读的是解析后的 `Style`）一行都不用改。

**随机刻必须停摆** ❗（`build_japanese_cottage`、`does_not_jump_onto_farmland`）——批次环境把
`RULE_RANDOMTICKING` 设为 0，与"和平 + 正午"同属排除环境随机性：
日式小屋图纸里有 163 格草方块，盖上屋顶后随机刻把它们退化成泥土，而验收要的是
「5857 格<b>同时</b>就位」的那一瞬——先落的草在最后一格落定前就已退化，那一瞬
永远不会到来。表现为跑满 400000 tick 超时，报 `cottage cell mismatch ... 
want=grass_block got=dirt`。停掉随机刻后同一条用例 **10 秒**跑完，
说明建造本身既快且全对，退化纯属环境噪声。

### 1.21.5 落地实录（并仓迁移，2026-08）

树落底 1.21.4 完成树（ab8212b1，源出 1.21.1 b550494c）后一步走到 1.21.5。上面各节
全部按预告命中；并仓树新踩到的如下。

**载具权威判定拆分** ❗❗（`MixinEntityVehicleControl`，上面各节没有——载具功能面
当年未铺到旧 1.21.5 分支）：`Entity.isControlledByLocalInstance` 改名
`isLocalInstanceAuthoritative`，且判定拆成三个方法——服务端侧变成
`!isClientAuthoritative()`，而 `isClientAuthoritative` 见"控制乘客是玩家"即真。
同伴是 Player 子类照样中招，冻船 bug 在新判定下原样存在;注入点跟着改名即可,
覆写语义一字不变。**只在运行期炸**(datagen 会拉起 mod 加载,一跑就现形)。

**气泡 mixin 在 1.21.2+ 一直是哑的** ❗❗:`MixinPlayerRenderer` 注的
`render(AbstractClientPlayer,FF,PoseStack,MultiBufferSource,I)` 在渲染状态化
(1.21.2)之后的 `PlayerRenderer` 上根本不存在——1.21.4 完成树带着同一只哑 mixin
(无头 gametest 不加载客户端渲染类,照不出;require=1,真机开客户端渲染玩家时必炸)。
本档换成 `LivingEntityRenderer.render(LivingEntityRenderState,…)` TAIL 挂载:
`instanceof PlayerRenderState` 筛玩家,经状态里的实体网络 id(`PlayerRenderState.id`,
1.21.5 仍在)取回本体。**1.21.4 分支同病,待回铺。**

**SavedDataType 全家桶**:并仓树共 **三个** SavedData 类(`CompanionRegistry`、
`EventOutbox`、`TimerRegistry`),全部按上文方式转 codec 化 `SavedDataType`;
save()/load() 重写删除后,单测的往返改为直接对包内可见的 CODEC(测的就是生产在用的
那条路)。"垃圾降级为空"的兜底责任移进 vanilla 存储层(`readSavedData` 解析失败
`resultOrPartial(log).orElse(null)`,`computeIfAbsent` 落回构造器)——我们自己那半边
只需保证 codec 解析失败返回 error 而不抛异常,单测判据相应改写。

**MobEffects 字段改名补一条**(测试夹具):`DAMAGE_RESISTANCE → RESISTANCE`
(与 DIG_SPEED→HASTE 同一轮改名)。

**9 字段 payload 改回 composite**:`NumenLocationsPayload.Snapshot`(9 字段)从
1.21.4 的手写 StreamCodec 改回 `StreamCodec.composite`(上限回到 9);线格式与手写
逐字段一致(同序同码,`writeUtf(256)` ≡ `stringUtf8(256)`),不破协议。

**批次环境口径**：每个批次一个 `NumenTestEnvironment`，`setup` 先停随机刻再跑这一批的 `@BeforeBatch`，
`teardown` 跑 `@AfterBatch`；全部批次一视同仁（原版默认环境是空的，不管随机刻）。

**同构负结果**(查过、确认不用动):`GameTestHelper` 除 assertTrue/fail 外
succeedWhen/runAfterDelay/startSequence/succeed 签名全部未变;圆角 GLSL 与 api 仓
1.21.5 分支逐字节一致,原样复用;SNBT 模板 DataVersion 4189 不动,DFU 正常升到 4325;
NeoForge 21.5 仍无公开 `common.data.ItemTagsProvider`(方块侧照旧走
BlockTagsProvider、物品侧裸 TagsProvider);vanilla 1.21.5 的 `SoundInstance` 仍无
`getStream` 钩子(语音的 NeoForge 补丁/Fabric mixin 双轨照旧);MC 1.21.5 运行时
gson 仍为 2.11.0;其余七只 mixin(skipPlayer/applyChunkTrackingView/send/play/
controlBoat/dataSlots/allMessages+refreshTrimmedMessages/nibble)目标逐一对过
1.21.5 字节码,全部还在。


### 1.21.5 二次对齐(align-1.21.4 → 1.21.5)

底是 `align-1.21.4`(它又是 1.21.1@7a3d3e251 的整树对齐),上面各节的 1.21.5 差异按新树重放一遍;新树新碰到的、上面没有的:

**存档与数据**
- `SavedData` 全部改成 codec 化的 `SavedDataType`:`CompanionRegistry`、`EventOutbox`、`PermissionStore`、`PlacedBlocks`、`TimerRegistry`、`Built`。`save()/load()` 重写没了,单测对包内可见的 `CODEC` 往返(测的就是生产在用的那条路),`Built.CODEC` 公开给 GameTest 按存档的形状往返。读档失败的兜底在原版存储层,codec 只许返回 error、不许抛。
- `CompoundTag`/`ListTag` 读取全部 Optional 化(`getIntOr`、`getCompoundOrEmpty`、`getListOrEmpty`、`keySet`、`asString()` 返 Optional;`contains(k, TAG_X)` 没了,改判 `getX(k).isPresent()`)。图纸格式、`BlueprintStore`、`Built`、单测夹具与 GameTest 里读 NBT 的地方一并改。**坑**:`getListOrEmpty` 不筛元素类型,旧写法直接强转会 CCE。

**玩家、背包与实体**
- `Inventory` 的 `items`/`selected`/`offhand` 私有化:`getNonEquipmentItems()`、`getSelectedSlot()/setSelectedSlot()`、副手 `setItem(Inventory.SLOT_OFFHAND, …)`(寻路的 `Hotbar`/`Snapshots`、`PlayerInv`、`Wardrobe`、`InvApi`)。装备在 `EntityEquipment` 里:**`LivingEntity.equipment` 与 `Inventory` 共用同一份**,单测里空壳玩家(`Unsafe.allocateInstance`)要把同一个 `EntityEquipment` 同时塞给两处,否则 `getOffhandItem()` 空指针。
- `Entity.moveTo` → `snapTo`;`ServerLevel.onBlockStateChange` → `updatePOIOnBlockStateChange`(mixin 只在运行期炸,datagen 能抓到);`Level.isDay/isNight` → `isBrightOutside/isDarkOutside`。
- `Wolf`/`Sheep` 挪进 `animal.wolf`/`animal.sheep` 子包;宠物主人 `setOwnerUUID` → `setOwnerReference(new EntityReference<>(uuid))`;猪鞍不再是 `equipSaddle`,是装备槽 `EquipmentSlot.SADDLE`。`EntityCollisionContext` 构造多一个布尔参(寻路单测夹具)。

**客户端**
- `ClickEvent` 成接口(`new ClickEvent.OpenUrl(URI)`),点击事件的 JSON 形状也换了:`clickEvent` → `click_event`,`run_command` 的 `value` → `command`(旧形状不会解码失败,只是事件当未知字段被丢掉,"带点击事件的牌子必须拒收"的用例以"没检测到威胁"的形式变红)。
- `RenderSystem.enableBlend` 没了(渲染管线代码定义化)。**GuiAlpha 靠 `RenderSystem.setShaderColor` 给整块画面调不透明度,这一条无头 GameTest 照不出,要真机看淡入淡出。**

**GameTest 登记层(本代最大的一刀)**
- 原版不再有 `@GameTest`/`@BeforeBatch`/`@GameTestHolder`,用例成了 `minecraft:test_instance` 注册表里的数据条目。新树的用例分在核心(27 个类)、寻路模块(约 15 个类)、评测(`Bench.suite`)三处,所以登记层是独立模块 `:gametest`(`GameTests`:`@EventBusSubscriber` + `ModList` 扫 `@NumenTestHolder` → `RegisterGameTestsEvent`),不发布、不进发行 jar;核心经 `compileOnly` 看见它,运行时靠 `mods.numen` 挂上。注解与旧代同形状:`@NumenTestHolder(命名空间)`、`@NumenTest`、`@BeforeBatch`/`@AfterBatch`(批次环境的 `setup`/`teardown`)、`@NumenTestGenerator` + `TestCase`(评测按选中的场景现算用例)。结构模板目录由登记层统一指到 `numen.gametest.structures`(`StructureUtils.testStructuresDir` 成了 `Path`)。
- `GameTestHelper` 的断言/失败消息要 `Component`:`assertTrue(boolean, Component)`、`fail(Component)`,`GameTestAssertException(Component, int tick)`。用例里一律 `text("...")` 包一层;没有 `helper` 的地方(步骤、轮询辅助类)抛 `TestFailure`(只带一句话,不带"第几刻")。
- `:gametest` 对着 NeoForge 编译(同 `:bench:game`),不能对着 NeoForm:NeoForm 的依赖把 asm 严格钉在 9.6,FML 的 `loader` 要 9.7,解析不过。
- **原版的 GameTest 世界换了**:1.21.4 以前 `GameTestServer` 开服就关了随机刻和火刻(并关了刷怪、天气循环);1.21.5 的默认环境是空的,只剩后两样。于是耕地失水(`does_not_jump_onto_farmland`)、草皮退化成泥土(日式小屋 5857 格同时就位永远等不到)、火蔓延与变老(`passes_cactus_fire_berries_and_magma_unhurt`)全冒出来。批次环境 `setup` 把这两条补回,一视同仁加给所有批次。
- **NeoForge 21.5 的 `ConfigSync.syncPendingConfigs` 对"非内存连接上的真玩家"要求配置阶段登记过一张待同步表,没有就抛**(`GameTestPlayer` 子类放行)。GameTest 里的在场主人 `OwnerLine` 与评测的模拟主人 `OwnerConnection` 都是没走配置阶段的 mock 连接,会在下一刻服务端刻崩服;两处都覆写 `isMemoryConnection()` 为真(没有网线,正是"和自己同步"那一支)。
- 总数 564 = 本仓 563 + 原版自注册的 `minecraft:always_pass`。

**MixinExtras**:`@WrapMethod` 要 ≥ 0.4。NeoForge 21.5.97 自带 0.5.3(datagen 日志 `MixinExtrasServiceImpl(version=0.5.3` 实证),Fabric loader 0.18.1 自带 0.5.0(同 1.21.4)。不内嵌。

**插件**:1.21.5 NeoForge 上只有 Curios(`11.0.1+1.21.5`,`gradle.properties` 的 `curios_version`)。车万女仆、YSM、森罗物语只有 1.21/1.21.1 版,FTB Quests 的 maven 没有 1.21.5 档(同 1.21.4 一节查的那几份清单),故 `plugins/` 只留 curios,Fabric 侧没有联动。

**真机要看的**(无头测不到):`GuiAlpha` 淡入淡出与 `Sprites` 着色、`MixinLivingEntityRenderer` 的气泡、`ToastComponentAccessor`、聊天里的链接点击(`ClickEvent.OpenUrl`)、`FakeClient` 的 `hasClientLoaded` 握手(真连接上)。

### 1.21.5 三次对齐(align-1.21.4 三次对齐 → 1.21.5)

底是 1.21.4 三次对齐的整树(1.21.1@b131af74e 加对齐期通用修复),上面各节的 1.21.5 差异按新树重放一遍。上面已记的不重复(`SavedDataType`、`CompoundTag` 的 Optional 读法、背包私有化、`snapTo`、`updatePOIOnBlockStateChange`、`isBrightOutside`、宠物主人 `EntityReference`、点击事件的 JSON 形状、`ConfigSync` 要求 mock 连接报内存连接、批次环境补回随机刻与火刻),只记这一轮新碰到的与做法变了的。

**构建**:NeoForge `21.5.97`(FML 7)、Fabric API `0.119.6+1.21.5`、NeoForm `1.21.5-20250325.162830`、Paper 开发包 `1.21.5-R0.1-SNAPSHOT`(paperweight 仍是 `2.0.0-beta.22`)。端到端的协议客户端换 MCProtocolLib `1.21.5-1`(这一版线上的正式构建)。FML 7 的 `@EventBusSubscriber(bus = …)` 标了待删,按事件类型挑总线,两个 `DataGenerators` 不再写 `bus`。
- paperweight 2 的开发包服务端在编译类路径上叫 `mappedServerJar.jar`(1.x 是 `paper-server-*.jar`),Paper 的链接检查按这个名字认;这个 jar 里连着 Paper 的源码,javadoc 不给 `-sourcepath` 就顺着类路径去解析它们,而 Paper 的源码有 javac 21 解析不了的写法(记录模式里写 `final`),Paper 两个子项目的 javadoc 只给自己的源码目录。1.21.4 用的也是 paperweight 2,同样要这两处。

**存档**:这一树的 `SavedData` 是 `CompanionRegistry`、`PlacedBlocks`、`PermissionStore`、`TimerRegistry` 与寻路的 `NavClock`(不落盘,编解码器是 `Codec.unit`)。`PermissionStore` 读档时要先把旧名字的规则行改写成新名字(`RuleMigration`),改过的那份标脏好重新落盘:这一步挪进交给 `SavedDataType` 的编解码器里(`STORED`:编码同 `CODEC`,解码先改写再交 `CODEC`)。单测对着包内可见的编解码器往返;"读不懂退回空的"由原版存储层兜(`resultOrPartial` 记错误,`computeIfAbsent` 落回构造器),单测判据改成解码报错。`NumenPlayer` 的主人 UUID 用 `store/read(键, UUIDUtil.CODEC)`,和 `putUUID` 写的是同一种整数数组。

**玩家与实体**
- ❗ 载具权威:服务端问"由不由客户端说了算"是 `isClientAuthoritative()`(`isLocalInstanceAuthoritative` 在服务端就是它取反),玩家一律答是;`isLocalPlayer()` 在 1.21.5 的服务端已经没人读。`NumenPlayer` 改为覆写 `isClientAuthoritative()` 返回 false(原版 GameTest 的模拟玩家同此),原来的 `isLocalPlayer` 覆写去掉。她驾驶的船与马、她自己的落地与摔伤结算都在服务端跑。
- ❗ 每刻开头的小速度归零:玩家的水平速度按整体看(`horizontalDistanceSqr() < 9.0E-6` 两个分量一起归零),不再逐分量比 0.003;竖直照旧。寻路的 `Kinematics.settle`(创造飞行与滑翔的逐刻步进)跟着改,否则 `gliding_follows_the_stepper_tick_by_tick` 在侧向残速刚小于 0.003 的那一刻对不上。
- `getRespawnPosition` → `getRespawnConfig`(重生事件判有没有重生点);`VillagerData.level()`;`Bees` 是记录,蜂数读 `bees().size()`;锻造的基底槽是必有的 `Ingredient`(模板、附加槽仍是 Optional),配方的产物是 `TransmuteResult`;`EntityCollisionContext` 构造多一个 `placement` 布尔(寻路问的是走动,给 false)。
- `Inventory` 的构造要一份 `EntityEquipment`(单测里 `new Inventory(null, new EntityEquipment())`)。

**客户端**:`ClickEvent`/`HoverEvent` 是接口,用 `CopyToClipboard`、`RunCommand`、`ShowText`、`OpenUrl(URI)`;聊天面板点链接先过原版对不可信网址的校验(`Util.parseAndValidateUntrustedUri`,只认 http/https),过不了的和原版一样记一条错误、不打开。`DynamicTexture` 带调试名(皮肤预览用它的资源名)。`ClientInput` 的移动意图是受保护的 `moveVector`:转盘算出(左右、前后各 ±1/0 再 `normalized()`),`MixinKeyboardInput` 写回。

**GameTest 登记层**:和 1.21.8 用同一套(都是 1.21.5 起的数据驱动框架),放在 numen-api 的 GameTest 夹具里,不另起模块。用例照旧挂注解,注解换成夹具自己的 `com.dwinovo.numen.api.gametest.GameTest`、`BeforeBatch`、`AfterBatch`、`GameTestGenerator`,读成 `TestFunction`;原版从数据包读完测试环境、测试实例两个注册表还没冻结时(`GameTestRegistrationMixin` 挂在 `RegistryDataLoader.loadContentsFromManager` 尾),`GameTestRegistration` 每批登记一个 `NumenTestEnvironment`、每条用例一个 `NumenTestInstance`(直接持有用例体;原版的 `FunctionGameTestInstance` 按冻结了的 `TEST_FUNCTION` 注册表取,模组轮不上)。加载器只登记这两个类型(NeoForge 的 `RegisterEvent`、Fabric 的 `Registry.register`)。另几处:
- 测试环境的 `setup` 先定原版测试服原来自带的世界规则(不刷怪、不换天气、随机刻 0、火不蔓延、晴天),再跑这一批的批前方法;`teardown` 跑批后方法。
- 原版按测试环境分批用的散列表以环境对象身份为键,每次开服批次先后不同:`GameTestBatchOrderMixin` 改成按登记先后。`GameTestSelectionMixin` 只跑我们登记的(原版数据包自带的 `minecraft:always_pass` 不跑、不计数)。
- 场地:摆结构前照 1.21.5 以前清地(`StructureSiteClearMixin`:内容最低一层下面一层空气、再往下石头);围栏只围四面和顶、不在内容底下铺屏障(`StructureBoundaryMixin`);强制加载区块后就地生成周围两圈的钩子改挂 `TestInstanceBlockEntity.forceLoadChunks`。相对坐标的基准是内容原点的正下方(`GameTestHelperOriginMixin` 换成 `getTestOrigin().below()`;1.21.4 那一版换的是结构方块,1.21.5 没有结构方块了),模板不动。
- 断言消息要 `Component`、`GameTestAssertException` 要刻数:用例与夹具一律经 `Checks`(`assertTrue/assertFalse/fail(helper, 文字)`、没有 helper 处抛 `Checks.failure(文字)`)。
- 原版的用例计时器从不启动(`GameTestInfo.getRunTime` 总是 0):`[numen-gametest-ticks]` 那一行的墙钟毫秒由 `TestTicks` 在用例开始时自己记。
- 寻路夹具 `TestBody` 建连接时 `SERVERBOUND_TEMPLATE.bind(decorator, listener)`(1.21.5 起绑协议要带上下文)。

**端到端**:聊天与签名指令包多一个"已读消息表"的校验字节;协议客户端不确认任何签名消息,照原版客户端对空表算出的值发 1。MCProtocolLib 的 1.21.5 构建(正式版与快照)带的还是 Adventure 4.17,读不懂 1.21.5 的组件形状,点击事件被当未知字段丢掉(征询消息读成不可点):e2e 里把 `adventure-text-serializer-gson`、`adventure-text-serializer-json-legacy-impl` 提到 4.21.0(两种形状都认)。

**MixinExtras**:专用服实测 NeoForge 21.5.97 自带 0.5.3,Fabric loader 0.18.1 自带 0.5.0,`@WrapMethod`(要 ≥ 0.4)两边都有,不内嵌。

**插件**:Curios(NeoForge,`11.0.1+1.21.5`)、Litematica(Fabric `0.22.5`/MaLiLib `0.24.3`;NeoForge 上是 Forgematica)、JEI(`21.4.0.27`,只有 NeoForge 构建,只接 NeoForge)。Litematica 0.22 的文件参数与返回值都换成 `Path`(`Preview`、`Projections`)。车万女仆、YSM、森罗物语、FTB Quests、KubeJS 没有 1.21.5 的构建,都不带。


---

## 1.21.5 → 1.21.8
<!-- 约 24 文件 -->
_待移植时填写_

## 1.21.8 → 1.21.10
_待移植时填写_

## 1.21.10 → 1.21.11
_待移植时填写_

## 1.21.11 → 26.1.2
_待移植时填写_
