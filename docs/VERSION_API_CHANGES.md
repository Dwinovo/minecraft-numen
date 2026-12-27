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

## 1.21.1 → 1.21.4

本分支(`1.21.4`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异处与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。下面逐类记 1.21.2 ~ 1.21.4 的差异与当前的写法。

### 注册表 ❗
- `BuiltInRegistries.X.get(ResourceLocation)` → `getValue(id)`;`registry.get(id)` 现在返回 `Optional<Holder.Reference>`。
- `registryAccess().registryOrThrow(key)` → `lookupOrThrow(key)`;`getHolderOrThrow` → `getOrThrow`;`Registry.getTag(TagKey)` → `get(TagKey)`;`Registry.getTagNames()` → `getTags()`(流里每项是 `HolderSet.Named`,键取 `key()`);`Registry.asLookup()` 没了(注册表自己就是 `HolderLookup`)。`Registry.holders()` → `listElements()`。
- `RegistryDataLoader.load` 吃 `List<RegistryLookup<?>>`;`Structure.generate` 首参要 `Holder<Structure>`;`DirectionProperty` 没了,朝向属性是取值为 `Direction` 的 `EnumProperty`。

### 配方 ❗
- `level.getRecipeManager()` → `level.recipeAccess()`(`ServerLevel` 上是 `RecipeManager`,客户端是 `RecipeAccess`);`byKey` 吃 `ResourceKey<Recipe<?>>`(`ResourceKey.create(Registries.RECIPE, id)`);`RecipeHolder.id()` 是 `ResourceKey`,要字符串得 `.id().location()`(直接 `toString()` 编得过、值错)。
- 配料表一律 `placementInfo().ingredients()`,摆不进格的是 `isImpossibleToPlace()`;`Ingredient.getItems()` → `items()`(`Stream<Holder<Item>>`);`Ingredient.EMPTY` 没了(shaped 的空格位是 `Optional.empty()`);锻造三个槽是 `Optional<Ingredient>`,认东西用 `Ingredient.testOptionalIngredient`。
- 熔炼 / 切石 `input()`、`cookingTime()`(`AbstractCookingRecipe` 继承 `SingleItemRecipe`)。
- `Recipe.getResultItem` 没了:配方书与探针(`RecipeBook`、`RecipeProbe`)读配方的展示 `recipe.display()` 里产出那格 `result().resolveForFirstStack(ContextMap)`(`SlotDisplayContext`),模组配方同样走这条。
- 料位写法(标签名、候选清单)读 `Ingredient.display()`:标签是 `SlotDisplay.TagSlotDisplay`,候选用 `resolveForStacks(ContextMap)`(`RecipeBook.describeIngredient`)。
- 配方 JSON 的料写字符串(`"minecraft:coal"`、`"#minecraft:planks"`),带组件的自定义料 NeoForge 认 `neoforge:ingredient_type`、Fabric 认 `fabric:type`(GameTest 的 `numen_gametest` 配方两个键都写)。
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
- 🔁 `GuiGraphics.enableScissor` 自己把矩形经位姿换成界面像素,而且宽高朝下取整(位姿带小数缩放时右、下两条边少一个像素):`Scissors.enable` 照旧自己换算并朝外取整,交给它时位姿先归一。
- 🔁 每种绘制类型开画前把自己的画布绑回来(`RenderStateShard.MAIN_TARGET` 绑主画布):离屏画(`Layer`、看一眼的画布)时字、色块、区块层、实体一冲出去就落回屏幕。离屏的那张记在 `OutputTarget`,`MixinRenderType` 在 `RenderType.draw` 里把它绑回去。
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
- Litematica / MaLiLib 从 Modrinth maven 取,`gradle.properties` 里写的是版本 id。

### GameTest
- `GameTestHelper.absolutePos` 从内容原点起算(1.21.1 从内容下面一格的结构方块起算)。模板不动,由测试夹具的 `GameTestHelperOriginMixin` 把换算坐标的四处(`absolutePos`、`relativePos`、`absoluteVec`、`relativeVec`)起点换回结构方块,场地与坐标都与 1.21.1 一模一样。给模板垫层的做法实测与 1.21.1 不等价(地板变两层或地板下的空格没了)。
- 冻结注册表拒绝直写标签:夹具(`ThrowawayTagTestSupport`、`GateTerrainTest`、pathing 的 `Vanilla`)改走 `Registry#prepareTagReload(new TagLoader.LoadResult<>(key, tags)).apply()`,它整体换掉标签集,所以"清空"也写成空 map。
- `DimensionDataStorage.save()` → `saveAndJoin()`;`EntityType.create(level)` 补 `EntitySpawnReason`;木船 `EntityType.OAK_BOAT` + `moveTo`,身体状态里 `riding` 写的是 `oak_boat@…`(1.21.1 是 `boat@…`)。
- 寻路 `StrideControl`:脚已经不比落点低就不再起跳(1.21.4 上日式小屋用例稳定复现;共用代码里的缺口,不是 1.21.4 的物理差异)。

### 插件
本分支带 Curios(NeoForge,`10.0.1+1.21.4`)、Litematica(Fabric `0.21.7` / MaLiLib `0.23.5`;NeoForge 上是 Forgematica,最低版本 `0.2.1`)、JEI(`20.0.0.4`,只有 NeoForge 构建,所以只接 NeoForge)。车万女仆、YSM、森罗物语没有 1.21.4 版;FTB Quests 的 maven 没有 2104;KubeJS 的 maven 从 2101 直接到 26.1:都不带。JEI 20 的类别类型是 `IRecipeType`,配方的工作台查 `createCraftingStationLookup`。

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
