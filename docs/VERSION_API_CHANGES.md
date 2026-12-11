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

## 1.21.10 → 1.21.11 ✓（已验证:对齐 1.21.1@7a3d3e251 后的并仓树双 loader 编译 + 出包 + datagen + 1799 单测 + 567 条游戏内用例 ×3 + 评测自检）

构建旋钮:MC `1.21.11` / range `[1.21.11, 1.22)` / NeoForm `1.21.11-20251209.172050` /
Fabric `0.139.5+1.21.11` / NeoForge `21.11.42`。运行时库跟着跳了一档:
gson `2.13.2` / slf4j-api `2.0.17`(ai/build.gradle 的"与 MC 运行时同版"声明要跟表,
1.21.10 还是 2.11.0/2.0.16——错了不报错,launcher manifest 是唯一真源)。

### Mojang 大改名（机械替换但要逐点确认）❗
```java
ResourceLocation → Identifier                      // 类改名,包仍 net.minecraft.resources,工厂方法全保留;并仓树 165 处/53 文件
ResourceKey.location() → identifier()              // 19 处:dimension().location()/ref.key().location()/unwrapKey k.location()/builtInRegistryHolder().key().location()
net.minecraft.Util → net.minecraft.util.Util       // 迁包,28 处(import 与全限定名都要改)
RenderType → net.minecraft.client.renderer.rendertype.RenderTypes   // 移包+复数化;lines()/text() 同名保留,2 文件
```
- `SkillRegistry` 的 `info.location()` 是自有 record 访问器(返回 `Path`),3 处**不要**跟着替换——
  逐调用点看接收者是不是 ResourceKey。
- **脚本替换必须大小写敏感** ❗:PowerShell `-replace` 默认不敏感,`net\.minecraft\.Util`
  会咬到 `net.minecraft.util.*`(炸出 `util.Util.FormattedCharSequence`),`monster\.Zombie`
  会咬到刚替换出的 `monster.zombie.` 新包名。用 `[regex]::Replace`,替换完全树复核。
- **排除 gradle build 目录的过滤器别误伤源码包** ❗:`core/build/`、`core/task/build/`
  两个蓝图建造包就叫 build,`-notmatch '\\build\\'` 会把它们整包漏掉(BuildPalette/
  BuildShapes 的全限定 ResourceLocation 因此漏网,编译才现形)。

### GUI（api）
```java
AbstractButton.renderWidget → renderContents       // 本树零触点:NumenUI 不走 AbstractButton,EditBox 系仍 renderWidget
KeyMapping 构造第 4 参 Category                     // 上档已就位,确认即可
ShapeRenderer.renderLineBox 整个删除                // → PathDebugRenderer 12 棱 seg() 自绘(seg 本来就有,drawBox 改内联 12 条)
```

### 实体类包重组（api/core,共 8 文件）
```java
net.minecraft.world.entity.monster.Spider          → monster.spider.Spider          // CaveSpider 同包(本树未用)
net.minecraft.world.entity.monster.Zombie          → monster.zombie.Zombie          // ❗路书外:本体也迁了(gametest 在用)
net.minecraft.world.entity.monster.ZombifiedPiglin → monster.zombie.ZombifiedPiglin
net.minecraft.world.entity.vehicle.AbstractBoat    → vehicle.boat.AbstractBoat      // ❗路书外:旧树只用具体类 Boat 没趟过;instanceof 语义不漂移
// Creeper/EnderMan/Enemy/Monster 未动
```

### 玩家权限等级换成权限集 ❗（api:Companions.applyGameMode、NumenScreen ×2）
```java
player.hasPermissions(2)
    → player.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER)
// 客户端 LocalPlayer 同一写法(原版已同步);判据语义不变:创造档仍是「有 gamemode 权限 或 主人在创造」放行。
```

### 游戏规则迁包 + 规则对象化 ❗（gametest:NumenTestEnvironment、core/pathing/bench 的 GameTest 夹具）
```java
net.minecraft.world.level.GameRules → net.minecraft.world.level.gamerules.GameRules
level.getGameRules().getRule(RULE_RANDOMTICKING).set(0, server)
    → level.getGameRules().set(GameRules.RANDOM_TICK_SPEED, 0, server)   // 取值侧 getInt(RULE) → get(RULE)
RULE_DOMOBSPAWNING → SPAWN_MOBS      RULE_DAYLIGHT → ADVANCE_TIME      RULE_WEATHER_CYCLE → ADVANCE_WEATHER
RULE_NATURAL_REGENERATION → NATURAL_HEALTH_REGENERATION
RULE_DOFIRETICK(布尔) → FIRE_SPREAD_RADIUS_AROUND_PLAYER(整数,-1 处处蔓延,0 谁身边都不蔓延)
```
随机刻不停摆就重演 1.21.8 的坑(草方块被随机刻退化);火不关,`passes_cactus_fire_berries_and_magma_unhurt` 里的火会老化而红。
两条都由 `NumenTestEnvironment.setup` 统一定(见上文 1.21.10 档的"GameTest 环境规则")。

