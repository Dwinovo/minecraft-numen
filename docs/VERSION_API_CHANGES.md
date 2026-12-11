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
- 看一眼:画布清成背景色用 `ARGB.colorFromFloat`;读回是 `Screenshot.takeScreenshot(画布, 回调)`(回调里拿 `NativeImage`);`SceneLabels` 清深度是 `clearDepthTexture`;区块层仍是 `RenderType.draw(MeshData)`,画进 `OutputTarget`。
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
3. 嵌套的 `GuiRenderer` 构造器是 `(GuiRenderState, MultiBufferSource.BufferSource, List<PictureInPictureRenderer<?>>)`;画体内的画中画(物品、实体、皮肤预览)要借主渲染器的那张表:先给空列表,再用 `GuiRendererAccessor`(`pictureInPictureRenderers` 是 `ImmutableMap`,加 `@Mutable` 才能换)设成主渲染器的(`GameRendererAccessor.numen$guiRenderer()` 取主渲染器)。`release` 时先把表设回 `Map.of()` 再 `close`,免得关掉主渲染器的东西。
4. `GuiRenderer.render(GpuBufferSlice fog)` 末尾会重置它的状态;雾用一份私有的 `FogRenderer` 取 `FogMode.NONE`。

mixin 的写法教训(Fabric datagen 的客户端运行是唯一能暴露的地方):`@Accessor` 的返回类型必须与字段描述符**逐字相同**(包内可见的类型不能用 `Object` 代);MixinExtras 的 `@ModifyExpressionValue` / `@WrapOperation` 的签名同样要精确。都用能与别的模组共存的挂法,不用 `@Redirect` / `@Overwrite`。

### 看一眼的场景画图
离屏画布不再靠 `OutputTarget` + `MixinOutputStateShard`(都删了):`RenderSystem.outputColorTextureOverride` / `outputDepthTextureOverride` 设成场景的 `TextureTarget` 的两张图,画完在 finally 里清掉;`RenderType.draw` 遵守这两个覆盖。
- 区块层:`RenderType.chunkBufferLayers` 没了,成了 `ChunkSectionLayer`(`pipeline()`、`textureView()`、`label()`);`SectionBufferBuilderPack.buffer(ChunkSectionLayer)`;`ItemBlockRenderTypes.getRenderLayer(fluid)` / `getChunkRenderType(state)` 返回它。`ClientScenePainter` 的 `Meshed.draw(ChunkSectionLayer, TextureTarget)` 自开 `RenderPass`:管线、`Sampler0` 取 `layer.textureView()`、`Sampler2` 取光照贴图、`DynamicTransforms`,`drawIndexed(0, 0, 数量, 1)`。
- 投影、雾、光:`RenderSystem.setProjectionMatrix(GpuBufferSlice, ProjectionType)`,缓冲由 `PerspectiveProjectionMatrixBuffer(名字).getBuffer(Matrix4f)` 给(用完 `close`);雾与光是 `RenderSystem.setShaderFog / setShaderLights(GpuBufferSlice)`,先存主画面的、画完在 finally 里放回;光照 `game.gameRenderer.getLighting().updateLevel(...)` + `setupFor(Lighting.Entry.LEVEL)`;空雾 `new FogRenderer().getBuffer(FogMode.NONE)`。
- `SceneLabels`(标代号)不再借 `GuiGraphics`:色块与引线写进 `BufferBuilder`(`POSITION_COLOR`)走 `RenderType.debugQuads().draw(mesh)`,字用 `font.drawInBatch` 写进游戏的 `bufferSource`,正交投影同样来自 `PerspectiveProjectionMatrixBuffer`,清深度用 `outputDepthTextureOverride`。
- `IBlockMeshing` / `NeoForgeBlockMeshing` 收 `Function<ChunkSectionLayer, VertexConsumer>`(NeoForge 的 `renderBatched` 有这个重载);`Screenshot.takeScreenshot(target, 回调)`;`DynamicUniforms.writeTransform(...)`。

### 其余
- 头顶气泡挂 `MixinLivingEntityRenderer`(`PlayerRenderer` 的 mixin 删了);`ToastComponentAccessor` → `ToastManagerAccessor`。
- 寻路夹具的 `TestBody` 建连接时 `SERVERBOUND_TEMPLATE.bind(decorator, listener)`(绑协议要带上下文,1.21.5 起)。

### 插件
本分支带 Curios(NeoForge)、Litematica(Fabric;NeoForge 上是 Forgematica,没接)、JEI(只有 NeoForge 构建,只接 NeoForge)。车万女仆、YSM、森罗物语、FTB Quests、KubeJS 没有 1.21.8 的构建,都不带。

