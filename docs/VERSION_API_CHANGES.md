# Minecraft 版本间 API 变动记录（移植手册）

Numen 采用**分支即版本**模型：每个受支持的 MC 版本一条分支（`1.21.1`、`1.21.4`、…、`26.1.2`、`26.2`、`26.3`），
Fabric + NeoForge 同源。向上移植（把低版本分支的代码搬到高版本）时，绝大多数改动是
**机械的映射/签名替换**——本文件逐版本记录这些 MC/loader API 变动，作为移植配方。

> 规则：每完成一档移植（`A → B`），把这一档碰到的**每一个** API 变动追加到对应小节。
> 宁可啰嗦：一条记录省下的是下一个人（或下一个 MC 版本）重新踩坑的时间。

约定：
- ❗ = 编译期会直接报错的破坏性变更；🔁 = 行为/语义变化需留意；📦 = 构建/依赖（gradle.properties 等）。
- 代码示例用 `旧 → 新`。

---

## 版本阶梯

`1.20.1 → 1.20.2 → 1.20.4 → 1.20.6 → 1.21.1 → 1.21.4 → 1.21.5 → 1.21.8 → 1.21.10 → 1.21.11 → 26.1.2 → 26.2 → 26.3 → 26.4`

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
- 原版的用例计时器从不启动(`GameTestInfo.getRunTime` 总是 0):`[numen-gametest-ticks]` 那一行的墙钟毫秒由 `TestTicks` 在用例开始时自己记。
- 寻路夹具 `TestBody` 建连接时 `SERVERBOUND_TEMPLATE.bind(decorator, listener)`(绑协议要带上下文)。
- 模板里的 `DataVersion` 不必重盖,`readStructure` 会走修数据器正向修到当前版本。

### 插件
本分支带 Curios(NeoForge,`11.0.1+1.21.5`)、Litematica(Fabric `0.22.5` / MaLiLib `0.24.3`;NeoForge 上是 Forgematica,没接)、JEI(`21.4.0.27`,只有 NeoForge 构建,只接 NeoForge)。车万女仆、YSM、森罗物语、FTB Quests、KubeJS 没有 1.21.5 的构建,都不带。


## 1.21.5 → 1.21.8