### 1.21.1 功能面首次趟到的两处（路书没列——旧 0.1.1 树无此代码,以反编译源为准）
- **`DimensionType.ultraWarm()` 删除**(core:MLGChain)→ 环境属性表:
  `level.environmentAttributes().getValue(EnvironmentAttributes.WATER_EVAPORATES, pos)`,
  与原版 `BucketItem` 蒸发分支同源同判。
- **`Player.BedSleepingProblem` 枚举 → record**(core:SleepOps/SleepOpsTest)——
  `record BedSleepingProblem(@Nullable Component message)`:`getMessage()` → `message()`,
  `name()`/`values()` 没了;常量剩 TOO_FAR_AWAY/OBSTRUCTED/OTHER_PROBLEM/NOT_SAFE,
  "白天不能睡"类拒绝改由 BED_RULE 环境属性 `asProblem()` 供文案(仍带原话);
  null 文案只剩 OTHER_PROBLEM。测试改点名常量。

### #56 两条症状在本树的判定 ❗
- **假玩家伤害免疫**:根因是 1.21.x 的客户端加载门——`ServerPlayer.isInvulnerableTo`
  含 `!connection.hasClientLoaded()`,新建连接自带 60 tick 宽限倒计时(在
  `ServerPlayer.tick()` 里递减)。本树 NumenPlayer.tick 走 super.tick,计时会走完,
  故只剩**每次出生 3 秒无敌窗口**;本树由 `FakeClient` 在看见 `LEVEL_CHUNKS_LOAD_START` 时替客户端补
  `handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket())` 上报(进服、换维度、重生都走它,见 1.21.8 档),窗口归零。
  `fall_damage_reaches_the_body` ×3 过。注意 vanilla 的 `markClientLoaded()` 是
  **private**——NeoForge 补丁源里 public,又一例"反编译源是补丁后的"陷阱
  (common 对 vanilla NeoForm 编译,得走 handleAcceptPlayerLoad 公开门)。
- **传送门寻路**:本树判定链(canWalkThroughBlockState 无点名 →
  `isPathfindable(LAND)` 默认 = 非整格碰撞 → 可通行)对 nether_portal 与 1.21.1
  同判;NetherPortalBlock 两版都无 isPathfindable 覆写,blocksToAvoid 默认空。
  旧树症状出自已退役引擎。测试套无传送门用例,穿门全程真机未验。

### 同构负结果与免动项
- `StreamCodec.composite` 上限 11 → 12 字段(本 record 9 个两版都装下,仅注释口径)。
- vanilla `SoundInstance` 仍无 `getStream` 钩子(官方 mappings 证实),fabric
  MixinSoundEngine 靶点原样;`Sound.getLocation()/getPath()` 未改名(SoundInstance
  的 `getLocation()` 改成了 `getIdentifier()`,本树零触点)。
- 本树没有 AT/AW;mixin 全家靶点在(气泡 submit 四参、载具 isLocalInstanceAuthoritative 双分支、`MixinGuiGraphics` 三个提交口——
  `submitBlit` 多了一个 `GpuSampler` 形参但 int 的序号不变——与 1.21.10 一致)。
- FMLLoader.getCurrent() 中转在 21.11.42 仍在。
- 夹具 .snbt 仍 DataVersion 3955,DFU 正向升到本代,不硬盖。
- HitResult.getLocation()(Vec3)与大改名无关,别误替换。

### 2026-10 对齐 1.21.1 @ 7a3d3e251(0.1.3 之后约 900 个提交)追加 ❗

方法同 1.21.8、1.21.10 两档:树落底在上一档对齐完的 `align-1.21.10`,把旧 1.21.11 分支相对 1.21.10 的适配重放上去。
这一档 83 个文件里绝大多数是机械改名,**不走三方合并**(被对齐删掉、搬走的文件会在合并里复活,冲突解到"取我方"再逐处补改名也一样麻烦),
改成"取上一档整树 + 全局机械替换 + 编译驱动补漏"。机械替换的陷阱:
- 全局把 `.location()` 换成 `.identifier()` 会咬到别的类的同名访问器(`SkillInfo.location()`、`TagKey.location()` 都还叫 location,编译才发现);
  替换完逐个看 diff,别信"能编译就对"。
