# 0039 Lua API 拍平:函数直接挂在名字空间下,不再分组

- 状态:已接受,已落地;工作方块的调用"自己走过去"被 [0042](0042-a-click-does-not-walk.md) 修订
- 日期:2026-12-15
- 修订:[0009](0009-api-registration-sdk.md)(登记按组)、[0014](0014-plugin-registrations-scoped.md)(组是登记的单位)、
  [0029](0029-claude-style-prompt-and-api-search.md)(`ApiSearch` 能查的三种里的"组")
- 另见:[0040](0040-body-state-is-the-entity-question.md)(身体状态,建在本条的名字上)

## 背景

她的程序里每个调用都是三段:`minecraft.<组>.<函数>`。`minecraft` 下有 29 个组、109 个函数,其中十几个组只有 1 到 4 个函数,基本是
"一个界面一个组"(铁砧、信标、酿造台、熔炉、讲台……)。组让写法变长,却没起到区分作用:拿掉组,叶子名只撞 9 个
(`furnace.take`、`brewing.take`、`lectern.take`、`container.take`、`furnace.fuel`、`brewing.fuel`、`container.put`、`crafter.put`、
`move.glide`/`use.glide` 这几对),而且几乎都撞在界面之间。讨论身体状态时写出来的 `minecraft.status.self().details.health.current`
把问题摆在了眼前。用户的话:

> 这种API太恐怖了,我说之前怎么效果真的一般般呢,我甚至有点像抛弃掉组这个概念了,感觉有点冗余,就Minecraft.self这种或者是Minecraft.findblock这种什么的就好

> 这个拍平我们可以确定了

## 主流怎么做

- **mineflayer**:机器人的能力是扁平的方法,`bot.findBlock`、`bot.dig`、`bot.equip`、`bot.attack`、`bot.activateBlock`、
  `bot.sleep`、`bot.health`、`bot.food`。打开一个界面(`bot.openFurnace(block)`)交回一个对象,在它上面 `putFuel`、`takeOutput`——
  因为那个界面在几次调用之间一直开着。
- **Lua 自己的标准库**:不碰外界、只算东西的函数是一张表(`string.format`、`table.insert`、`math.floor`)。

## 决定

心智模型:**一个名字空间下就是一层函数。她的身体能做的、能读的,名字直接挂在名字空间下;只算东西、不动身体也不改世界的库,是名字空间下
的一张表。**

1. **路径是 `<名字空间>.<函数>`。** 一个名字空间里函数名不重,撞名登记时就是错(和现在组内重名同一条规矩)。
2. **起名规矩**(下面的表照它起):
   - 身体的动作:一个动词。`walk`、`dig`、`attack`、`hold`、`eat`、`sleep`。
   - 读一样东西:名词。`self`、`block`、`entity`、`items`、`recipes`。
   - 找东西:`find_<东西>`。`find_block`、`find_blocks`、`find_structure`。
   - 在一个工作方块上做事:`<方块>_<动词>`,第一个参数仍是那一格。普通容器最常用,直接是 `put`、`take`。
   - **不做 mineflayer 那种"打开后拿对象"**:mineflayer 的对象代表一个一直开着的界面;Numen 的每个工作方块调用自己走过去、打开、做完、
     关上,几次调用之间没有开着的界面,对象只会是记住一个位置的包装,多一层胶水。
3. **库是一张表:`minecraft.shape`。** 它的函数只交回设计(Cells)或读出的方块,不动身体、不改世界;拍到顶层,`minecraft.snow(at, r)`
   读起来像是"让它下雪"。库用另一个登记方法(`numen.library(名字, 一句话, 类)`),在 `ApiSearch` 里是一种可查的东西;
   别的插件写库也走它。
4. **登记的门**:`numen.api(类)` 与 `numen.api(函数描述的列表)`,不再带组名和组的一句话;名字空间的说明(`numen.guide` 那一份
   Markdown)照旧,是这个名字空间唯一的总述。
5. **系统提示与 `ApiSearch`**:可查的是名字空间(它的说明加全部函数各一行签名)、库(同样)、函数(全文);组没有了。
6. **Lua 写的库函数**(出厂模块)照样挂进名字空间:`numen/modules/minecraft/*.lua` 里不属于 `shape` 的合成一个
   `numen/modules/minecraft.lua`,它的函数加进 `minecraft` 那张表;`shape.lua` 是 `minecraft.shape` 这个库的 Lua 部分。别的插件同理。
7. **不留旧名字。** 出厂技能、工具说明、`@SeeAlso`、例子、测试、设计稿里的旧写法全部改成新名字;没有别名,没有转发。

### `minecraft`

