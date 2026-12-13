package com.dwinovo.numen.plugins.minecraft;

import com.dwinovo.numen.api.agent.tool.ToolRegistry;
import com.dwinovo.numen.api.task.TaskFactory;
import com.dwinovo.numen.plugins.minecraft.debug.PathDebugPayload;
import com.dwinovo.numen.plugins.minecraft.task.build.BuildCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.build.BuildTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.inventory.DropCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.inventory.DropItemsTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.inventory.EatCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.inventory.EatItemTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.inventory.EquipCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.inventory.EquipTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.combat.AttackTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.interact.InteractAtCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.interact.InteractAtTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.interact.InteractEntityCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.interact.InteractEntityTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.locate.LocateBiomeCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.locate.LocateBiomeTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.locate.LocateStructureCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.locate.LocateStructureTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.dig.DigTaskRecord;
import com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.move.MoveToCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.move.MoveToTaskRecord;

/**
 * Loader-agnostic init for the Numen tool pack — the worked example
 * of how a mod adds tools to Numen API. Each loader entry
 * point calls {@link #init()} once (on both sides: a dedicated server runs the
 * task bodies), then registers its own server-tick hooks for the tools that need
 * per-tick server work (scans, the pathfinder caches).
 *
 * <p>Things plug into Numen API here:
 * <ul>
 *   <li>command groups — registered through the plugin door, the same one third-party
 *       packs use; every action becomes a function of the script API, so the only model tool
 *       is Numen API's script tool;</li>
 *   <li>task runners — each {@code TaskRecord} type an action emits is paired with the
 *       {@code CompanionTask} that runs it, via {@link TaskFactory#register};</li>
 *   <li>the survival chains ({@link com.dwinovo.numen.api.task.BrainChains}) and their
 *       entries in the reflex roster;</li>
 *   <li>vanilla armour as the first gear source.</li>
 * </ul>
 */
public final class NumenContent {

    private static boolean initialised = false;
    /** Numen 的内容这次启动装上了没有:停用名单关了它就是 false。各加载器入口挂钩子、登记包都问这一个答案。 */
    private static boolean installed = false;

    /** Numen 在插件那扇门里的手柄(名字空间 {@code numen}),登记时拿到,运行中发事件用。 */
    private static volatile com.dwinovo.numen.api.NumenApi api;

    /** Numen 的 {@link com.dwinovo.numen.api.NumenApi}。{@link #init()} 之后才有。 */
    public static com.dwinovo.numen.api.NumenApi api() {
        com.dwinovo.numen.api.NumenApi handle = api;
        if (handle == null) {
            throw new IllegalStateException("NumenContent.init() has not run");
        }
        return handle;
    }

    /**
     * Numen 的内容在门外也登记了东西(工具与任务执行器、本能链、网络包、每刻钩子),卸下它要重启:登记时声明,花名册据此不在运行中撤它。
     */
    private static final com.dwinovo.numen.api.plugin.PluginRoster.Unloading NEEDS_RESTART =
            com.dwinovo.numen.api.plugin.PluginRoster.Unloading.NEEDS_RESTART;

    private NumenContent() {}

    /**
     * 装 Numen 的内容。返回装上了没有——服主在停用名单里关了 Numen 就不装,加载器入口随之不挂 Numen 的每刻钩子、不登记它的包。
     */
    public static boolean init() {
        if (initialised) return installed;
        initialised = true;
        // Minecraft 是插件之一:服主在停用名单里关了它,这次启动它的内容一样不装,引擎照常起来;它的目标就是原版本身
        if (!com.dwinovo.numen.api.NumenPlugins.admit(com.dwinovo.numen.api.plugin.PluginRoster.Source.BUNDLED,
                Constants.PLUGIN, "minecraft")) {
            Constants.LOG.info("[numen-content] switched off in the plugin list; not installed");
            return false;
        }
        registerTools();
        registerTaskRunners();
        // 原版四件甲是第一处穿戴来源,和模组的饰品栏走同一扇门;内嵌联动在这之后才开闸,所以原版排在最前
        com.dwinovo.numen.api.NumenPlugins.register(Constants.PLUGIN, NEEDS_RESTART, numen ->
                numen.registerGear(new com.dwinovo.numen.plugins.minecraft.gear.VanillaArmor()));
        registerReflexes();
        enlistReflexRoster();
        // 寻路调试开关挂在 /numen 下
        com.dwinovo.numen.api.NumenPlugins.register(Constants.PLUGIN, NEEDS_RESTART, numen ->
                numen.command(com.dwinovo.numen.plugins.minecraft.debug.PathCommands.verb()));
        Constants.LOG.info("[numen-content] registered {} tool(s), {} task type(s); survival chains enabled",
                ToolRegistry.size(), TaskFactory.size());
        installed = true;
        return true;
    }

