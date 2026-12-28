# 0040 身体状态就是"这只实体怎么样"这道题:字段拍平、一个字段一个主人、每轮给她看

- 状态:已接受,已落地;`backpack_slots` 被 [0043](0043-a-full-backpack-is-a-state.md) 修订为 `empty_slots`
- 日期:2026-12-15
- 修订:[0024](0024-look-answers-are-named-fields.md)(决定 2 的"基本的不问任何人"、决定 4 的"回答归在名字下 `details.<名字>`"、
  决定 6 的短话写法)、[0020](0020-questions-answered-by-whoever-knows.md)(问一圈的那一处)
- 另见:[0038](0038-values-shown-as-json-cut-not-folded.md)(值写成 JSON)、[0039](0039-flat-lua-api.md)(函数名)

## 背景

她的身体此刻怎么样,现在有五个出处,各写各的:

| 内容 | 写在哪 |
|---|---|
| 每一轮的效果、骑乘 | 引擎:状态包里专门两栏、各一套变化检测,`RuntimeState` 写成 `<effects>`、`<riding>`(状态包的这几栏其实没人读:给模型的文字在服务端 `BodyReports` 现问现写) |
| 每一轮的 `<worn>`、水里怎样 | 引擎:`NumenPlugins.worn`、`WaterState` |
| `minecraft.status.self()` 的 22 个字段 | Minecraft 插件:`StatusApi.Self` 写死 |
| 扫描里的血量 | 引擎的 `EntityInfo` 与 Minecraft 插件的 `ScanApi.basics` |
| 敌对生物逼近时怎么办、女仆的外观与灵力点、脚本里写的 | 插件经 `contributeBodyState` 交一段文字 |

一半写死在引擎里,违反"机制在 `numen-api`、内容在插件";插件要往她身上加一样东西(魔法模组的魔法值)只能交一段文字,程序读不到。
"这只实体还有什么"本来就是一道题(`Questions.ENTITY`),回答归在 `details.<回答者名字>.<字段>` 下,于是写出了
`minecraft.status.self().details.health.current`。另外,七处问一圈的地方各写一遍同样的循环(挨个问、出错只丢那一条、记日志)。

用户的话:

> 嘶,我感觉让他理解自身状态这个需要更加解耦一点,总不能未来一个插件做一个状态API吧?

> 你自己看看这个写法minecraft.status.self().details.health.current 好恶心好丑陋的写法

> 行吧,先每轮都给,改变这个问答机制吧

> 我推荐还是用json写,你可以在json外面包一层<>

## 主流怎么做

- **Jade**:各模组按对象类型登记提供者,服务端那一侧现读数据;显示的地方只有一个,Jade 不替谁存数据。
- **Prometheus**:收集器报自己有哪些指标(每个带一行说明与类型),被抓取时现算;各家的指标汇到一个出口。
- **Kubernetes 的字段归属**:多个控制器写同一个对象,每个字段记着归谁,改别人的字段被拒。
- **Mindcraft、Voyager**:每次调模型都把血量、饥饿、位置、背包等重新塞进提示;**mineflayer**:`bot.health`、`bot.food`、
  `bot.experience.level`,字段直接挂在机器人上。

## 决定

心智模型:**实体的状态是问出来的。`numen-api` 出题、定规矩、在每一轮问她;各插件登记回答者、声明自己负责哪几个字段;问到的字段和
指认用的几项摊平在同一层。原版的内容是 Minecraft 插件登记的回答者,引擎里没有。**

1. **不出新题,扩 `ENTITY`。** 对象是任何实体,她、主人、村民一样;"她自己的状态"就是拿她去问这道题。魔法值、效果、经验谁身上都可能有,
   分成两道题同一件事就要登记两次。
2. **回答者先声明字段。** 登记一个回答者时交:它负责的顶层字段(名字、类型、一句英文说明),读法,以及是否每一轮给她看。声明用一个
   record(组件就是字段,`@Doc` 就是说明,`Optional` 的组件是"这只实体没有这一项"),与 API 的参数、返回同一套写法与编码;脚本里写的
   插件(KubeJS)用描述构建器交同样的声明。
3. **一个字段一个主人。** 同一道题里,一个字段名已经有主人,再声明就是登记错误;撞名时先看是不是同一件事(是就只留通用的那一个,
   例如浮漂的"在水里"就是实体通用的 `in_water`),不是再改名。模组的字段带自己的前缀(`irons_mana`)。指认用的几项由出题的一方占住
   (`Question.of(id, taken)`),回答者声明不了。
4. **摊平。** 结果里没有 `details`,也没有回答者名字那一层:`minecraft.self().hp`、`minecraft.entity(x).profession`、
   `minecraft.block(p).cook_percent`、背包里一项的 `enchantments`。方块、物品两道题同样改。
5. **指认与状态分开。** 出题方占住的是指认用的:实体 `id`、`type`、`pos`、`name`、`category`、`distance`、`owner`(归属照旧来自
   `ENTITY_OWNER`);方块 `block`、`pos`、`distance`;物品 `item`、`count`、`kind`。其余一律是回答者答的:血量、硬度、手里的工具对不对、
   够不够得着,都从现在写死的地方挪进原版的回答者。列一大片(`entities`、`find_blocks`)只有指认的几项,不问回答者;看一个时问一圈。