### 只在真机客户端才能目视验证的部分
`Layer` 的离屏合成(圆角、不透明度、画中画借表)、`MixinGuiRenderer` 与三个访问器在真实 GUI 帧里的生效、`Quads` 的四条自建管线、淡入淡出与准星压暗、看一眼的画图与标代号。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。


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
头顶气泡在提交式管线下的层次与位置、`Layer` 的离屏合成与画中画借表、`Quads` 的自建管线、看一眼的画图(实体与方块实体的提交、标代号)。编译、datagen、GameTest、端到端都覆盖不到,要开客户端看。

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

构建旋钮:MC `26.1.2` / range `[26.1.2, 26.2)` / NeoForm `26.1.2-1` / Fabric `0.148.2+26.1.2` /
**Fabric loader `0.19.2`** / NeoForge `26.1.2.50-beta`。运行时库 gson `2.13.2` / slf4j-api
`2.0.17` 与 1.21.11 完全同版(manifest 逐条核过),ai/build.gradle 数字不动只改口径。

### ⚠ Java 25 ❗（环境级）
26.1 要求 **Gradle JVM 本身是 Java 25**(不是 toolchain)。`java_version=21 → 25`;构建时
`JAVA_HOME` 指 JDK 25(本机可用 gradle 自供给的 `~/.gradle/jdks/eclipse_adoptium-25-*`)。
CI 无需改:workflow 的 setup-java 动态读 gradle.properties 的 java_version。
mixin 的 `compatibilityLevel` 保持 `JAVA_21` 即可(required:true 下 gametest 起得来即为实证)。

### 渲染第四震:GuiGraphics → GuiGraphicsExtractor（api,render-state 提取模型)
```java
GuiGraphics → GuiGraphicsExtractor(类型+import,全量机械替换;并仓树 21 文件)
Screen.render → extractRenderState(+super);renderBackground → extractBackground
AbstractWidget: w.render(…) → w.extractRenderState(…);抽象 renderWidget → extractWidgetRenderState
AbstractButton.renderContents → extractContents
g.drawString → g.text;drawCenteredString → centeredText;renderItem → item;
renderItemDecorations → itemDecorations(fill/blitSprite/setTooltipForNextFrame 不变)
PlayerFaceRenderer → PlayerFaceExtractor(.draw → .extractRenderState,同参,三种重载都在)
InventoryScreen.renderEntityInInventoryFollowsMouse → extractEntityInInventoryFollowsMouse
net.minecraft.client.GuiMessage → net.minecraft.client.multiplayer.chat.GuiMessage
ChatComponent.addMessage(Component) 删除 → addClientSystemMessage(Component)
  // 加行链路 addClientSystemMessage → addMessage → addMessageToQueue,第一句仍是
  // allMessages.addFirst(msg)——新行落 0 位,流式打字机"取 0 位句柄"的前提继续成立。
net.minecraft.client.renderer.state.CameraRenderState → …state.level.CameraRenderState
  // SpeechBubbleRenderer 签名与 MixinLivingEntityRenderer 的 method 描述符都要跟
```
自定义 render 方法(NumenUI 面板/视图层)**保名**,只有原版覆写与原版控件调用点改名。
并仓树的覆写点收敛在三个 Screen(CompanionChatScreen/CompanionWheelScreen/NumenScreen)
+ NumenScreen 的 w.render 循环——IDrawSurface 架构把其余 UI 隔在版本中立层。
McDrawSurface(画布适配器)机械替换即可,enableScissor/disableScissor/pose() 均健在。

RoundRect(自定义 GuiElementRenderState):接口迁包 `client.gui.render.state →
client.renderer.state.gui`(buildVertices/pipeline/textureSetup/scissorArea 方法面不变,
extends ScreenArea 供 bounds;addGuiElement 提交,原 submitGuiElement 改名);RenderPipeline 建造器
`withBlend(BlendFunction) → withColorTargetState(new ColorTargetState(BlendFunction))`、
`withDepthTestFunction(DepthTestFunction) → withDepthStencilState(new DepthStencilState(CompareOp.LESS_THAN_OR_EQUAL, true))`
(BlendFunction 迁 blaze3d.pipeline;DepthTestFunction 类删除);顶点格式 `NEW_ENTITY → ENTITY`。
顶点属性面(addVertexWith2DPose/setUv1/setUv2/setNormal)一字未动。

**AW 命名空间 `named → official`**(原生 Mojang 映射下 official 即 Mojang 名,loom 会拒 named);
AW/AT 目标类 GuiGraphics→GuiGraphicsExtractor,AW 里 guiRenderState 字段的描述符跟着
GuiRenderState 迁包(`client/renderer/state/gui/GuiRenderState`);guiRenderState/scissorStack
字段名不变,ScissorStack 内部类随迁。并仓树 AW 仍住 api/fabric 资源根(下游按声明就地找)。