| 旧 | 新 |
|---|---|
| `status.self` / `status.owner` / `status.world` | `self` / `owner` / `world` |
| `scan.block` / `scan.entity` / `scan.entities` | `block` / `entity` / `entities` |
| `scan.nearest_block` / `scan.blocks` | `find_block` / `find_blocks` |
| `scan.block_types` / `scan.map` / `scan.sight` / `scan.vein` | `block_types` / `map` / `sight` / `vein` |
| `locate.structure` / `locate.biome` | `find_structure` / `find_biome` |
| `move.walk` / `move.fly` / `move.glide` / `move.follow` / `move.away` | `walk` / `fly` / `glide` / `follow` / `move_away` |
| `move.explore`(库) | `explore` |
| `use.glide` | `open_elytra` |
| `use.block` / `use.entity` / `use.item` | `use_block` / `use_entity` / `use_item` |
| `use.hit` / `use.sign` / `use.sleep` / `use.wake` / `use.dismount` | `hit` / `write_sign` / `sleep` / `wake` / `dismount` |
| `work.dig` / `work.fish`(库) | `dig` / `fish` |
| `fight.attack` / `fight.clear`(库) | `attack` / `clear_hostiles` |
| `gear.hold` / `gear.wear` / `gear.remove` | `hold` / `wear` / `take_off` |
| `inv.items` / `inv.count` / `inv.info` / `inv.lookup` | `items` / `count` / `item_info` / `lookup_item` |
| `inv.drop` / `inv.eat` / `inv.read` / `inv.write` | `drop` / `eat` / `read_book` / `write_book` |
| `inv.craft` / `inv.craftable` / `inv.recipes` / `inv.uses` | `craft` / `craftable` / `recipes` / `uses` |
| `inv.make` / `inv.smelt` / `inv.give`(库) | `make` / `smelt` / `give` |
| `creative.give` | `conjure` |
| `time.wait` / `time.watch` / `time.wait_until`(库) | `wait` / `watch` / `wait_until` |
| `command.run` | `run_command` |
| `build.place` / `build.diff` | `build` / `build_diff` |
| `container.put` / `container.take` | `put` / `take` |
| `furnace.input` / `furnace.fuel` / `furnace.take` | `furnace_input` / `furnace_fuel` / `furnace_take` |
| `brewing.bottles` / `brewing.ingredient` / `brewing.fuel` / `brewing.take` | `brewing_bottles` / `brewing_ingredient` / `brewing_fuel` / `brewing_take` |
| `anvil.combine` / `anvil.rename` | `anvil_combine` / `anvil_rename` |
| `beacon.set` | `beacon_set` |
| `cartography.copy` / `.extend` / `.lock` | `cartography_copy` / `cartography_extend` / `cartography_lock` |
| `crafter.put` / `crafter.toggle` | `crafter_put` / `crafter_toggle` |
| `enchant.options` / `enchant.apply` | `enchant_options` / `enchant` |
| `grindstone.disenchant` / `grindstone.repair` | `grindstone_disenchant` / `grindstone_repair` |
| `lectern.read` / `lectern.page` / `lectern.take` | `lectern_read` / `lectern_page` / `lectern_take` |
| `loom.weave` / `smithing.forge` / `stonecutter.cut` | `loom_weave` / `smithing_forge` / `stonecutter_cut` |
| `trade.offers` / `trade.buy` | `trade_offers` / `trade` |
| `shape.*`(29 个,加库里的 `cells`) | `shape.*` 不变 |

### `numen`

| 旧 | 新 |
|---|---|
| `task.status` / `task.stop` / `task.timer` | `tasks` / `stop` / `timer` |
| `permission.settings` / `permission.set` | `permissions` / `set_permission` |
| `permission.add` / `permission.remove` | `never_ask` / `ask_again` |

### 联动插件

同一套规矩,以各插件的名字空间为准:

- 车万女仆:`skin.list/wear/remove` → `models` / `wear_model` / `take_off_model`;`maid.list/info` → `maids` / `maid`;
  `maid.task/config/targets/setTargets/name/model/setModel/give/take` → `maid_task` / `maid_config` / `maid_targets` /
  `set_maid_targets` / `name_maid` / `maid_model` / `set_maid_model` / `give_maid` / `take_from_maid`;`altar.recipes` → `altar_recipes`。
- YSM:`model.options` / `model.emote` → `models` / `emote`(组里其余函数同理:动词或名词,不带组)。
- FTB 任务:`quest.list/show/submit/join` → `quests` / `quest` / `submit_quest` / `join_party`。
- 小厨(Kaleidoscope):`pot.recipes/inspect/oil/base/fill/lid/stir/plate` → `pot_recipes` / `pot` / `pot_oil` / `pot_base` /
  `pot_fill` / `pot_lid` / `pot_stir` / `pot_plate`;库 `pot.cook` → `cook`。
- 投影(Litematica):`placement.list/preview/…` → `placements` / `preview_placement` / 同理。
- JEI:`lookup.*` → 去掉 `lookup.`,撞名的加 `jei_` 前缀。
- KubeJS 脚本里写的插件:脚本的登记不再给组名,函数直接挂在它的名字空间下;`docs/kubejs.md` 的例子跟着改。

## 后果

- 她最常写的调用短了一段:`minecraft.walk(p)`、`minecraft.dig(cells)`、`minecraft.self().hp`(0040)。
- 一个名字空间的函数一眼看全,系统提示里不再有"组"这一层索引;找函数靠名字空间的一览与 `ApiSearch` 的关键字。
- 一个插件不能再往别人的组里加函数这条,变成"只能往自己的名字空间里加"——本来就是这个意思。
- 旧名字全部失效:她存的记忆、主人写的 KubeJS 脚本里的旧写法要改;发版说明里写明。

## 实现说明

- SDK:`NumenApi.api` 去掉组名与一句话两个参数;新增 `NumenApi.library`;登记表、`ApiDocs`、`ApiSearch`、`ApiLintReport` 与存根
  生成按"名字空间 → 函数"与"名字空间 → 库 → 函数"两种走。`Binder` 的撞名检查管整个名字空间。
- 沙箱的模块来源:模块路径可以就是名字空间本身(`minecraft`),它的函数加进那张宿主函数表;读一个没有的名字时先装载这个名字空间的模块。
- 改名一律经 Java 方法名与 `@Fn` 登记处;`@SeeAlso`、`@Example`、`@Note`、出厂技能(`resources` 下)、Lua 模块、测试与
  `docs/` 下描述现状的设计稿逐处改。ADR 正文是历史,不改。
