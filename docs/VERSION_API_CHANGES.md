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
`Registry.holders()` → `listElements()`(注册表自己就是 `HolderLookup`)。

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
- 🔁 `GuiGraphics.enableScissor` 自己把矩形经位姿换成界面像素,而且宽高朝下取整(位姿带小数缩放时右、下两条边少一个像素):`Scissors.enable` 自己换算并朝外取整,交给它时位姿先归一。
<!-- TODO: 实际移植时把每个渲染 API 变动写到这里 -->

### 其它
`BlockDigger`、`NavSnapshot`、`CachedNavView`、`ScanBlocksJob`、`EquipCompanionTask`、
`ShootCompanionTask`、`EatCompanionTask`、`InteractAtTaskRecord` 有零星签名微调（各 1–4 行）。
<!-- TODO: 移植时确认并记录 -->

---

## 1.21.4 → 1.21.5

本分支(`1.21.5`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。下面逐类记 1.21.5 相对 1.21.4 的差异与当前的写法;1.21.1 到 1.21.4 的差异(注册表、配方、高度方向、玩家与服务端、客户端渲染)见上一节,这里不重复。

### 存档与 NBT ❗
- `SavedData` 成了 codec 化的 `SavedDataType`(`new SavedDataType<>(名字, 构造器, CODEC, DataFixTypes.SAVED_DATA_RANDOM_SEQUENCES)`,`getDataStorage().computeIfAbsent(TYPE)`),`save()/load()` 重写与 `SavedData.Factory` 没了:`PermissionStore`、`NavClock`(不落盘,编解码器是 `Codec.unit`)。单测对着包内可见的编解码器往返;"读不懂退回空的"由原版存储层兜(`resultOrPartial` 记错误,`computeIfAbsent` 落回构造器),编解码器只许返回 error、不许抛。
- `CompoundTag` / `ListTag` 的读取全部 Optional 化:`getInt(k)` → `getIntOr(k, 缺省)`,`getCompound(k)` → `getCompoundOrEmpty(k)`,`getList(k, 类型)` → `getListOrEmpty(k)`(不再按元素类型筛,逐个 `instanceof` 挡一手),`getAllKeys()` → `keySet()`,`Tag.getAsString()` → `asString()`(Optional),`contains(k, TAG_X)` 没了,改判 `getX(k).isPresent()`;`getString(k)` 也返 Optional(`getStringOr`)。**坑**:`"x".equals(tag.getString(k))` 照样编得过、值恒假,GameTest 里读 NBT 的比较要逐处核。
- 存档里的 UUID 走 `output.store(键, UUIDUtil.CODEC, uuid)` / `input.read(键, UUIDUtil.CODEC)`(`NumenPlayer`),写的格式与 `putUUID` 相同。`LegacySavedData`、`PermissionLegacy`、`TimerLegacy` 读旧存档的几处同按上面的读法。

### 玩家、背包与实体 ❗
- `Inventory` 的 `items` / `selected` / `offhand` 私有化:`getNonEquipmentItems()`、`getSelectedSlot()` / `setSelectedSlot()` / `getSelectedItem()`、副手 `setItem(Inventory.SLOT_OFFHAND, …)`。装备在 `EntityEquipment` 里,`LivingEntity.equipment` 与 `Inventory` 共用同一份;`new Inventory(player, new EntityEquipment())`(单测里空壳玩家要把同一个 `EntityEquipment` 同时交给两处)。
- `Entity.moveTo` → `snapTo`;`Level.isDay` / `isNight` → `isBrightOutside` / `isDarkOutside`;`getRespawnPosition` → `getRespawnConfig`(`RespawnConfig`);`Level.getGameRules` 只在 `ServerLevel` 上,取 `body.serverLevel().getGameRules()`;`EntityType.create(level, EntitySpawnReason)` 返回可空,`ServerEntity` 构造器多一个发包回调参。
- 宠物主人:`setOwnerUUID` → `setOwnerReference(new EntityReference<>(uuid))`,`OwnableEntity.getOwnerUUID()` → `getOwnerReference()`(`VanillaOwners`)。`VillagerData` 成记录:`profession()` 是 `Holder`、`level()`,改值 `withProfession(registries, key)` / `withLevel`。`Bees` 是记录(`bees()` 取列表)。猪与马的鞍是装备槽 `EquipmentSlot.SADDLE`,"此刻能备"问 `isEquippableInSlot(new ItemStack(Items.SADDLE), EquipmentSlot.SADDLE)`。
- 武器身份是数据组件 `DataComponents.WEAPON`(`SwordItem` 等工具子类没了);`MobEffects.DIG_SPEED` → `HASTE`、`DIG_SLOWDOWN` → `MINING_FATIGUE`、`MOVEMENT_SPEED` → `SPEED`、`DAMAGE_RESISTANCE` → `RESISTANCE`。
- 载具的服务端权威:服务端问"由不由客户端说了算"是 `isClientAuthoritative()`(`isLocalInstanceAuthoritative` 在服务端就是它取反),控制乘客是玩家就答是。`NumenPlayer` 覆写 `isClientAuthoritative()` 返回 false,她驾驶的船与马、她自己的落地结算都在服务端跑。
- 每刻开头的小速度归零按水平速度整体看(`horizontalDistanceSqr() < 9.0E-6` 两个分量一起归零);寻路的 `Kinematics.settle` 跟着同一判据。
- `ServerLevel.onBlockStateChange` → `updatePOIOnBlockStateChange`(`ServerLevelBlockChangeMixin` 的目标):只在运行期炸(mixin 找不到目标),编译看不出,datagen 一跑就现形。
- `TicketType` 成了不带泛型的记录,`addRegionTicket` → `addTicketWithRadius(类型, pos, 半径)`。
- `EntityCollisionContext` 构造多一个 `placement` 布尔(寻路问的是走动,给 false)。

### 聊天与点击事件 ❗
- `ClickEvent` / `HoverEvent` 是接口:`new ClickEvent.OpenUrl(URI)`、`CopyToClipboard`、`RunCommand`、`ShowText`。聊天面板与房间视图点链接先过原版对不可信网址的校验(`Util.parseAndValidateUntrustedUri`,只认 http/https),过不了的和原版一样记一条错误、不打开。
- 点击事件的 JSON 形状变了:`clickEvent` → `click_event`,`run_command` 的 `value` → `command`。旧形状不会解码失败,只是事件当未知字段被丢掉(GameTest 里"带点击事件的牌子必须拒收"会以"没检测到威胁"的形式变红)。

### 客户端渲染(无头测试看不到,只能真机看)
1.21.5 的渲染换成 GPU 抽象:没有 `GlStateManager`、`BufferUploader.drawWithShader`、`CoreShaders`、`setShader`,着色器、混合与顶点格式都收进代码里定义的 `RenderPipeline`,画一批是"上传顶点 → 开一趟 `RenderPass` → 画",混合方式与"只写不透明度"这类状态是管线的属性。
- `Quads`(`ui/mc`):自己的四边形走原版 `RenderType.draw` 的同一条路——`DefaultVertexFormat.POSITION_TEX_COLOR`、着色器 `core/position_tex_color`(只丢弃全透明的像素)、`getSequentialBuffer` 的索引、`RenderSystem.getDevice().createCommandEncoder().createRenderPass(...)`;着色写在顶点色上(原来是整体着色器颜色),四种混合各一条管线:`OVER`(盖上去)、`PREMULTIPLIED`(`ONE, ONE_MINUS_SRC_ALPHA`,贴回离屏画布)、`ALPHA_ONLY`(`withColorWrite(false, true)`,把矩形内的不透明度写成 1)、`ERASE`(`ZERO, ONE_MINUS_SRC_ALPHA`,擦圆角外面)。贴图是 `GpuTexture`:资源取 `getTextureManager().getTexture(id).getTexture()`,`DynamicTexture(() -> 调试名, NativeImage)`,`setFilter`/`setClamp` 照旧。`RenderSystem.getShaderColor()`(整块画面的淡入淡出,`GuiAlpha`)仍由 `ColorModulator` 乘进去,顶点色里不再乘第二遍。
- 离屏画布:`TextureTarget(名字, w, h, useDepth)`;清屏是命令编码器的 `clearColorAndDepthTextures(颜色纹理, argb, 深度纹理, 1.0)`,没有 `bindWrite`。原版没有"当前画布"这个全局状态,每次绘制都问输出状态要画布(`RenderStateShard.OutputStateShard.getRenderTarget`),所以 `OutputTarget`(`client/render`)记着"此刻离屏画着哪一张",`MixinOutputStateShard` 在那一个口子上换;我们自己的 `Quads` 直接问 `OutputTarget.current()`。`Layer`(整块界面的离屏合成)与看一眼的画布(`ClientScenePainter`)都经它。
- 看一眼:画布清成背景色用 `ARGB.colorFromFloat`;读回是 `Screenshot.takeScreenshot(画布, 回调)`(回调里拿 `NativeImage`;回调排在显卡那头,之后某一帧才到,所以画这一段交回的是一个 future,画布留到像素到手再放);`SceneLabels` 清深度是 `clearDepthTexture`;区块层仍是 `RenderType.draw(MeshData)`,画进 `OutputTarget`。
- 方块出网格:`BlockStateModel.collectParts(随机, 部件表)` + `BlockRenderDispatcher.renderBatched(状态, 位置, 视图, 位姿, 缓冲, 是否剔面, 部件表)`,层由 `ItemBlockRenderTypes.getChunkRenderType(状态)` 定(Fabric,`FabricBlockMeshing`);NeoForge 的模型数据类搬到 `net.neoforged.neoforge.model.data.ModelData`,部件按模型数据收集 `collectParts(视图, 位置, 状态, 随机, 部件表)`,每个部件自报画在哪一层,`renderBatched` 吃一个"层 → 缓冲"的函数(`NeoForgeBlockMeshing`;模型数据取方块实体的快照,经一个只改 `getModelData` 的视图交给模型)。
- `SceneLevel` 继承 `Level`:`playSeededSound` / `levelEvent` 的"谁发的"参数是 `Entity`(不再是 `Player`);`setMapData`、`getFreeMapId` 没了。
- `DynamicTexture` 带调试名;`ClientInput` 的移动意图是受保护的 `moveVector`:转盘算出(左右、前后各 ±1/0 再 `normalized()`),`MixinKeyboardInput` 写回。
- 玩家模型的气泡仍挂在 `LivingEntityRenderer.render(LivingEntityRenderState, …)`,`PlayerRenderState.id` 取回本体。

### NeoForge
- 模组总线与游戏总线在 21.5.97 上仍是两条(`RegisterKeyMappingsEvent` 是 `IModBusEvent`,`NeoForge.EVENT_BUS` 还在),`NumenNeoForgeClient` 与 `NumenMod` 照旧分别向 `modBus` / `NeoForge.EVENT_BUS` 注册;`@EventBusSubscriber(bus = …)` 标了待删,两个 `DataGenerators` 不再写 `bus`。
- 没有公开的 `common.data.ItemTagsProvider`,物品标签走原版的 `ItemTagsProvider`(`ModItemTagsProvider`)。
- MixinExtras:`@WrapMethod` 要 ≥ 0.4。NeoForge 21.5.97 自带 0.5.3(datagen 日志 `MixinExtrasServiceImpl(version=0.5.3` 实证),Fabric loader 自带 0.5.0,够用,不内嵌。
- `ConfigSync.syncPendingConfigs` 对"非内存连接上的真玩家"要求配置阶段登记过待同步表,没有就抛。GameTest 里的在场主人 `OwnerLine` 与评测里模拟主人的连接是没走配置阶段的 mock 连接,覆写 `isMemoryConnection()` 为真(没有网线,正是"和自己同步"那一支)。

### 构建与依赖 📦
- `gradle.properties`:`minecraft_version=1.21.5`、`[1.21.5, 1.21.6)`、`neo_form_version=1.21.5-20250325.162830`、Fabric API `0.119.6+1.21.5`、NeoForge `21.5.97`。
- 运行时库跟游戏走:Gson 2.11.0、slf4j-api 2.0.16(Gson 的 POM 依赖 `error_prone_annotations`,开发期类路径上会和 NeoForge 带的那份撞名,所以声明时排除,`ai`、`store`、`mcp` 三处)。
- e2e 的客户端协议库是 MCProtocolLib `1.21.5-1`。它带的 Adventure 是 4.17,不认 1.21.5 的组件形状(`click_event`、`run_command` 的 `command`),点击事件被当未知字段丢掉、可点的消息读成不可点:`adventure-text-serializer-gson`、`adventure-text-serializer-json-legacy-impl` 提到 4.21.0(两种形状都认)。
- Litematica 0.22 的文件参数与返回值都换成 `Path`(`Preview`、`Projections`)。

### GameTest
- 原版不再有 `@GameTest` / `@BeforeBatch` / `@GameTestHolder`,用例成了 `minecraft:test_instance` 注册表里的数据条目。登记层放在 numen-api 的 GameTest 夹具里:用例挂夹具自己的 `com.dwinovo.numen.api.gametest.GameTest`、`BeforeBatch`、`AfterBatch`、`GameTestGenerator`,读成 `TestFunction`;原版从数据包读完测试环境、测试实例两个注册表、还没冻结时(`GameTestRegistrationMixin` 挂在 `RegistryDataLoader.loadContentsFromManager` 尾),`GameTestRegistration` 每批登记一个 `NumenTestEnvironment`、每条用例一个 `NumenTestInstance`(直接持有用例体;原版的 `FunctionGameTestInstance` 按冻结了的 `TEST_FUNCTION` 注册表取,模组轮不上)。加载器只登记这两个类型(NeoForge 的 `RegisterEvent`、Fabric 的 `Registry.register`);加载器自己的用例(握手)经 `GameTestSuites.loaderTests`。
- 测试环境的 `setup` 先定原版测试服原来自带的世界规则(不刷怪、不换天气、随机刻 0、火不蔓延、晴天),再跑这一批的批前方法;`teardown` 跑批后方法。1.21.5 的默认环境是空的:不停随机刻,耕地会失水、草皮会退化成泥土(日式小屋 5857 格同时就位永远等不到)、火会蔓延。
- 原版按测试环境分批用的散列表以环境对象身份为键,每次开服批次先后不同:`GameTestBatchOrderMixin` 改成按登记先后。`GameTestSelectionMixin` 只跑我们登记的(原版数据包自带的 `minecraft:always_pass` 不跑、不计数)。
- 场地:摆结构前清地(`StructureSiteClearMixin`:内容最低一层下面一层空气、再往下石头);围栏只围四面和顶、不在内容底下铺屏障(`StructureBoundaryMixin`);强制加载区块的钩子在 `TestInstanceBlockEntity.forceLoadChunks`(`StructureChunksMixin`)。相对坐标的基准是内容原点的正下方(`GameTestHelperOriginMixin` 换成 `getTestOrigin().below()`;1.21.5 没有结构方块了),模板不动。
- 断言消息要 `Component`、`GameTestAssertException(Component, int 刻)`:用例与夹具一律经 `Checks`(`assertTrue` / `assertFalse` / `fail(helper, 文字)`,没有 `helper` 处抛 `Checks.failure(文字)`)。
- 木船是 `EntityType.OAK_BOAT`(`create(level, EntitySpawnReason)` + `snapTo`),身体状态里 `riding` 写的是 `oak_boat@…`(1.21.1 是 `boat@…`)。
- 原版的用例计时器从不启动(`GameTestInfo.getRunTime` 总是 0):`[numen-gametest-ticks]` 那一行的墙钟毫秒由 `TestTicks` 在用例开始时自己记。
- 寻路夹具 `TestBody` 建连接时 `SERVERBOUND_TEMPLATE.bind(decorator, listener)`(绑协议要带上下文)。
- 模板里的 `DataVersion` 不必重盖,`readStructure` 会走修数据器正向修到当前版本。

### 插件
本分支带 Curios(NeoForge,`11.0.1+1.21.5`)、Litematica(Fabric `0.22.5` / MaLiLib `0.24.3`,从 Modrinth maven 取;NeoForge 上是 Forgematica,最低版本 `0.3.1`)、JEI(`21.4.0.27`,只有 NeoForge 构建,只接 NeoForge)。车万女仆、YSM、森罗物语、FTB Quests、KubeJS 没有 1.21.5 的构建,都不带。

## 1.21.5 → 1.21.8
<!-- 约 24 文件 -->
_待移植时填写_

## 1.21.8 → 1.21.10
_待移植时填写_

## 1.21.10 → 1.21.11
_待移植时填写_

## 1.21.11 → 26.1.2
_待移植时填写_