### Fabric 原生 loom + Fabric API 大迁移
构建:根 build.gradle 插件声明 `fabric-loom-remap → fabric-loom`(同一 1.14.x 线),两个
fabric/build.gradle 同步换插件、删 mappings 块、`modImplementation → implementation`;
core 对 api 的 project 依赖不再走 `namedElements`(原生 loom 无 remap,普通 project 依赖
即 Mojang 名),`include project(':api:fabric')` JiJ 不变;root/settings 其余不动。API:
```java
KeyBindingHelper(keybinding.v1) → KeyMappingHelper(keymapping.v1).registerKeyMapping
HudRenderCallback.EVENT → hud.HudElementRegistry.addLast(Identifier, HudElement)
  (HudElement.extractRenderState(GuiGraphicsExtractor, DeltaTracker),lambda 兼容;
   talk_hint 一层带 TalkHint + NumenHudToasts 两个绘制体,与 neoforge 侧图层同名)
rendering.v1.world.WorldRenderEvents → rendering.v1.level.LevelRenderEvents
  (BEFORE_DEBUG_RENDER 没了 → BEFORE_GIZMOS,ctx.matrices() → ctx.poseStack(),相机仍走 gameRenderer)
ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD → ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL
PayloadTypeRegistry.playC2S/playS2C → serverboundPlay/clientboundPlay
FabricDataOutput → FabricPackOutput;FabricTagProvider.BlockTagProvider → FabricTagsProvider.BlockTagsProvider
  (ItemTagProvider → ItemTagsProvider 同理;FabricDataGenerators 的 createPack/addProvider 不变)
```
NeoForge 侧本档零改动(FMLLoader.getCurrent() 健在,loader 9 静态化预警未兑现;
moddev 2.0.141 原版本直吃 26.1.2-1)。fabric 侧 MixinSoundEngine 的 @Redirect 目标
`SoundBufferLibrary.getStream(Identifier,Z)` 在 26.1.2 逐字节确认仍在,SoundInstance
仍无可覆写的 getStream 钩子——双保险原样成立。

### core/api 侧代差
```java
ClickType → ContainerInput(常量同名;ContainerOps/CraftOps/MenuOps)
ChunkPos.asLong(x,z) → pack(x,z);.toLong() → .pack();.x/.z 私有化 → x()/z()
Entity.interact / Player.interactOn 增加实体相对命中点 Vec3(中身高点为安全默认)
Recipe.assemble 去掉 registryAccess 参数(crafting/single/smithing 全 family;RecipeProbe 跟着断参)
Recipe.group()/showNotification() 由默认实现变抽象(单测的匿名假配方要补;按原版默认 ""/true)
WaterlilyBlock → LilyPadBlock;FarmBlock → FarmlandBlock
SavedDataType 名参 String → Identifier——并仓树三处:CompanionRegistry 沿用旧分支
  numen:companions(保存档兼容),TimerRegistry → numen:timers、EventOutbox →
  numen:event_outbox(两者 26.1.2 均首发,无兼容包袱,取同一命名法)
ServerLevel.getDayTime() 整个删除 → 世界时钟读侧:Level.getOverworldClockTime()
  (读 WorldClocks.OVERWORLD 时钟总刻,即旧 dayTime 的共享日历语义;NumenEvents 的
   事件时间戳与 EntityAgentLoop 的时辰提示都走它;写侧见 gametest 环境一节)
```
BuildValidity 的对账仍是 AUTHORED_PROPERTIES 白名单(版本中立),getValues()/getProperties()
两不碰,本档零触点。authlib 7.0.63:GameProfile 三参构造/name() 访问器与 1.21.11 同形,
MojangSkinLookup/CompanionFactory/NumenPlayer 零改动。载具 mixin 的
isLocalInstanceAuthoritative 在 26.1 变 final——@Inject 不受 final 影响,原样成立;
#56 的 MixinServerCommonPacketListener(send 单参 + connection 字段)逐字健在。

### ⚠ 测试环境:组件绑定迁数据包加载期 ❗
26.1 的 Item 不再自持 DataComponentMap(Item.components() 反委托 holder),绑定发生在
数据包加载(DataComponentInitializers)。headless 测试只跑 Bootstrap.bootStrap() 会在
ItemStack 构造时抛 "Components not bound yet" —— 引导后调
`McTestComponents.bindAll()`(官方 DATA_COMPONENT_INITIALIZERS.build(...).apply() 管线)。
**上下文必须带数据包注册表**:`RegistryAccess.fromRegistryOfRegistries` 只有静态注册表,
防火物品的初始化器查 damage_type 的 `minecraft:is_fire` 标签直接抛 Missing tag,被
@BeforeAll 的 catch 吞掉后整类被 assumeTrue 静默跳过(报告不红,只是没跑)。用
`VanillaRegistries.createLookup()`:静态+全部数据包注册表的引导内容合成一份 provider,
任何标签一律空集(datagen 语义),组件照常绑定。并仓树 core/api 两个测试源码集各持一份
夹具(跨模块不可见),全部 10 个引导点在 bootStrap() 后接 bindAll(),867 条全跑零跳过。