    /**
     * 登记 Numen 的网络包(寻路调试的下行包),各加载器入口在 {@link #init()} 之后调一次。不并进 init:单测只要登记处,
     * 没有平台的网络服务。处理体由客户端入口挂上({@code PathDebugPayload.onClient})。
     */
    public static void registerNetwork() {
        com.dwinovo.numen.api.platform.Services.network().registerServerToClient(PathDebugPayload.TYPE,
                PathDebugPayload.STREAM_CODEC, PathDebugPayload::handle);
    }

    /**
     * 把 Numen 的五条生存本能链插进 Numen API 的竞价调度(链登记口)。
     *
     * <p>TODO 这是特化:这里和 {@code NumenReflexes.registerAll} 直接调 {@code BrainChains}、{@code ReflexRegistry},
     * 没有走插件那扇门({@code NumenApi});门上开出登记本能链的口子后,改成从门登记。
     */
    private static void registerReflexes() {
        // 注册号小的先问 —— 与原版 addGoal(int priority, goal) 同一惯例:摔落缓冲 > 换气 > 逃跑 > 自卫 > 脱困。
        // 逃跑压过自卫:扛不住时先跑,跑不掉它让出身体,自卫接着打。
        // 本能之间的先后是固定的,不随世界状态变,所以是一个序号,不是一个要现算的出价。
        //
        // 正在坠落是最迫近的死法,所以摔落缓冲压过一切;卡住只是烦人,绝不该压过
        // 打架 —— 这条排序是有单测守着的(ReflexOrderTest)。
        com.dwinovo.numen.api.task.BrainChains.register(10,
                com.dwinovo.numen.plugins.minecraft.task.chain.MLGChain::new);
        com.dwinovo.numen.api.task.BrainChains.register(20,
                com.dwinovo.numen.plugins.minecraft.task.chain.BreathChain::new);
        com.dwinovo.numen.api.task.BrainChains.register(25,
                com.dwinovo.numen.plugins.minecraft.task.chain.FleeChain::new);
        com.dwinovo.numen.api.task.BrainChains.register(30,
                com.dwinovo.numen.plugins.minecraft.task.chain.MobDefenseChain::new);
        com.dwinovo.numen.api.task.BrainChains.register(50,
                com.dwinovo.numen.plugins.minecraft.task.chain.UnstuckChain::new);
    }

    /**
     * The reflex roster (constitution §6): enlist Numen's instincts — the five survival
     * chains — so their one-line self-descriptions reach the prompt. Runs on BOTH sides
     * like the rest of init.
     */
    private static void enlistReflexRoster() {
        com.dwinovo.numen.plugins.minecraft.task.reflex.NumenReflexes.registerAll();
    }

