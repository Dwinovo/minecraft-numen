# 智能体循环:ReAct + 事件队列(设计稿)

## 联机插话与任务连续性（共享分支）

沿用 `AgentLoop`、`EventQueue`、`SerialCalls`、取消令牌、历史回执与 `GoalSteward`,不新增第二套执行器。

- 普通直达消息用 `queued_query`:闲时唤醒,忙时在下一模型边界合并,不打断当前程序;排队预览沿用带稳定 id 的持久化收件箱。
- `priority_query` 在模型生成期间经 `halt(OWNER_STEER)` 作废旧 run 并重新取件;工具执行期间沿用程序安全边界,不停止独立身体任务。旧 run id 的回调不能派发工具。
- 整理记忆阶段不因一般插话作废摘要或跳过上下文窗口检查;消息等整理结束再处理。明确暂停/停止仍可取消这一阶段。
- `/now 消息` 明确优先,`/queue 消息` 明确排队。普通自然语言不按疑问句或句首关键词升级优先级,原文交给模型结合任务理解;共享访客的咨询同时完成语义判断与简短回复。
- 停止按钮、`/pause`、`/stop`、完整的“停下任务/暂停任务”等语句立即调用 `OWNER_PAUSE`。暂停保留历史、待办消息与目标进度,只撤自动目标续跑。否定句、引用、含糊描述不能靠关键词误触发停止。
- `GoalState.paused` 随目标 JSON 落盘,暂停期间不评估或自动续跑。`/resume` 后核对背包、位置与回执再规划,不保存脚本执行栈或回滚世界。`/cancel` 才取消目标、动作与被取代的指令。
- 玩家等待正文时连续两轮纯工具调用,下一次请求不带工具,先据回执简短回应;随后继续原行动链。两轮阈值是工程策略,不是论文结论,也不保证模型延迟。端点仍返回未提供的工具时不执行、不无限重试。
- 共享来客不必等整个行动回合结束,通过同一模型端口发起无工具咨询。规划/监督调用优先,咨询让位后保留请求。行动提案经主人批准,在原任务收场后交给唯一行动循环。共享记录独立于主人私聊;主人接管行动会话后不向访客转发后续私人回复。停牌期间不发咨询,公开聊天仍锁定发送时与回复时的可见性。

### 论文依据与适用边界