### ⚠ gametest:测试环境泛型化 + 时刻迁世界时钟 ❗
```java
TestEnvironmentDefinition → TestEnvironmentDefinition<SavedDataType>
  setup(ServerLevel) 由 void 改为返回 SavedDataType;新增 teardown(ServerLevel, SavedDataType)
  // 注册面同步泛型化:DeferredRegister<MapCodec<? extends TestEnvironmentDefinition<?>>>、
  //   Holder<TestEnvironmentDefinition<?>>、TestData<Holder<TestEnvironmentDefinition<?>>>
ServerLevel.setDayTime(int) 整个删除 → 世界时钟(WorldClock / ServerClockManager):
  level.dimensionTypeRegistration().value().defaultClock()
       .ifPresent(clock -> level.clockManager().setTotalTicks(clock, 6000));
```
`teardown` **刻意留空**(存档类型取 `Unit`)。26.1 给的是"批次收尾还原现场"的能力,
但这三样前置的本意就是整轮压住环境随机性——尤其随机刻:批间还原成 3,上一批留在
世界里的草方块会在下一批的 setup 重新压住之前退化成泥土,正是这套前置要防的那个坑。

### ⚠ gametest:测试结构目录由平铺改成资源包布局 ❗
26.1 把 `StructureUtils.testStructuresDir` 拆成 `testStructuresSourceDir`(读)/
`testStructuresTargetDir`(写),读侧走 `DirectoryTemplateSource(dir, PackType.SERVER_DATA,
FileToIdConverter("structure", ".snbt"))`——即**当成资源包根目录**解析:
```
gameteststructures/data/numen/structure/floor20.snbt      ← 26.1 布局
gameteststructures/floor20.snbt                            ← 1.21.11 平铺布局
```
不改布局的后果是全部用例 tick 0 即 `Failed to place test structure`。图纸夹具
`japanese_cottage.litematic` 按路径直接读、不走模板系统,仍留在根下;
copyCottageFixture 的读侧跟着走 `testStructuresSourceDir`。结构模板 DataVersion 4189
原样保留,`readStructure` 的 DFU 正向修到 26.1.2,65 条全绿即为实证。

### ⚠ gametest:26.1 的同步加载票据"未载先过期"——常驻 tick 身体不许站在未加载区块里 ❗
本档最大的一坑,现象是**随机批次卡死 → 8G 堆 OOM**(堆里 345 万 ChunkHolder、5794 万条
排队的 ChunkTaskDispatcher 任务,主线程整刻困在 DistanceManager.runAllUpdates 的等级传播)。
逐层取证(临时 mixin 钉 TicketStorage.addTicket 计数+抽样调用栈)后的完整链条:

1. **泄漏源**:四条用例(quote_and_gate / blueprint_second_run / blueprint_restock /
   running_out_of_materials)只 spawn 不 despawn,通过后同伴永久留场;
2. **暴露面**:gametest 同伴无主人,pad 按设计不发票(主人离线不占块);批次结束
   runner 把 forceLoad 全撤,孤儿同伴站进未加载区块;
3. **26.1 独有的引爆器**:玩家类身体不受区块门控、每刻必 tick,原版 tick 的方块读取
   (Entity.isInWall 等)对未加载区块做**同步加载**(UNKNOWN 票,timeout 1 且
   `FLAG_CAN_EXPIRE_IF_UNLOADED`——**区块没载完票也过期**,这个 flag 是 26.1 新引入);
   于是"同步加载→票过期→卸载→再加载"每刻一轮,单个孤儿实测把同一格 chunk 抽了 36 万次,
   任务队列只增不减直至 OOM;后续批次的结构区块永远到不了 entity-ticking,测试全部
   卡在 GameTestInfo.tick 的区块门上(不超时、不失败、只冻结)。
   1.21.11 同一泄漏是**良性**的:那代票据须等区块载毕才可过期,稳态收敛,故全绿。

修法(两层,都是根治):**NumenPlayer.tick() 开头加休眠门**——所在区块未加载即整刻
返回,把设计注释里"pad 失效她就闲置"落到实处(生产面同险:服务器上主人离线的同伴
就是同一颗雷);四条用例补 despawn(全 65 条 spawn/despawn 配对审计过)。修后 66 条
连过 5 轮(远/近坐标都覆盖),单轮 8–9 秒。