- 实体类包重组按 1.21.11 反编译源逐个类名找新位置,不手写:`animal.Pig/Cow/Chicken` → `animal.pig/cow/chicken.*`、
  `npc.AbstractVillager` → `npc.villager.*`、`projectile.Snowball` → `projectile.throwableitemprojectile.*`、`vehicle.Boat/AbstractBoat` → `vehicle.boat.*`、
  `monster.Zombie/ZombifiedPiglin` → `monster.zombie.*`、`monster.Spider` → `monster.spider.*`。

**新 1.21.1 功能面新踩到的**
- 世界线框:`ShapeRenderer.renderLineBox` 没了。新增 `client/debug/LineBox`(12 条棱各走一条线段,法线取线段方向),寻路调试覆盖层与征询轮廓共用;
  `RenderType` → `rendertype.RenderTypes`(`lines()`/`text(...)`)。
- 聊天里的链接:`Screen.handleComponentClicked(Style)` 与 `StringSplitter.componentStyleAtWidth` 都没了。找指针下的样式改交给原版的
  `ActiveTextCollector.ClickableStyleFinder`(把这一行文字按它画的位置喂进去);点开按原版 `Screen.clickUrlAction` 的规则自己做(它是 protected static):
  看 `chatLinks` 选项,开了 `chatLinksPrompt` 就走 `ConfirmLinkScreen.confirmLinkNow(原屏, uri)`(确认完回到这个面板),否则直接 `openUri`。
- 命令源权限:`.requires(source -> source.hasPermission(2))` → `.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))`;
  `new CommandSourceStack(..., int level, ...)` → 权限集 `LevelBasedPermissionSet.OWNER/GAMEMASTER/forLevel(PermissionLevel.byId(n))`;
  `ServerOpListEntry(…, int, bool)`、`withPermission(int)` 同理。
- 方块倒水蒸发:除 MLGChain 外,**寻路模块也用**——`WorldView.ultraWarm()` 改名 `waterEvaporates(BlockPos)`。`WATER_EVAPORATES` 是**按位置**的环境属性,
  `getDimensionValue` 会抛 `Position must always be provided for positional attribute`(第一次跑 GameTest 时 `numen.route.plan` 整条红才发现)。
  活世界逐点问;搜索用的快照在**主线程**捕获时按快照中心采一次、整片共用(工作线程取不了环境属性;原版只有维度类型会把它设成真)。
- `Player.canInteractWithBlock/Entity` → `isWithinBlockInteractionRange/isWithinEntityInteractionRange`(寻路的 `PlayerHands`)。
- `ServerOpListEntry`/`MinecraftServer.getProfileCache` 在 1.21.10 档已处理;本档 `Curios` 14.0.0+1.21.11 照编(API 有几处标了 `[removal]`:
  `IItemHandler.isItemValid/extractItem`、`CuriosApi.MODID/getSlots/getItemStackSlots`,下一档要换新接口)。
- 引擎里 `FakeClient` 已有加载回执,**不要**再采纳旧 1.21.11 分支在 `CompanionFactory` 里加的那一句(单一出处)。

**联动(plugins/)**
- 本代只移植 Curios(`curios-neoforge:14.0.0+1.21.11`)。TLM、YSM、森罗物语厨房、FTB Quests 在 1.21.11 上没有可取的构建
  (Modrinth/maven.ftb.dev 查法同前两档;FTB Quests 的 maven 只有 2101.x、2111.x 与 26.1.2.x)。

**MixinExtras**:NeoForge 日志 `MixinExtrasServiceImpl(version=0.5.3)`;Fabric 的 datagen 运行日志 `MixinExtras|Service … version=0.5.0`
(加载器 0.18.1 自带 `mixinextras-fabric-0.5.0`),均 ≥0.4,不需要自带。

### 2026-11 对齐 1.21.1 @ 352c6fec8(0.1.5)❗

方法:以 `align-1.21.10`(已对齐 352c6fec8、带 1.21.10 平台适配)整棵树为底,旧路径的残留文件逐个删,再把 1.21.10→1.21.11 的适配重放上去:
机械改名用脚本(大小写敏感、只改认得的写法),其余靠编译、单测、GameTest 找。1.21.8、1.21.10 两档的 GameTest 夹具、可复现机制、统一写法
在本档原样成立,下面只记 1.21.11 新碰到的。

**改名与迁包**(机械替换,上一节的陷阱照旧)
- `ResourceLocation` → `Identifier`、`ResourceKey.location()` → `identifier()`、`net.minecraft.Util` → `net.minecraft.util.Util`、
  `RenderType` → `rendertype.RenderTypes`、`GameRules` → `gamerules.GameRules`、`ResourceLocationArgument` → `IdentifierArgument`、
  `Codec.unit` → `MapCodec.unitCodec`(寻路的 `NavClock`)。