1. Yao et al., **ReAct**, ICLR 2023, [论文](https://arxiv.org/abs/2210.03629):支持交替推理、行动与环境反馈来更新计划。本实现沿用原有循环和真实回执;论文未验证本项目的消息优先级或两轮回应阈值。
2. Park et al., **Generative Agents**, UIST 2023, [§4.3.1](https://arxiv.org/html/2304.03442v2#S4.SS3.SSS1):观察后判断继续原计划还是反应,再更新计划。支持选择性反应的方向,不证明本补丁的延迟或游戏任务成功率。
3. Sumers et al., **Cognitive Architectures for Language Agents (CoALA)**, TMLR 2024, [论文](https://arxiv.org/abs/2309.02427):组织模块化记忆、动作空间和决策过程。本实现把持久目标/进度与可取消的一次模型生成分开,取消生成不等于删记忆。

验证行为差异:旧请求未返回时优先消息已开新请求、旧回调不能执行工具、普通消息不打断程序、暂停跨重启保留进度、闲聊不重启暂停目标、恢复不丢排队来客、主人私人回复不转发给来客。真实接口延迟和任务成功率需另外实测。

同伴的大脑在服务端:一只同伴一个循环(`CompanionLoop`),调模型、派工具、收结果,主人的话和世界事件进同一个队列。
这份设计把原来客户端上的那个循环类重做成**一个 ReAct 循环加一个事件队列**(后来整体搬到了服务端,见 `input-pipeline.md` §十四),参照 pi-mono 的
`packages/agent`(`agent-loop.ts`、`agent.ts`、`ai/src/api/transform-messages.ts`)。

模型看到的内容、工具串行、主动性档位、失败重试一次、自动压缩、长期目标,这些行为不变;
变的是结构,以及顺带修掉的一批已经会出错的问题(§十四)。

---

## 零、为什么重做

旧的循环类约 2000 行,状态和判断长期打补丁:

- **"在不在跑"散在 7 处**:`awaitingLlmResponse`、`compacting`、`goalJudging`、`dispatcher.busy()`、
  `turnPause`(4 种值)、`dead`、外接模型驾驶。
- **"能不能开轮"有三套不同的条件**:`maybeDrain` 只看死亡和外接,`clientTick` 另看在飞与工具,
  `tryStartTurn` 再加暂停与压缩。停牌时来一条急件,每 tick 刷一条"主动开轮"(实测 10 秒 191 条)。
- **开轮入口 12 处**:`tryStartTurn` 7 处直接调用,`maybeDrain` 5 处。
- **发请求的代码 4 份**:正常一轮、失败重跑(逐行复制,但没过停牌/端点/压缩三道闸)、压缩、目标评估。
- **协议修补 4 处**:打断、复活、读盘恢复、失败收尾,各自往历史里补"(已中断)"或合成工具结果,
  三种文案、两种构造方式,条件各不相同。
- **UI 副作用写在循环逻辑里**:气泡、聊天行、提示条、语音、MCP 记录、token 记账。
- **没有测试**:整个类依赖 `Minecraft.getInstance()`;GameTest 只跑服务端,客户端循环零覆盖。

普查出的已经会出错的问题见 §十四。

---

## 一、参照:pi-mono 怎么做

1. **"在不在跑"只看一个对象** `activeRun`(一次 run 的 promise + AbortController)。所有入口只问它:
   闲就开 run,忙就入队。检查和占位是原子的。
2. **一次 run 是两层循环**(`runLoop`):
   ```
   pending = 取 steering
   while (true):
     while (还有工具调用 || pending 非空):
       注入 pending → 调模型 → 出错/中断就结束
       执行这批工具 → 结果进上下文 → turn_end
       pending = 取 steering
     followUps = 取 follow-up
     有 → pending = followUps; continue
     没有 → break
   agent_end
   ```
3. **两种插话,取出点固定**:steering 在这批工具执行完、下次调模型前插入,不打断正在执行的工具;
   follow-up 只在本来要停时插入。队列从不自己唤醒循环;run 收尾时再查一次队列,
   不会出现"有消息没人开轮",也没有"反复尝试开轮"。
4. **中断**:每个 run 一个取消令牌,传给模型流和工具。流到一半的回复标成 aborted,这批工具不再执行。
5. **协议配对只在发请求前保证一次**(`transformMessages`):跳过 aborted/error 的回复,
   给没有结果的工具调用补一条错误结果。中断、崩溃、读盘都不在当时修补历史。
6. **失败不抛异常**:模型出错写成带原因的消息,run 结束;要不要重试由外层按错误类型决定。
7. **状态由事件归约**:循环只发事件(agent/turn 开始结束、消息流、工具开始结束),
   UI 和持久化订阅事件,循环不碰 UI。
8. **自定义消息**经唯一的 `convertToLlm` 转成模型能读的消息——对应我们的世界事件怎么进上下文。

pi 默认"插话一次取一条"、工具并行;这两点我们不照搬(§七、§六)。

---

## 二、分层

```
┌─ 同伴的大脑 CompanionLoop(numen-api,服务端)───────────────────────────────┐
│  拼请求:系统提示、运行期状态;模型与人设绑定;外接模型取件口;把端口接给内核  │
│  订阅者:TokenLedger、Compactor、GoalSteward、RuntimeState、MemoryPreamble、    │
│          FeedEncoder(推给主人客户端,TurnPresenter 在那头画打字机/语音/气泡)   │
└──────────────────────────────┬──────────────────────────────────────────────┘
                               │ 端口
┌─ 循环内核 AgentLoop(agent 模块,com.dwinovo.numen.api.agent.loop,纯 Java)──────┐
│  Run(阶段 + 取消令牌)、Hold(停牌)、pump()、halt()、两层循环、重试决定、       │
│  LoopEvent 事件、LoopStatus 只读快照                                         │
└───────┬──────────────┬───────────────┬───────────────┬──────────────────────┘
        │ ModelPort    │ ToolPort      │ Transcript    │ Inbox
   LlmMind          CompanionToolPort ConvoState       EventQueue + EventTypes
   (请求前过         (numen-api,       + ConvoLog       (agent,熟度、类型表)
    ProtocolView)     串行执行)         (ai)
```

照 pi-mono 的 `ai → agent → coding-agent` 分三层,模块依赖单向(最底下还有 `store`:落盘的两种基础件,只依赖 Gson,见 `input-pipeline.md` §六):

| 模块 | 内容 |
|---|---|
| `store`(纯 Java,只依赖 Gson) | 只追加日志 `AppendLog`、小文档 `JsonDoc`、原子写 `Atomic`、读写放哪个线程的 `Io`;不认识任何业务 |
| `ai`(现有,纯 Java,依赖 store) | 传输、服务商、`NumenLlmClient`、`ConvoState`/`ConvoLog`/`CompactSplit`;新增 `ProtocolView` |
| `agent`(新建,纯 Java,依赖 ai) | 循环内核(`Run`、`Hold`、`pump`、`halt`、`LoopEvent`、`LoopStatus`、端口接口);队列 `EventQueue`/`EventTypes`/`JsonlJournal`(从 Numen API 的 `event` 包搬来,包名 `com.dwinovo.numen.api.agent.inbox`;落盘是 store 的日志,每次存盘整本换进去);长期目标 `GoalState`/`GoalPrompts`(从 Numen API 搬来)与 `GoalSteward`;`Compactor` |
| `numen-api`(依赖 agent) | 服务端大脑 `CompanionLoop`、工具口 `CompanionToolPort`、`FeedEncoder`(客户端的 `TurnPresenter` 画它推来的事件)、`SystemPromptComposer`、`RuntimeState`;`NumenEvents`(用到 Minecraft,留下) |

- **内核单独成模块**:不放 Numen API——Numen API 依赖 Minecraft,"不引用 Minecraft"只能靠自觉,编译器拦不住;
  不放 ai——ai 是"大脑与服务商之间的连接层",循环是大脑本身。`agent` 模块零 Minecraft 依赖,
  由构建保证;测试在 `agent/src/test`,不带 Minecraft 类路径。
- **搬家不破坏插件**:`EventQueue`/`EventTypes`/`JsonlJournal`/`GoalState`/`GoalPrompts` 都不引用 Minecraft;
  队列与类型表只在 Numen API 内部使用(Numen、`plugins` 与仓外桥接均未引用),改包名没有外部调用方。
- **接入构建照 `ai` 的样子**:`settings.gradle` include;`agent/build.gradle`(`java-library` + 发布坐标
  `numen-agent-<minecraft_version>`);`api:common` 以 `api project(':agent')` 依赖;加载器发行 jar 平铺它的
  类与源码;NeoForge 开发运行带上它的源码集;插件编译路径 `compileOnly`;根构建发布依赖它。
- **ProtocolView 放 ai**:`NumenLlmClient.chatStreaming` 把消息转成服务商格式是全仓唯一的出口,
  正常一轮、压缩、目标评估都经过它。
- **线程**:内核的一切状态只在服务端主线程读写。异步回调(模型流、工具结果)由门面注入的
  主线程执行器切回主线程再进内核。

---

## 三、状态:一个 Run + 一个 Hold

### Run

```java
final class Run {
    final long id;              // 递增;异步回调带着它回来,不是当前 run 就丢
    Phase phase;                // MODEL | TOOLS | COMPACT
    final CancelToken cancel;   // 传给模型调用;halt 时取消
    boolean ownerSpoke;         // 这次 run 注入过主人的话(语音硬停还是句界衔接)
    boolean retried;            // 这条链已经重试过一次
}
```

`run == null` 就是闲。取代全局 `turnGeneration`、`awaitingLlmResponse`、`compacting`:
异步回调核对 `run != null && run.id == 回调带的 id`。

目标评估不是 run(见 §十一),它有自己的"在飞"记录,但不参与开轮判断。

### Hold(停牌)

一个值,谁解开写死在表里:

| Hold | 什么时候进入 | 什么解开 |
|---|---|---|
| `DEAD` | 身体死亡 | 复活 |
| `EXTERNAL` | 外接模型驾驶(**现算**自 `McpMode.driving()`,不存) | 交还 |
| `OWNER_STOP` | 主人按停止 | 主人再说话 |
| `BLOCKED` | 模型端点不可用(未绑定、没 key) | 主人再说话;或绑定变更 |
| `FAILED` | 调用失败且不再重试 | 主人说话;或来了急件 |

`DEAD` 与 `EXTERNAL` 优先于其余三种(身体不在/驾驶席不在内脑手里时,别的停牌无意义)。
存储上是 `dead` 布尔(身体事实)+ `stopped` 枚举(`NONE/OWNER_STOP/BLOCKED/FAILED`)+ 外接现算,
对外只暴露合成后的一个 `Hold`。

### LoopStatus(给 UI 的唯一读口)

```java
record LoopStatus(Phase phase /* null = 闲 */, Hold hold, boolean bodyTaskRunning,
                  List<String> queuedPreview, double compactProgress, String activity) {
    boolean busy()         { return phase != null || bodyTaskRunning; }
    boolean canInterrupt() { return busy() || !queuedPreview.isEmpty(); }
}
```

`isBusy`、`canInterrupt`、`hasQueuedPrompts`、`isCompacting`、presenter 的两个 supplier、
`NumenGateway` 的 `Delivery` 判断、ItemsView/NumenScreen/SpeechBubbles 各自拼的"忙不忙",
全部改读它。

---

## 四、唯一的推进点 `pump()`

任何可能改变"能不能开 run"的事发生后都只调它:入队、run 结束、停牌解开、每个服务器 tick。

```java
void pump() {                          // 一步一步走,直到没有能同步做完的事;不递归
    if (pumping) { pumpAgain = true; return; }   // 推进那一圈里又有人要求推进:只记一笔
    pumping = true;
    do { pumpAgain = false; } while (step() || pumpAgain);
    pumping = false;
}

boolean step() {                       // "下一步做什么"只有这一个判断
    if (run != null) return false;                          // run 里的边界自己取队列
    if (hold() == DEAD || hold() == EXTERNAL) return false;
    if (hold() == null && inbox.ripeness(now, level).ripe()) { startRun(); return true; }
    if (inbox.hasControl()) return runControl();            // 开不了 run 时控制条目自己执行,见 §七
    return false;
}
```

- **熟度与取件看同一段队列**:`ripeness` 只数第一条控制条目("墙")之前、声明会叫醒她的条目;run 取件
  (`takeForCall`)看的也是墙之前这一段、同一份声明。熟了就一定有叫醒她的条目,开出来的 run 一定取得到它,
  空轮在结构上不存在。
- **不递归**:run 在开它的那一步里就结束(端口当场回话)、清空执行完、订阅者推了新输入,再要求推进时只记
  "再看一眼",由同一圈接着走。调用栈不随步数变深;哪天某一步又没推进任何东西,循环停下,不会越陷越深。
- **只在真的开 run 或执行控制条目时打日志**;每 tick 调一次也不会有输出,结构上不可能刷屏。
- `tick` 调 pump 只是为了"攒够时长"这一条;其余情况都由事件当场触发。
- 端点检查在 `startRun` 里:不可用就进 `BLOCKED` 并通过事件提示主人,不开 run。

---

## 五、一次 run:两层循环

内核是异步的(模型和工具都回调),把 pi 的 `while` 展开成三个步进函数,语义逐条对应:

```java
void startRun() {
    run = new Run(nextId++);
    emit(RunStarted);
    turn();
}

// 内层循环的一次:注入 → (压缩)→ 调模型
void turn() {
    if (needsCompaction()) { compact(then = this::turn); return; }   // §十一,先压缩再注入
    Batch steer = inbox.takeSteering();          // 取光所有"插话"条目,合成一条 user
    if (!steer.isEmpty()) { transcript.addUser(steer.text()); run.ownerSpoke |= steer.fromOwner(); }
    if (!transcript.awaitsAnswer()) { end(DONE); return; }  // 没有新输入也没有待答的工具结果
    run.phase = MODEL;
    model.call(request(), run.cancel, run.id, this::onModel);
}

void onModel(long id, ModelOutcome out) {
    if (!current(id)) return;
    switch (out) {
        case Failed f    -> end(ERROR(f.reason()));
        case Answered a  -> {
            transcript.addAssistant(a.turn());
            emit(AssistantMessage(a.turn()));
            if (a.turn().hasToolCalls()) { run.phase = TOOLS; tools.run(a.calls(), run.id, this::onToolsSettled); }
            else afterFinal();
        }
    }
}

void onToolsSettled(long id) { if (current(id)) turn(); }   // 工具结果已逐条进历史

// 内层要停了:有插话继续内层,有接续条目转成插话继续,否则收尾
void afterFinal() {
    if (inbox.hasSteering())  { turn(); return; }
    if (inbox.hasFollowUp())  { inbox.promoteFollowUp(); turn(); return; }
    end(DONE);
}

void end(RunEnd reason) {
    Run finished = run; run = null;
    emit(RunEnded(finished, reason));
    afterRun(finished, reason);   // 重试(§十)、目标(§十一)
    pump();
}
```

- **工具按顺序**(不照搬 pi 的并行):身体只有一个动作槽。顺序在 `SerialCalls`(agent 模块),
  `CompanionToolPort` 只管怎么执行一个调用;结果逐条经 `Transcript` 写入,一批全部结算后回调
  `onToolsSettled`。
- **程序整段在服务端跑**(`docs/shell.md` §十四):跑 Lua 的那个工具的调用(`ScriptTool`)是一整段程序,`SerialCalls.Port.invoke`
  把它整段交给 `ProgramHost`(`LocalPrograms`,本进程里的 `ServerPrograms`),程序在身体旁边跑完,回一张回执(连同每次 API 调用的结局与是不是被叫停的)。程序
  跑的时候,这一批后面的调用等着;程序里每件身体活都在程序里等它收尾,所以回执回来时那些活已经做完。大脑不逐次派发 API 调用、
  不等 `task_finished`(收尾归程序的那些就写进了回执)。
- **等的时候来了急件**:这一批还没结算时,内核把入了队的条目连同急不急转给工具口(`ToolPort.arrived`);一段程序在服务端跑着,急件就让
  `SerialCalls` 让它停在调用之间(`ProgramHost.interrupt`),交回的结局里带结构化的"为什么停",这一批余下的调用
  逐条回"没执行"并写那个原因(规则见宪法 §六)。最后一件受理了这批就结算,所以 run 往往在身体还在干活时就结束了;
  `task_finished` 作为插话进队,下次 pump 开新 run。这正是 pi 的"闲时来消息就开 run"。
- **没有轮数上限、没有循环检测**:保持现状(模型合理地连着派很多任务;失控由主人停止)。

---

## 六、ModelPort 与 ToolPort

```java
interface ModelPort {
    /** 回调在主线程;取消后不再回调。 */
    void call(ModelRequest req, CancelToken cancel, long runId, BiConsumer<Long, ModelOutcome> done);
}
sealed interface ModelOutcome { record Answered(AssistantTurn turn, Usage usage) ... ; record Failed(FailureKind kind, String reason, Usage partial) ... }

interface ToolPort {
    void run(List<ToolInvocation> calls, long runId, LongConsumer settled);
    /** 这批还没结算时入队的一条输入与它急不急:等身体收尾的这批据此接着派或不再等。 */
    void arrived(Entry entry, boolean urgent);
    /** 放弃这批里还没结果的调用;返回它们的 id。stopBody 决定是否叫停身体。 */
    List<String> cancel(boolean stopBody);
}
```

- **真取消**:`NumenLlmClient` 现在没有取消口,中断只能等回应落地再丢。改为传输层接
  `CancelToken`:取消即关闭 SSE 订阅,不再计费、不再回调(pi 的 AbortController)。
- **一份发请求代码**:正常一轮、重试、压缩、目标评估都走 `ModelPort`;回主线程、用量上报
  (`ModelUsed` 事件,§十二)只在门面的实现里写一次。评估器的用量从此也进 TokenLedger。
- **ModelRequest** 由门面组装:历史快照 + 运行期状态 + 系统提示 + 工具表(全份)。
  "可调工具集"(展开闸)用**同一份**发出去的快照计算,不再另算一份。

---

## 七、队列:投递方式写进类型表

`EventTypes.Type` 增加两列,四个 push 点硬写的 `urgent=true`、`isControlEntry` 等按类型字符串的判断全部删除:

```java
record Type(String id,
            Function<String,String> toModel,      // null = 不是给模型的文本
            Function<String,String> chatPreview,
            boolean clearedByInterrupt,
            boolean fromOwner,
            Delivery delivery,                    // STEER | FOLLOW_UP | CONTROL | AMBIENT | NOTICE
            boolean alwaysUrgent)                 // true = 这类恒为急件;false = 发送方定。只有叫醒她的档能恒急
```

| 类型 | delivery | alwaysUrgent | clearedByInterrupt | fromOwner |
|---|---|---|---|---|
| `query` 主人的话 | STEER | true | true | true |
| 世界的事(`task_finished` 等) | STEER | 各行自定 | false | false |
| `goal` 目标续跑 | FOLLOW_UP | true | true | true |
| `compact` 压缩 | CONTROL | false | true | true |
| `clear` 清空 | CONTROL | false | true | true |
| `talk`/`left` 旁听、离场 | AMBIENT | false | false | false |
| `reflex` 本能做了事 | NOTICE | false(险情由发送方标急件) | false | false |

### 每一档自己声明怎么投递

投递档不是一个让各处去 `switch` 的名字。每一档声明两件事,队列与循环只读这两件:

| 档 | `wakes` 本身是不是叫醒她的理由 | `joins` 随哪一次调模型交出去 |
|---|---|---|
| STEER | 是 | `ANY_CALL`:下一次调模型就带上,不管这次是谁引起的 |
| FOLLOW_UP | 是 | `OWN_CALL`:只随自己引起的那次——别的已经要调模型时它等着,等本来要停的时候 |
| CONTROL | 否 | `NONE`:不是给模型的文本,循环闲时自己执行;它是队列里的墙 |
| AMBIENT | 否 | `ANY_CALL`:随下一次调模型捎带,自己不引起调用 |
| NOTICE | 否(标了急件的那一条按 STEER 办) | `ANY_CALL`:平时同 AMBIENT |

由这两件推出全部行为,没有第二处写:

- **急件**:急件的意思是"立刻叫醒她",只有 `wakes` 的档和可升格的 NOTICE 可能急(NOTICE 里标了急件的那一条按 STEER 投递);入队与读盘都过 `EventQueue` 里同一条规则,
  发送方怎么标都一样。不叫醒她的档登记成恒急,登记时就拒绝。
- **闲时熟度**:只数墙之前 `wakes` 的条目——有急件即熟,否则按档位攒够条数或等够时长。
- **回合里的边界**:工具结果等着回应时(这次调用无论如何都会发生),带上墙之前所有 `ANY_CALL` 的条目;
  模型本来要停时,墙之前有 `wakes` 的条目才再调一次,带上 `ANY_CALL` 的,若这次只是 `OWN_CALL` 引起的就连它们一起。
  run 开头同"本来要停":闲时开的 run 是队里的条目引起的;失败重试同"等着回应":它接着答失败那次的输入。
- **主人开口**(解开停止/配置停牌、语音硬停):来自主人、`wakes`、`ANY_CALL` 的条目,`Type.ownerWords()` 一处。
- **控制条目**:见下。
- **外接模型取件**:`takeText` 取走一切不是控制条目的文本,不管排在哪;控制条目留着等内脑。

加一档新投递只改 `Delivery` 一处;`DeliveryDeclarationsTest` 逐档验证队列的行为都能从声明推出来,并钉住
实现代码里没有一处按档名判断。

### 控制条目:开不了 run 的时候就执行

- **墙**:第一条控制条目之前那一段是模型调用能取的全部,它和它后面的等它执行完。排在它前面、此刻能开 run
  的话先走(主人先说一句再按 `/clear`:先答,再清);排在它后面的话进下一次 run。
- **它的"急"不是开 run 的理由**:控制条目不叫醒她。闲时 `step` 先问墙之前能不能开 run,开不了(没熟、停着)
  才轮到它——排在它前面、此刻开不起 run 的条目(旁听、还没攒熟的事、停牌压着的回执)不挡它,也不为它们调模型。
  于是 `OWNER_STOP`/`BLOCKED`/`FAILED` 都挡不住它(按了停止再清空,立即清;停止后叫停身体的回执排在前面也一样)。
  `DEAD`、`EXTERNAL` 时不执行;这两种状态下 `/compact`、`/clear` 直接拒绝并说明原因(`compactProblem`/`clearProblem` 读 `hold()`)。
- **墙前面的条目怎么处置,由控制自己的语义定**(见 §十九)。
- 连着按的几次算一次;批里混着清空就清空说了算。

其余照旧:

- **一次取光**:注入时把该带的条目合成一条 user 消息(保持现状,不照搬 pi 的一次一条)。
  顺序保持现状:世界的事按时间排进 `<events>`,主人的话垫底。
- **离线攒着一次处理**:主人不在线时事件照收、攒在收件箱里,他回来(停牌解开)一次取光再 pump,不会第一条急件就开 run、只带走已到的几条。

`EventQueue` 仍然只是台账:不认识 run 和停牌,只答熟度、按声明取件。

### 事件的种类就是类型表里的一行

所有输入都走这一个队列,主人的话只是其中一种类型。现在却有**两套类型**:队列的 `EventTypes`
(`query`/`event`/`goal`/`compact`/`clear`),和服务端写死的 `NumenEvents.Kind` 枚举(`task_finished`、
`death`、`hungry`、`owner_hurt`、`timer`、`woke`、`dimension_change`、`body_log`)——后者全挤在 `event`
这一行里,"是哪种事"只写在文本的 XML 属性上。`body_log` 更是个兜底桶:本能自救、防御收场都往里塞。

收成一张表:

- **每种事件是 `EventTypes` 的一行**:`task_finished`、`death`、`hungry`、`owner_hurt`、`timer`、`woke`、
  `dimension_change` 各自登记投递方式、是否恒为急件、打断时清不清、进不进聊天流;急件属性照现在各发送点的
  实际取值登记,由发送方决定的保留发送方决定。条目的 `type` 就是事件种类,拼给模型的
  `<event kind="…">` 里的 kind 取自同一个 id。`NumenEvents.Kind` 删掉,`event` 这个笼统类型也不再需要。
- **`body_log` 退役**:本能做的事登记成 `reflex` 一种,带上是哪个本能(溺水自救、下落放水、防御……)。
  不再有"身体日志"这个桶。
- **一个发出口**:服务端发事件只有一个方法(`NumenEvents.emit`),按类型查表,直接进她的收件箱(主人在不在线都一样,
  离线只是攒着)——内置事件和插件事件同一条路。
- **插件同一扇门**:`NumenApi` 提供"登记事件类型"与"发出一条事件"。`NumenGateway.emit`(客户端、语义是
  "主人说了一句话")收进同一扇门——发的就是 `query` 类型;在客户端调时如实返回 `Delivery`。
  插件不需要任何旁路。第一个用户是 Curios 插件的 `accessory_changed`(戴上、摘下、坏了、死亡掉落)。

### 状态不是事件:身体状态片段

"她这一轮身上是什么样"是**状态**:每轮都要在、不能进历史(压缩之后就丢了),和背包、状态效果同一类。
它不走队列,走运行期状态。原来插件只有一个在发请求时现算的 `contributeState`,读不到走远、换了维度的同伴的身体
(现已删除,公开 API 移除);核心的背包块直接读身体,没有这个问题。

- **新增服务端身体状态片段**:插件在服务端给一个"身体 → 一段描述"的函数;Numen API 在 `CompanionStateWatch`
  检测变化时一并算、有变化随状态包推给主人的客户端;这段描述出现在运行期状态里,也出现在
  `status_self` 里("你的全部"不再漏掉插件管的部位)。
- **一个事实只有一个来源**:身体上的事实(饰品栏、模组给的装备位)用身体状态片段 `contributeBodyState`。

---

## 八、中断、死亡、登出、外接接管:一个 `halt(reason)`

四条路径现在各写一份清理、互有遗漏(死亡漏了清气泡和流式行,登出误用了"主人停止"的全套)。
收成一个入口,差别只在表里:

```java
void halt(HaltReason reason) {
    List<String> orphans = tools.cancel(reason.stopsBody());   // 先收工具口:在跑的脚本交出停在哪一行的回执
    if (run != null) {
        run.cancel.cancel();
        if (run.phase == TOOLS || run.phase == MODEL) transcript.addHalt(reason);   // §九
        Run cut = run; run = null;
        emit(RunEnded(cut, HALTED(reason)));
    }
    inbox.clear(reason.clearsQueue());      // 只清类型表 clearedByInterrupt 的
    if (reason.endsGoal()) goals.clear(reason);
    stopped = reason.hold(stopped);
    emit(HoldChanged(hold()));
}
```

| reason | 触发 | 叫停身体 | 清被取代的指令 | 长期目标 | 之后的停牌 |
|---|---|---|---|---|---|
| `OWNER_STOP` | 明确取消 | 是 | 是(忙时闲时都清,含排着的 `goal`) | 收工 | `OWNER_STOP` |
| `OWNER_PAUSE` | 停止键/明确暂停 | 是 | 否(只撤目标续跑) | 暂停并落盘 | `OWNER_STOP` |
| `OWNER_STEER` | 优先消息取代旧生成 | 否 | 否 | 保留 | 不变 |
| `DEATH` | 死亡包 | 否(已死) | 否 | 保留 | `DEAD` |
| `DISCONNECT` | 登出、断线 | 否(身体还在服务器跑) | 否 | **保留** | 不变 |
| `EXTERNAL` | tick 发现驾驶翻转为外接 | 否 | 否 | 保留 | (现算 `EXTERNAL`) |
| `DISPOSE` | 遣散、`RESET_LOOPS` | 否 | —(队列随同伴删除) | — | — |

- **登出不再删目标、不再置停牌**:现在 `quiesce` 复用 `abort`,会删掉目标文件,并在后台任务
  进行中时置 `OWNER_STOP`,离线补发的 `task_finished` 唤不醒她。
- **接管时作废在飞的回合**:门面每 tick 比对驾驶状态,翻转为外接即 `halt(EXTERNAL)`。
  现在接管后在飞的回复照样落地派工具、在飞的压缩照样替换历史。
- **交还时不自动续跑**:halt 已记录中断标记,链条算结束;外接期间攒的事件由 pump 按熟度处理。
- **`RESET_LOOPS` 先 halt 再清表**:现在直接清表,旧循环的在飞回合继续写同一个会话文件。
- **只取消这个循环的调用**:`ToolPort.cancel` 按调用 id 取消(在服务端跑着的程序先被叫停),按同伴整批清空的做法删掉——否则
  内脑的打断会把外接模型挂着的调用一起丢掉。
- **复活**:死亡事件在死亡当刻就进队(`onDied`);重生以后推一条重生事件(急件)进队,清 `dead`,pump。补悬空结果交给 §九,不再在这里写。

---

## 九、协议配对:只在 ProtocolView 一处

`ConvoState.Msg` 增加一种记录:

```java
record Halt(String reason) implements Msg {}   // 这一轮在这里被切断:原因给模型看
```

历史**如实记录**发生了什么:模型的回复、工具结果、某一轮在哪里被切断。发请求前,
`ProtocolView.forWire(List<Msg>)`(ai 模块,`chatStreaming` 转服务商格式前调用)统一变成合法序列:

1. **悬空工具调用补结果**:assistant 的 tool_calls 在下一条 assistant/user/Halt/结尾之前没有结果的,
   补 `{"success":false,"message":"<原因>"}`。原因取紧随其后的 Halt;没有 Halt(游戏被直接关掉)
   用"游戏关闭前没有返回结果"。
2. **Halt 本身不发**;若它切断的是一次模型回复(没有悬空调用),在下一条 user 消息开头加一行
   "(上一轮被打断:原因)"。
3. **相邻 user 合并**:失败后又来一句话、运行期状态块、切断说明,都可能造出连续 user,统一合并。

随之删除:
- 循环里补结果与封口的四处(打断、复活、读盘恢复、失败收尾),以及 `ConvoLog.unansweredToolCallIds`;
- `AgentRequestContext` "tool_call 悬空时不挂状态"的特判(配对由 ProtocolView 保证,运行期状态恒作为
  一条 user 追加,由第 3 条合并);
- `AgentRequestContext.withoutLegacyCurrentTask` 请求期剥旧块的兼容代码,改为 `ConvoLog.migrateIfNeeded`
  一次性迁移。

`ConvoLog` 把 `Halt` 记成 `halt` 记录;`load` 回放它,`loadDisplay` 把它显示成一条中断分隔。
面板里不再出现"(已中断)"这类补丁消息。

### 对话日志的格式(第 4 版)

日志是 store 的 `AppendLog`(头、版本、id、坏行、整份迁移都是它的事),`ConvoLog` 只管记录的样子:

| 类型 | 内容 |
|---|---|
| `message` | 一条消息(`role` 是 user/assistant/tool),assistant 带出处 `origin`(协议/厂家/型号)、思考、私货;`conv` 是会话印 |
| `halt` | 一轮在这里被切断:给模型的 `reason`,和给面板翻译的 `code`+`args` |
| `compact` | 整理:只写摘要 `content` 和 `firstKeptId`("从哪条 id 起原文保留"),保留的几条仍是它们原来的记录,不抄第二份 |
| `clear`、`persona-change` | 清空、换人设的分界,只记何时 |
| `model-change`、`thinking-change` | 这一轮起换了模型 / 换了思考档位,各自单独一条;`CompanionLoop` 每轮发请求前比一下,没变不写 |
| `<命名空间>:<名字>` | 插件自己的记录(`appendCustom`/`custom`),不进模型上下文也不进面板 |

每条记录有 `type`、`id`(文件内唯一)、`parentId`(上一条的 id)、`ts`。认不得的类型两个视图都跳过但留在文件里。
`load` 的推法:整理从摘要起重放、接上 `firstKeptId` 起上下文里的那几项;清空从零起。
第 1~3 版的文件第一次打开时整份升到第 4 版(临时文件换进去,留 `.v<N>.bak`);第 3 版整理记录里抄的几条换成指针,
对不上整理那一刻上下文里任何一项的(旧版本改写过的)补成只给模型的 `restored` 副本,面板不多显示一遍。
换模型、换档位的记录这一步只写不读:还没进模型上下文,也没进面板。

---

## 十、失败与重试

照 pi:失败不改历史,run 以 `ERROR` 结束,外层决定。

```java
void afterRun(Run r, RunEnd end) {
    if (end instanceof Error e) {
        if (e.retryable() && !r.retried) { startRun(retriedFrom = r); return; }   // 同一条 startRun,过同样的闸
        emit(TurnFailed(e.words()));          // 聊天行 + 提示条,由 presenter 画
        stopped = FAILED;
        if (inbox.hasUrgent()) stopped = NONE; // 已经排着急件/主人的话:它们就是解开的理由
        return;
    }
    if (end == DONE) goals.onRunDone(r);      // §十一
}
```

- **可重试**:流式中途断开、看门狗超时(传输层自己的退避不算在内)。一条链只重试一次。
- **重试走同一个 `startRun`**,不再复制发请求的代码,也就自然过了停牌、端点、压缩检查。
- 失败回应不写进历史;之后来的话与已有的 user 相邻,由 ProtocolView 合并。
- 回应落地时连接已断:按 `halt(DISCONNECT)` 处理,不单独写分支。

---

## 十一、压缩与长期目标

### 压缩
- **自动**:`turn()` 里、**注入插话之前**检查。现在先注入主人的话再判断压缩,切分退化分支会把
  刚说的话总结掉。压缩是 run 的一个阶段(`phase = COMPACT`),完成后回到同一个 `turn()`。
- **手动 `/compact`**:CONTROL 条目,闲时由 pump 执行,不开 run;执行期间 `phase = COMPACT`,
  挡住 pump。`/compact <关注点>`:关注点随条目的字(第一行标签、其后参数,`EventTypes.controlText`)到内核,
  `MemoryPort.compaction(auto, focus)` 把它拼在每份摘要提示词末尾(照 pi 的 Additional focus);不带参数提示词不变,自动压缩没有关注点。
- 压缩提示、摘要提取、切分收进 `Compactor`;切分仍用 `CompactSplit` 这把唯一的尺。
- **做法照 pi 的压缩**:触发线是 窗口 − 预留(预留缺省 16384),近段原文预算缺省 20000;两个数在模型档案里各有一项可选的覆盖
  (不填用缺省)。判据是**最近一条回复的实测用量**(没带用量就估算),**每条回复只问一次**,压缩之后旧回复的用量不再触发。
- **摘要有独立输出预算**：每次整理共 4096 token；需要历史与进行中回合两份摘要时均分。请求预算只收紧玩家、型号和窗口已有上限，不修改普通行动回合的输出设置。摘要优先保存当前未完成目标、约束、关键坐标与恢复条件，过时目标与重复日志归入原文存档。上一份大摘要即使只追加了回合前缀也重新压缩，不直接拼回去。服务商报告达到输出上限、答案超预算或自动压缩没有缩短有效上下文时，保留旧历史并报告失败；原始 JSONL 一直留存。
- **摘要请求只有一条 user 消息**:要摘要的历史写成文字(`ConversationText`:`[User]`/`[Assistant]`/`[Assistant tool calls]`/
  `[Tool result]`,工具结果截 2000 字,不含思考)包在 `<conversation>` 里,有上一份摘要再给 `<previous-summary>`,最后是指令;
  系统提示只说"写摘要,别接着对话往下说"。三份提示词(首次、在旧摘要之上更新、被切开那一轮的前缀)与 pi 同构。
  切点劈在一轮中间时,前缀单独一份摘要请求,两份合成一份摘要。回复整段就是摘要,没有标签协议。
- **服务商说上下文超长**(`ContextOverflow` 认各家措辞与 413):整理一次、原样重试一次;重试仍超长就停下,
  告诉主人"减少上下文或换更大窗口的模型",不再循环。模型回过话之后这个机会恢复。

### 长期目标
- `GoalSteward` 订阅 `RunEnded(DONE)`:有目标、队列里没有会叫醒她的条目、身体没有进行中的非常驻任务时,
  发起一次评估(`ModelPort`,不是 run,不带历史与工具)。
- 评估回来:达成/打转/额度用尽 → 收工;否则推一条 `goal` 条目(FOLLOW_UP)→ pump。
- 评估在飞期间开了新 run、或目标被换掉,结果作废。
- 目标起点不再靠在历史里找 `"<goal>"` 子串:设定目标时记下当时的历史位置;收到压缩或清空的
  `TranscriptBoundary` 时起点归零(新历史开头的摘要已经涵盖了之前的一切)。

---

## 十二、事件:循环不碰 UI

```java
sealed interface LoopEvent {
    record RunStarted(long runId, boolean ownerSpoke)                  implements LoopEvent {}
    record ModelDelta(long runId, JsonObject chunk)                    implements LoopEvent {}
    record AssistantMessage(long runId, AssistantTurn turn)            implements LoopEvent {}
    record ToolStarted(long runId, ToolInvocation call)                implements LoopEvent {}
    record ToolFinished(long runId, ToolInvocation call, String json)  implements LoopEvent {}
    record RunEnded(long runId, RunEnd reason)                         implements LoopEvent {}
    record TurnFailed(String words)                                    implements LoopEvent {}
    record HoldChanged(Hold hold)                                      implements LoopEvent {}
    record ModelUsed(Usage usage, Purpose purpose)                     implements LoopEvent {}  // TURN | COMPACT | GOAL
    record TranscriptBoundary(Boundary kind)                           implements LoopEvent {}  // COMPACT | CLEAR | PERSONA | HALT
}
```

订阅方:
- **FeedEncoder → TurnPresenter**:服务端把循环事件按刻译成展示用的 `Feed` 推给主人的客户端,客户端的 `TurnPresenter` 画:打字机、思考流、语音(`TurnStart.ownerSpoke` 决定硬停/句界衔接)、说话状态包、
  头顶气泡、聊天行、提示条、"想了想什么也没说"。`SpeechBubbles`/`ChatLines`/`NumenHudToasts`/`TalkHint`
  的调用都在客户端这一头,循环里没有。
- **TokenLedger**:`ModelUsed`,三种用途都记。
- **显示记录**:`TranscriptBoundary` 驱动分隔线;现在"写日志事件 + 手动加分隔"的三处双写删除,
  显示记录与 `ConvoLog.loadDisplay` 共用一份映射。
- **WorkBlockMemory**:`ToolFinished` 里收工作站坐标(现在的 `harvestWorkBlocks`)。
- **BrainEventBridge → 插件**:`RunStarted`、`RunEnded` 按刻攒下,在 `CompanionLoops.tick` 里于内核两步之间、服务端主线程译成 `CompanionEvent.RUN_STARTED`、`RUN_ENDED` 派给插件(循环换新桥跟着换;外接大脑驾驶时没有 run 也就不发)。
- 订阅者逐个隔离:`AgentLoop.emit` 里一个订阅者抛了只记日志、事件接着送给后面的,同一个连续出错只记一次。

---

## 十三、同伴门面与组件

`CompanionLoop` 是门面,只剩同伴侧的事:

| 组件 | 职责 | 来源 |
|---|---|---|
| `CompanionLoop` | 构造内核并接端口;人设/模型绑定;外接模型取件与 `externalSay`;她的家(日志、收件箱、台账、目标、绑定) | 旧的客户端循环类的服务端版 |
| `SystemPromptComposer` | 人设 + 操作核心 + 技能表 + 本能名册 | `composeSystemPrompt` |
| `RuntimeState` | `<runtime_state>`:当前任务、背包、效果、骑乘、插件片段、附近(`Nearby`) | `runtimeStateXml` 等 |
| `Compactor` | 压缩提示、切分、摘要提取、熔断 | 压缩相关方法 |
| `GoalSteward` | 目标设定、评估、续跑、收工 | 目标相关方法 |
| `TurnPresenter` | 订阅事件的全部表现层(客户端) | 循环里散落的 UI 调用 |

其他收口:
- **主人的话一个入口**:面板也走 `NumenGateway`(现在面板直调循环并自己先查端点);端点检查只在
  `startRun` 一处,UI 读 `LoopStatus.hold == BLOCKED` 与事件给出的原因。
- **端点口径一致**:未绑定档案就是不可用;删除 `client()`/`modelWindow()` 回落全局配置的分支
  (`endpointProblem` 已判为不可用,那条回落走不到)。
- **外接判断一个入口**:`McpMode.driving()` 的直调(面板、聊天视图、循环)统一经 `LoopStatus.hold`。
- **收窄 public**:`convo()`、`entityUuid()` 无外部调用;`clientTick()`、`quiesce()` 只给注册表。
  死代码删除:注册表里的 `activeEntityUuids`、`TurnPresenter` 两参 `tapForUi`、
  `ConvoState.clear()`、`ConvoLog.delete()`、`handleResponse` 里的空 else。

---

## 十四、收口的旧债(对照普查)

### 已经会出错的

| # | 现在 | 新设计里 |
|---|---|---|
| 1 | 登出复用"主人停止":删目标文件;后台任务中置停牌,离线补发唤不醒;空闲时清掉死亡期间主人的话和排着的命令 | `halt(DISCONNECT)`:不删目标、不置停牌、不清队列(§八) |
| 2 | 外接驾驶时 `/compact` 入队,外接取件停在队首,后面的话永远取不到 | 驾驶时控制命令直接拒绝;外接取件跳过控制条目(§七) |
| 3 | 接管不作废在飞回合:回复照样派工具,压缩照样换历史 | `halt(EXTERNAL)`(§八) |
| 4 | 内脑打断按同伴清传输表,连带丢掉外接模型的调用 | 按调用 id 取消(§八) |
| 5 | 失败回合队列为空时不封口,之后出现连续 user;断线落地同样 | ProtocolView 合并相邻 user(§九) |
| 6 | `RESET_LOOPS` 直接清表,旧循环继续写会话文件 | 先 `halt(DISPOSE)`(§八) |
| 7 | 忙时打断不清排着的 `goal` 块,跟下一句话一起倒给模型 | `OWNER_STOP` 忙闲都按类型表清(§八) |
| 8 | 自动压缩判断在注入主人的话之后,退化分支把刚说的话总结掉 | 注入之前压缩(§十一) |
| 9 | 停牌时每 tick 刷"主动开轮" | `pump()` 只在真正开 run 时打日志(§四) |
| 10 | 停止后清空要等下一句话 | 控制条目不受 `OWNER_STOP` 影响(§七) |
| 11 | 离线补发逐条送达,第一条急件就开轮,只带走部分 | 一个包送达(§七) |

### 多源与重复

| 现在 | 新设计里 |
|---|---|
| 协议修补 4 处、3 种文案 | ProtocolView 一处(§九) |
| 发请求 4 份,重跑是复制且没过闸 | `ModelPort` 一份;重试走 `startRun`(§六、§十) |
| "忙不忙"7 处以上 | `LoopStatus`(§三) |
| "能不能开轮"散在 12 个入口 | `pump()`(§四) |
| 停牌 `turnPause` 6 处写入 + `dead` + 外接直调 | `Hold` 一张表(§三) |
| 死亡/复活/登出/打断四份清理 | `halt(reason)`(§八) |
| 类型表外硬写 `urgent=true`、按类型字符串判断 | 类型表 `delivery`/`alwaysUrgent`(§七) |
| 主人的话两条入口、端点检查三处、外接判断两套入口 | 一个入口、一处检查、`LoopStatus.hold`(§十三) |
| 显示记录三处双写 | `TranscriptBoundary` + 共用映射(§十二) |
| 评估器用量不进账 | `ModelUsed` 三种用途都记(§十二) |
| 展开闸用重算的快照 | 用发出去的同一份(§六) |
| 请求期剥旧 `current_task` 块 | 迁移一次(§九) |
| UI 调用散在循环 20 余处 | 订阅事件(§十二) |
| 事件种类两套:队列 `EventTypes` 与服务端 `NumenEvents.Kind` | 种类就是类型表的一行(§七) |
| `body_log` 兜底桶收本能叙事 | `reflex` 类型带本能名(§七) |
| 插件报身体上的事没有正门,只有冒充主人的 `enqueue` | 插件登记类型、发出事件,与内置同一条路(§七) |
| 插件状态只能在客户端现算,远处/跨维度的同伴读不到 | 服务端身体状态片段随状态包推送,也进 `status_self`(§七) |

---

## 十五、文档同步

`docs/architecture-mind-model.md` 第二至四节与实现早已对不上,随这次重写:

- §二"只在三种时刻运转":改为 pump 的触发条件(入队、run 结束、停牌解开、时长熟度)。
- §三输入全景:补上请求期运行期状态、目标续跑、技能表/本能名册(已实现);
  删去不存在的 `emitEvent`;"核心永远传 false"改为类型表 `alwaysUrgent` + 发送方决定。
- §四"三态路由":改为 §七 的三种投递方式与熟度规则;删去"队列锁"、`BodyLog` 类名等已经不存在的概念;
  死亡事件恒为急件;事件种类即类型表的行,本能叙事是 `reflex` 类型。
- 顺带清掉普查列出的陈旧与错位注释("队列锁"残留、`WorkBlockMemory` 头注释、`EventTypes` 引用
  不存在的 `EventQueue#drain` 等)。

---

## 十六、测试

**内核单元测试**(`agent/src/test`,假的 ModelPort/ToolPort/Transcript,同步执行器):
- 闲时急件开 run;非急件攒够条数/时长才开;每 tick pump 不产生任何输出。
- 停牌(停止/失败/配置)时来急件不开 run、不打日志;主人说话解开。
- 停止后清空立即执行;死亡与外接驾驶时控制命令被拒。
- run 中主人说话:不打断工具,这批结算后在下次调模型前注入;连说三句合成一条。
- 目标续跑只在 run 要结束时接上;打断清掉排着的续跑。
- 流式中停止:回调不再进入;历史记 Halt;下一次请求经 ProtocolView 合法。
- 工具进行中停止:未结算的调用拿到带原因的结果;身体收到叫停;外接模型的调用不受影响。
- 失败:可重试的重试一次且同样过闸;第二次失败进 `FAILED`;排着急件时不停牌。
- 死亡冻结、复活推事件;登出不删目标不置停牌;接管作废在飞回合。
- 自动压缩发生在注入之前,主人刚说的话逐字保留。

**ProtocolView 测试**(`ai/src/test`):悬空调用补结果(有/无 Halt)、Halt 切断回复的说明、
相邻 user 合并、正常序列原样通过、压缩请求与评估请求同样合法。

**类型表测试**(`agent/src/test`,现有 `EventQueueTest`/`JsonlJournalTest`/`GoalStateTest` 随类搬过去):五种内置类型的投递方式与急件属性;外接取件跳过控制条目。

**GameTest** 照跑(服务端不受影响;离线补发打包的服务端改动加一条)。

**真机清单**(表现层无法自动化):流式打字机与思考流、语音硬停与衔接、头顶气泡、停止键、
死亡复活、登出重登后后台任务完成的通知、外接模型接管与交还、`/compact` 进度条、`/goal` 续跑。

---

## 十七、分步落地

每一步单独提交、单独跑通 `:ai:test :agent:test :numen-api:common:test :numen:common:test :ui:test`(第 0 步之前
没有 `:agent:test`)、两个加载器构建、GameTest;客户端行为变化的步骤部署后真机过一遍。
`CONTRIBUTING.md` 的测试命令同步补上 `:ai:test :agent:test`。

0. **建 `agent` 模块并搬家**:接入构建;`EventQueue`/`EventTypes`/`JsonlJournal`/`GoalState`/`GoalPrompts`
   与它们的测试搬进去,改包名,调用方跟着改 import。只搬不改行为。
1. **ProtocolView + `Msg.Halt` + ConvoLog 编解码**(ai):删掉四处修补、`unansweredToolCallIds`、
   `AgentRequestContext` 的两处特判(旧块迁移进 `migrateIfNeeded`)。旧循环在打断、死亡、失败处改为写
   `Halt`,其余照旧。
2. **类型表加 `delivery`/`alwaysUrgent`**,删掉硬写急件与按类型字符串的判断;外接取件跳过控制条目;
   离线补发打包。
3. **循环内核**:`AgentLoop`、`Run`、`Hold`、`pump`、`halt`、两层步进、重试;`ModelPort`(含传输层取消)
   与 `ToolPort`(按 id 取消);旧循环类改为委托内核,删除 `tryStartTurn`/`maybeDrain`/
   `handleResponse`/`abort`/`onEntityDied` 中的旧逻辑。内核单元测试在这一步落地。
4. **事件种类统一与插件的门**(§七):种类登记进类型表,删 `NumenEvents.Kind`,`body_log` 退役为 `reflex`;
   服务端一个发出口;`NumenApi` 加登记类型、发出事件,`enqueue` 收进去;服务端身体状态片段(随状态包推送、
   进运行期状态与 `status_self`)。
5. **事件与 LoopStatus**:表现层、记账、显示记录、MCP 记录改为订阅;UI 的"忙不忙"改读 `LoopStatus`;
   主人的话统一走 `NumenGateway`;端点口径统一。
6. **拆组件**:`SystemPromptComposer`、`RuntimeState`、`Compactor`、`GoalSteward`;收窄 public、删死代码。
7. **文档与注释**:§十五。

第 4 步之后,Curios 联动插件(另有设计稿)直接用第 4 步的事件门与身体状态片段落地,不开旁路。

第 0–7 步都已落地;落地时与本稿的出入记在 §十八,之后一次事故带来的收件箱推进改动记在 §十九。

---

## 十八、落地时与本稿的出入

- **事件**:`RunStarted` 之外另有 `TurnStarted(ownerSpoke)`(每次调模型一条,语音据此选硬停还是衔接)和
  `Halted`(闲时按停止也要让语音闭嘴);`ModelDelta` 带的是已按服务商方言解开的文本。
- **用量只有一条路**:`Purpose` 有 `TURN`/`COMPACT`/`GOAL` 三种。目标评估经 `AgentLoop.consult` 发出——
  不是 run、不占内核、不看停牌,但用量照样发 `ModelUsed`。台账、整理、目标各自订阅。
- **显示记录不靠 `TranscriptBoundary`**:`ConvoLog.onDisplay` 把日志写下的每一条经读盘同一个换法
  (`displayOf`)交给显示记录,分隔(整理、清空、换人设)与切断点都从日志来,不需要 `PERSONA` 边界。
  思考文本随日志落盘——面板重启后照样画得出思考块,Anthropic 回传思考块也要它原文。
- **停牌带原因**:`LoopStatus.holdReason` 是进入 `BLOCKED`/`FAILED` 时那句话,界面从快照读,不另存。
- **端点只在内核判**:开 run、闲时执行整理记忆、旁路调用三处问 `ModelPort.unavailable()`。整理记忆遇到
  端点不可用不丢条目,留在队首进 `BLOCKED`,改好绑定自己接着走。面板、技能命令、`/compact` 不再各自查端点。
- **"谁在驾驶"与"为什么不动"分开**:`LoopStatus.hold` 里 `DEAD` 压过 `EXTERNAL`,回答的是内脑为什么不开 run;
  界面要问"驾驶席在谁手里"(画外接现场、报 `TO_EXTERNAL_BRAIN`)就直接问 `McpMode.driving()` 这一处真源,
  门面不再转述。
- **目标的评估窗口按消息认起点**:往回扫到设定目标的那条(`GoalPrompts.isDirective`),不记"设定时的历史位置"——
  目标跨重进游戏活着,重进后历史按条数上限读回,位置早就对不上了。
- **组件**:`Compactor` 在 `agent.memory`,`GoalSteward` 在 `agent.goal`(都有单测);`SystemPromptComposer`、
  `RuntimeState`(含当前任务的镜像)在 Numen API(服务端)。工作站坐标与任务镜像也各自订阅内核,门面自己不订阅任何事件。
- **模型端口的失败只有一个出口**:请求还没组装出来就出的错(服务商配置对不上、历史转不成线格式)同样作为
  失败交回,不会同步抛出去让内核永远等在 `MODEL`。

---

## 十九、收件箱推进:一次栈溢出之后(09-26)

**现场。** 主人按 `/clear` 后客户端 `StackOverflowError`:`pump → startRun → turn → end → pump → …` 同步递归,
"主动开轮:有急件(攒了 24 条…)"一毫秒一条刷了两千多遍。她的 `inbox.jsonl`:23 条 `talk`(别的同伴在群里说的话,
最老躺了约 4.5 天)+ 末尾 1 条 `clear`。`pump` 只看队首是不是控制条目,队首是 `talk`,不执行清空;熟度见到急件
(`clear` 当时恒为急件)要开 run;run 取件只取 STEER、run 开头再加 FOLLOW_UP,碰到控制条目就停,一条没取到;
没有待答就 `end(DONE)`,而 `end` 同步调 `pump`——同样的判断再来一遍。

**三处根因,各自的结构:**

| 为什么会发生 | 同类问题怎么不再出现 |
|---|---|
| 捎带档加进类型表时,文档写着"回合进行中与 STEER 一样在边界注入",循环里取件的手写谓词却没跟着改——捎带条目只进不出。群聊里同伴从那天起一直听不见彼此,没有任何报错。队列测试验"捎带跟着走"用的是转发用的 `takeEntries`,没走循环真正的取件口 | 投递档自己声明 `wakes`/`joins`(§七),队列与循环只读声明,加一档只改 `Delivery` 一处。`DeliveryDeclarationsTest` 逐档验证队列行为可从声明推出,并钉住实现代码里不出现档名;循环层测试直接走 `AgentLoop` |
| "要不要开一轮"(熟度,数全队列的急件)与"这一轮能取到什么"(取件,碰控制就停)是两个各自为政的判断,不一致时开出空轮 | 闲时只有 `step` 一个判断(§四);熟度与取件看同一段(墙之前)、同一份声明,熟了就一定取得到。控制条目不叫醒她,它的"急"不再是开 run 的理由:开不了 run 时它自己执行 |
| `end → pump` 同步递归,一次空转就是无限递归 | `pump` 一圈一圈往下走,嵌套的推进请求只记"再看一眼";即使将来又出现别的不一致,也只会停下 |

**墙前面的旁听:清空时一并清掉,整理时留着。** 斜杠命令只在私聊里用,但她只有一条上下文(`group-chat.md` §七):
私聊里的、群里的、旁听到的都在同一条流上。躺在队里的旁听,是她已经听见、还没交给模型的那部分上下文——

- `/clear` 的意思是"之前的都忘掉"。主人在私聊里按下清空,她之前在群里听见的那些话属于被清掉的那段;清完再交给她,
  新上下文一开头就是主人刚让她忘掉的旧闲聊。所以一并清掉。
- 要她回应的条目(还没攒熟的世界的事、停牌压着的回执或主人的话)不丢:它们要一个回应,也是她该知道的事实,清完进新的上下文。
- `/compact` 只把历史换成摘要;排着的条目还没进历史,不属于被整理的那段,照旧留着,跟下一次调模型走。

**读回那份现场。** 读盘与入队过同一条急件规则,`clear` 读回来就不急。第一次推进:墙之前只有旁听,开不了 run;
执行清空,连带清掉 23 条旁听;不调模型,不开空轮,之后每 tick 什么也不做。

**顺带收口的同类判断:**

- 目标评估"队里还排着东西就先不判"改为"还排着会叫醒她的条目才不判":旁听开不起 run,控制条目执行完也不开 run,
  等它们就是让目标停在那儿。
- 外接取件跳过控制条目、主人开口、急件规则,都改读声明。
- 一次 run 调不调模型由边界自己知道的原因定(工具结果等着回应、失败重试接着答、否则看队里有没有要她回应的),
  不再从历史末尾去猜——整理留下的摘要、被切断的那句话停在末尾,看上去"待回应",却不是这次调用的原因。
- 开 run 的日志用熟度本身算出的条数与理由,不再另拿全队列去数。

---

## 附:已定的取舍

- **插话一次取光**,合成一条 user(pi 默认一次一条)。
- **按停止之后**:清空/压缩立即执行;世界事件照收但不开 run,等主人下一句话。
- **工具串行**(pi 默认并行):身体只有一个动作槽。
- **不自动续跑**:游戏重开、外接交还后,链条以 Halt 结束,不替主人再开口;新输入到来才开 run。


## 共享交流、审批与监督优先（1.20.1）

共享入口继续使用 `CompanionLoop` / `AgentLoop.consult`、`ModelPort`、`Mind`、原有收件箱和权限层。没有第二个行动代理，没有按“砍树/闲聊”关键词分流的访客解析器。

1. 访客每条自然语言消息先持久化到同伴家目录的 `shared_chat.json`。服务端连接决定发言者身份；随机请求编号用于幂等，不用于授权。
2. 空档时通过原模型端口发起不带工具的咨询。模型根据人设、本人的最近 12 次共享交流和只读任务元数据返回 `{reply, action}`。`action=null` 表示普通回复；行动提案等待 AI 主人批准。格式错误/空白/意外工具调用可见地失败，绝不悄悄执行。
3. 调度读取实际模型调用状态，不根据“长任务”“TOOLS”推断模型永远空闲。规划、任务监督、异常处理、目标评估、压缩需要端口时，先取消咨询、保留原消息、进入等待。取消不会回滚身体，也不保证服务商退还已消耗 token。
4. 审批只由注册表中的主人进行，重复批准无效。批准后仍等现有行动循环、身体任务及未完成长期目标收场，才经原收件箱执行；不替换原目标，不绕过世界权限。暂不支持把批准的新行动抢占到原长任务中。
5. 共享咨询不改行动历史和执行栈。主人停止/死亡/断线/外接接管按现有停牌处理。访客不能借引用的 `/cancel` 获得主人控制权限。
6. 客户端 `SharedViews` 只接收过滤后的状态、本人共享历史、队列位置；主人可看全部访客记录与审批。原始思考、程序、Key、主人私聊不下发给访客。公开聊天仍默认关闭，只广播开启期间的新消息；开启不会补发私人历史。
7. 记录状态：QUEUED → CHATTING → ANSWERED 或 AWAITING_OWNER → APPROVED → EXECUTING。拒绝/撤回/失败均单独显示。`action_run_ended` 只证明回合结束，不声称任务成功。重启恢复未决审批与排队咨询；执行中动作标记中断，不自动重放。
8. 每只最多 64 条未决请求、每位访客最多 8 条。保留最近 512 条记录（优先保留未完成请求），历史每页 64 条；旧待批请求也持续同步。非请求者看不到其他访客的私聊，只看到排队数量与自己的位置。

### 论文依据与适用边界

- [ReAct（ICLR 2023）](https://arxiv.org/abs/2210.03629)：保留推理—行动—观察循环；行动请求仍由 Numen 原有循环执行。
- [Inner Monologue（CoRL / PMLR 2023）](https://proceedings.mlr.press/v205/huang23c.html)：具身长任务要持续吸收环境与成功检测反馈，不能把“程序执行中”当作永远无需模型监督。因此模型需求出现时聊天让位。
- [CoALA（TMLR 2024）](https://arxiv.org/abs/2309.02427)：明确区分记忆、决策和外部行动；共享聊天只读，行动需要显式接入原有执行与许可机制。

这些论文支持设计原则，不证明本模组的调度实现、聊天分类准确率或延迟。具体状态同步、取消竞态、权限隔离、持久化与发布包靠本仓库单测、GameTest、协议往返和产物检查验证。脚本模型通过不等于真实模型永不误判；真实模型即使误分类为普通聊天也没有世界工具。

### 方案选择

| 方案 | 任务监督 | 长程序期间聊天 | 采用情况 |
| --- | --- | --- | --- |
| 原共享入口等整个 run 结束 | 保留 | 会被长程序一直挡住 | 对照基线 |
| 无条件并发两个有工具的模型 | 可能争抢任务与身体 | 可聊天但会产生双执行者风险 | 不采用 |
| 现有端口中的可取消、无工具咨询 | 任务需要模型时让位 | 实际端口空闲时可回复 | 本次实现 |

改进证据以 `docs/shared-verification.html` 为准。该选择优先满足不抢任务、不绕审批和可见队列，不声称在所有模型或场景下最快。

共享访客的语义判断全部由无工具 LLM 咨询完成。房主的消息也不再按疑问句或“先过来”等开头猜测优先级；普通消息保留原文供模型理解。停止按钮、斜杠控制及文档列出的完整控制口令是确定性的命令别名，不是闲聊/行动的关键词分类器。

### 摘要请求的思考控制

整理请求显式选择 `ThinkingLevel.OFF`，由已有 `ThinkingPlan` 核对是否支持；普通任务和共享短聊不覆盖玩家档位。未知型号不擅自发送思考控制字段。自定义网关可在模型档案的 `compat` 中声明 `reasoning_options: [{"type":"toggle"}]`，并按部署方式选 `thinking_format`：`qwen` 使用厂家顶层 `enable_thinking`；`qwen-template` 使用 `chat_template_kwargs.enable_thinking`。必须用实际端点验证，不能只凭 HTTP 200 认定开关生效。参考 [Qwen 自托管文档](https://qwen.readthedocs.io/en/latest/deployment/vllm.html) 与 [阿里云接口文档](https://www.alibabacloud.com/help/en/model-studio/qwen-api-via-openai-chat-completions)。

真实测试中，单设 4096 输出预算、或对 BUPT 网关发送厂家顶层开关，均出现全部预算用来思考、正文为空的情况；这样的检查点必须拒收。失败记录和最终采用策略见 HTML 报告。无法关闭思考的模型仍可能耗尽整理预算，应查看明确失败状态，不能将截断摘要当作完整记忆。