**同构负结果**:pad 票据(关掉照炸)、skipPlayer 门(26.1 仍在且 mixin 命中)、
玩家票 PlayerTicketTracker(同伴根本不进 playersPerChunk)、TicketType 位图
(record 形参与 5 个 flag 与 1.21.11 逐字一致)、落位远近(26.1 的 GameTestServer
随机落在 ±1500 万,1.21.11 也一样,远坐标只是批次顺序运气的错觉)——都排查过,均非因。
**上一档手册"失败残留世界导致死亡螺旋、清目录即愈"的结论由此作废**:同一签名的雪崩
在全新世界照样随机出现,病根是本节的泄漏+引爆器,清目录只是重掷了批次顺序的骰子。

### 未发生的预警项
- NeoForge loader 9 静态化没有兑现,neoforge 侧零改动;
- Java 25 只是环境级,mixins.json 不动;
- 权限集/游戏规则/TicketType/ClientInput.moveVector/TagValueInput 桥/CompoundTag
  Optional 化/数据驱动 gametest 框架的注册面——前五档整套适配原样成立,一处未动;
- BlockPos.asLong() 未删(过时的是别的 Stream 方法),WorkBlockMemory 零改动;
- StreamCodec.composite 上限仍 12 字段,NumenLocationsPayload 只改注释口径。

### 版本口径与不迁项
- `skills/tier_progression/SKILL.md` 的 `## Where ores live` 口径 `1.21+ → 1.21+ / 26.x`
  (26.1.2 的 OrePlacements 与 1.21 分布一致,旧分支逐条对过,同一 MC 版本结论直接沿用);
- 注释里的 1.21.11 字样逐条按仍真/不真处理:ShapeRenderer 无 renderLineBox(仍真,改
  本代口径)、vanilla 无 SoundInstance.getStream 钩子(仍真)、McDrawSurface 实现口径
  改 26.1.2、MixinSoundEngine 的优先级实证改本代措辞。

### 只在真机客户端才能目视验证的部分
与上一档同一份清单,且本档在渲染语义上只做了签名/包名的机械替换,没有改绘制逻辑:
头顶气泡的实际观感、转盘的物理按键接管、GUI 圆角 SDF 的渲染结果、快捷对话/语音三件套、
编辑卡/绑定点/召唤卡/Y 输入行在提取模型下的形态。本档另加两项因为换了 API 才需要重看:
HUD 图层换 `HudElementRegistry.addLast` 后快捷对话提醒的层级与位置;调试线换挂
`LevelRenderEvents.BEFORE_GIZMOS` 后寻路调试覆盖层的深度关系。

### 26.1.2 落地实录（并仓迁移）
树落底 1.21.11 尖(d5364657)后单跳本档。提交序列:树落底 → build(旋钮/原生 loom/
AW official/Java 25/CI 门)→ api(渲染第四震/Fabric API 迁移/世界时钟/SavedDataType)
→ core(ContainerInput/ChunkPos/assemble/gametest 泛型化与资源包布局/单测补绑)→
fix(未加载区块身体休眠 + 四条用例补 despawn)。双 loader 出包 + datagen 四路(生成物
零漂移)+ 867 单测零跳过 + gametest "All 66 required tests passed" ×5。旧独立仓
26.1.2 分支(api@c4a3c78 / core@59fd3fd8)的 GuiGraphicsExtractor 形态、loom 构建
文件、AW/AT 全部照抄成立;本档并仓树**新**碰到的是:世界时钟的**读侧**
(getOverworldClockTime,旧分支只趟过写侧)、SavedDataType 多出的两处(计时器/事件
暂存箱,0.1.1 后新增)、Recipe.group()/showNotification() 抽象化咬到单测假配方、
RecipeProbe 断参,以及上面整节的同步加载票据雪崩——前几样五分钟的事,最后一个吃掉
了本档大半排障时间,也推翻了上一档的一条旧结论。

## 26.1.2 对齐 1.21.1 @7a3d3e251（0.1.3 功能面：程序执行、网络包、FakeClient、外观、背包装备、bench）
方法:整树落成 1.21.1 的树,再把本分支的平台差异按 B26(`ddc705e63`)补回去,编译器与 GameTest 点名。
本档**新**碰到的(旧并仓树里没有这些代码):

### 代码侧
- **SavedData 的新代码全走 `SavedDataType`**:`PlacedBlocks`(`numen:placed`)、`PermissionStore`(`numen:permissions_<uuid>`)、
  `Built`(`numen:built`)各带一份 `CODEC`;单测与 GameTest 的"往返"走它,不再 `save`/`load(CompoundTag)`。
