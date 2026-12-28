# 操控的决策记录

AI 怎么操控一个服务端玩家。网站上的长文是《怎么让 AI 操控一个服务端玩家?》(`numen.dwinovo.cn/zh/deep-dive/controlling`)。

| 编号 | 日期 | 决定 | 状态 |
|---|---|---|---|
| [0001](0001-one-agent-per-companion.md) | 05-29 | 一只同伴一个智能体 | 已接受 |
| [0002](0002-workflows-as-registered-tools.md) | 06-03 | 能力做成工作流工具,一律向 API 注册 | 被 0004、0005 取代 |
| [0003](0003-deferred-tools.md) | 08-26 | 工具渐进披露 | 被取代(09-20 删) |
| [0004](0004-command-line.md) | 09-24 | 命令行:一个命令工具,按命名空间 `--help` | 被 0008 取代 |
| [0005](0005-atomic-commands-composed-by-scripts.md) | 10-01 | 一条命令只做一件事,组合交给脚本 | 已接受;语言改 Lua |
| [0006](0006-lua.md) | 10-01 | 组合语言用 Lua | 已接受 |
| [0007](0007-own-luaj-fork.md) | 10-01 | Lua 虚拟机:以 LuaJ 主干为底,自己维护 | 已接受 |
| [0008](0008-lua-only-tool.md) | 10-03 | 模型只剩一个 lua 工具,API 原子化,管大脑自己的事另成工具 | 已接受 |
| [0009](0009-api-registration-sdk.md) | 10-04 | Lua API 登记:一个带 `@Fn` 的函数就是契约 | 已接受;登记按组被 0039 取消 |
| [0010](0010-programs-run-on-server.md) | 10-05 | 程序整段在服务端跑:客户端想,服务端做 | 已接受;一项被 0011 修订,回执里值的写法被 0038 修订 |
| [0011](0011-brain-on-server.md) | 10-11 | 服务端必装、客户端可选,循环、记忆与外接大脑放服务端 | 已接受;大脑与 key 被 runtime 0001 修订,循环与记忆被 runtime 0008 修订 |
| [0012](0012-external-brain-fewer-calls.md) | 10-16 | 外部大脑:少调用,长等待,事件随回执走 | 已接受,在落地 |
| [0013](0013-mcp-on-upstream-libraries.md) | 10-20 | MCP 端点与客户端建在官方库上,独立成纯 JVM 模块 mcp | 被 0019 取代 |
| [0014](0014-plugin-registrations-scoped.md) | 10-31 | 插件的登记归在插件名下:能撤回、能重登;函数由描述定义;受权动作是一块积木 | 已接受,已落地;组这一级被 0039 取消 |
| [0015](0015-kubejs-bridge.md) | 10-31 | KubeJS 联动:脚本里写的插件和 Java 插件走同一扇门 | 已接受,已落地 |
| [0016](0016-recipe-and-item-knowledge-sources.md) | 10-31 | 配方与物品知识:一个动词多个来源,JEI 是主人客户端上的来源 | 被 0030 修订 |
| [0017](0017-ranged-weapon-providers.md) | 10-31 | 远程武器:一个动词多个提供者,弓和弩是 Numen 自己的两个提供者 | 已接受,已落地 |
| [0018](0018-agent-hooks-and-owner-schedules.md) | 11-01 | 插件经门只读订阅大脑事件;主人定时对她说一句话 | 已接受,已落地 |
| [0019](0019-own-mcp-implementation.md) | 11-09 | MCP 自己实现、自己维护:主版本 2025-11-25,只实现用到的协议面 | 已接受,已落地;客户端的 stdio 被 0037 去掉 |
| [0020](0020-questions-answered-by-whoever-knows.md) | 11-23 | 扩展点是一个问题:Numen API 出题,谁懂谁登记来答;一次动作前后变了什么由回答者说 | 已接受(问题常量沿用);决定 4 被 0022 取代,决定 5 被 0021 取代;问一圈的那一处被 0040 收成一个方法 |
| [0021](0021-look-and-do-no-windows-for-the-model.md) | 11-23 | 她面前只有看和做:界面只当内部引擎,"这是什么"由回答者说 | 已接受,已落地;被 0023、0024、0042 修订 |
| [0022](0022-light-click-receipts.md) | 11-23 | 点一下的回执只说游戏接没接,之后变了什么她自己看 | 已接受,已落地 |
| [0023](0023-mods-belong-to-plugins-no-generic-fallback.md) | 11-23 | 模组的事归插件:不留通用的兜底,`numen.container` 只说原版容器 | 已接受,已落地;修订 0021 |
| [0024](0024-look-answers-are-named-fields.md) | 11-23 | 看:方块、实体、物品各一个问题,回答是带名字的字段,登记带名字 | 已接受,已落地;修订 0021;决定 2、4、6 被 0040 修订 |
| [0025](0025-permission-judges-does-not-recognise.md) | 11-24 | 权限层只判不认:动作去掉 `take`,"这一下会做什么"与规则里的词由懂的人登记 | 已接受,已落地;被 0026、0027 修订 |
| [0026](0026-ownership-is-asked-not-recorded.md) | 11-24 | "这是谁的"去问、不自己记:归属只剩四类,删掉放置记账、自然方块表与"说不清的" | 已接受,已落地;修订 0025;被 0027 修订 |
| [0027](0027-permission-by-action-answered-by-many.md) | 11-24 | 权限按动作问一圈:八个动作,谁都可以回答(不许、要问、许、不表态),主人只有每个动作的档位与点出来的名单;规则语言、词、出厂规矩没有了 | 已接受,已落地(GameTest 与界面待验);修订 0025、0026 |
| [0028](0028-ask-user-question-tool.md) | 11-26 | 她的提问工具 `AskUserQuestion`:参数、名字、说明、结局照 Claude Code 一字对齐;权限审批另是一回事 | 已接受,已落地 |
| [0029](0029-claude-style-prompt-and-api-search.md) | 11-27 | 系统提示照 Claude Code 的写法、引擎不点名插件;查 API 换成工具 `ApiSearch`(照 ToolSearch);工具名统一大驼峰;先删掉她自己存的模块 | 已接受,已落地;`ApiSearch` 的组被 0039 去掉 |
| [0030](0030-vanilla-content-is-the-minecraft-plugin.md) | 11-27 | 原版内容是内置的 Minecraft 插件:模组 `numen_minecraft`、Lua 命名空间 `minecraft`、目录 `plugins/minecraft/`;引擎模组 id 改成 `numen`;打包时内嵌进引擎 | 已接受,已落地 |
| [0031](0031-module-functions-checked-against-their-annotations.md) | 12-05 | Lua 写的 API 函数在入口按声明核对实参:注解是唯一的声明,只查基本类型,对不上回 `bad_argument` 加签名 | 已接受 |
| [0032](0032-fishing-is-composed-not-a-dedicated-action.md) | 12-08 | 钓鱼不是一个专门的动作:抛竿收线是右键、浮漂怎样了是看出来的、等是通用的 `minecraft.time.watch`(盯一只实体,关于它知道的事里有了点名的那几个值就交回),拼起来的几步是出厂库里的一段 Lua;Java 的钓鱼活删掉 | 已接受 |
| [0033](0033-no-work-mine-the-loop-is-hers.md) | 12-08 | 删掉 `minecraft.work.mine`:它只是把 `work.dig` 再调一遍(真机对比两种写法发出的调用逐条相同),重复而且是黑盒;挖几团、没挖完要不要再来、背包满了怎么办由她的程序写 | 已接受 |
| [0034](0034-dig-does-not-refuse-for-drops.md) | 12-08 | `minecraft.work.dig` 不因为掉不出东西而拒绝或跳过:给它哪几格就挖哪几格;掉不掉事先从 `scan.block` 看,事后回执说有几格什么都没掉(交回的值里是 `without_drops`);挖不动的、权限不许的照旧拒绝 | 已接受 |
| [0035](0035-drops-lie-on-the-ground-picking-up-is-walking.md) | 12-08 | 她的手挖出来的东西照原版落在地上,不再当场进背包;`minecraft.work.dig` 交回挖出了什么(`drops`)与其中还在地上的(`on_ground`,就是扫描列掉落物的那一行),等它们停稳才收工;删掉 `minecraft.work.collect`,捡就是 `minecraft.move.walk(item)`,循环由她写 | 已接受;推翻 body 0011 第 5 点;被 0043 修订 |
| [0036](0036-look-tool.md) | 12-09 | 看图的工具 `Look`:引擎自带、在主人客户端执行;参数是看什么、从哪看、多大一块,交回一张图加几行字;只发给能看图的模型 | 已接受,已落地;回执不再有"剖掉了什么"(body 0016) |
| [0037](0037-mcp-client-http-only.md) | 12-11 | 接进来的 MCP 服务器只走 Streamable HTTP:去掉 stdio,Numen 里没有启动外部进程的代码 | 已接受,已落地;修订 0019 |
| [0038](0038-values-shown-as-json-cut-not-folded.md) | 12-15 | 给她看的值一律写成 JSON:不按项数、深度折叠,`print` 与返回值各 3 万字封顶(对齐 Claude Code 跑命令),截断处说怎么取要的那部分 | 已接受,已落地;修订 0010 |
| [0039](0039-flat-lua-api.md) | 12-15 | Lua API 拍平:函数直接挂在名字空间下(`minecraft.walk`、`minecraft.find_block`),不再分组;工作方块是 `<方块>_<动词>`;只算东西的库是一张表(`minecraft.shape`) | 已接受,已落地;修订 0009、0014、0029;被 0042 修订 |
| [0040](0040-body-state-is-the-entity-question.md) | 12-15 | 身体状态就是 `ENTITY` 这道题:回答者声明字段、一个字段一个主人、结果摊平(`minecraft.self().hp`);每一轮把标了的字段写成 `<state>` JSON;原版内容从引擎挪进 Minecraft 插件;问一圈只有一处 | 已接受,已落地;修订 0020、0024;被 0043 修订 |
| [0041](0041-programs-go-to-the-background.md) | 12-19 | 外面的事不叫停程序:`Lua` 加 `run_in_background`(照 Claude Code);等的时候来了急件,前台程序转后台接着跑;没人等的回执作为一条 `program_ended` 事件交给她(自己结束的叫醒她,被停的捎带);程序之间并行、身体活照旧后派顶先派,`numen.stop` 按编号停程序;删掉 `program/interrupt` 与服务端判急件 | 已接受,已落地;修订 0010 |
| [0042](0042-a-click-does-not-walk.md) | 12-25 | 伸手做的函数不走路:点一下的、在箱子与工作方块上做事的,够不着当场失败并给出走过去的那一行;`dig`、`attack`、`build` 照旧自己走;不加距离上限 | 已接受,已落地;修订 0021、0039 与 pathing 0016 |
| [0043](0043-a-full-backpack-is-a-state.md) | 12-27 | 背包满是她的状态,不是一件事:删掉 `inventory_full` 事件;空几格读 `minecraft.self().empty_slots`,还装得下几个问 `minecraft.room_for(item)`;走到掉落物跟前只说走到没有 | 已接受,已落地;修订 0035、0040 |

## 沿着一件事看

- **工具数量**:0002 每个能力一个工具(45 个)→ 0003 渐进披露(失败)→ 0004 一个命令工具(12 个)→ 0008 `[lua, skill, todo, memory]`。
- **谁掌控工作流**:0002 工作流是黑盒 → 0005 原子命令,组合交给脚本 → 0006 图灵完备的 Lua → 0008 胖命令拆成出厂 Lua 库,她看得见、改得了 → 0032 钓鱼这样的专门活也照此拆开:右键、看、等,由一段 Lua 拼 → 0033 只是把一个原子函数循环到头的库函数不留,循环由她写 → 0035 挖不替她捡,捡也没有专门的函数:走到掉落物跟前就是捡。 → 0042 点一下、开箱子也不替她走过去
- **状态放哪**:0004 命令行无状态,名词存磁盘 → 0008 Lua 不留状态、世界就是状态,要记住的只走 memory → 0043 她自己的状态(背包空几格)也只是状态:摆在她面前、程序里查得到,不另发事件。
- **在哪一端跑**:0008 程序在主人客户端 → 0010 整段在服务端 → 0011 循环与记忆也去服务端 → runtime 0008 大脑与记忆回到主人客户端、程序仍在服务端跑;往后见 runtime。
