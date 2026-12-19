package com.dwinovo.numen.api.agent.request;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.describe.Descriptions;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.entity.StackLabel;
import com.dwinovo.numen.api.entity.Stacks;
import com.dwinovo.numen.api.agent.inbox.EventClock;
import com.dwinovo.numen.api.task.Activity;
import com.dwinovo.numen.api.task.BodyHold;
import com.dwinovo.numen.script.ScriptEngine;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * 每一轮临时挂在请求里的 {@code <runtime_state>}:她此刻在做的活、背包、身体此刻的状态({@code <state>}:血量、
 * 效果、骑乘、穿戴……,各插件标了"每一轮"的回答)、她四周此刻的样子({@code <nearby>})。全部现算,一个字都不入会话历史——这些都会变,进了历史就是理直气壮的旧数。
 *
 * <p>她在做的那件活是<b>服务端推来的镜像</b>({@link #onCurrentTask}),头顶气泡的副文本、停止键亮不亮、
 * 目标续跑要不要让位也都读它,所以镜像只在这里存一份。背包读的是最新一份
 * {@link BodySnapshot},由持有它的一方给({@code body});身体状态是这一轮现问她的回答者({@link #stateXml})。
 */
public final class RuntimeState {

    private final UUID entityUuid;
    /** 她此刻的身体;没加载是 {@code null}。背包清单里每一种写成什么样要问回答者({@link StackLabel}),问的是她。 */
    private final Supplier<NumenPlayer> her;
    /** 最近收到的那份身体状态;一份都没收到是 {@code null}。 */
    private final Supplier<BodySnapshot> body;
    /** 眼前的主人游戏客户端选的语言,英文叫法;他不在游戏里是 {@code null}。{@code <owner>} 照它写。 */
    private final Supplier<String> ownerLanguage;
    /** 游戏里此刻的时刻(主世界的 {@code dayTime}),{@code <now>} 照它写。 */
    private final LongSupplier dayTime;
    /** 她此刻在跑的程序,按开跑先后;没有是空表。 */
    private final Supplier<List<RunningProgram>> programs;

    /** 她此刻在做的那件后台活;{@code null} = 身体空闲。 */
    private CurrentTask currentTask;

    /**
     * 她此刻在做什么——<b>任务槽交来的镜像</b>,不是本地推断的账本
     * (见 {@link TaskReport})。{@code standing} = 这件活没有终点
     * (不会有 task_finished),只能被换掉——模型必须分得清,否则会干等一个永不到来的事件。
     */
    private record CurrentTask(String id, String tool, String describe, Activity activity, long sinceMs,
                               boolean standing) {}

    /**
     * 她在服务端跑着的一段程序(服务端的账,{@code ServerPrograms}):编号、她写的那一句、什么时候开跑的、已经调了几次 API,
     * 以及它刚派出、收尾归它的那件活的编号(没有是 null)。
     */
    public record RunningProgram(String programId, String description, long sinceMs, int calls, String claimedTask) {}

    /**
     * @param her           她此刻的身体;没加载时给 {@code null}
     * @param body          最近收到的那份身体状态;一份都没收到时给 {@code null}
     * @param ownerLanguage 眼前的主人游戏客户端选的语言,英文叫法;他不在游戏里时给 {@code null}
     */
    public RuntimeState(UUID entityUuid, Supplier<NumenPlayer> her, Supplier<BodySnapshot> body,
                        Supplier<String> ownerLanguage, LongSupplier dayTime, Supplier<List<RunningProgram>> programs) {
        this.entityUuid = entityUuid;
        this.her = her;
        this.body = body;
        this.ownerLanguage = ownerLanguage;
        this.dayTime = dayTime;
        this.programs = programs;
    }

    /**
     * 任务槽说她在做什么——直接照抄,不判断、不合并、不推断。
     *
     * <p>这是 {@code currentTask} 的写入点(按停止与断线时清掉本地镜像除外,见 {@link #on})。
     * 不靠"我派出去过什么"自己记账:那样管理员用 {@code /numen drive} 派下的活它一概不知道,
     * 头顶没气泡、模型也看不见。
     */
    public void onCurrentTask(TaskReport p) {
        if (p.isIdle()) {
            currentTask = null;
            return;
        }
        // 用服务端给的已耗时回推起点:中途才坐上座位的大脑,也不会把这件活当成从这一刻才开始
        currentTask = new CurrentTask(p.taskId(), p.tool(), p.describe(), p.activity(),
                System.currentTimeMillis() - p.elapsedMs(), p.standing());
    }

    /**
     * 内核的事件里这边要接的:主人按停止、断线时清掉本地镜像。停止时服务端随后会推 idle,这里先清,停止键当场灭;
     * 断线时下一个存档跟这件活无关,而那时不会有服务端推送来纠正它。
     */
    public void on(com.dwinovo.numen.api.agent.loop.LoopEvent event) {
        if (event instanceof com.dwinovo.numen.api.agent.loop.LoopEvent.Halted halted
                && (halted.reason() == com.dwinovo.numen.api.agent.loop.HaltReason.OWNER_STOP
                || halted.reason() == com.dwinovo.numen.api.agent.loop.HaltReason.DISCONNECT)) {
            currentTask = null;
        }
    }

    /** 身体手上有没有后台活。 */
    public boolean bodyTaskRunning() {
        return currentTask != null;
    }

    /** 身体手上有一件会结束的活(常驻的跟随这种不算:它永远不报完成)。 */
    public boolean bodyOnFiniteTask() {
        return currentTask != null && !currentTask.standing();
    }

    /**
     * 她手上那件活给主人看的一句(服务端按任务的状态给的语言键 + 现场的词,界面按当前语言翻);没有活返回 {@code null}。
     * 给模型看的是 {@code <current_task>} 里的描述,两句各自生成。
     */
    public Activity activity() {
        return currentTask == null ? null : currentTask.activity();
    }

    /**
     * 这一轮临时挂载的运行期状态。全部现算,一个字都不入会话历史——包进同一个
     * {@code <runtime_state>} 里,模型只需认一个信封。
     */
    public String xml() {
        // 身体状态(stateXml)和背包一样是"此刻的她",会变,所以不能进字节级稳定的系统提示。
        // 身体快照每次请求只取一份:各栏读的是同一刻的她,四周(nearby)也是这一刻现看的
        BodySnapshot snapshot = body.get();
        String content = nowXml() + selfXml() + ownerXml() + currentTaskXml() + runningProgramXml() + inventoryXml(snapshot) + stateXml()
                + heldXml(snapshot) + nearbyXml(snapshot);
        String xml = content.isEmpty() ? "" : "<runtime_state>" + content + "</runtime_state>";
        // 原样打出来。"她看到的世界"平时完全不可见,于是"她怎么会这么说"只能靠猜——
        // 而她说的数跟事件对不上时,分不清是她编的还是我们喂错了。开一次 debug 就有答案。
        //
        // (靠它抓到过一次:任务完成事件和 <current_task> 镜像在同一条请求里打架,
        //  镜像还停在旧进度,于是她照着旧数说"还差一点"。)
        Constants.LOG.debug("[numen-ctx#{}] runtime_state → {}", entityUuid, xml);
        return xml;
    }

    /**
     * 此刻是游戏里的几点。事件与主人的话各自带着发生那一刻的日期钟点,这一行是"现在",读它才知道它们是多久以前的事。
     * 和别的栏一样每次现算、不入历史。
     */
    private String nowXml() {
        return "<now" + EventClock.stamp(dayTime.getAsLong()) + "/>";
    }

    /**
     * 她自己是谁:身份与名字。别人喊她(聊天里的 @名字、公屏上的话)、事件里提到她,用的都是这个名字,聊天里的 {@code you} 指的也是她;
     * 不告诉她,她认不出说的是自己。名字主人可以改,所以每次现写,不进系统提示。身体没加载时没有这一行。
     */
    private String selfXml() {
        NumenPlayer body = her.get();
        return body == null ? "" : "<you>" + text(com.dwinovo.numen.api.sdk.EntityLabel.shown(body)) + "</you>";
    }

    /**
     * 眼前的主人游戏里选的是什么语言。她说哪种语言由系统提示的说话那一节定(主人明说的、主人正在用的,都看不出来才用这一个);
     * 主人不在游戏里时没有这一行。
     */
    private String ownerXml() {
        String language = ownerLanguage.get();
        return language == null ? "" : "<owner language=\"" + xml(language) + "\"/>";
    }

    /** Live async-task state, recomputed for every worker request and never persisted. */
    private String currentTaskXml() {
        CurrentTask task = currentTask;
        if (task == null) return "";
        long elapsed = Math.max(0, System.currentTimeMillis() - task.sinceMs()) / 1000;
        // 有没有"干完"这回事,决定她该等还是该换:有终点的活等它的 task_finished;
        // 常驻的活(跟随 / 一直钓鱼)永远不会有那条事件,只能被换掉。分不清这一点,
        // 她要么干等一个永不到来的事件,要么把还没干完的活当成已经结束。
        // 怎么换是 Lua 工具说明里那条身体规则,这里只说这一件活的事实。
        String tail = task.standing()
                ? "This is a STANDING job — it has no finish line and will NEVER send a "
                  + "task_finished event. It keeps running until something replaces it."
                : programs.get().stream().anyMatch(running -> task.id().equals(running.claimedTask()))
                ? "This background call is ACTIVE; the program that started it is waiting for it, and how it ends "
                  + "goes into that program's receipt."
                : "This background call is ACTIVE and will send a task_finished event when it ends.";
        return "<current_task id=\"" + xml(task.id()) + "\" tool=\""
                + xml(task.tool()) + "\" state=\"running\" standing=\"" + task.standing()
                + "\" elapsed_s=\"" + elapsed
                + "\">" + xml(truncate(task.describe(), 600)) + ". "
                + tail + "</current_task>";
    }

    /** 她在跑的每一段程序一行,按开跑先后:编号、写的那一句、跑了多久、已经调了几次 API。 */
    private String runningProgramXml() {
        StringBuilder out = new StringBuilder();
        for (RunningProgram running : programs.get()) {
            long elapsed = Math.max(0, System.currentTimeMillis() - running.sinceMs()) / 1000;
            out.append("<running_program id=\"").append(xml(running.programId())).append("\" started_s=\"")
                    .append(elapsed).append("\" calls=\"").append(running.calls()).append("\">")
                    .append(xml(truncate(running.description(), 200))).append("</running_program>");
        }
        return out.toString();
    }

    /** 上一次渲染背包块用的那份快照本身。收到新包时缓存会换一个新对象,比身份就够,
     *  不用拿时间戳去凑版本号(同一毫秒两次推送会撞号,而且读起来像在判断时效)。 */
    private BodySnapshot inventoryRenderedFrom;
    private String inventoryRendered = "";
    /** "请求里没背包"只说一次,别把每一轮都刷满。 */
    private boolean inventoryMissingLogged;

    /**
     * 她此刻带着什么。服务端在背包真变化时推一份过来({@code CompanionStateWatch}),
     * 这里只负责渲染——所以"换没换"只有一个信号:快照的时间戳。
     *
     * <p>放进请求而不是让她调 {@code status_self},省的是<b>一整轮</b>(请求 + 工具结果 +
     * 再请求)。合并同类计数,不报在哪一格。
     */
    private String inventoryXml(BodySnapshot snapshot) {
        if (snapshot == null || !snapshot.loaded()) {
            // 链路断在客户端这一节:服务端没推过,或者推的是别的同伴。请求里就没有背包这回事,
            // 她只能靠对话历史猜——这条日志的存在就是为了不用再靠猜去查它。只在进入这个
            // 状态时说一次,别把每一轮都刷满。
            if (!inventoryMissingLogged) {
                inventoryMissingLogged = true;
                Constants.LOG.info("[numen-inv] {} has no inventory block in the request ({})", entityUuid,
                        snapshot == null ? "no snapshot has been received" : "the body is not loaded");
            }
            return "";
        }
        inventoryMissingLogged = false;
        if (snapshot == inventoryRenderedFrom) return inventoryRendered;
        inventoryRendered = renderInventory(snapshot, her.get());
        inventoryRenderedFrom = snapshot;
        // 这行只在快照真换了新的时才打,所以"年龄"读的是"这段时间背包没变过",不是延迟。
        // 背包明明变了却不见这一行,才是链路断了。
        Constants.LOG.info("[numen-inv] inventory block in the request: {} chars, snapshot received {}ms ago",
                inventoryRendered.length(), System.currentTimeMillis() - snapshot.receivedAtMs());
        return inventoryRendered;
    }

    /**
     * 她身体此刻的状态:{@code <state>} + 一个 JSON 对象({@link ScriptEngine#display},值在哪里都是同一种写法)+ {@code </state>}。
     * 字段是各回答者声明的、标了"每一轮"的那几个({@link Descriptions#everyTurn},她自己既是问的人也是被问的):血量、饥饿、效果、
     * 水与氧气、骑乘、手上与身上的,还有插件加的。没有可说的字段不出现,一个都没有就一个字都不发。程序里调
     * {@code minecraft.self()} 问的是同一圈(全部回答者),所以这里的每个字段在那里叫同一个名字。
     *
     * <p>只能现问现挂,不能进历史——效果的秒数、骑没骑着东西,沉进历史之后十轮再读到的就是理直气壮的旧数。
     */
    private String stateXml() {
        NumenPlayer self = her.get();
        if (self == null) {
            return "";
        }
        Map<String, Object> state = Descriptions.everyTurn(Questions.ENTITY, self, self);
        return state.isEmpty() ? "" : "<state>" + ScriptEngine.IN_USE.display(state) + "</state>";
    }

    /**
     * 有本能此刻正独占她的身体:一句话说它在做什么,以及她手上的活要等它放手。与骑乘同一纪律:只能现挂,不能进历史。
     * 句子来自同一份快照({@link BodyHold#sentence()}),主人那一侧读的是同一份的 {@link BodyHold#activity()}。
     */
    private String heldXml(BodySnapshot snapshot) {
        if (snapshot == null || !snapshot.loaded() || snapshot.hold() == null) {
            return "";
        }
        return "<body_held>" + xml(snapshot.hold().sentence())
                + " Anything you start waits until your body is yours again.</body_held>";
    }

    /**
     * 她四周此刻的样子({@link Nearby})。与身体状态同一纪律:<b>只能现挂,不能进历史</b>——谁在她身边每刻都在变,沉进历史就是
     * 理直气壮的旧数;发生过的事走 {@code <events>}。半径里什么都没有就一个字都不发。
     */
    private String nearbyXml(BodySnapshot snapshot) {
        if (snapshot == null || !snapshot.loaded()) {
            return "";
        }
        return snapshot.nearby().xml();
    }

    static String renderInventory(BodySnapshot snapshot, NumenPlayer her) {
        // 物品与组件都相同的叠合成一种(Stacks.kinds,和选叠同一个"种"),每一种写成 StackLabel 的那句短话:装着钻石的潜影盒与空盒、
        // 不同的药水各占一行。两种写出来一样(没有回答者说得出区别)就是同一行,件数加在一起;背包清单里它们仍是两项
        java.util.TreeMap<String, Integer> totals = new java.util.TreeMap<>();
        for (Stacks.Kind kind : Stacks.kinds(snapshot.items())) {
            totals.merge(StackLabel.of(her, kind.sample()), kind.count(), Integer::sum);
        }
        StringBuilder items = new StringBuilder();
        totals.forEach((label, count) -> {
            if (items.length() > 0) items.append(", ");
            items.append(text(label)).append(" x").append(count);
        });
        // 总数看不出占了几格,空格数照实写上:一格都不空时,不叠在已有那堆上的东西就捡不起来。
        long empty = snapshot.items().stream().filter(net.minecraft.world.item.ItemStack::isEmpty).count();
        // 手上那份不带数量,是刻意的:它本来就是 carrying 里的一堆,写上数量她会当成另一堆
        // 加起来(实测她把主手 64 个熔炉和清单里同一批数成了 128)。总数只有一处,手只指
        // 向它,结构上就没什么可重复计的。
        return "<inventory>Everything your body carries right now, totalled across all 36 backpack "
                + "slots — trust it and do not spend a call to rediscover it. "
                + "Stacks of one item that differ (a shulker box with contents, another potion) are listed apart, "
                + "each with what is known about it after its id, as a JSON object (minecraft:shulker_box{\"contents\":{...}}); "
                + "the entry of that stack in the inventory listing has the same fields. "
                + "Naming only the item picks the one in your main hand, else the first slot; passing its entry of "
                + "the inventory listing picks that one. "
                + "A newer result wins over this."
                + "\ncarrying=" + (items.length() == 0 ? "nothing" : items)
                + "\nempty slots=" + empty + " of " + snapshot.items().size()
                + "\nholding (already counted above)=main " + describe(her, snapshot.mainHand())
                + ", off " + describe(her, snapshot.offhand())
                + "</inventory>";
    }

    /** 手上拿的<b>是什么</b>,不含数量——数量归 {@code carrying} 一处管。 */
    private static String describe(NumenPlayer her, net.minecraft.world.item.ItemStack stack) {
        return stack.isEmpty() ? "(empty)" : text(StackLabel.of(her, stack));
    }

    /** 效果的注册名(不带命名空间)。 */
    private static String effectName(net.minecraft.world.effect.MobEffectInstance effect) {
        net.minecraft.resources.ResourceLocation key =
                net.minecraft.core.registries.BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect());
        return key == null ? "unknown" : key.getPath();
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private static String xml(String value) {
        return text(value).replace("\"", "&quot;").replace("'", "&apos;");
    }

    /** 写在两个标签之间的字:只转 {@code & < >}。引号在这里不必转,物品短话里字符串的引号原样留着。 */
    private static String text(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