- **`Inventory` 主背包私有化、副手/盔甲迁进 `EntityEquipment`**:`items` → `getNonEquipmentItems()`、`offhand` →
  `setItem(Inventory.SLOT_OFFHAND, …)`、`selected` → `getSelectedSlot()/setSelectedSlot()`。**机械替换会误伤 Lua 文本**:
  `numen.inv.items()` 这类字符串里的 `.items` 也被换成 `getNonEquipmentItems()`,GameTest 才抓得到。
  单测里自造 `Inventory` 要和实体共用同一个 `EntityEquipment`(反射写 `equipment` 字段)。
- **权限换成权限集**(`CommandSourceStack` 构造、`hasPermission`):`LevelBasedPermissionSet.OWNER/ALL/forLevel(…)`、
  `permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)`。`OpList` 条目是 `NameAndId` + 权限集。
- **环境属性**:`DimensionType.ultraWarm()` 没了,`WATER_EVAPORATES` 要位置才能查;"这个维度水会不会蒸发"读
  `dimensionType().attributes().applyModifier(attribute, attribute.defaultValue())`(`pathing` 的 `Semantics.waterEvaporates`)。
- **`ServerPlayer` 继承成员类型 `WaypointTransmitter.Connection`**:在 `ServerPlayer` 子类里写 `Connection` 解析到它,
  不是 `net.minecraft.network.Connection`,要写全名。
- **mixin 目标全部对着 26.1.2 反编译源核对过**:`ServerCommonPacketListenerImpl.send(Packet, ChannelFutureListener)`、
  `ItemEntity.hurtServer`、`CraftingMenu` 的 `slotChangedCraftingGrid`(`ServerLevel` 参数)、`ToastManager` 访问器改名。
- **`ConfigSync.syncPendingConfigs` 要求非内存连接有待同步登记**:没有客户端的模拟主人连接(GameTest 的 `OwnerLine`、bench 的
  `OwnerConnection`)必须报 `isMemoryConnection() == true`。
- **客户端没有全局着色器颜色**:界面淡入淡出走 `Fade`(环境 alpha),在 `McDrawSurface`/`Nb`/`Sprites` 与直接 `g.fill/text/blitSprite`
  的几处收口;`Sprites.draw` 用完把 `Fade` 复位。聊天链接点击走 `clickUrlAction`,`ChatView` 用 `ClickableStyleFinder` 找链接。
- **NeoForge FML 11**:内嵌资源根经 `IModFile.getContents().getContentRoots()` 找(`findFile` 不返回目录,`ModJar`);GameTest 登记
  经 `RegisterGameTestsEvent`,只在 `GameTestHooks.isGametestEnabled()` 时挂。
- **`Hotbar`**:`handlePickItem` 包没了,换成 `pickSlot` 一类的服务端入口。

### 测试侧
- **GameTest 数据化**(1.21.5 起):`@GameTest`/`@BeforeBatch`/`@GameTestHolder` 全删。用例类上自带三枚注解
  (`NumenTest`/`NumenBeforeBatch`/`NumenAfterBatch`,住在寻路的 GameTest 源码集),`NumenGameTests` 经 FML 注解扫描登记成
  `NumenTestInstance`,批次的开场收尾包成 `NumenTestEnvironment`;同批次仍同批跑。**自带 test_instance 类型,不用原版
  `FunctionGameTestInstance`**(`TEST_FUNCTION` 注册表在引导时冻结)。用例名 `numen:<类名小写>.<方法名>`。
- **结构模板**放 `data/<ns>/structure/` 资源包布局,而且 **helper 的原点在模板第 1 层**(模板在原点下一层):1.21.1 的地板模板要在底下
  再垫一层(`size.y+1`、全部方块 y+1、原 y0 层再复制成新 y0),否则整个场地矮一格。
- **批次开场钉住场地**:`RANDOM_TICK_SPEED=0`、`FIRE_SPREAD_RADIUS_AROUND_PLAYER=0`(26.1 的火在有玩家的区域里按刻变老,身体是玩家;
  随机刻让草皮枯成泥土、耕地失水——用例对账看"除了她动过的一格都没变")。
- **GameTest 服务器不限速**:26.1 的一刻只要几十微秒(实测每秒两万多刻,1.21.1 约 600),`setTickRate` 压不住(`GameTestServer.waitUntilNextTick` 直接跑任务,不等)。按刻写的时限与异步搜索(按墙钟)的快慢比不靠补刻节奏:寻路用例的夹具在导航等搜索时这一刻等它回来(`Trial.Run.awaitSearch`)。
- **评测(bench)**同样数据化:`Bench.suite` 返回 `Optional<Bench.Run>`,场景类的方法标 `@BenchSuite`,`NumenBench` 在
  `RegisterGameTestsEvent` 里扫出来、每组登记一条 `BenchTestInstance`(模板借核心的 `numen:floor16`);世界时间走世界时钟、
  `GameRules.ADVANCE_TIME/ADVANCE_WEATHER/SPAWN_MOBS`。