6. **每一轮给她看。** 给模型的 `<runtime_state>` 是服务端在一轮开头(`state/get`、程序结局)现写的(`RuntimeState`,不经状态包与客户端),
   写的时候拿她问一圈标了"每一轮"的回答者(`Descriptions.everyTurn`,同 `minecraft.self()` 问全部回答者的是同一处),在
   末尾写 `<state>` + 一个 JSON 对象(0038 那一处写)+ `</state>`。没有内容的字段不出现。因为是现问现写,没有变化检测,也没有要推的包。
7. **倒计时。** 会逐刻变的值(效果还剩几秒、炉子还烧几秒)在声明里标成倒计时(`@Countdown`、构建器的 `countdownField`):回答者交剩下的刻数,
   引擎写成整秒(往上取整,换算只有 `Countdowns.seconds` 一处),record 套着的每一层、列表里的每一项都一样。早先设想的"换成到期的游戏刻去比较、去传"
   用不上:现写的文字没有要比较、要传的东西。
8. **问一圈只有一处。** `Question` 上一个方法挨个问、隔离出错、记日志(日志的那句话只有一份);合并方式由出题的一方给(按名字收、按先后
   去重、取并集、接成列表、第一个表态的算数)。`Descriptions`、`Owners`、`EntityLabel`、`Touches`、`ClickActions`、`Gate` 都改成调它。
9. **删掉的**:`NumenApi.contributeBodyState` 与它在 KubeJS 里的那一扇;`NumenPlugins` 拼 `<worn>` 与身体片段的那段;`WaterState` 的文字;
   `RuntimeState` 的 `<effects>`、`<riding>` 与插件片段;状态包里只喂这几段模型文字的栏(主人界面也在用的留着,那是另一个读者);
   `StatusApi.Self` 写死的字段;`EntityInfo` 的 `hp`、`maxHp`、`details`;`AnswerText` 自己的那套写法(背包清单与回执里的一行改用
   0038 的写法)。骑乘那句"走路就是划船,不用再点一次船"挪进 `walk` 与 `use_entity` 的说明。

### 原版的回答者(Minecraft 插件)

| 回答者 | 字段 | 每一轮 |
|---|---|---|
| 生命 | `hp`、`max_hp` | 是 |
| 饥饿(玩家) | `hunger`、`saturation` | 是 |
| 效果 | `effects`:`{id, level, seconds_left 或 infinite}` 的列表,带命名空间 | 是 |
| 水与氧气 | `in_water`、`head_under_water`、`air`、`max_air` | 是 |
| 骑乘 | `riding`:座驾的 id | 是 |
| 手上与身上 | `hands`(`mainhand`、`offhand`)、`worn`(格子到物品,读所有登记的穿戴格,Curios 的也在里面) | 是 |
| 敌对生物逼近时(同伴) | `on_hostile_mobs`:主人选的那一档 | 是 |
| 移动 | `on_ground`、`in_lava`、`flying`、`gliding` | 否 |
| 朝向与所在 | `facing`、`dimension`、`biome`、`structures` | 否 |
| 经验(玩家) | `experience`:`{level, points, progress}` | 否 |
| 属性 | `attributes`:属性 id 到值,整份(模组加的属性自动在里面) | 否 |
| 重生点(玩家) | `respawn`:`{pos, dimension, block, charges}`;只读不判定,不消耗重生锚的能量 | 否 |
| 游戏模式、背包格(玩家) | `game_mode`、`backpack_slots` | 否 |
| 村民 / 驯服 / 浮漂 | `profession`、`trade_level` / `tamed`、`sitting`、`saddled` / `bite`、`hooked` | 否 |

方块:原来 `BlockInfo` 写死的 `properties`、`is_air`、`is_solid`、`is_liquid`、`hardness`、`unbreakable`、`needs_correct_tool`、
`current_hand_correct_tool`、`in_reach` 成为原版回答者;`sign`、`storage`、`furnace` 的字段摊平(撞名照决定 3)。物品的九个回答者摊平。
联动插件:车万女仆的外观与灵力点、KubeJS 脚本登记的,都是标了"每一轮"的回答者。

## 后果

- 加一样她看得到、程序读得到的状态,是插件登记一个回答者、声明几个字段;引擎一个字不改,存根里自动有这几个字段的类型与说明。
- 每一轮多一段 `<state>`;只有变了才推。
- 她读别人和读自己是同一个样子:`minecraft.entity(owner).effects` 和 `minecraft.self().effects`。
- 方块、物品的旧写法 `details.<名字>.<字段>` 全部失效,出厂技能、说明、测试一并改。

## 实现说明

- `Question` 加"问一圈"的方法;`Describer` 带字段声明(record 或构建器)与"每一轮"标记;登记时查撞名与被占的名字。
- 出题方占住的名字放在 `Questions` 的三道题上;`EntityInfo`、`BlockAt`、`StackInfo` 只剩指认的字段,问到的字段经 SDK 的
  `@Flatten` 摊进同一层。
- `CompanionStateWatch` 的效果、骑乘、片段三套检测删掉(它们喂的栏没人读),只剩背包与本能的变化检测,给主人的界面。
- 存根生成从回答者的声明得出 `Entity`、`Block`、`Item` 类上的字段;`minecraft.self()` 交回的类同样。