本分支(`1.21.8`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。跨过 1.21.6、1.21.7,下面记 1.21.8 相对 1.21.5 的差异与当前的写法;1.21.4 到 1.21.5 的差异见上一节。构建旋钮:MC `1.21.8`、范围 `[1.21.8, 1.21.9)`、NeoForm `1.21.8-20250717.133445`、Fabric API `0.136.1+1.21.8`、NeoForge `21.8.47`、curios `12.0.0+1.21.8`、litematica `0.23.7` / malilib `0.25.7`、JEI `24.2.0.6`(`createRecipeCatalystLookup`)。端到端那一层要把 Gson 钉到原版用的 `2.11.0`(`GsonHelper` 用到 `Strictness`),netty 与 slf4j 的钉法不变(钉到 4.1.118 会去 minecraft 库站找不存在的 riscv64 本地库)。

### 存档与连接 ❗
- 实体、方块实体的存读换成 `ValueOutput` / `ValueInput`:`addAdditionalSaveData(ValueOutput)`、`readAdditionalSaveData(ValueInput)`(都是 `protected`),`output.store(键, CODEC, 值)` / `input.read(键, CODEC)`,`getIntOr` / `getStringOr` 一类带缺省的读法(`NumenPlayer`、`CompanionFactory`、单测的 `VanillaOwnersTest`)。`PlayerList.load(player)` 多一个 `ProblemReporter.DISCARDING`。
- 手上只有 NBT 要读成实体 / 方块实体时现包一层:`TagValueInput.create(ProblemReporter.DISCARDING, registries, tag)`(`FabricBlockEntityUpdateTag`、`NeoForgeBlockEntityUpdateTag`;`loadWithComponents(ValueInput)`、NeoForge 的 `handleUpdateTag(ValueInput)`)。
- `ServerPlayer.server` 私有化:取 `player.level().getServer()`;`serverLevel()` → `level()`(协变返回 `ServerLevel`)。
- 发包回调 `PacketSendListener` → `io.netty.channel.ChannelFutureListener`(`TestBody` 的假连接)。同一处里 `Connection` 的简单名会解析到别的接口,用全名 `net.minecraft.network.Connection`。
- NeoForge 的 `ServerEntity.sendPairingData` 收 `Consumer<Packet<? super ClientGamePacketListener>>`,`NeoForgeEntityPairing` 直接把传进来的 `out` 交下去。客户端发包用 `ClientPacketDistributor.sendToServer`(`NeoForgeNetworkChannel`)。`RenderLevelStageEvent` 按阶段分成子事件:`onRenderLevel(RenderLevelStageEvent.AfterTranslucentBlocks)`。模组总线与游戏总线在 21.8 上仍是分开的,各自登记。
- 数据生成:Fabric 的标签用 `valueLookupBuilder(key)`(旧 `getOrCreateTagBuilder` 没了);NeoForge 的物品标签提供者是 `net.neoforged.neoforge.common.data.ItemTagsProvider`(三参构造)。
- `SharedConstants.getCurrentVersion().dataVersion().version()` / `.name()`(`RegionWorld`)。

### 默认按键 🔁
1.21.6 起原版把「快捷操作」绑在 G 上,伙伴名册的默认键改为 N(`NumenKeys.OPEN_ROSTER`)。带维度的 `ServerPlayer.teleportTo(level, x, y, z, 相对集合, yaw, pitch, 布尔)` 末尾多一个 `setCamera` 布尔(`BrainGameTests` 里给 true)。

### 客户端渲染:延迟渲染 ❗❗ 渲染第三震
`GuiGraphics` 不再即时画:每个元素是一个 `GuiElementRenderState`(`buildVertices(VertexConsumer, float z)`、`pipeline()`、`textureSetup()`、`scissorArea()`、`bounds()`),经 `guiRenderState.submitGuiElement` 收进 `GuiRenderState`,帧末由 `GuiRenderer` 按**包围盒重叠**排成节点再批画——**不再按 Z 排序**,所以 `NumenScreen` 的 `Z_LAYER` 平移全删了(层次靠提交顺序与包围盒)。`g.flush()` 没了;`g.pose()` 是 `Matrix3x2fStack`:

```java
pose().pushPose()/popPose()       → pose().pushMatrix()/popMatrix()
pose().translate(x, y, z)         → pose().translate(x, y)         // 2D
pose().scale(kx, ky, kz)          → pose().scale(kx, ky)
pose().last().pose().m30()/m31()  → pose().m20()/m21()            // 平移分量
g.blit(RenderType::guiTextured, …) → g.blit(RenderPipelines.GUI_TEXTURED, …)
g.renderTooltip(…)                → g.setTooltipForNextFrame(…)
```

自己的几何一律做成 `GuiElementRenderState` 提交,不再「flush 后自开 RenderPass」:
- `Quads`(`client/ui/mc`)是我们的四边形元素 `Batch`:捕获当时的 `new Matrix3x2f(g.pose())` 与 `GuiParts.scissor(g)`,`bounds()` = 四边形外接框经 pose 变换后与裁剪框相交,`end()` 提交。四条自建管线 `OVER`、`PREMULTIPLIED`、`ALPHA_ONLY`、`ERASE`(`RenderPipeline.builder()`,着色器 `core/position_tex_color`,uniform `DynamicTransforms` + `Projection`,`Sampler0`,不测深度、不剔面)。
- 裁剪框:`ScissorStack` 在 `GuiGraphics` 里私有且类型包内可见,不碰它;`MixinGuiGraphics` 用 `@ModifyExpressionValue` 挂在 `enableScissor` 里的 `ScissorStack.push(...)`(返回 `ScreenRectangle`)与 `disableScissor` 里的 `pop()` 上,在自己的 `Deque<ScreenRectangle>`(`@Unique`)里镜像进出,`implements GuiScissor`(接口放在 `ui/mc`,mixin 包里只能放 `@Mixin` 类与接口)。
- 不透明度:`GuiAlpha`(`set` / `get` / `apply(argb)`,另有 `setDim` 乘到 rgb 上)。`MixinGuiGraphics` 在 `submitColoredRectangle`、`drawString(FormattedCharSequence)`、`submitBlit` 三处用 `@ModifyVariable` 乘上去;准星用反色混合、alpha 无效,所以 `MixinGuiCrosshair` 走 `setDim`。
- 矢量贴图 `VectorTextures.releaseAll`:帧里提交的元素在帧末才画,贴图不能当场 `release`,改 `mc.schedule(...)`(`Minecraft.tell` 在 1.21.8 不存在)延后释放。

### 离屏层 `Layer`(面板的圆角、不透明度、裁剪)
对外接口不变:`begin(g)`、`end(g, x, y, w, h, radius, alpha)`、`cancel(g)`,`NumenScreen` 的调用方式不变。新实现是真离屏、与 1.21.1 逐像素一致:
1. `begin`:清空自己的 `TextureTarget("numen_layer")`,把 `g` 的 `guiRenderState` 换成 Layer 私有的一份(`GuiGraphicsAccessor`:`numen$state()` 取、`@Mutable` 的 `numen$setState` 换;字段是 `final`)。层里画的所有东西就收进私有状态。
2. `end`:按 `PixelGrid` 对齐,往私有状态里再加圆角的 `ALPHA_ONLY` 与 `ERASE` 四边形(切角),然后用 Layer 自己的嵌套 `GuiRenderer` 画私有状态到离屏贴图:`LayerTarget.set(target)` → `renderer.render(fog NONE)` → finally `LayerTarget.set(null)`;嵌套渲染器的画布靠 `MixinGuiRenderer`(`@ModifyExpressionValue` 挂在 `GuiRenderer.draw` 里 `Minecraft.getMainRenderTarget` 的调用上,`LayerTarget.current()` 有就用它)。画完恢复原状态,再把离屏贴图以 `PREMULTIPLIED` 四边形(v 翻转)提交回主状态,不透明度乘在颜色上。
3. 嵌套的 `GuiRenderer` 构造器的最后一个参数是画中画渲染器的列表:原版是 `List<PictureInPictureRenderer<?>>`、字段 `pictureInPictureRenderers`,NeoForge 换成 `List<PictureInPictureRendererRegistration<?>>`、字段 `pictureInPictureRendererPools`。面板里不画画中画,给空列表,两个加载器都认;公共代码里的访问器不能指这个字段,NeoForge 上找不到会在启动时崩。
4. `GuiRenderer.render(GpuBufferSlice fog)` 末尾会重置它的状态;雾用一份私有的 `FogRenderer` 取 `FogMode.NONE`。

mixin 的写法教训(Fabric datagen 的客户端运行是唯一能暴露的地方):`@Accessor` 的返回类型必须与字段描述符**逐字相同**(包内可见的类型不能用 `Object` 代);MixinExtras 的 `@ModifyExpressionValue` / `@WrapOperation` 的签名同样要精确。都用能与别的模组共存的挂法,不用 `@Redirect` / `@Overwrite`。

### 看一眼的场景画图
离屏画布不再靠 `OutputTarget` + `MixinOutputStateShard`(都删了):`RenderSystem.outputColorTextureOverride` / `outputDepthTextureOverride` 设成场景的 `TextureTarget` 的两张图,画完在 finally 里清掉;`RenderType.draw` 遵守这两个覆盖。
- 区块层:`RenderType.chunkBufferLayers` 没了,成了 `ChunkSectionLayer`(`pipeline()`、`textureView()`、`label()`);`SectionBufferBuilderPack.buffer(ChunkSectionLayer)`;`ItemBlockRenderTypes.getRenderLayer(fluid)` / `getChunkRenderType(state)` 返回它。`ClientScenePainter` 的 `Meshed.draw(ChunkSectionLayer, TextureTarget)` 自开 `RenderPass`:管线、`Sampler0` 取 `layer.textureView()`、`Sampler2` 取光照贴图、`DynamicTransforms`,`drawIndexed(0, 0, 数量, 1)`。
- 投影、雾、光:`RenderSystem.setProjectionMatrix(GpuBufferSlice, ProjectionType)`,缓冲由 `PerspectiveProjectionMatrixBuffer(名字).getBuffer(Matrix4f)` 给(用完 `close`);雾与光是 `RenderSystem.setShaderFog / setShaderLights(GpuBufferSlice)`,先存主画面的、画完在 finally 里放回;光照 `game.gameRenderer.getLighting().updateLevel(...)` + `setupFor(Lighting.Entry.LEVEL)`;空雾 `new FogRenderer().getBuffer(FogMode.NONE)`。
- `SceneLabels`(标代号)不再借 `GuiGraphics`:色块与引线写进 `BufferBuilder`(`POSITION_COLOR`)走 `RenderType.debugQuads().draw(mesh)`,字用 `font.drawInBatch` 写进游戏的 `bufferSource`,正交投影同样来自 `PerspectiveProjectionMatrixBuffer`,清深度用 `outputDepthTextureOverride`。字那一批要趁这份投影还在就 `endBatch` 画出去:留到投影放回之后才画,底板上没有字。
- `IBlockMeshing` / `NeoForgeBlockMeshing` 收 `Function<ChunkSectionLayer, VertexConsumer>`(NeoForge 的 `renderBatched` 有这个重载);`Screenshot.takeScreenshot(target, 回调)`;`DynamicUniforms.writeTransform(...)`。

### 其余
- 头顶气泡挂 `MixinLivingEntityRenderer`(`PlayerRenderer` 的 mixin 删了);`ToastComponentAccessor` → `ToastManagerAccessor`。
- 寻路夹具的 `TestBody` 建连接时 `SERVERBOUND_TEMPLATE.bind(decorator, listener)`(绑协议要带上下文,1.21.5 起)。

### 插件
本分支带 Curios(NeoForge)、Litematica(Fabric;NeoForge 上是 Forgematica,没接)、JEI(只有 NeoForge 构建,只接 NeoForge)。车万女仆、YSM、森罗物语、FTB Quests、KubeJS 没有 1.21.8 的构建,都不带。

### 只在真机客户端才能目视验证的部分
`Layer` 的离屏合成(圆角、不透明度)、`MixinGuiRenderer` 与 `GuiGraphicsAccessor`在真实 GUI 帧里的生效、`Quads` 的四条自建管线、淡入淡出与准星压暗、看一眼的画图与标代号。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。


## 1.21.8 → 1.21.10

本分支(`1.21.10`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。跨过 1.21.9,下面记 1.21.10 相对 1.21.8 的差异与当前的写法;1.21.5 到 1.21.8 的差异见上一节(延迟渲染的 `Layer`、`MixinGuiRenderer`、借表、裁剪镜像在本档原样成立,只有嵌套 `GuiRenderer` 的构造器变了,见下)。构建旋钮:MC `1.21.10`、范围 `[1.21.10, 1.21.11)`、NeoForm `1.21.10-20251010.172816`、Fabric API `0.138.4+1.21.10`、NeoForge `21.10.64`、curios `13.0.0+1.21.10`、litematica `0.24.9` / malilib `0.26.7`、JEI `26.3.0.31`。

### 客户端输入 ❗
```java
keyPressed(int, int, int)             → keyPressed(KeyEvent)                    // event.key()/scancode()/modifiers()
keyReleased(int, int, int)            → keyReleased(KeyEvent)
charTyped(char, int)                  → charTyped(CharacterEvent)               // (char) event.codepoint()
mouseClicked(double, double, int)     → mouseClicked(MouseButtonEvent, boolean) // event.x()/y()/button()
mouseReleased(double, double, int)    → mouseReleased(MouseButtonEvent)
mouseDragged(double,double,int,double,double) → mouseDragged(MouseButtonEvent, double, double)
mouseScrolled(double,double,double,double)    → 不变
KeyMapping.matches(int, int)          → KeyMapping.matches(KeyEvent)
```
`NumenScreen`、`CompanionChatScreen`、`CompanionWheelScreen` 方法开头取局部量,方法体与内部分发(`mouseClickedInner`)不动,`super` 透传事件。`NumenScreen` 的坐标换算(`virtual`)有一个收事件、回新事件的重载(`new MouseButtonEvent(x, y, event.buttonInfo())`)。窗口句柄不再是裸 `long`:`window.handle()`、`InputConstants.isKeyDown(Window, int)`(轮盘的物理按键采样)。Fabric `ScreenMouseEvents.allowMouseClick` 的回调是 `(screen, click)`。

### 其它客户端
- 键位分类:`KeyMapping.Category.register(numen_api:companions)`,语言键 `key.category.numen_api.companions`(datagen 语言源与注册两头同改)。
- `PlayerSkin` 迁到 `net.minecraft.world.entity.player`;贴图经 `body().texturePath()`,宽窄经 `model()`(`PlayerModelType.SLIM` / `WIDE`)。
- `GuiElementRenderState.buildVertices(VertexConsumer)` 不再带 z,`addVertexWith2DPose(pose, x, y)` 同(`Quads`)。
- 嵌套 `GuiRenderer` 的构造器是 `(GuiRenderState, BufferSource, SubmitNodeCollector, FeatureRenderDispatcher, List<PictureInPictureRenderer<?>>)`;`Layer` 取 `gameRenderer.getSubmitNodeStorage()` 与 `getFeatureRenderDispatcher()`(两个都是公开的)。
- `ShapeRenderer.renderLineBox` 收 `PoseStack.Pose`(传 `poseStack.last()`)。
- 世界渲染事件不再带相机:同意卡描边与寻路调试线走 `gameRenderer.getMainCamera()`;NeoForge 的阶段事件同。Fabric 的事件搬到 `rendering.v1.world.WorldRenderEvents`,挂 `BEFORE_DEBUG_RENDER`(原版调试线的绘制点),用 `context.matrices()`。
- `SoundEngine` 的钩子:原版 1.21.10 仍没有 `SoundInstance.getStream`(`SoundBufferLibrary.getStream(ResourceLocation, boolean)` 原样),`MixinSoundEngine` 的靶点成立。注意 NeoForge 打过补丁的反编译源会提前带出后续版本的钩子,核对要看原版名。

### 渲染换成提交式管线 ❗
- 实体渲染:`LivingEntityRenderer.render(S, PoseStack, MultiBufferSource, int)` → `submit(S, PoseStack, SubmitNodeCollector, CameraRenderState)`;玩家状态类 `PlayerRenderState` → `AvatarRenderState`。头顶气泡(`MixinLivingEntityRenderer`)挂 `submit` 的 HEAD(插件取消渲染事件时尾部不跑)。
- 几何经 `collector.submitCustomGeometry(poseStack, RenderType, (pose, vc) -> …)`,回调延后执行,参与计算的局部量必须是 final;文字经 `collector.submitText(…)`(字符串先转 `FormattedCharSequence`);广告牌朝向取 `CameraRenderState.orientation`(`SpeechBubbleRenderer`)。
- 看一眼的场景画图(`ClientScenePainter`):方块实体与实体不再即时画。方块实体 `dispatcher.prepare(camera)` → `tryExtractRenderState(blockEntity, 1f, null)` → `submit(state, pose, collector, cameraState)`;实体 `prepare(camera, null)` → `extractEntity(entity, 1f)` → `submit(state, cameraState, dx, dy, dz, pose, collector)`。收集器用游戏自己的 `gameRenderer.getSubmitNodeStorage()`,画的时候 `getFeatureRenderDispatcher().renderAllFeatures()` 再 `buffers.endBatch()`,此刻输出画布是场景的 `TextureTarget`。`CameraRenderState` 手填(`pos`、`blockPos`、`entityPos`、`initialized`、`orientation`)。全亮改在提取出的状态上(`lightCoords = FULL_BRIGHT`),影子清掉 `shadowPieces`(`setRenderShadow` 没了)。画完把两个分发器的相机恢复成主画面的(`prepare(mainCamera, crosshairPickEntity)`、`prepare(mainCamera)`)。
- 取实体的渲染状态(`extractEntity`)时原版按区块读脚下的方块(相机近处的实体要算影子):假世界 `SceneLevel` 的 `ChunkSource.getChunk` 得答得出,回一列自己不存东西、读什么都去问假世界的 `SceneChunk`(`EmptyLevelChunk` 的子类)。回 `null` 的话近处的实体抛异常,画不出来。
- 假世界 `SceneLevel`:`Level.getWorldBorder()` 成了抽象方法,给一个默认的 `WorldBorder`;`explode` 的签名变成 `(…, ParticleOptions small, ParticleOptions large, WeightedList<ExplosionParticleInfo>, Holder<SoundEvent>)`;世界出生点是 `getRespawnData()` / `setRespawnData(RespawnData)`。
- `SceneReader` 里为取实体追踪数据而建的 `ServerEntity`,构造器多了一个 `ServerEntity.Synchronizer`:给一个什么也不发的实现。

### authlib 9 ❗
`GameProfile` 是 record:`getName()/getId()/getProperties()` → `name()/id()/properties()`;带 textures 构造只能 `new GameProfile(uuid, name, new PropertyMap(multimap))`。原地换皮肤(`Companions.refreshSkin`)照原档案抄一份、换掉 textures,整份换到身体上:服务 `IPlayerProfiles`,模组经 `PlayerProfileAccessor`(`@Mutable @Accessor` 写 `Player.gameProfile`)。
`ResolvableProfile` 成了抽象类:构造用 `createUnresolved(name)` / `createResolved(profile)`;没有 `id()`,取 `partialProfile().id()`,没记 UUID 时原版补的是全零或由名字推出的离线 UUID(`VanillaDescribers.head` 据此不报这两种)。

### 服务端与实体 ❗
- `Entity.getServer()` 没了:实体一律 `level().getServer()`(`CommandSourceStack`/`ServerLevel`/事件上的 `getServer()` 还在,别误改)。`server.getSessionService()` → `server.services().sessionService()`;`getProfileCache()` → `services().nameToIdCache()`。
- 身份 `NameAndId`:`ServerOpListEntry`、`ops.remove`、`deop`、`isSingleplayerOwner` 都收它(`new NameAndId(gameProfile)`);`NumenPlayer.profileOf` 返回 `NameAndId`。
- 召唤:`placeNewPlayer` 不再阻塞等区块、不挪出生点、不碰 `.dat`(都搬去只有真实登录走的 `PrepareSpawnTask`)。所以 `MixinPlayerListCompanionSpawn` 与 `NumenPlayer.intendedSpawnPos` 退役,`CompanionFactory` 直接 join。读档 `PlayerList.loadPlayerData(NameAndId)` 拿 `CompoundTag`,自己包 `TagValueInput`。没有存档的新身体,原版不再定朝向(构造生物时掷随机朝向),工厂在 join 后取世界出生点的朝向(`getRespawnData()` 的 yaw/pitch)`snapTo`,有存档的照存档。
- `startRiding(Entity, boolean, boolean emitEvents)`(`NumenPlayer` 覆写与全部调用点);`EntityReference` 构造私有,`EntityReference.of(uuid)`;击退包 `ClientboundSetEntityMotionPacket.getMovement()`;`EntityCollisionContext` 第五参是 `boolean`(寻路 `Boxes.bodyAt`);重生点 `RespawnConfig(RespawnData(GlobalPos, yaw, pitch), forced)`;PvP 是游戏规则 `RULE_PVP`(测试里经 `GameTestWorld.setRule`);`Blocks.CHAIN` → `IRON_CHAIN`;`TicketType(timeout, FLAG_LOADING | FLAG_SIMULATION)`(不置 `FLAG_PERSIST` 即不入档)。
- 方块段容器:`PalettedContainer` 用 `Strategy.createForBlockStates / createForBiomes`(寻路评测的 `RegionWorld`、单测夹具)。
- 数据组件:蜂巢的 `Occupant` 持 `TypedEntityData<EntityType<?>>`(测试里用 `Occupant.create(ticks)`)。

### NeoForge
- Transfer 重写:`NeoForgeBlockCapabilityReader` 读 `ResourceHandler<ItemResource/FluidResource>`、`EnergyHandler`(`Capabilities.Item/Fluid/Energy.BLOCK`),能量没有 `canReceive/canExtract`,在永不提交的 `Transaction` 里模拟灌入、抽出来探方向。
- `FMLLoader.getCurrent().isProduction()`(`FMLEnvironment` 的静态字段没了)。
- FML 10 的 `IModFile` 没有 `findResource`:内容根取 `getContents().getContentRoots()`,成品里内容根是 jar 文件本身,挂成 zip 文件系统再 resolve;只在平台口 `NeoForgePlatformHelper.modResource` 做一次。

### GameTest
原版 1.21.10 的 `clearSpaceForStructure` 只清给它的盒子、不再外扩:`StructureSiteClearMixin` 照 1.21.1 自己清外扩的那一圈,每一格经原版私有的 `clearBlock`(`StructureUtilsInvoker`)。没有这一圈,地板底下是平坦世界的地层,看周围的图把墙画成坑,船上的同伴沉到地板下面。

### 依赖
Gson 2.11.0、netty 4.1.118、slf4j-api 2.0.16 是本版原版自带的版本;端到端的协议客户端用 MCProtocolLib 1.21.9 的快照(固定到时间戳,与 1.21.10 同一个协议号),Gson 钉 2.11.0,netty 与 slf4j 的钉法不变(钉到 4.1.118 会去 minecraft 库站找不存在的 riscv64 本地库)。

### 插件
本分支带 Curios(NeoForge)、Litematica(Fabric)、JEI(NeoForge)。车万女仆、YSM、FTB Quests、KubeJS、Kaleidoscope 不带。

### 只在真机客户端才能目视验证的部分
头顶气泡在提交式管线下的层次与位置、`Layer` 的离屏合成、`Quads` 的自建管线、看一眼的画图(实体与方块实体的提交、标代号)。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。

## 1.21.10 → 1.21.11

本分支(`1.21.11`)整树以 1.21.1 为底,只在 MC / 加载器的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。1.21.9、1.21.10 的差异(输入事件化、提交式渲染、authlib 9、`NameAndId`、召唤、Transfer 重写、GameTest 夹具)见上一节,在本档原样成立,下面只记 1.21.11 新碰到的。构建旋钮:MC `1.21.11`、范围 `[1.21.11, 1.22)`、NeoForm `1.21.11-20251209.172050`、Fabric API `0.139.5+1.21.11`、NeoForge `21.11.42`、curios `14.0.0+1.21.11`、litematica `0.26.16` / malilib `0.27.20`、JEI `27.54.0.116`、FTB Quests `2111.1.5`。

### 改名与迁包 ❗(机械替换,逐点确认)
```java
ResourceLocation → Identifier                          // 类改名,包仍是 net.minecraft.resources,工厂方法都在;ResourceLocationArgument → IdentifierArgument
ResourceKey.location() → identifier()                  // 只改 ResourceKey;TagKey.location()、自己的 record 访问器(SkillRegistry 里取 Path 的那个)不改
net.minecraft.Util → net.minecraft.util.Util           // 迁包;mixin 靶点字符串 "Lnet/minecraft/Util;" 要同改
RenderType → rendertype.RenderTypes                    // lines()、text(...)、debugQuads() 都是 RenderTypes 上的静态方法
GameRules → gamerules.GameRules                        // 见下"游戏规则"
Player.canInteractWithBlock/Entity → isWithinBlockInteractionRange / isWithinEntityInteractionRange
```
实体类包重组:`animal.Pig/Cow/Chicken` → `animal.pig/cow/chicken.*`、`animal.horse.AbstractHorse` → `animal.equine.AbstractHorse`、`npc.AbstractVillager/VillagerProfession/VillagerDataHolder` → `npc.villager.*`、
`projectile.Snowball` → `projectile.throwableitemprojectile.Snowball`、`vehicle.Boat/AbstractBoat` → `vehicle.boat.*`、`vehicle.Minecart` → `vehicle.minecart.Minecart`、`monster.Zombie` → `monster.zombie.Zombie`。
新位置一律按本版反编译源逐个类名找,不手写。脚本替换要大小写敏感(`net.minecraft.Util` 不能咬到 `net.minecraft.util.*`),替换完整棵树再看一遍 diff,"能编译"不等于对。
`SavedDataType` 要 `MapCodec`:寻路的 `NavClock`(什么也不存)用 `MapCodec.unitCodec(...)`。

### 权限集 ❗
- `hasPermissions(int)` 没了:玩家问 `permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`,客户端 `LocalPlayer` 同一写法(`NumenScreen`);命令的 `.requires(source -> source.hasPermission(2))` → `.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))`。
- `NumenPlayer.permissions()` 返回 `Authority.commandPermissions`(`PermissionSet`);`IPermissions.commandPermissions` 没主人时是 `PermissionSet.NO_PERMISSIONS`,有主人取 `getProfilePermissions`;`ModPermissions` 里按档问 `permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.byId(n)))`。
- 命令源、op 名单条目、`withPermission` 收权限集:`LevelBasedPermissionSet.OWNER / GAMEMASTER / ALL`,按档号取用 `forLevel(PermissionLevel.byId(n))`(测试里的 `CommandSourceStack`、`ServerOpListEntry`)。

### 游戏规则 ❗
规则是 `GameRule<T>`,`level.getGameRules().get(rule)` / `set(rule, value, server)`;用例夹具改规则只经 `GameTestWorld.setRule(level, rule, value)`。改名:`RULE_DOMOBSPAWNING → SPAWN_MOBS`、`RULE_DAYLIGHT → ADVANCE_TIME`、`RULE_WEATHER_CYCLE → ADVANCE_WEATHER`、`RULE_NATURAL_REGENERATION → NATURAL_HEALTH_REGENERATION`、`RULE_KEEPINVENTORY → KEEP_INVENTORY`、`RULE_PVP → PVP`、`RULE_RANDOMTICKING → RANDOM_TICK_SPEED`;
`RULE_DOFIRETICK`(布尔)换成整数规则 `FIRE_SPREAD_RADIUS_AROUND_PLAYER`(0 是谁身边都不蔓延)。随机刻不停摆草方块会被随机刻退化,火不关火会老化,两条都由 `NumenTestEnvironment.setup` 统一定。

### 倒水蒸发 ❗
`DimensionType.ultraWarm()` 没了:`level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, pos)`,与原版水桶的蒸发判断同源。它是**按位置**的属性(不带位置取会抛 `Position must always be provided for positional attribute`),所以寻路的 `WorldView.ultraWarm()` 改成 `waterEvaporates(BlockPos)`,`CostModel.mayCatch(view, pos)` 按落点问,`Drop` 把落点传进去;搜索用的快照在主线程捕获时按快照中心采一次、整片共用(工作线程取不了环境属性;原版只有维度类型会把它设成真);活世界(`LiveWorld`)逐点问。地形烘焙的 `ultra_warm` 键名不变(数据集的键),值取 `WATER_EVAPORATES`。

### 其它服务端
- `Player.BedSleepingProblem` 是 record:`getMessage()` → `message()`,`name()` / `values()` 没了,常量只剩 `TOO_FAR_AWAY / OBSTRUCTED / OTHER_PROBLEM / NOT_SAFE`,只有 `OTHER_PROBLEM` 没文案(`SleepOps.explain` 照 null 说"没给原因");单测点名常量。
- `StreamCodec.composite` 上限是 12 个字段(`NumenLocationsPayload` 的 9 个两版都装得下,只有注释口径变)。

### 世界里的线框 ❗
`ShapeRenderer.renderLineBox` 没了,只剩 `renderShape(PoseStack, VertexConsumer, VoxelShape, x, y, z, argb, lineWidth)`;lines 管线的顶点逐个带线宽(`VertexConsumer.setLineWidth`),颜色是 ARGB 整数(`ARGB.colorFromFloat`)。征询轮廓(`ConsentOutlines`:方块是一个略大一圈的小方块形状加偏移,实体是 `Shapes.create(包围盒)`)与寻路调试覆盖层(`PathDebugRenderer`:方框是略小一圈的 `BOX` 形状,折线与竖线是自己的线段、逐顶点写线宽)都交给它;线宽取 `Window.getAppropriateLineWidth()`,与原版方块选中框相同。两处分属两个模块(插件编译期只看得见瘦 api jar),所以不另做共用的画线助手。

### 客户端渲染:采样器与离屏层 ❗
- 贴图的采样方式从贴图上挪到了绘制处:`TextureSetup.singleTexture(GpuTextureView, GpuSampler)`、`RenderPass.bindTexture(name, view, sampler)`(`bindSampler` 没了)。`AbstractTexture.getSampler()` 取这张贴图自己的;`DynamicTexture` 不再有 `setFilter` / `setClamp`,要线性采样、夹边就在子类初始化里把 `sampler` 设成 `RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR)`(`VectorTextures`)。`Quads.begin` 多收一个采样器;`Layer` 把离屏画布贴回屏幕用夹边的最近邻采样器(画布与屏幕同分辨率、一比一)。
- `DynamicUniforms.writeTransform(modelView, color, offset, textureMatrix)` 四参(没有线宽与 `RenderSystem.getTextureMatrix`,纹理矩阵给单位阵)。
- `ChunkSectionLayer` 不再带 `textureView()`:看一眼的画图(`ClientScenePainter`)自己取方块图集(`TextureAtlas.LOCATION_BLOCKS`)的视图与它的采样器,光照贴图用夹边线性采样。
- 区块层的管线读的是 `ChunkSection` 这份 uniform(不是 `DynamicTransforms`):`RenderSystem.getDynamicUniforms().writeChunkSections(new DynamicUniforms.ChunkSectionInfo(模型视图, 0, 0, 0, 1f, 图集宽, 图集高))`,`pass.setUniform("ChunkSection", …)`。它的着色器还要用全局设置里的相机位置,而看一眼的网格已是相机相对的:画之前换上一份相机在零点的 `GlobalSettingsUniform`,画完放回主画面的。两样缺一样,方块层都画不出来。
- `DimensionSpecialEffects` 没了,"恒定环境光"成了维度类型上的 `cardinalLightType()`(`DEFAULT` / `NETHER`):`Lighting.updateLevel(CardinalLightType)`,`SceneLevel.getShade` 照 `ClientLevel` 的写法按它判。`Level.environmentAttributes()` 成了抽象方法:`SceneLevel` 自己建一份 `EnvironmentAttributeSystem.builder().addDefaultLayers(this).build()`。
- `VertexConsumer` 多了抽象的 `setLineWidth(float)` 与 `setColor(int)`:`ClientScenePainter.Shifted` 两个都透传。
- Fabric:`FabricTagProvider.getOrCreateTagBuilder` → `valueLookupBuilder`;世界渲染事件仍是 `rendering.v1.world.WorldRenderEvents.BEFORE_DEBUG_RENDER`,相机取 `gameRenderer.getMainCamera()`。

### 聊天里的链接 ❗
`Screen.handleComponentClicked(Style)` 没了。点开链接照原版 `Screen.clickUrlAction` 的规则自己做(它是 protected static):看 `chatLinks` 选项,开了 `chatLinksPrompt` 就走 `ConfirmLinkScreen.confirmLinkNow(原屏, uri, false)`(确认完回到这个面板),否则直接 `Util.getPlatform().openUri`。这件事只在 `ChatView.openLink` 一处,`RoomView` 也调它。

### 依赖
Gson 2.13.2、netty 4.2.7、slf4j-api 2.0.17 是本版原版自带的版本(`ai`、`store`、`mcp` 的 build.gradle 里 Gson 的 POM 带着 `error_prone_annotations`,NeoForge 自己带着另一版,所以不传递)。端到端的协议客户端用 MCProtocolLib `1.21.11-1`,Gson、netty、slf4j 钉成原版这一份;它依赖的 `netty-all` 把各平台本地传输(含 `libraries.minecraft.net` 没有的 riscv64 jar)一起列进依赖,所以排除它,netty 用原版一份份给的。Loom 是 `1.17.21`:Litematica、MaLiLib 的 1.21.11 构建出自 Loom 1.17.20,Loom 拒收 major.minor 比自己新的 Loom 打的模组(`Mod was built with a newer version of Loom`);Loom 1.16 起要 Gradle 9.4+。下载原版库要加 `-Ploom_libraries_base=https://libraries.minecraft.net/`。

### NeoForge
- NeoForge 21.11 的补丁里 `SoundInstance.getStream(SoundBufferLibrary, Sound, boolean)` 仍是补丁加的、原版没有,`NeoEntityVoiceSound` 覆写它;Fabric 侧 `MixinSoundEngine` 的靶点(`SoundBufferLibrary.getStream(Identifier, boolean)`)成立。核对钩子要看原版名,反编译源是补丁后的。
- 模组总线与游戏总线仍分开,`ItemTagsProvider` 仍是三参(`output, lookup, modId`)。

### 插件
本分支带 Curios(NeoForge)、FTB Quests(NeoForge)、Litematica(Fabric,NeoForge 上的目标模组是 Forgematica,联动不接)、JEI(NeoForge 与 Fabric)。车万女仆、YSM、森罗物语厨房、KubeJS 在 1.21.11 上没有可用构建,不带。
FTB Quests 2111 的差异:任务文件单例改走 `ServerQuestFile.getInstance()` / `ClientQuestFile.getInstance()`;`FTBQuestsClient.getClientPlayer()` 没了(取原版的 `Minecraft.getInstance().player`);`Tristate` 迁到 `ftblibrary.client.config`;删章节用 `deleteObject(id)`;`Component.Serializer.fromJson` 没了(JSON 标题走 `ComponentSerialization.CODEC` 加任务书的注册表上下文,和 FTB 自己的 `TextUtils.parseRawText` 同一条路);`readData` 要求键齐全(用例里先 `writeData` 再读回),建完对象要 `refreshIDMap()`;`GameProfile.getName()` → `name()`。它的 GameTest 用 Numen API 夹具的 `@GameTest` / `@BeforeBatch` 与 `Checks.assertTrue`,单开一次跑批:`:plugins:ftbquests:runGameTestServer`。

### 只在真机客户端才能目视验证的部分
看一眼的画图(方块图集的采样、光照、实体与方块实体的提交、标代号)、`Layer` 的离屏合成与 `Quads` 的采样器、`VectorTextures` 的线性夹边采样、头顶气泡、世界里的线框(同意卡描边、寻路调试线的线宽与颜色)、聊天链接的确认框。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。

## 1.21.11 → 26.1.2

本分支(`26.1.2`)整树以 1.21.1 为底,只在 MC / 加载器 / Java 版本的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。1.21.2 到 1.21.11 的差异见上面各节,在本档原样成立,下面只记 26.1 新碰到的。
构建旋钮:MC `26.1.2`、范围 `[26.1.2, 26.2)`、NeoForm `26.1.2-1`、Fabric API `0.148.2+26.1.2`、Fabric loader `0.19.2`、NeoForge `26.1.2.126`、Java 25、Gradle 9.7.1、ModDevGradle `2.0.141`、Fabric Loom `1.14.10`。
运行时库:gson `2.13.2`、netty `4.2.7.Final`、slf4j-api `2.0.17`、fastutil `8.5.18` 都是 26.1.2 原版自带的版本(对着 `mojang_minecraft_info.json` 的库表核过)。

### Java 25 ❗(环境级)
26.1 要求 Gradle 的 JVM 本身是 Java 25(不是 toolchain):`java_version=25`,构建时 `JAVA_HOME` 指 JDK 25。CI 不用改,workflow 的 setup-java 读 `gradle.properties` 的 `java_version`。mixin 的 `compatibilityLevel` 保持 `JAVA_21`。

### 渲染:`GuiGraphics` → `GuiGraphicsExtractor`(提取式模型) ❗
```java
GuiGraphics → GuiGraphicsExtractor                      // 类型与 import 全量替换
Screen.render → extractRenderState;renderBackground → extractBackground
AbstractWidget.render → extractRenderState;renderWidget → extractWidgetRenderState;renderContents → extractContents
g.drawString → g.text;drawCenteredString → centeredText;renderItem → item;renderFakeItem → fakeItem;renderItemDecorations → itemDecorations
PlayerFaceRenderer.draw → PlayerFaceExtractor.extractRenderState   // 三种重载都在
InventoryScreen.renderEntityInInventoryFollowsMouse → extractEntityInInventoryFollowsMouse
net.minecraft.client.GuiMessage → net.minecraft.client.multiplayer.chat.GuiMessage
ChatComponent.addMessage(Component) → addClientSystemMessage(Component)
LocalPlayer.displayClientMessage(msg, false) → sendSystemMessage(msg)
Gui.renderCrosshair → extractCrosshair                  // MixinGuiCrosshair 的靶点
net.minecraft.client.renderer.state.CameraRenderState → …state.level.CameraRenderState
```
自定义的 `render` 方法(NumenUI 面板与视图层)保名,只有原版覆写与原版控件调用点改名:覆写点只在 `CompanionChatScreen`、`CompanionWheelScreen`、`NumenScreen`。
- 自建的界面元素(`Quads`):`GuiElementRenderState` 迁到 `client.renderer.state.gui`,提交用 `GuiRenderState.addGuiElement`(原 `submitGuiElement`);`GuiRenderState`、`PictureInPictureRenderState` 同迁 `client.renderer.state.gui[.pip]`。管线建造器 `withBlend(b)` → `withColorTargetState(new ColorTargetState(b))`,只写不透明度用 `new ColorTargetState(Optional.of(blend), ColorTargetState.WRITE_ALPHA)`;`DepthTestFunction` 删了,不设深度状态就是不测深度(界面管线本来就不测)。
- `MixinGuiGraphics`(整块界面淡入淡出 + 裁剪栈)的靶点跟着改:`GuiGraphicsExtractor$ScissorStack.push/pop`、`innerFill`、`text(Font, FormattedCharSequence, …)`、`innerBlit(RenderPipeline, GpuTextureView, GpuSampler, …)`;字段 `guiRenderState` 的访问器名不变。`GuiRenderer` 没有 `incrementFrameNumber` 了,每帧收尾是 `endFrame()`(`Layer` 的嵌套渲染器画完调它)。
- `Screen` 的叠层背景:`CompanionChatScreen` 的 `extractRenderState` 不调 `super`(自己整屏画)。

### 看一眼的画图(`ClientScenePainter`)❗
方块的写法换了:`BlockRenderDispatcher`、`ItemBlockRenderTypes`、`BlockModelPart` 都没了,区块编译(`SectionCompiler`)现在是 `ModelBlockRenderer.tesselateBlock(BlockQuadOutput, x, y, z, level, pos, state, model, seed)`:每个四边形自带层(`quad.materialInfo().layer()`),输出口按层取 `BufferBuilder.putBlockBakedQuad`;流体是 `FluidRenderer.tesselate(level, pos, layer -> VertexConsumer, state, fluid)`,仍写区段内坐标,所以包一层平移。模型取自 `ModelManager.getBlockStateModelSet()` / `getFluidStateModelSet()`,树叶是否不透明看 `options.cutoutLeaves()`。加载器相关的只剩 `IBlockMeshing`:NeoForge 的 `BlockGetter.getModelData` 由快照包装的 `BlockAndTintGetter` 给出,Fabric 原样跑原版。
- `ChunkSectionLayer` 只剩 `SOLID / CUTOUT / TRANSLUCENT`(没有 `TRIPWIRE`),自带 `vertexFormat()`。
- `BlockAndTintGetter` 迁到 `client.renderer.block`,`getShade` 换成 `cardinalLighting()`:`DimensionType.cardinalLightType()` 现在是 `CardinalLighting.Type`(`world.level`),`Lighting.updateLevel(CardinalLighting.Type)`;`SceneLevel` 要同时实现 `BlockAndTintGetter` 与抽象的 `clockManager()`(给一个 `ClientClockManager`)。
- `LightTexture.FULL_BRIGHT` → `LightCoordsUtil.FULL_BRIGHT`;光照贴图取 `gameRenderer.levelLightmap()`;`PerspectiveProjectionMatrixBuffer` → `ProjectionMatrixBuffer`(`getBuffer(Matrix4f)` 仍在);`CameraRenderState` 没有 `entityPos`;`BlockEntityRenderDispatcher.prepare` 收相机位置(`Vec3`)而不是 `Camera`。

### Fabric 原生 loom + Fabric API ❗
构建:插件 `fabric-loom-remap` → `fabric-loom`,删 `mappings` 块,`modImplementation` → `implementation`;26.1 的 Fabric 原生就是 Mojang 名,不重映射,联动模组(`plugins/litematica` 等)用普通 `compileOnly`。AW 的命名空间 `named` → `official`。API:
```java
KeyBindingHelper → KeyMappingHelper.registerKeyMapping
HudRenderCallback.EVENT → HudElementRegistry.addLast(Identifier, HudElement)
WorldRenderEvents.BEFORE_DEBUG_RENDER → LevelRenderEvents.BEFORE_GIZMOS   // 世界里的线走 gizmo,见下
ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD → ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL
PayloadTypeRegistry.playC2S/playS2C → serverboundPlay/clientboundPlay
PayloadTypeRegistry.configurationS2C → clientboundConfiguration   // FabricNetworkChannel.requireOnClient
CommonRegisterPayload.CONFIGURATION_PHASE → CONFIGURATION_PROTOCOL  // 握手 GameTest 里造注册包
FabricDataOutput → FabricPackOutput;FabricTagProvider → FabricTagsProvider
```
NeoForge:世界里的线走 `RegisterDebugRenderersEvent`;`ItemTagsProvider` 用 `net.neoforged.neoforge.common.data.ItemTagsProvider`(三参)。

### 世界里的线(gizmo)
`ShapeRenderer.renderLineBox` 及一批 `RenderType` 线条没了,征询轮廓与寻路调试线都走 `Gizmos.cuboid(…, GizmoStyle.stroke(argb))` 一类的 gizmo;`ConsentOutlines.emit()` 是两个加载器各自挂的入口。

### 核心与 API 侧的代差 ❗
```java
ClickType → ContainerInput(常量同名)                         // ContainerOps / CraftOps / TradeApi
ChunkPos.asLong(x,z) → pack(x,z);.x/.z → x()/z()              // 字段私有
Entity.interact / Player.interactOn 多一个实体相对命中点 Vec3
Recipe.assemble 去掉 registryAccess 参数;Recipe.group()/showNotification() 变抽象(单测的匿名假配方要补)
SingleItemRecipe.assemble(input) 单参                         // StonecutterApi
ItemStackSlotDisplay 收 ItemStackTemplate;SmithingTransformRecipe 收 Recipe.CommonInfo 与 ItemStackTemplate
ItemContainerContents.nonEmptyItems()/BundleContents.items() 给 ItemStackTemplate → 要 ItemStack 用 nonEmptyItemCopyStream()、template.create()
ItemContainerContents.nonEmptyStream()/stream() → nonEmptyItemCopyStream()
DataComponentPatch.get(type) → get(DataComponentGetter prototype, type)   // 只看补丁里的值用 DataComponentMap.EMPTY
FarmBlock → FarmlandBlock;WaterlilyBlock → LilyPadBlock
ServerLevel.getDayTime() 删除 → Level.getOverworldClockTime()  // 世界时钟的总刻;事件时间戳、身体上报、座位表都走它
ServerLevel.setDayTime 删除 → level.clockManager().setTotalTicks(clock, ticks)   // 只在测试环境里写
SavedDataType 的名字是 Identifier,文件落在维度目录下的 data/<命名空间>/<路径>.dat
BlockTags.DIRT 拆了:原来的整族(草方块、灰化土、菌丝、泥巴、苔藓块)是 #minecraft:substrate_overworld
```
- 存档数据的位置:`SavedDataType` 的 `Identifier` 把文件放进 `<存档>/dimensions/minecraft/overworld/data/<命名空间>/<路径>.dat`(主世界)。`LegacySavedData` 读有数据库以前的旧存档,Numen 的名字是 `numen:<名字>`,所以按 `data/numen/<名字>.dat` 找,调用方说的名字仍是 `numen_<名字>`。1.21.x 世界升上来的 `data/numen_xxx.dat` 不会被读到。
- `NumenPlayer` 的载具开关:`isLocalPlayer()` 不再是服务端权威的那一问,改答 `isClientAuthoritative() = false`(`isLocalInstanceAuthoritative` 在 26.1 是 final,`@Inject` 不受影响)。
- 常驻 tick 的身体不许站在未加载区块里(见下节),`NumenPlayer.tick` 开头有休眠门。

### 测试环境:组件绑定迁到数据包加载期 ❗
26.1 的 `Item` 不再自持 `DataComponentMap`,绑定发生在数据包加载(`DataComponentInitializers`)。单测只跑 `Bootstrap.bootStrap()` 会在 `ItemStack` 构造时抛 "Components not bound yet",所以会话开头要补一遍绑定:`McTestComponents`(numen-api 的测试源码集)与 `VanillaSession`(寻路夹具,同时绑原版方块与流体标签)都是 JUnit 的 `LauncherSessionListener`,经 `META-INF/services` 登记。绑定要带数据包注册表的上下文(`VanillaRegistries.createLookup()`),否则防火物品的初始化器找不到 `is_fire` 标签、整个测试类被 `assumeTrue` 静默跳过(报告不红,只是没跑)。改绑标签的测试(`GateTerrainTest`)收场时把原来的绑回去,不清空。`plugins/minecraft/common` 的 `Vanilla.bindComponents()` 给要用物品的单测同样的引导。

### GameTest:框架换成数据驱动 ❗
- 原版 1.21.5 起删了注解入口,用例是测试实例注册表里的条目:`numen-api` 的 `testFixtures` 自带一套(`@GameTest`、`@BeforeBatch`、`@AfterBatch`、`Checks`、`GameTestRegistration`、`NumenTestInstance`),用 mixin 把用例接进原版的注册(`GameTestRegistrationMixin` 钩 `RegistryLoadTask.freezeRegistry`;装载任务有两种、共用这一步,只在从数据包读的 `ResourceManagerRegistryLoadTask` 上加。客户端照服务端同步内容装的那一种再加一遍会报重复键,开发端的客户端进不了世界)、批次排序、场地围栏与清地。`GameTestServer.create` 多一个 `repeatCount` 参数。
- `TestEnvironmentDefinition` 泛型化:`setup(ServerLevel)` 返回存档类型、新增 `teardown`;`NumenTestEnvironment.teardown` 刻意留空(批间还原会让上一批的草方块在下一批压住环境之前退化)。`ServerLevel.setDayTime` 删了,改写世界时钟;游戏规则对象化:`GameTestWorld.setRule/setWeather/setDayTime/setDifficulty` 是用例夹具改世界的唯一入口。
- 结构模板目录是资源包布局:`data/<套件>/structure/<名>.snbt`,模板名 `numen:floor16`(按 `<命名空间>:<名>` 引用)。`StructureUtils.testStructuresDir` 拆成读与写两个目录;`syncGameTestStructures` 把各模块的模板收进构建目录里的一处。Fabric 不再需要单独的 `gametestData` 源码集。
- 一个已知的坑:26.1 的同步加载票据"未载先过期"。身体每刻必 tick,原版 tick 里读方块碰到未加载的区块会同步加载,那张票不等区块载完就过期,于是"加载、过期、卸载、再加载"每刻一轮,任务队列只涨不落直到内存耗尽。所以 `NumenPlayer.tick` 在所在区块未加载时整刻不动,等玩家票据把它载进来(生产上主人离线的同伴是同一颗雷);用例里 `spawn` 过的同伴收场前都要 `despawn`。

### 端到端(`:plugins:minecraft:neoforge:e2eTest`)
MCProtocolLib 用 `26.1-1`(26.1 与 26.1.2 同一个协议号);netty、gson、slf4j 钉成原版那一份;`netty-all` 与 cloudburst 的 `com.nukkitx.fastutil` 拆包版都要排除——后者与原版 fastutil 同一个包名,类路径上有两份时原版找不到它要的新方法(`NoSuchMethodError: Int2ObjectMap.ofEntries`)。

### 声音(语音)
NeoForge 26.1.2 的补丁里 `SoundInstance.getStream(SoundBufferLibrary, Sound, boolean)` 仍是补丁加的、原版没有,`NeoEntityVoiceSound` 覆写它;Fabric 侧 `MixinSoundEngine` 用 `@WrapOperation` 包住 `SoundBufferLibrary.getStream(Identifier, boolean)`(26.1.2 原版字节码里仍是这个调用)。核对钩子要看原版名,反编译源是补丁后的。

### 其它
- 按键:1.21.6 起原版把快速动作绑在 G,所以名册键 `NumenKeys.OPEN_ROSTER` 默认 N;按键分类是 `KeyMapping.Category`,语言键由注册 id 推导(`key.category.numen_api.companions`)。
- `StreamCodec.composite` 上限 12 个字段(`NumenLocationsPayload` 的 9 个装得下)。
- `Player.gameProfile` 是私有 final:换皮肤整份换掉,经 `IPlayerProfiles`(`PlayerProfileAccessor` 写字段)。
- `ServerPlayer.displayClientMessage(…, false)` → `sendSystemMessage`,动作栏 → `sendOverlayMessage`。
- 聊天里的链接按 `Util.parseAndValidateUntrustedUri` 校验,再走 `ConfirmLinkScreen.confirmLinkNow`,见 `ChatView.openLink`。

### 插件
本分支带 Curios `15.0.0+26.1.2`、FTB Quests `26.1.2.10`(FTB Library `26.1.2.12`、FTB Teams `26.1.2.5`,这一代不再用 Architectury)、JEI `29.53.0.115`、KubeJS `26.1.2-8.0.8`(Rhino `2101.2.8-build.91`;KubeJS 的 GameTest 运行期还要 Better Advanced Tooltips `2601.1.0-build.11`)、Litematica `0.27.14`(MaLiLib `0.28.12`,Fabric 版,普通 `compileOnly`)、YSM 2.6.5。车万女仆、森罗物语厨房在 26.1.2 上没有可用构建,不带。
FTB Quests 在 26.1 要一个 mixin(`FtbFakePlayerMixin`,`numen_ftbquests.mixins.json`)。ysm、ftbquests、kubejs 各有一批 GameTest,各单开一次跑批:`:plugins:ysm:gametest:runGameTestServer`、`:plugins:ftbquests:runGameTestServer`、`:plugins:kubejs:runGameTestServer`。

### 只在真机客户端才能目视验证的部分
看一眼的画图(方块图集与光照的采样、方块与流体的写法、实体与方块实体的提交、标代号)、`Layer` 的离屏合成、`Quads` 的自建管线、`VectorTextures` 的线性夹边采样、头顶气泡、世界里的 gizmo 线(同意卡描边、寻路调试线)、聊天链接的确认框、HUD 层。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。

---

## 26.1.2 → 26.2

本分支(`26.2`)整树以 1.21.1 为底,只在 MC / 加载器 / Java 版本的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。26.1.2 那一档的适配在本档原样成立(提取式界面、Fabric 原生 loom、数据驱动的 GameTest 框架、世界时钟、数据组件绑定的单测引导),下面只记 26.2 新碰到的。
构建旋钮:MC `26.2`、范围 `[26.2, 26.3)`、NeoForm `26.2-2`、Fabric API `0.161.0+26.2`、Fabric loader `0.20.1`、NeoForge `26.2.0.93`、Java 25、Gradle 9.7.1、ModDevGradle `2.0.148`、**Fabric Loom `1.17.21`**。
- ModDevGradle `2.0.141` 自带的 NFRT 重编不过 NeoForge `26.2.0.93` 的补丁源码(`HolderSet` 匿名类的 `contents()` 降了可见性),`2.0.148` 的编得过。
- Loom `1.14.10` 解析不了 26.2:原版库表里的 `org.lwjgl:lwjgl-freetype:3.4.1-mojang-2.15.0.3` 只在 Mojang 的库仓库里有,1.14.10 只去 Maven Central 找而失败(`Could not find org.lwjgl:lwjgl-freetype`);换成 `1.17.21` 就解析得到(插件 id 仍是 `net.fabricmc.fabric-loom`)。
运行时库:gson `2.14.0`(带 `error_prone_annotations`,NeoForge 自己带着另一版,同名模块进模块层就起不来,所以 `ai/` 与 `mcp/` 的依赖都排除 `com.google.errorprone`)、netty `4.2.15.Final`、slf4j-api `2.0.17`、fastutil `8.5.18` 是 26.2 原版自带的版本(对着 `nfrt_artifact_manifest.properties` 的库表核过);端到端的 MCProtocolLib 用 `26.2`,这几个库钉成原版那一份。

### 屏幕与 HUD 拆家 ❗
```java
Minecraft.screen / setScreen → mc.gui.screen() / mc.gui.setScreen(…)
Options.hideGui → mc.gui.hud.isHidden();只能翻转:Hud.toggle()    // 想设成某个值要先比一下,见 ClientScenePainter.setHudHidden
Gui.getChat() / getGuiTicks() → mc.gui.hud.getChat() / getGuiTicks()
mc.getToastManager() → mc.gui.toastManager()
I18n.exists → Language.getInstance().has(key)               // 单测的英文只 Language.inject(NumenTestLanguage 在 com.dwinovo.numen.api.testutil)
Gui.extractCrosshair → Hud.extractCrosshair                  // MixinHudCrosshair 的靶点
```

### 渲染:管线 Vulkan 化,立即模式终结 ❗
`RenderPipeline.Builder` 改成 bind group 的写法:
```java
withUniform / withSampler → withBindGroupLayout(BindGroupLayouts.GLOBALS / MATRICES_PROJECTION / SAMPLER0 / FOG / CHUNK_SECTION …)
withVertexFormat(format, Mode) → withVertexBinding(0, format) + withPrimitiveTopology(PrimitiveTopology.QUADS)   // Mode 枚举没了
SourceFactor / DestFactor → BlendFactor;ColorTargetState(Optional<BlendFunction>, GpuFormat, writeMask)
TextureTarget(label, w, h, useDepth) → (label, w, h, useDepth, GpuFormat.RGBA8_UNORM)
clearColorAndDepthTextures(color int, …, depth) → (color, Vector4fc, depth, double)
```
- **深度是反的**:近处为 1,清成 `RenderSystem.DEFAULT_DEPTH_CLEAR_VALUE`(0.0),深度测试 `GREATER_THAN_OR_EQUAL`,投影的近远平面对调、深度范围按 `device.getDeviceInfo().isZZeroToOne()`(`Projection.getMatrix` 的写法)。界面管线(`Quads`)不设深度状态。自己造的投影矩阵要照这个来:`ClientScenePainter.projection(view, forGpu)`、`SceneLabels` 的界面正交投影。
- `Quads`(自建的界面四边形管线):`GLOBALS + MATRICES_PROJECTION + SAMPLER0`,着色器 `core/position_tex_color`。
- `Layer`(离屏合成):主画布取 `gameRenderer.mainRenderTarget()`;嵌套的 `GuiRenderer(state, gameRenderer.featureRenderDispatcher(), List.of())`,画完 `render()` 与 `endFrame()`,清色用 `GuiRenderer.CLEAR_COLOR`;不再有 `FogRenderer`。`MixinGuiRenderer` 的靶点是 `GuiRenderer.draw` 里对 `GameRenderer.mainRenderTarget()` 的调用。
- `MultiBufferSource` / `RenderBuffers.bufferSource` / `Tesselator` / `font.drawInBatch` 都没了,"拿缓冲逐帧画"的通道不存在。方块实体与实体、头顶代号一律提交给 `SubmitNodeStorage`(`SubmitNodeCollector`),再由 `gameRenderer.featureRenderDispatcher().renderAllFeatures(storage)` 画出来;`SceneLabels` 的底板走 `order(0).submitCustomGeometry(…, RenderTypes.debugQuads(), …)`,字走 `order(1).submitText(…)`(带混合的几何排在同一序的文字之后,所以底板与字分两序)。
- `ClientScenePainter` 画方块层:顶点与索引用 `device.createBuffer(label, usage, ByteBuffer)` 上传,画完经 `RenderSystem.queueFencedTask` 放掉;区块层管线要 `ChunkSection` 的 UBO(`DynamicUniforms.writeChunkSections(new ChunkSectionInfo(modelView, 0, 0, 0, 1f, 图集宽, 图集高))`),网格坐标已是相机相对的,所以区块原点是零;全局设置缓冲(`GlobalSettingsUniform`)换成相机在零点的一份,画完还回主画面的。`BlockEntityRenderDispatcher.tryExtractRenderState` 多一个 `isGloballyRendered`,必须等于渲染器自己的 `shouldRenderOffScreen()`,否则它认为不是这一批而不画。
- 世界里的线:`Gizmos` 取代调试线(26.1 起),`ConsentOutlines` 与 `PathDebugRenderer` 同一条 `emit()` 通道;Fabric 挂 `LevelRenderEvents.BEFORE_GIZMOS`,NeoForge 挂 `RegisterDebugRenderersEvent`。

### Mixin 靶点
- `MixinHudCrosshair`:靶点从 `Gui` 改成 `Hud.extractCrosshair`。
- `MixinGuiGraphics`:`GuiGraphicsExtractor$ScissorStack.push/pop` 不再返回矩形(都是 `void`),不能再在返回值上记栈顶。现在用 `@WrapOperation` 包住 `enableScissor` 里的 `push`,用 `@Coerce Object` 拿到那个私有类型的栈,栈顶经 `ScissorStackAccessor`(`@Invoker("peek")`)去问。`@Accessor` 取私有类型字段、`@ModifyExpressionValue` 改私有类型的值,Mixin 都按精确描述符匹配,走不通。
- 其余的(`innerFill`、`text(Font, FormattedCharSequence, …)`、`innerBlit(RenderPipeline, GpuTextureView, GpuSampler, …)`、`LivingEntityRenderer.submit`、`KeyboardInput.tick`、`ChatComponent` 的字段与调用、`SoundEngine.play` 里的 `getStream`)靶点原位。

### 实体与世界 ❗
```java
EntityType.PIG 等常量 → EntityTypes.PIG;染色方块与物品 → ColorCollection(Blocks.BED.red()、Items.BANNER.white())
BlockPos.getCenter() → Vec3.atCenterOf(pos)
DripstoneThickness → SpeleothemThickness;CriteriaTriggers 在 advancements.triggers
ChatFormatting.getColor() → TextColor.fromLegacyFormat(fmt)
EntityType.create(level, reason) 带刷怪检查 → 要无条件造出来用 create(level, new EntitySpawnRequest(reason, true))
Entity 的构造向 level.getNextEntityId() 领编号:ServerLevel 发,计数在 ServerLevel.ENTITY_COUNTER;Level 本身恒回 0
```
- `EntityType.create(level, reason)` 带 `featureflag 启用 && (allowedInPeaceful || 非和平)` 的检查,和平难度下怪物回 `null`。场地摆怪的用例用 `EntitySpawnRequest(reason, true)`;结构生成的女巫走带检查的那一个,所以和平难度下的小屋不生成女巫(同一个用例照样记下猫),用例改认猫。
- 单测里没有世界的实体:构造器要一个 `Level`,用 `Unsafe` 分配一个没构造过的 `ClientLevel`(编号恒为 0,别的什么也不问)。`BatchStart` 对齐实体编号读 `ServerLevel` 的计数。
- 夹具的 `EntityRandomMixin`(按批内编号定实体的随机种子)只管服务端一侧:客户端一侧的实体编号是服务端发来的,构造时还是 0,这时 `getId()` 会抛。不分两侧的话开发端的客户端一登录就崩。
- NeoForge 26.2 判"能不能展开鞘翅"看滑翔属性(`neoforge:gliding_flight`),它来自装备的属性修饰,在身体走下一刻时才挂上;刚穿上就起飞会被拒(真玩家也一样)。用例等她真在往下掉再起飞。
- Tag 的 appender 全是键基:Fabric `valueLookupBuilder(key)` → `builder(key)`;NeoForge 的 `ItemTagsProvider` 只有 `tag(key)`,值→键在 loader 包装层查 `BuiltInRegistries.ITEM.getResourceKey(v)`,common 的值基清单不动。

### 其它
- MaLiLib `0.29` 的 `LayerRange` 在 `util.position`,有效上下界是 `getMinLayerBoundary/getMaxLayerBoundary`。
- 端到端的 MCProtocolLib `26.2` 用 Adventure 5:点击事件的命令在 `payload()` 的 `Payload.Text` 里。
- 按键分类 `KeyMapping.Category` 的语言键由注册 id 推导,所以 1.21.1 的 `key.categories.numen` 在这里是 `key.category.numen_api.companions`;语言文件其余键与 1.21.1 逐个相同(838 个)。
- `StreamCodec.composite` 上限仍是 12 个字段。
- 声音:NeoForge `26.2.0.93` 仍带 `SoundInstance.getStream(SoundBufferLibrary, Sound, boolean)` 钩子,原版没有;Fabric 侧 `MixinSoundEngine` 包住 `SoundBufferLibrary.getStream(Identifier, boolean)`(26.2 原版字节码里仍是这个调用)。

### 插件
本分支带 Curios `16.0.0+26.2`、JEI `30.48.0.244`、Litematica `0.28.8`(MaLiLib `0.29.6`,Fabric 版,普通 `compileOnly`)。不带 YSM、KubeJS、车万女仆、森罗物语厨房,也不带 FTB Quests:这些在 26.2 上都没有可用构建(FTB 的 maven 里只有 26.1.2 与更早的版本)。它们的目录、`settings.gradle` 与 `buildSrc` 的登记、CI 与 CONTRIBUTING 里的跑批命令都已删掉。

### 验证
双 loader 编译 + 出包 + datagen + 单测(零跳过)+ 默认 GameTest 两个加载器各 434 条 + 慢批 32 条 + 端到端。

### 只在真机客户端才能目视验证的部分
看一眼的画图(`ClientScenePainter`:反向深度下的方块层、`ChunkSection` UBO、全局设置缓冲、实体与方块实体的提交)、标代号(`SceneLabels` 的底板、连线与字)、`Layer` 的离屏合成、`Quads` 的自建管线、头顶气泡、世界里的 gizmo 线(同意卡描边、寻路调试线)、聊天链接的确认框、HUD 层(含 F1 隐藏)、准星让开轮盘。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。

## 26.2 → 26.3

本分支(`26.3`)整树以 1.21.1 为底,只在 MC / 加载器 / Java 版本的接口差异与插件取舍上不同。路径都是当前代码里的:`numen-api/`(引擎)、`plugins/minecraft/`(内置的 Minecraft 插件)。26.2 那一档的适配在本档原样成立,下面只记 26.3 新碰到的。
构建旋钮:MC `26.3`、范围 `[26.3, 26.4)`、NeoForm `26.3-1`、Fabric API `0.165.2+26.3`、Fabric loader `0.20.1`、NeoForge `26.3.0.101`、Java 25、Gradle 9.7.1、ModDevGradle `2.0.148`、Fabric Loom `1.17.21`、FML 12。
运行时库照 `nfrt_artifact_manifest.properties` 的库表:gson `2.14.0`(`ai/` 与 `mcp/` 仍排除 `com.google.errorprone`)、netty `4.2.16.Final`(端到端的钉版随之)、slf4j-api `2.0.17`、fastutil `8.5.18`;端到端的 MCProtocolLib `26.3-3`。

### 输入:GLFW → SDL3(客户端)❗
- 客户端 classpath 上没有 `org.lwjgl.glfw` 与 tinyfd,窗口与键鼠都走 `org.lwjgl.sdl`。键是 SDL 扫描码(`InputConstants.KEY_*`),`InputConstants.Type` 只剩 `KEYBOARD`/`MOUSE`(`KEYSYM` 没了,`new KeyMapping(…, Type.KEYBOARD, InputConstants.KEY_N, …)`),`isKeyDown(int)` 不再收窗口;鼠标键左 1、中 2、右 3;修饰键分左右两位。
- NumenUI 的编号不变(`KeyCodes` 用 GLFW 的数,鼠标左 0、右 1、中 2),由 `ui.mc.McInput` 在屏幕把事件交给 NumenUI 之前换成这套编号(`key(event)`、`modifiers(event)`、`button(int)`),`ui/` 模块与 1.21.1 一字不差。转盘按住移动读物理键:键盘 `InputConstants.isKeyDown`,鼠标 `SDLMouse.SDL_GetMouseState` 的位掩码。
- 打开网址/文件夹:`Util.getPlatform().openUri/openFile` 删了 → `Blaze3D.openUri/openPath`。
- 记忆导出的保存对话框(`MemoryFiles`)从 tinyfd 换成 `SDL_ShowFileDialogWithProperties`:异步,回调可能在别的线程,凭随对话框交出去的编号认出是给谁问的,答复回主线程再向大脑要 zip。

### 渲染:管线类型搬进 `com.mojang.renderpearl.api` ❗
```java
com.mojang.blaze3d.{GpuFormat, buffers.*, pipeline.{RenderPipeline,BlendFunction,ColorTargetState}, platform.BlendFactor,
  systems.{GpuDevice,RenderPass}, textures.*}  → com.mojang.renderpearl.api.{GpuFormat, buffers, pipeline, device, commands, textures}
DynamicUniforms → DynamicGpuData;ChunkSectionInfo(x, y, z, visibility);模型视图与图集尺寸改进 writeTerrainTransform(modelView, w, h)
ChunkSectionLayer.pipeline() → pipeline(boolean multiDraw);pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline))
RenderPass.bindTexture(name, view, sampler) → setUniform(name, view, sampler);区块层多一块 "TerrainUniform"
TextureTarget(label, w, h, useDepth, colorFormat) → (label, w, h, colorFormat, depthFormat)   // Layer 与看一眼的画布用 RGBA8_UNORM + D32_FLOAT
BindGroupLayouts.MATRICES_PROJECTION → PROJECTION + DYNAMIC_TRANSFORMS
RenderSystem.outputColorTextureOverride / outputDepthTextureOverride 没了 → 开一个对着自己画布的 RenderPass
FeatureRenderDispatcher.renderAllFeatures(storage) → try (frame = dispatcher.prepareFrame(storage); pass = encoder.createRenderPass(…)) { RenderSystem.bindDefaultUniforms(pass); FeatureRenderDispatcher.renderAllFeatures(pass, frame); }
VertexConsumer 多一个 setUv3(float, float)(ClientScenePainter.Shifted 转手)
GlobalSettingsUniform.update 的 DeltaTracker 参数 → float 的局部 tick
```
`MixinGuiGraphics` 的 `innerBlit` 描述符跟着换成 `com/mojang/renderpearl/api/pipeline|textures/…`。`SceneLabels.mark` 要带上画布(`TextureTarget`):清深度与画代号的 pass 都对着它。

### 服务端与实体 ❗
- 挥手带动作:`LivingEntity.swing(hand, SwingAnimation, sendToSelf)`;`InteractionResult.SwingSource` 是 `NONE/PREDICTED/SERVER_ONLY`,原版服务端对 `shouldSwing()` 的结果都挥(`swingAndResetAttackStrength`,取自用之前那一叠的 `getInteractAnimation()`,用完可能就没了)。左键的挥手包改名 `ServerboundPunchPacket`,`handlePunch` 按主手的攻击动作挥手并把攻击蓄力清零:她打、挖的每一下走 `ClientPackets.punch()`;右键照原版服务端挥(`Mouse.swing`)。
- 传送回执带位置:`ServerboundAcceptTeleportationPacket(id, x, y, z, yRot, xRot)`,服务端拿它走一遍 `handlePlayerPositionChange`,起点是 `resetPosition()` 记下的位置。她的一刻不走 `tickPlayer`,回执前先 `resetPosition()`。
- `Entity.hurtMarked` → `syncVelocity`;`ClientboundPlayerChatPacket.unsignedContent()` 返回 `Optional`;`ServerboundChatPacket` 的签名是 `Optional<MessageSignature>`。
- `ServerEntity` 的更新间隔是 `UpdateInterval`:`type.hasUpdateInterval() ? UpdateInterval.periodic(type.updateInterval()) : UpdateInterval.NEVER`(与 `ChunkMap` 同一写法)。
- `Level` 不再有 `fuelValues()`、`potionBrewing()`(`SceneLevel` 删了对应覆写)。
- `drop(stack, thrownFromHand, Prediction)`;`Inventory.dropAll` 改成 `createItemStackToDrop(stack, true, false)` 加世界,摘下的饰品照它掉;`onEquippedItemBroken(ItemStack, slot)`;`BundleContents.itemCopies()`;`DataComponentPatch` 没有 `entrySet`,取 `split().added()`;`DisplayInfo` 是记录(`title()`);`FriendlyByteBuf` 的 `writeCollection/readList` 删了。
- 告示牌分面成 `SignTextSlot`(`getText(slot)`、`updateText(fn, slot)`),`SignText` 不可变、改字走 `asMutable().setLine(…).asImmutable()`;告示牌包是 `(pos, lines, slot)`。
- `BlockState.blocksMotion()` 删除,换成标签 `#minecraft:blocks_motion`;床减半落差变成方块属性 `fallDistanceReduction`,寻路的摔伤读它。床:新增 `AbstractBedBlock`,`startSleepInBed(bed, state, rule, pos)`,规则来自 `bed.getBedRule(level, pos)`。
- `DirtPathBlock` → `PathBlock`、`RedStoneWireBlock` → `RedstoneWireBlock`。
- 世界生成:`ConfiguredFeature` 并进 `Feature`(注册表 `Registries.FEATURE`,条目自己会 `place`),`PlacedFeature.feature()` 直接是 `Holder<Feature>`;`Structure.generate` 多一个 `Climate.Sampler`(`randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED)`);`getStructureManager()` → `getStructureTemplateManager()`。
- 配方展示上下文:`ContextMap.builder().set(SlotDisplayContext.REGISTRIES, RegistryAccess).buildAndValidate(…)`,`RecipeProbe.resultOf` 收 `RegistryAccess`。
- authlib:`MinecraftSessionService` → `SessionService`,`yggdrasil.ProfileResult` → `services.ProfileResult`。
- NeoForge(FML 12):`ModConfig.Type.COMMON` 没了,改用 `LOCAL`,文件名显式给 `numen-common.toml`(不给就丢了玩家填的值);`GatherDataEvent.getLookupProvider()` → `getWorldLookupProvider()`。
- `StreamCodec.composite` 上限 14 个字段。

### 测试侧
- 原版 GameTest 服务器的主世界从 `WorldPresets.FLAT` 换成 `FLAT_ALL_DIMENSIONS`(沙漠、67 层砂岩):`GameTestServerWorldMixin` 换回经典超平坦。
- `ServerChunkCache.tickChunks(ProfilerFiller)` 没有 long 参数了(`ChunkTickShuffleMixin`);`TestData` 的全参构造多了维度;`VanillaRegistries.createLookup()` → `createWorldLookup()`;`ServerPacksSource.createVanillaPackSource()` 返回 `VanillaPackResources`,取 `fullResources()`;`RegistryDataLoader.WORLDGEN_REGISTRIES` → `WORLD_REGISTRIES`;`CommandSourceStack` 的名字构造只收一个 `Component`。

### 插件
本分支带 Curios `17.0.0+26.3`(API 重排:模组 id 在 `CuriosResources.MOD_ID`,槽类型在 `CuriosSlotTypes.getSlotTypes/getItemSlotTypes(…, isClient)`)、JEI `31.17.0.109`(`IRecipeType`)、Litematica `0.29.1`(MaLiLib `0.30.2`,Fabric 版,普通 `compileOnly`)。不带 YSM、KubeJS、车万女仆、森罗物语厨房,也不带 FTB Quests。

### 验证
双 loader 编译 + 出包 + datagen + 单测(零跳过)+ 默认 GameTest 两个加载器各 434 条 + 慢批 32 条 + 端到端。

### 选图的文件框(`ChatInputBar.pickFiles`)
同记忆导出的保存框:`SDL_ShowFileDialogWithProperties(SDL_FILEDIALOG_OPENFILE, …)`,`SDL_PROP_FILE_DIALOG_MANY_BOOLEAN` 开多选,过滤器 `png;jpg;jpeg;gif` 与回调常驻;回调可能在别的线程,读文件另起后台线程。tinyfd 在 26.3 的 classpath 上没有。

### 只在真机客户端才能目视验证的部分
沿用 26.2 一档的清单;本档另加:区块层改成 `TerrainUniform` + `ChunkSection` 两块 UBO 之后的看一眼方块层、提交特征改成显式 `PreparedFrame` + 自己的 `RenderPass` 之后的实体与代号、SDL 的保存对话框(记忆导出)、转盘按住移动读 SDL 物理键。

---

## 26.3 → 26.4

本分支(`26.4`)整树以 1.21.1 为底,只在 MC / 加载器 / Java 版本的接口差异与插件取舍上不同,只支持 MC 26.4。26.3 那一档的适配在本档原样成立,下面只记 26.4 新碰到的。
构建旋钮:MC `26.4`、范围 `[26.4, 26.4.1)`、NeoForm `26.4-1`、NeoForge `26.4.0.34-beta`、Java 25、Gradle 9.9.2(Fabric Loom 1.20.2 要 Gradle 9.9 以上)、ModDevGradle `2.0.148`;Curios `18.0.0-beta.2+26.4`(26.4 只有 beta)、JEI `32.5.0.16`。

### 指令系统重写 ❗
- `Commands` 在构造里把指令树转成两份快照:`ParseBox`(解析、执行用,来源是 `ParseContext`)与 `SuggestionBox`(补全、发给客户端的包,来源是 `SuggestionContext`),之后不再读原来的 `CommandDispatcher`;`Commands.getDispatcher()` 没了,取 `commands.parseBox()`、`commands.suggestionBox()`,树只在服务器载入资源时(启动与 `/reload`)建一次。运行中往 `/numen` 下增删的插件指令要到下一次建树才反映。
- 节点的 `requires` 只能是 `PermissionProviderCheck`(`Commands.hasPermission(PermissionCheck)`,权限等级用 `CommandPermissionLevels.LEVEL_GAMEMASTERS` 一类),不再是 `Predicate<CommandSourceStack>`;"来源不是她"这种判据写成自己的 `PermissionCheck`(`config.Lacks`)加她权限集里的一项标记(`Authority.COMPANION`)。`PermissionCheck.CODEC` 按 `PERMISSION_CHECK_TYPE` 注册表编码,指令报告(`--reports`)写每个节点的 `requires` 时读它,所以 `Lacks` 要登记进去:原版注册表只在注册时机可写,NeoForge 在 `RegisterEvent` 里登记,Fabric 在模组初始化里登记,名字与编码都取自 `Lacks`。该注册表按名字编码、不按序号同步给客户端。
- 自定义补全只能是 `CustomSuggestion`:`.suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(names, builder)))`(`SharedSuggestionProvider` 没了,工具函数在 `SuggestionContext`)。
- 参数类型要用 `net.minecraft.commands.arguments` 里的可序列化包装:`StringArgumentType.string()/word()/greedyString()` → `StringArgument.string()/word()/greedyString()`,`IntegerArgumentType.integer(n)` → `IntegerArgument.integer(n)`,取值用 `StringArgument.getString`、`IntegerArgument.getInteger`;不是包装的类型建树时抛出。自己写的参数类型实现 `SerializableArgument`。
- `ParseBox.parse(line, ParseContext.of(player)).unpack()` 取代 `dispatcher.parse` + `Commands.validateParseResults` + 展平;补全与用法在 `SuggestionBox` 上:`box.parse(line, new ServerPlayerSuggestionContext(player)).parseResults()`、`box.getSmartUsage(node, context)`;`ArgumentTypeInfos`(参数类型的登记与设定)没了,类型的称呼与设定从 `SerializableArgument.type().codec()` 编码出来(注册表名字也改了:`brigadier:integer` → `minecraft:integer`,`brigadier:string (type word)` → `minecraft:word`,实体参数的设定写成 `single_result`、`players_only`)。
- `Commands.performPrefixedCommand(source, line)` 不变。

### 渲染 ❗
- GUI 的管线是 `net.minecraft.client.gui.GuiPipeline`(`GuiPipeline.TEXTURED`、`GuiPipeline.of(() -> RenderPipeline…)`),`GuiGraphicsExtractor.blit(GuiPipeline, …)`、`GuiElementRenderState.pipeline()` 返回它;`RenderPipelines.GUI_TEXTURED` 没了。`RenderPipeline` 回到 `com.mojang.blaze3d.pipeline.RenderPipeline`,`ColorTargetState(blend, writeMask)` 不再带格式,自己的管线从 `RenderPipelines.GLOBALS_SNIPPET` 起。
- 贴图:`DynamicTexture`、`AbstractTexture` 没了。`TextureResources.from2dImage(label, image[, sampler])` 上传,`TextureManager.registerProvider(id, new ExternalTextureProvider(resources))` 登记,`getTexture(id)` 返回 `TextureHandle`(`textureView()`、`sampler()`)。`ExternalTextureProvider` 不管显存的生死:`release(id)` 之后要自己关 `TextureResources`(`ui.mc.DynamicTextures` 一处记着)。
- 渲染趟:`createRenderPass(label, RenderPassLayouts.COLOR_DEPTH, colorView, clear, depthView, clearDepth)`,要给布局;`RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass())`。
- 区块网格是"每面一条数据 + 烘焙四边形表"的新格式:`SectionBufferBuilder(buffer, PrimitiveTopology.QUADS, layer)` 的 `addQuad(x, y, z, quad, instance)`、`addFluidQuad(…)`,位置是区段内的(每个通道 8 位,一格 1/15),`FluidRenderer.Output.put(layer, x, y, z, quad, tint, brightness, lightCoords)`;半透明排序 `mesh.sortQuads(buffer, VertexSorting.byDistance(cameraInSection), layer)`。画法:顶点缓冲是 `GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER`,以 uniform `TerrainVertexBuffer` 绑,`ChunkSection` 是一份 `DynamicGpuData.ChunkSectionInfo(x, y, z, visibility, bufferStartOffset, bakedBufferOffset)`(后两个以纹素 `BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT` 为单位),`ChunkSectionLayer.pipeline(multiDraw, improvedFog, cloudsInFog, wireframe, oitStage, hasWaterMask)`;地形着色器用全局设置里的相机位置把区段原点换成相机相对。
- `HudLayer.render(GuiGraphicsExtractor)` 不带 delta;`MixinGuiGraphics` 的 `innerBlit` 描述符第一个参数是 `GuiPipeline`。

### 屏幕与控件 ❗
- 提取接口不再带鼠标与 partialTick:`Screen.extractRenderState(g)`、`extractBackground(g)`、`AbstractContainerScreen.extractLabels(g)`、`AbstractWidget.extractRenderState(g)`;取 `g.mouseX()`、`g.mouseY()`、`g.partialTicks()`(`extractWithoutMouse` 可以暂时关掉鼠标)。
- `Slot(container, slot, x, y, Slot.Section)`:`EQUIPMENT/CONTAINER/INPUT/…/INVENTORY/HOTBAR`,屏幕朗读与 Tab 序按它分组。
- `FormattedText.getString()` 没了,只有 `getString(int limit)`;`Component.getString()` 还在。

### 服务端与实体 ❗
- `Mth.clamp` 没了 → `Math.clamp`。
- 群系按方块坐标:`ChunkAccess.getBiome(x, y, z)` 取代 `getNoiseBiome(quartX, …)`,`LevelReader.getUncachedBiome(x, y, z)` 取代 `getUncachedNoiseBiome`;`Level` 的构造少了 `isDebug` 与 `biomeZoomSeed`,`Level.gatherChunkSourceStats` 删了;`BiomeSource.createUncachedResolver` 返回 `NoiseBiomeResolver`。
- `Entity.doCheckFallDamage(dx, dy, dz, onGround)` → `updateFallDistanceAndCheckFallDamageForClientControlledEntity(Vec3, onGround)`(同一件事:查支撑方块、累加落差、落地结算)。
- `BlockState.getSoundType()` 没了,方块声音是 `BlockSoundSet`:`state.getSounds(level).placeSound()`(`Optional<Holder<SoundEvent>>`);`Structure.generate` 少了 references 参数、返回 `null` 表示无效(没有 `StructureStart.isValid`)。

### 流体交互 🔁
- 实体与流体的交互搬进 `EntityFluidInteraction`(`Entity.fluidInteraction`):`isInWater()`、`isInLiquid()`、`getFluidHeight` 都读它的跟踪表,表只在每一刻开头的 `baseTick` 里按上一刻末的位置更新(`fluidTop >= 脚底 + 0.001` 才算在流体里,`height = fluidTop - 脚底`)。26.3 上身体落进水的那一刻 `isInWater()` 就是真,26.4 上要晚一刻;一刻能落一格多,落点那一格(脚还高过水面 0.001 的那一刻不算水里)就会被越过去。寻路里凡是问"此刻这具身体在不在水里"的(到达判定 `Driver#settled`、落水后的跳、水里还是地上的加速度)都不读身体上的标志,问 `Semantics.feetInWater`(经 `Rig.inWater`):脚所在格是水、水面不低于脚底 + 0.001。物理本身(水里的阻力、浮力 0.04、重力的 1/16)没变。
- `Entity.updateFallDistance` 乘 `fluidInteraction.getFallDistanceMultiplier()`。

### NeoForge
- 数据生成:`event.addProvider(output -> …)` / `event.addProvider(Provider::new)`(带注册表的是 `(output, registries)`),`LanguageProvider(output, locale)`、`ItemTagsProvider(output, lookup)`,模组 id 取自 output;`getGenerator().addProvider(true, …)`、`getPackOutput()`、`getWorldLookupProvider()` 没了。
- HUD:`RegisterGuiLayersEvent` → `RegisterHudLayersEvent`,`registerAboveAll(id, HudLayer)`。
- FML 13。

### 测试侧
- 原版 GameTest 的指令树同样建一次:用例要放进树里的原生指令在建树时登记(`GameTestCommands`,加载器的测试小模组在指令登记事件里调 `registerAll`)。
- 单测里要一个指令来源:`SuggestionContext` 没有现成的无服务器实现,`TestHer` 是一份只有 op 等级与原版注册表的实现。`Commands.createVanilla(selection, Commands.createValidationContext())` 建原版的树。

### 插件
本分支带 Curios `18.0.0-beta.2+26.4`、JEI `32.5.0.16`、Litematica `0.30.0`(MaLiLib `0.31.0`,Fabric 版)。JEI 的说明文字取 `getString(limit)`。不带 YSM、KubeJS、车万女仆、森罗物语厨房,也不带 FTB Quests(同 26.3)。

### 只在真机客户端才能目视验证的部分
沿用 26.3 一档的清单;本档另加:区段网格改成"一个区段一份网格、区段信息各一份 UBO"之后的看一眼方块层(含半透明由远到近)、嵌套 `GuiRenderer` 画离屏画布(`Layer`)与自己的 `GuiPipeline` 四边形、动态贴图的登记与释放。

## 26.4 → 26.4.1

修复版,对本模组没有 API 差异:同一份源码对两版原版、两版 NeoForge 都编得过。分支只支持 26.4.1(`[26.4.1, 26.5)`),版本号不变。

### 原版里变了、我们不碰的
- 网络协议 778 → 779,世界数据版本 5136 → 5141。
- 游戏规则同步:`ServerboundSetGameRulePacket.Entry` 持有 `Holder<GameRule<?>>`(原来是 `ResourceKey`),`GAME_RULE` 进了需要同步的注册表。我们只在服务端读写 `GameRules`,不碰这个包。
- 标识符与模组列表、属性表的网络编码加了长度上限(`Identifier.streamCodec(int)`)。
- `Camera` 的视野封顶 135;场景相机自己建透视矩阵,不经它。
- 渲染调试选项(`GpuDebugOptions`、`GameConfig.renderDebugLabels`)与 Realms 上传的改动。
- 没有 mixin 以上述任何一个类为目标。

### NeoForge
权限接口改成接 `PermissionSetSupplier`(`PermissionAPI.requires`、`NeoPermissionProviderCheck`,命令来源与建议来源多了 `player()`);我们只用原版的 `server.permissions`,不受影响。

### 插件
联动版本:JEI `32.5.0.18`(`jei-26.4.1-*`)、Curios 沿用 `18.0.0-beta.2+26.4`(没有 26.4.1 构建;只在编译期引用其 API,对 26.4.1 编得过,本仓库没有它的运行时测试)。联动的最低版本(`TargetMod`)写本版本编译对着的那几个;NeoForge 上的 Forgematica 在 26.4.1 上还没有发布,下限是它在 26.x 上发布的第一版 `0.5.0`。