### 联动
- **车万女仆、森罗物语:厨房**:NeoForge 版封顶 1.21.1,这条分支不建这两个联动模块。**Curios**:`15.0.0+26.1.2`(Curios 自家 maven),
  只有 `ItemStack.getTags()` → `typeHolder().tags()` 一处要改。**FTB Quests**:`26.1.2.8` 存在(maven.ftb.dev),但 26.1 的事件 API
  整个换了(`api/event/*Event` + `Data`,`events.ObjectCompletedEvent`/`TeamEvent` 没了,`ServerQuestFile.INSTANCE` 私有),联动要重写,
  这一档没做。

### MixinExtras
1.21.1 有四处 mixin 用 `@WrapMethod`(要 MixinExtras ≥ 0.4,版本过旧时静默不生效)。26.1.2 上:NeoForge 的 GameTest 日志
`MixinExtrasServiceImpl(version=0.5.4)`;Fabric loader 0.19.2 的 jar 内嵌 `mixinextras-fabric-0.5.4.jar`。两边都够,不用内嵌。


## 26.1.2 对齐 1.21.1 @352c6fec8（0.1.5）
方法:不再从 1.21.1 直接移,而是以 1.21.11 的对齐结果(`align-1.21.11`@76a05df2c,已含 352c6fec8 及之前的通用修复、1.21.2+ 的各项适配)为底,
把 26.1.2 相对 1.21.x 的那一段差异三方合并进去(差异取自上一轮 26.1.2 的落地,基准是 1.21.1@19c8710b0),冲突一律先取 1.21.11 那边的写法,
再由编译器与 GameTest 点名补 26.1 的差异。同一处 API 差异在 1.21.x 线上已经适配过的,这里不再另写一份。下面只记 1.21.11 → 26.1.2 这一段。

**构建旋钮**:NeoForge 换成正式版 `26.1.2.126`(`26.1.2.50-beta` 太旧,KubeJS `26.1.2-8.0.8` 要求 `26.1.2.110` 以上);其余同上一节。
Fabric 是原生 Loom(`net.fabricmc.fabric-loom`,不重映射,没有 `mappings`、`mod*` 配置);paperweight-userdev `2.0.0-beta.22` 认得
`26.1.2.build.74-stable` 开发包。e2e 的 MCProtocolLib 用 `26.1-1`(与 26.1.2 同一个协议号)。

**GameTest 夹具(1.21.11 的数据驱动框架之上)**
- 测试环境带存档类型:`TestEnvironmentDefinition<SaveData>`,`setup` 返回存档、`teardown(level, 存档)`;`NumenTestEnvironment` 是 `<Unit>`。
  测试实例的数据是 `TestData<Holder<TestEnvironmentDefinition<?>>>`,构造多一个 `padding`(给 0)。
- 登记点:26.1 每个数据注册表一个装载任务,`GameTestRegistrationMixin` 挂 `RegistryLoadTask.freezeRegistry` 开头(读完、冻结前)。
- `GameTestServer.create` 多一个 `int repeatCount`;`StructureUtils.testStructuresDir` 拆成 `testStructuresSourceDir`/`testStructuresTargetDir`。
- 结构模板目录是资源包的布局:`syncGameTestStructures` 把各模块的模板放进 `data/<套件名>/structure/`,命名空间参与查找。借 Numen 地板的
  联动用例与评测写全名 `numen:floor16`(YSM、KubeJS 的用例,`Bench.ANCHOR`)。Fabric 不再另做一份 `gametest/structure` 资源,两边读同一个目录。
- 天气归服务器:`MinecraftServer.setWeatherParameters(4 参)`,用例夹具经 `GameTestWorld.setWeather`;
  时刻是世界时钟(`GameTestWorld.setDayTime`:维度类型的默认时钟拨总刻数)。
- 区块刻洗牌的 `tickChunks` 有两个重载,`ChunkTickShuffleMixin` 写全描述符 `(ProfilerFiller, long)`;`Util` 在 `net.minecraft.util`。
- `ChunkPos` 是记录(`x()`/`z()`)。

**单测**
- 物品的数据组件在数据包加载期才绑:单测会话开头经 JUnit 的 `LauncherSessionListener` 引导一次(Numen API 的 `McTestComponents`、寻路夹具的
  `VanillaSession`,后者也绑原版方块/流体标签)。因为原版标签在会话开头就绑好了,改绑标签的测试(`GateTerrainTest`)收场时原样绑回,不清空。

**代码侧**
- `BlockTags.DIRT` 拆了:现在只剩三种泥土,原来的整族(草方块、灰化土、菌丝、泥巴、苔藓块)是 `#minecraft:substrate_overworld`。
  滑翔落点的"天然方块"(`Landings.natural`)与 `numen:natural` 标签都改认它。
