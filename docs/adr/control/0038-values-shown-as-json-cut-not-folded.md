# 0038 给她看的值一律写成 JSON:不折叠,只在总字数上截断

- 状态:已接受,已落地
- 日期:2026-12-15
- 修订:[0010](0010-programs-run-on-server.md)(回执里"值按 NumPy 式缩略打印"那一句)
- 另见:`script/src/main/java/com/dwinovo/numen/script/lua/LuaDisplay.java`、`script/src/main/java/com/dwinovo/numen/script/ScriptLimits.java`

## 背景

0010 定下程序的回执照三管道:stdout 是 `print`,stderr 是 API 主动报告的,结局是退出状态与返回值;值"按 NumPy 式缩略打印"。落地的样子
(`LuaDisplay`):写成 Lua 的字面量(`{hp = 14, max_hp = 20}`),列表或表超过 20 项只留首尾各 3 项、中间写总数,嵌套超过 5 层写成
`{...}`,一段文字超过 200 字截掉;整段 `print` 与返回值各 6000 字封顶。

讨论身体状态(0040)时露出两处不对:

1. **缩略的判据是给人看的。** NumPy 的 `printoptions`(threshold 1000、edgeitems 3)与 pandas 的 `display.max_rows` 是终端里给人看的
   显示设置。它们的元素是一个数,我们换算成"一项一百来个字"定到 20,这个理由只对"一张张表的列表"成立;字段表(名字到值)也套 20,是顺手
   类推的。字段拍平以后 `minecraft.self()` 有二十几个短字段,整个打印会被折掉一大半,而写全也就几百字。
2. **同一个值两种写法。** 每一轮的状态(0040)要写成 JSON;回执里同一个值却是 Lua 字面量,她在两处看到同一份东西、两种样子。

用户的话:

> 我感觉这个nunpy的参考可以去掉了你觉得呢,可以用offset去读,就像pi一样,上限对齐一下主流的限制

> 算了,先只截断吧,我感觉现在跑不到这个上限这么快

> 可以,回执也用JSON没问题,跑程序这种最好都是用json好

## 主流怎么做

- **pi 的 codemode**(写代码的工具):程序打印的值整个 `JSON.stringify`,不按项折叠(`packages/codemode/src/runtime/prelude-source.ts`
  的 `format`);唯一的上限是一段脚本的总输出,为的是宿主内存不被撑爆。
- **pi 的 read 与 bash**:两条上限,2000 行或 50KB,先到哪条算哪条,整行截断,截断处写"用 offset 接着读"或给出完整输出的文件路径
  (`packages/coding-agent/src/core/tools/truncate.ts`)。
- **Claude Code**:跑命令的输出超过 3 万字只留开头,写一句还有多少行没显示(`BASH_MAX_OUTPUT_DEFAULT = 30_000`);别的工具各有字数上限,
  超出的存成文件只给开头。唯一按条数的是搜索(默认 250 条,翻页往后)。
- 两家都没有"按项数折叠一个值、首尾各留几项"。

## 决定

心智模型:**给她看的值只有一种写法,JSON;整个写出来,不折叠;只在一栏的总字数上截断,截断处写明截在哪、怎么取要的那部分。**

1. **值写成 JSON。** `print` 一张表、程序的返回值、stderr 里带的值,都经同一处写成紧凑的 JSON。这一处也是 0040 每一轮 `<state>` 的写法,
   一个值在哪里都是同一个样子。规矩:
   - 名字到值的表写成对象,按迭代顺序;列表写成数组;Lua 的空表分不出是列表还是表,一律写 `[]`。
   - 数照现在的口径写(整数不带小数点);`NaN` 与无穷写成字符串 `"nan"`、`"inf"`、`"-inf"`(JSON 写不了它们)。
   - 一段文字整个写出,按 JSON 转义。程序直接返回一段文字时照旧原样写,不加引号。
2. **不折叠。** 去掉按项数(`DISPLAY_THRESHOLD`、`DISPLAY_EDGE_ITEMS`)、按深度(`DISPLAY_DEPTH`)、按单段文字长度
   (`DISPLAY_STRING_CHARS`)的缩略,以及写着"表里共几项""嵌套太深写成 {...}"的那几句提示。
3. **上限对齐 Claude Code 跑命令:`print` 与返回值各 3 万字**(原来各 6000)。stderr 一栏(活的账本,一条 4000 字、合起来 12000 字)
   管的是另一种东西,不动。3 万字远小于一条消息能送的(`Wire.MESSAGE_BYTES` 8MB,分包)。
4. **截断保留开头,截断处说清接下来怎么做。** 她的每段程序是一个新的 Lua 环境,上一段的变量不留,所以"取剩下的"就是再跑一段程序,
   只取要的那部分:
   - 返回值:`[returned value cut at 30000 of N characters. To see the rest, run a program that returns only the part you need: one
     field (t.effects), a range of a list (for i = 201, 400), or only what passes a filter.]`
   - `print`:截掉的那部分没法靠重跑取回(重跑会把活再干一遍),所以提示的是下次怎么打:`[stdout cut at 30000 characters; N more
     were not shown. Print a summary instead of every step: count or collect in the program and print once at the end.]`
5. **不做按 offset 续读。** 先只截断;等真有人碰到 3 万字的上限,再照 pi 留一份完整输出、给一个按行续读的工具。

## 后果

- 她在回执里看到的和每一轮状态里看到的是同一种写法,键就是程序里读的键。
- 正常的值不再被折掉一部分;一页查询结果、二十几个字段的表都整个看得到。
- 一段回执最长约 3 万字(约七八千个词元),和 Claude Code 跑一次命令同一个量级。
- 显示 Lua 代码的地方(参数错误里"该这样写"的示例、`LuaEngine.literal`)仍是 Lua 字面量:那是给她照着写的代码,不是数据。

## 实现说明

- `LuaDisplay` 改成写 JSON(用 `ai` 模块经 `api` 透出的 Gson,或同一处手写的转义;只能有一处),去掉 `Cuts` 与折叠的分支。
- `ScriptLimits`:删 `DISPLAY_THRESHOLD`、`DISPLAY_EDGE_ITEMS`、`DISPLAY_DEPTH`、`DISPLAY_STRING_CHARS` 与那段 NumPy 注释;
  `PRINTED_CHARS`、`RETURNED_CHARS` 改 30000,注释写明对齐的是谁。
- `ScriptCall` 的两条截断提示换成决定 4 的句子。
- `LuaDisplayTest` 换成 JSON 的期望;依赖旧写法(`{hp = 14}`、`…(N items in all`)的别处测试与文档一并改。