    /**
     * Numen 自己的 API 组,和插件走同一扇门({@code NumenPlugins.register})。
     */
    private static void registerTools() {
        com.dwinovo.numen.api.NumenPlugins.register(Constants.PLUGIN, NEEDS_RESTART, numen -> {
            api = numen;
            numen.guide(NumenGuide.TEXT);
            com.dwinovo.numen.plugins.minecraft.tools.perception.StatusApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.perception.ScanApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.locate.LocateApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.work.MoveApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.work.WorkApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.work.BuildApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.shape.ShapeApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.work.FightApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.interact.UseApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.ContainerApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.FurnaceApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.EnchantApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.AnvilApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.StonecutterApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.LoomApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.TradeApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.BeaconApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.LecternApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.CrafterApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.BrewingApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.SmithingApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.GrindstoneApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.station.CartographyApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.inventory.InvApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.inventory.GearApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.inventory.CreativeApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.time.TimeApi.install(numen);
            com.dwinovo.numen.plugins.minecraft.tools.command.CommandApi.install(numen);
            // 原版的弓与弩是远程武器的两个提供者,和模组的枪走同一张表(弓先登记,同档里排在弩前)
            // 敌对生物逼近她时身体怎么办是主人替每只同伴选的;选了什么也作为身体状态告诉她
            numen.companionOption(com.dwinovo.numen.plugins.minecraft.task.chain.HostileResponse.declaration());
            numen.contributeBodyState(her -> "<on_hostile_mobs>"
                    + com.dwinovo.numen.plugins.minecraft.task.chain.HostileResponse.of(her).told() + "</on_hostile_mobs>");
            numen.rangedWeapon(com.dwinovo.numen.plugins.minecraft.task.combat.VanillaRanged.BOW);
            numen.rangedWeapon(com.dwinovo.numen.plugins.minecraft.task.combat.VanillaRanged.CROSSBOW);
            // "这是什么"原版的那几样回答者(方块:告示牌的字、里面存着什么、炉子的进度;实体:村民的职业、驯没驯服、穿的拿的),
            // 和模组的回答者走同一扇门、同样的问题
            com.dwinovo.numen.plugins.minecraft.describe.VanillaDescribers.install(numen);
            // "这只实体叫什么"原版的那两个回答(玩家的名字、命名牌起的名字):引擎写给模型的每一处实体、感知函数里的 name 都从这里来
            com.dwinovo.numen.plugins.minecraft.describe.VanillaNames.install(numen);
            // "这只实体是谁的"原版的那一个回答(驯服记录),和"这一下右键会对世界做什么"原版的那几种物品(方块物品、桶、打火石、
            // 火焰弹):权限层自己不认东西,实体的主人、鼠标按之前问的动作都从这里来
            com.dwinovo.numen.plugins.minecraft.rule.VanillaOwners.install(numen);
            com.dwinovo.numen.plugins.minecraft.act.VanillaClicks.install(numen);
            // "身体碰到这种方块会怎样"原版的那一张名单(伤身、会触发、一踩就坏、落上去才坏):寻路问的就是这一圈,名单放在寻路模块里
            numen.answer(com.dwinovo.numen.api.Questions.BLOCK_TOUCH, "vanilla",
                    new com.dwinovo.numen.plugins.minecraft.pathing.api.VanillaTouch());
        });
    }


    private static void registerTaskRunners() {
        TaskFactory.register(MoveToTaskRecord.class, (p, r) -> new MoveToCompanionTask(p, r));
        TaskFactory.register(com.dwinovo.numen.plugins.minecraft.task.move.FollowTaskRecord.class,
                (p, r) -> new com.dwinovo.numen.plugins.minecraft.task.move.FollowCompanionTask(p, r));
        TaskFactory.register(DigTaskRecord.class, (p, r) -> new DigCompanionTask(p, r));
        TaskFactory.register(EquipTaskRecord.class, (p, r) -> new EquipCompanionTask(p, r));
        TaskFactory.register(com.dwinovo.numen.plugins.minecraft.task.inventory.UnequipTaskRecord.class,
                (p, r) -> new com.dwinovo.numen.plugins.minecraft.task.inventory.UnequipCompanionTask(p, r));
        TaskFactory.register(DropItemsTaskRecord.class, (p, r) -> new DropCompanionTask(p, r));
        TaskFactory.register(com.dwinovo.numen.plugins.minecraft.task.wait.WaitTaskRecord.class,
                (p, r) -> new com.dwinovo.numen.plugins.minecraft.task.wait.WaitCompanionTask(p, r));
        TaskFactory.register(com.dwinovo.numen.plugins.minecraft.task.wait.WatchTaskRecord.class,
                (p, r) -> new com.dwinovo.numen.plugins.minecraft.task.wait.WatchCompanionTask(p, r));
        TaskFactory.register(EatItemTaskRecord.class, (p, r) -> new EatCompanionTask(p, r));
        TaskFactory.register(AttackTaskRecord.class, (p, r) -> new AttackCompanionTask(p, r));
        TaskFactory.register(BuildTaskRecord.class, (p, r) -> new BuildCompanionTask(p, r));
        TaskFactory.register(InteractAtTaskRecord.class, (p, r) -> new InteractAtCompanionTask(p, r));
        com.dwinovo.numen.plugins.minecraft.task.station.StationCompanionTask.register();
        TaskFactory.register(InteractEntityTaskRecord.class, (p, r) -> new InteractEntityCompanionTask(p, r));
        TaskFactory.register(LocateStructureTaskRecord.class, (p, r) -> new LocateStructureCompanionTask(p, r));
        TaskFactory.register(LocateBiomeTaskRecord.class, (p, r) -> new LocateBiomeCompanionTask(p, r));
    }
}