- `SavedDataType` 的名字是 `Identifier`:存档文件落在 `data/numen/<名>.dat`(`numen:companions`、`numen:placed`、`numen:permissions_<uuid>`、
  `numen:nav_clock`、计时器),与本分支 0.1.4.x 的名字一样。从 1.21.x 的世界跨大版本升上来时,旧名字(`numen_xxx.dat`)的文件不会被读到(遗留)。
  旧版服务端出箱的一次性迁移(`ServerBrains.legacyOutbox`)照同一条规则找 `numen:event_outbox` → `data/numen/event_outbox.dat`。
- 界面:`GuiGraphics` → `GuiGraphicsExtractor`(`drawString` → `text`、`renderFakeItem` → `fakeItem`、`PlayerFaceRenderer.draw` →
  `PlayerFaceExtractor.extractRenderState`);整块界面淡入淡出仍是 `GuiAlpha` + `MixinGuiGraphics`,三个提交口换成 `innerFill`、
  `text(Font, FormattedCharSequence, …)`、`innerBlit(RenderPipeline, GpuTextureView, GpuSampler, …)`。`CameraRenderState` 在 `renderer.state.level`。
- 世界里的线(寻路调试线、征询轮廓)走原版 gizmo:Fabric `LevelRenderEvents.BEFORE_GIZMOS`,NeoForge `RegisterDebugRenderersEvent`。
- `Item.getName()` 要 `ItemStack`(取默认那一叠的 `getItemName()`);`Recipe.assemble` 不再要注册表;`Recipe.group()`/`showNotification()` 变抽象。
- 本地玩家 `displayClientMessage(…, false)` → `sendSystemMessage`。

**联动**:Curios `15.0.0+26.1.2`、YSM `2.6.5`(26.1)、KubeJS `26.1.2-8.0.8`(Rhino `2101.2.8-build.91`;运行期还要 Better Advanced Tooltips
`2601.1.0-build.11`,`2601.1.1-build.12` 的 mods.toml 写的是 NeoForge 26.3 以上)、Litematica `0.27.14`/MaLiLib `0.28.12`(26.1 的发布物就是
Mojang 名,普通 `compileOnly`)、JEI `29.53.0.115`。KubeJS 用例脚本里杀目标是 `target.kill(target.level)`(`Entity.kill` 要 `ServerLevel`)。
不带:车万女仆、森罗物语厨房(没有 26.1 构建)。

**FTB Quests 联动(只 NeoForge)**:FTB Quests `26.1.2.10`、FTB Library `26.1.2.12`、FTB Teams `26.1.2.5`(Quests 构建时声明的一组)。
这一代 FTB 不再用 Architectury,联动照新接口重写,设计不变(她是真玩家、同队一起推进、奖励进她背包要报告):
- "是不是假玩家"挪进 FTB Library 的 `NeoMiscImpl.isFakePlayer`(凡是 `ServerPlayer` 子类都判假,判据同 Architectury)。联动自带一份
  窄 mixin(`numen_ftbquests.mixins.json`,`neoforge.mods.toml` 里 `requiredMods = ["ftblibrary"]`),对同伴答"不是"。
- 完成事件:`ObjectCompletedEvent` 没了,换成进度事件 `QuestProgressEvent`/`ChapterProgressEvent`(类型 STARTED/COMPLETED,数据是
  `ProgressEventData`:队伍、对象、在线成员);NeoForge 上由 FTB Library 转成 `FTBQuestsEvent.QuestProgress/ChapterProgress` 发到
  NeoForge 总线。换队是 `FTBTeamsEvent.PlayerChangedTeam`(数据里 `player()` 不在线为 null)。
- `ServerQuestFile.INSTANCE`/`ClientQuestFile.INSTANCE` 私有化 → `getInstance()`;客户端玩家取 FTB Library 的 `ClientUtils.getClientPlayer()`。
- 任务书数据从 NBT 换成 JSON5(`de.marhali.json5.Json5Object`,FTB Library 内嵌的 json5-java `3.0.0`):`readData` 对必有的字段
  `orElseThrow`。用例照编辑器的做法搭任务书:新对象先填好(物品任务的物品),写出自己的数据再读回。
- 标题原文的解析照 FTB 的 `TextUtils.parseRawText`:先把 Unicode 转义还原(commons-lang3 的 `UnicodeUnescaper`),JSON 走
  `ComponentSerialization.CODEC`。
- 26.x 的 GameTest 登记不再看 `neoforge.enabledGameTestNamespaces`,NeoForge 自己的联网协商用例因此进了每一次跑批;装着 FTB 时
  原版客户端被 FTB 的频道拒之门外,和这条用例要查的"我们的频道"无关。照 1.21.1 的口径,运行配置只开联动命名空间时不带这条用例。
- 26.2、26.3 没有 FTB 的构建,这两档不带。