- 实体类包:`animal.pig/cow/chicken`、`npc.villager`(`AbstractVillager`、`VillagerProfession`、`VillagerDataHolder`)、
  `projectile.throwableitemprojectile.Snowball`、`vehicle.boat`、`vehicle.minecart`、`monster.zombie`、`monster.spider`。

**世界线框**:`ShapeRenderer` 只剩 `renderShape(PoseStack, VertexConsumer, VoxelShape, x, y, z, argb, lineWidth)`,lines 管线的顶点格式
逐顶点带线宽。征询轮廓(Numen API)与寻路调试覆盖层(Numen)的方框都交给它(方块是一个小方块形状加偏移,实体是 `Shapes.create(包围盒)`),
寻路调试的折线与竖线是自己的线段、逐顶点写 `setLineWidth`;线宽都取 `Window.getAppropriateLineWidth()`,与原版方块选中框相同。
两处分属两个模块(Numen 编译期只看得见瘦 api jar),所以不另做共用的画线助手。

**权限集**:`NumenPlayer.permissions()` 返回 `Authority.commandPermissions`(`PermissionSet`);`IPermissions.commandPermissions` 没主人时是
`NO_PERMISSIONS`,有主人取 `getProfilePermissions`;`ModPermissions.levels` 问 `permissions().hasPermission(new Permission.HasCommandLevel(...))`;
客户端面板判 `Permissions.COMMANDS_GAMEMASTER`。命令源、op 名单条目、`withPermission`、`.requires` 的写法见上一节。

**游戏规则**:规则是 `GameRule<T>`,`get(rule)` / `set(rule, value, server)`。用例夹具改规则只经 `GameTestWorld.setRule(level, rule, value)`(传 `MinecraftServer`)。

**倒水蒸发**:上一节的 `WorldView.waterEvaporates(BlockPos)` 照做;`CostModel.mayCatch(view, pos)` 按落点问,`Drop` 把落点传进去;
地形烘焙的 `ultra_warm` 键名不变(数据集的键),值取 `WATER_EVAPORATES`。

**其它**:`BedSleepingProblem` 是 record,`SleepOps.explain` 取 `message()`,只有 `OTHER_PROBLEM` 没文案;聊天面板的链接点开走自己的
`openLink`(看 `chatLinks`/`chatLinksPrompt`,`ConfirmLinkScreen.confirmLinkNow` 或 `openUri`)。

**依赖**:Gson 2.13.2、slf4j 2.0.17(本版游戏自带的版本,编译与单测都对着它)。端到端的协议客户端用 MCProtocolLib `1.21.11-1`,
它带的 Adventure 4.25 不再另提版本。

**联动**:带 Curios(`14.0.0+1.21.11`)、JEI(`27.54.0.116`)、FTB Quests(`2111.1.5`,与它构建时声明的 FTB Library `2111.1.1`、
FTB Teams `2111.1.1`、Architectury `19.0.1` 一组;2111 这一线的 `neoforge.mods.toml` 声明 `minecraft [1.21.11,)`)。FTB Quests 这一版的改动:
任务文件单例改走 `ServerQuestFile.getInstance()`/`ClientQuestFile.getInstance()`,`FTBQuestsClient.getClientPlayer()` 没了(取原版的
`Minecraft.getInstance().player`),`Tristate` 迁到 `ftblibrary.client.config`,删章节用 `deleteObject(id)`,`Component.Serializer` 没了
(JSON 标题走 `ComponentSerialization.CODEC` 加任务书的注册表上下文,和 FTB 自己的 `TextUtils.parseRawText` 同一条路);
它的 GameTest 换成 Numen API 夹具的 `@GameTest`/`@BeforeBatch` 与 `Checks.assertTrue`。
不带 YSM、车万女仆、森罗物语厨房、KubeJS(1.21.11 都没有可用构建;KubeJS 的 maven 只有 2004–2101 与 26.x)。
带 Litematica `0.26.16`/MaLiLib `0.27.20`(Litematica 要 MaLiLib `>=0.27.19`),联动代码与 1.21.10 相同,NeoForge 上的目标模组是 Forgematica。
这两个构建出自 Loom 1.17.20(清单的 `Fabric-Loom-Version`),Loom 拒收 major.minor 比自己新的 Loom 打的模组
(`Mod was built with a newer version of Loom`),所以本分支的 Loom 是 `1.17.21`(Loom 1.16 起要 Gradle 9.4+,本仓库 9.7.1)。
Paper 开发包 `1.21.11-R0.1-SNAPSHOT`。

## 1.21.11 → 26.1.2
_待移植时填写_
