package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.permission.Verb;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenCommands;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.gametest.GameTestWorld;
import com.dwinovo.numen.api.permission.Action;
import com.dwinovo.numen.api.permission.ConsentAnswer;
import com.dwinovo.numen.api.permission.ConsentDesk;
import com.dwinovo.numen.api.permission.ConsentItem;
import com.dwinovo.numen.api.permission.ConsentRequest;
import com.dwinovo.numen.api.permission.PermissionStore;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.OnHer;
import com.dwinovo.numen.api.sdk.Pending;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.api.task.Task;
import com.dwinovo.numen.api.task.TaskFactory;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskResult;
import com.dwinovo.numen.api.task.TaskState;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.ServerPlayerSuggestionContext;
import net.minecraft.commands.arguments.SerializableArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import com.dwinovo.numen.api.gametest.GameTestCommands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 她怎么执行原版与模组的指令({@code minecraft.run_command}),以及一次 API 调用从哪些入口进来、结果怎么回去。
 *
 * <ul>
 *   <li>{@code minecraft.run_command} 先按她的来源解析(写不通当场失败、附用法),再过权限层({@code command(根名)}),再以她的身份执行,
 *       交回指令说的每一句。能用哪些是服务器按她的权限等级定的(测试里直接把她记进 OP 表,等级 2);主人的允许与拒绝规则直接生效,
 *       主人的名单里没有的问主人,点了头的那一句随值写进程序的回执;名单里放行只读与只说话的指令。</li>
 *   <li>{@code /numen} 只给玩家——她经 {@code minecraft.run_command} 敲不到。</li>
 *   <li>包装模组管理指令的函数经 {@link ServerCall#onHer} 借服务器的权威、只作用于她(夹具组 {@code gt_twin})。</li>
 *   <li>{@code /numen drive <同伴> <程序>} 和她自己写的程序同一个入口,那张回执回到 drive 的发令人。</li>
 *   <li>{@code minecraft.run_command("help <指令>")} 在原版用法之后接上从 Brigadier 挖出的参数类型、例子与候选;写错了接上最接近的候选。</li>
 * </ul>
 */
public class CommandGameTests {

    /** 夹具组与同名原生指令共用的名字。 */
    private static final String TWIN = "gt_twin";

    static {
        if (GameTestKit.numenTestsEnabled()) {
            NumenPlugins.register("gt", numen -> {
                numen.library("gt_sync", "Test fixture: a short action the caller waits on.", SyncWork.class);
                numen.library(TWIN, "Test fixture: a wrapper of a native admin command.", Twin.class);
            });
            TaskFactory.register(HoldRecord.class, (body, record) -> new Hold(record));
            GameTestCommands.register(CommandGameTests::registerNativeTwin);
        }
    }

    /** 夹具组 {@code gt.gt_sync}:一件调用等着它做完的短活。 */
    public static final class SyncWork {

        private SyncWork() {}

        /** 站多久。 */
        public record Ticks(@Doc("How long to hold still, in ticks (1-100).") int ticks) {}

        @Fn("Hold still for a few ticks while the caller waits.")
        @Example("gt.gt_sync.hold(5)")
        public static Pending<Void> hold(ServerCall call, Ticks args) {
            return call.sync(new HoldRecord(call, Math.clamp(args.ticks(), 1, 100)));
        }
    }

    /** 夹具组 {@code gt.gt_twin}:以服务器的权威、只对她执行一条要 OP 的原生管理指令。 */
    public static final class Twin {

        private Twin() {}

        @Fn("Mark yourself through the native admin command, with the server's authority on you only.")
        @Example("gt.gt_twin.mark()")
        public static String mark(ServerCall call) {
            OnHer her = call.onHer();
            List<String> words = her.next(TWIN + " mark");
            List<String> said = her.run(TWIN + " mark", words.get(0));
            return String.join(",", words) + " | " + String.join(" ", said);
        }
    }

    /** 夹具的短活:站着数够刻数就干完。名字与调用 id 取自派它的那次调用。 */
    private static final class HoldRecord extends TaskRecord<Void> {
        final int ticks;

        HoldRecord(ServerCall call, int ticks) {
            super(call, call.her().level().getGameTime() + ticks + 100);
            this.ticks = ticks;
        }
    }

    private static final class Hold implements Task {
        private final HoldRecord record;
        private int held;

        Hold(HoldRecord record) {
            this.record = record;
        }

        @Override
        public TaskState tick(NumenPlayer companion) {
            return ++held >= record.ticks ? TaskState.SUCCESS : TaskState.RUNNING;
        }

        @Override
        public void stop(NumenPlayer companion, StopReason why) {
        }

        @Override
        public TaskResult result(TaskState terminal) {
            return terminal == TaskState.SUCCESS ? TaskResult.ok("held for " + held + " ticks")
                    : TaskResult.fail("stopped after " + held + " ticks");
        }

        @Override
        public String name() {
            return "hold";
        }
    }

    /** 指令批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_command")
    public static void prepareCommandBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /**
     * 给一个玩家 OP,等级 2(能用 give、setblock 这一档)。测试服的 {@code op} 按服务器设定给 0 级,所以直接写进 OP 表——
     * 这就是服主给的等级。她跑命令的等级只取主人的,所以要让她用得了 give,给的是主人。
     */
    private static void grantOp(net.minecraft.server.level.ServerPlayer player) {
        player.level().getServer().getPlayerList().getOps().add(new ServerOpListEntry(new net.minecraft.server.players.NameAndId(player.getGameProfile()), net.minecraft.server.permissions.LevelBasedPermissionSet.GAMEMASTER, false));
    }

    /** 收回 OP 并送走两具身体:OP 表会落盘,不能留着测试的人。 */
    private static void cleanUp(GameTestHelper helper, NumenPlayer companion,
                                net.minecraft.server.level.ServerPlayer owner) {
        companion.level().getServer().getPlayerList().getOps().remove(new net.minecraft.server.players.NameAndId(companion.getGameProfile()));
        CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        if (owner != null) {
            owner.level().getServer().getPlayerList().getOps().remove(new net.minecraft.server.players.NameAndId(owner.getGameProfile()));
            leave(owner);
        }
    }

    /** 原版的指令报告(--reports 写的 commands.json)能把整棵树编出来,/numen 的 requires 也在里面:检查类型登记在原版的注册表里。 */
    @GameTest(template = "floor16", timeoutTicks = 20, batch = "numen_command")
    public static void the_command_report_encodes_the_numen_tree(GameTestHelper helper) {
        var report = helper.getLevel().getServer().getCommands().suggestionBox().dumpReport().getAsJsonObject();
        var numen = report.getAsJsonObject("children").getAsJsonObject("numen");
        Checks.assertTrue(helper, numen != null && numen.has("permissions"), "/numen has no encoded requirement in the report");
        helper.succeed();
    }

    /** 玩家名的大小写不产生第二个 UUID、身体或背包;主人在面板上删除她,删掉的就是这一个。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_command")
    public static void name_case_reuses_the_body_and_deletes_the_same_identity(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var owner = presentPlayer(helper, null, "gametest_case_owner");
        var position = net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8)));
        var body = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "QaCaseBody", helper.getLevel(), position);
        var registry = com.dwinovo.numen.api.entity.CompanionRegistry.get(server);
        body.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3));
        try {
            for (String name : java.util.List.of("qacasebody", "QACASEBODY", "qAcAsEbOdY")) {
                var same = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), name, helper.getLevel(), position);
                Checks.assertTrue(helper, same == body, "case variation created another body: " + name);
                Checks.assertTrue(helper, registry.ownedBy(owner.getUUID()).size() == 1, "the roster contains a duplicate identity");
                Checks.assertTrue(helper, same.getGameProfile().name().equals("QaCaseBody"), "the original spelling changed");
                Checks.assertTrue(helper, same.getInventory().getItem(0).is(net.minecraft.world.item.Items.DIAMOND)
                        && same.getInventory().getItem(0).getCount() == 3, "the inventory changed");
            }
            com.dwinovo.numen.api.network.payload.DismissRequestPayload.handle(
                    new com.dwinovo.numen.api.network.payload.DismissRequestPayload(body.getUUID()), owner);
            Checks.assertTrue(helper, NumenPlayer.findByUuid(server, body.getUUID()) == null && registry.find(body.getUUID()) == null,
                    "the deleted identity is still present");
            helper.succeed();
        } finally {
            if (registry.find(body.getUUID()) != null) com.dwinovo.numen.api.entity.Companions.dismiss(server, body);
            leave(owner);
        }
    }

    /**
     * 服主踢她({@code /kick} 对目标做的就是 {@code connection.disconnect}):身体被外面移除。身体不在、她的座位上留下一条事实、主人收到消息、名册记着;
     * 主人再召唤她就回来。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void a_kick_removes_her_body_and_the_owner_can_summon_her_back(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        var owner = presentPlayer(helper, null, "gametest_kick_owner");
        BlockPos at = helper.absolutePos(new BlockPos(8, 2, 8));
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "Kickable", level,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(at));
        java.util.UUID id = her.getUUID();
        var registry = com.dwinovo.numen.api.entity.CompanionRegistry.get(server);

        // /kick 只在专用服务器上注册,测试服务器里没有;它做的事就是这一句
        her.connection.disconnect(Component.literal("cheating at cards"));

        Checks.assertTrue(helper, NumenPlayer.findByUuid(server, id) == null, "her body is still in the world");
        Checks.assertTrue(helper, GameTestKit.events(her).stream().anyMatch(entry ->
                        entry.type().equals(com.dwinovo.numen.api.agent.inbox.EventTypes.REMOVED)
                                && entry.text().contains("cheating at cards")),
                "her seat was not given the removal fact: " + GameTestKit.events(her));
        Checks.assertTrue(helper, registry.find(id) != null && registry.find(id).outside().server(), "the roster does not record it");
        Checks.assertTrue(helper, GameTestKit.said(owner).stream().anyMatch(line ->
                        line.text().getString().contains("Kickable") && line.text().getString().contains("cheating at cards")),
                "her owner was not told");
        Checks.assertTrue(helper, com.dwinovo.numen.api.network.OwnedBody.of(server, owner.getUUID(), id, reason -> { }) == null,
                "a packet pulled her back without a summon");
        CompanionFactory.despawn(server, her);   // 已经被请出去的身体再移一次:什么也不做

        NumenPlayer back = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "Kickable", level,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(at));
        Checks.assertTrue(helper, back.getUUID().equals(id) && NumenPlayer.findByUuid(server, id) != null,
                "the summon did not bring the same companion back");
        Checks.assertTrue(helper, !registry.find(id).outside().isOutside(), "the roster still says she is out");
        CompanionFactory.despawn(server, back);
        registry.remove(id);
        leave(owner);
        helper.succeed();
    }

    /**
     * 主人不在场她就像真玩家一样登出:不在玩家表里、名册还有她、背包随存档留着;主人回来,她落在离开时的位置、背包原样。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void she_logs_out_with_her_absent_owner_and_returns_with_him_where_she_was(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        java.util.UUID ownerId = java.util.UUID.randomUUID();
        var owner = presentPlayerAs(helper, ownerId, "gametest_att_owner");
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(server, ownerId, "Attendee", level,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))));
        java.util.UUID id = her.getUUID();
        her.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(Items.DIAMOND, 3));
        BlockPos where = her.blockPosition();
        var registry = com.dwinovo.numen.api.entity.CompanionRegistry.get(server);
        java.util.concurrent.atomic.AtomicReference<net.minecraft.server.level.ServerPlayer> returned =
                new java.util.concurrent.atomic.AtomicReference<>();

        steps(helper)
                .thenExecute(() -> {
                    com.dwinovo.numen.api.platform.PlayerSessions.left(owner);   // 平台的登出事件先到,玩家后移除
                    leave(owner);
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, NumenPlayer.findByUuid(server, id) == null,
                        "she is still in the world with nobody to drive her"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, registry.find(id) != null && !registry.find(id).outside().isOutside(),
                            "the roster lost her or marked her left outside");
                    returned.set(presentPlayerAs(helper, ownerId, "gametest_att_owner"));
                    GameTestKit.occupy(returned.get(), id);   // 他的客户端坐上她的座位,她的主人才算回来
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, NumenPlayer.findByUuid(server, id) != null,
                        "she did not come back with her owner"))
                .thenExecute(() -> {
                    NumenPlayer back = NumenPlayer.findByUuid(server, id);
                    Checks.assertTrue(helper, back.blockPosition().equals(where), "she did not return where she left: "
                            + back.blockPosition() + " vs " + where);
                    Checks.assertTrue(helper, back.getInventory().countItem(Items.DIAMOND) == 3, "her backpack changed");
                    com.dwinovo.numen.api.entity.Companions.dismiss(server, back);
                    leave(returned.get());
                })
                .thenSucceed();
    }

    /**
     * 主人下令下线(面板上的下线,发来的就是这个包):她登出、东西留着、名册记着她留在外面、大脑停牌;主人上线触发的对账不替他带回来,
     * 他再召唤她才回来,背包原样,收件箱里留着一条回来的事实。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void an_offline_order_keeps_her_out_until_the_owner_summons_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        var owner = presentPlayer(helper, null, "gametest_ord_owner");
        var at = net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8)));
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "Ordered", level, at);
        java.util.UUID id = her.getUUID();
        her.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(Items.DIAMOND, 2));
        var registry = com.dwinovo.numen.api.entity.CompanionRegistry.get(server);

        com.dwinovo.numen.api.network.payload.OfflineRequestPayload.handle(
                new com.dwinovo.numen.api.network.payload.OfflineRequestPayload(id), owner);

        Checks.assertTrue(helper, NumenPlayer.findByUuid(server, id) == null, "the order did not log her out");
        Checks.assertTrue(helper, registry.find(id) != null && registry.find(id).outside().why()
                        == com.dwinovo.numen.api.entity.Attendance.Why.OWNER, "the roster does not record the order");
        Checks.assertTrue(helper, GameTestKit.events(her).stream().anyMatch(entry ->
                        entry.type().equals(com.dwinovo.numen.api.agent.inbox.EventTypes.OFFLINE)),
                "her seat was not told she was ordered offline: " + GameTestKit.events(her));
        com.dwinovo.numen.api.entity.Companions.scheduleReconcile(owner.getUUID());   // 主人登入时排的就是这一笔

        steps(helper)
                .thenIdle(3)
                .thenExecute(() -> {
                    Checks.assertTrue(helper, NumenPlayer.findByUuid(server, id) == null,
                            "the owner being here brought her back without a summon");
                    NumenPlayer back = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "Ordered",
                            level, at);
                    Checks.assertTrue(helper, back.getUUID().equals(id), "the summon made another companion");
                    Checks.assertTrue(helper, back.getInventory().countItem(Items.DIAMOND) == 2, "her backpack changed");
                    Checks.assertTrue(helper, !registry.find(id).outside().isOutside(), "the roster still says she is out");
                    Checks.assertTrue(helper, GameTestKit.events(back).stream().anyMatch(entry ->
                                    entry.type().equals(com.dwinovo.numen.api.agent.inbox.EventTypes.RETURNED)),
                            "she was not told she was back: " + GameTestKit.events(back));
                    com.dwinovo.numen.api.entity.Companions.dismiss(server, back);
                    leave(owner);
                })
                .thenSucceed();
    }

    /**
     * 服务端对她说的话只从她到达以后才交给大脑:到达之前发来的(同一个 uuid、还没到达的那具身体收到的)不进收件箱,到达以后的照常进。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_command")
    public static void a_companion_hears_nothing_until_she_has_arrived(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        var owner = presentPlayer(helper, null, "gametest_hearing_owner");
        NumenPlayer her = com.dwinovo.numen.api.gametest.Bodies.summon(server, owner.getUUID(), "Hearsay", level,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))));
        java.util.UUID id = her.getUUID();
        var notArrived = new NumenPlayer(server, level, new com.mojang.authlib.GameProfile(id, "Hearsay"),
                net.minecraft.server.level.ClientInformation.createDefault());

        notArrived.fakeClient().onOutbound(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                Component.literal("said-before-arriving"), false));
        her.fakeClient().onOutbound(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                Component.literal("said-after-arriving"), false));

        var heard = GameTestKit.events(her).stream()
                .filter(entry -> entry.type().equals(com.dwinovo.numen.api.agent.inbox.EventTypes.SERVER_MESSAGE))
                .map(entry -> entry.text()).toList();
        Checks.assertTrue(helper, heard.stream().noneMatch(text -> text.contains("said-before-arriving")),
                "she heard what was said before she arrived: " + heard);
        Checks.assertTrue(helper, heard.stream().anyMatch(text -> text.contains("said-after-arriving")),
                "she did not hear what was said after she arrived: " + heard);
        CompanionFactory.despawn(server, her);
        com.dwinovo.numen.api.entity.CompanionRegistry.get(server).remove(id);
        leave(owner);
        helper.succeed();
    }

    private static PermissionStore storeOf(net.minecraft.server.level.ServerPlayer owner) {
        return PermissionStore.of(owner.level().getServer(), owner.getUUID());
    }

    /** {@code minecraft.run_command} 交回的指令说的话,一句一行。 */
    private static String said(ToolRun run) {
        return run.field("output") instanceof List<?> lines
                ? lines.stream().map(String::valueOf).collect(Collectors.joining("\n")) : "";
    }

    private static String setblock(GameTestHelper helper, BlockPos rel) {
        BlockPos at = helper.absolutePos(rel);
        return "setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " minecraft:stone";
    }

    /**
     * 她跑命令的权限等级只取主人的:服主把她写进了 OP 表(4 级)、主人还不是 OP,她跑 give 当场如实失败、帮助里也没有 /give——否则普通玩家
     * 就能借她跑 OP 命令。主人成了 OP:她跑得了 give;主人下线之后按档案照样算——OP 表认的是档案,不是在不在线。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_level_follows_the_owners_profile_even_when_offline(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_mc_proxy", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_mc_proxy_owner");
        // 这条验的是命令的权限等级跟着主人走,不是要不要问:把"执行命令"定成许
        storeOf(owner).edit(companion.getUUID(), new com.dwinovo.numen.permission.Edit.SetTier(Verb.COMMAND,
                com.dwinovo.numen.permission.Tier.ALLOW));
        companion.level().getServer().getPlayerList().getOps().add(new ServerOpListEntry(new net.minecraft.server.players.NameAndId(companion.getGameProfile()), net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER, false));
        ToolRun borrowed = lua(companion, "minecraft.run_command(\"give @s minecraft:diamond\")");
        String help = said(lua(companion, "minecraft.run_command(\"help\")"));
        Checks.assertTrue(helper, borrowed.refused() && borrowed.outcome().contains("the server does not let you use /give"),
                "her own op level ran an op command for a non-op owner: " + borrowed.reply());
        Checks.assertTrue(helper, !help.contains("/give "), "her help lists /give on her own op level: " + help);
        Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIAMOND) == 0, "got a diamond on her own op");
        grantOp(owner);
        ToolRun online = lua(companion, "minecraft.run_command(\"give @s minecraft:diamond\")");
        Checks.assertTrue(helper, online.done() && online.succeeded(), "an op owner's companion could not give: " + online.outcome());
        leave(owner);
        ToolRun offline = lua(companion, "minecraft.run_command(\"give @s minecraft:diamond\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, offline.done() && offline.succeeded(),
                    "the op level was lost with the owner offline: " + offline.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIAMOND) == 2, "not both gives landed");
            cleanUp(helper, companion, null);
            companion.level().getServer().getPlayerList().getOps().remove(new net.minecraft.server.players.NameAndId(owner.getGameProfile()));
        });
    }

    /**
     * 有 OP、give 在主人"不用问"的名单里:不问、当场执行,背包里多了钻石,交回的是服务器的原话;执行一行指令不是身体上的活,不进任务槽。
     * 参数写错的当场失败,附上这条的用法。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_give_with_op_and_a_listed_name_runs_and_echoes(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_mc_op", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_mc_admin");
        grantOp(owner);
        // 这条验的是命令的权限等级跟着主人走,不是要不要问:把"执行命令"定成许
        storeOf(owner).edit(companion.getUUID(), new com.dwinovo.numen.permission.Edit.SetTier(Verb.COMMAND,
                com.dwinovo.numen.permission.Tier.ALLOW));
        boolean[] asked = new boolean[1];
        helper.onEachTick(() -> asked[0] |= ConsentDesk.of(companion).pending() != null);
        ToolRun give = lua(companion, "minecraft.run_command(\"give @s minecraft:diamond 2\")");
        ToolRun typo = lua(companion, "minecraft.run_command(\"give @s minecraft:not_an_item\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, give.done(), "give has not finished");
            Checks.assertTrue(helper, give.succeeded(), "give failed: " + give.outcome());
            Checks.assertTrue(helper, give.task() == null, "a game command occupied the task slot: " + give.task());
            Checks.assertTrue(helper, said(give).contains("Gave 2 [Diamond] to gametest_mc_op")
                            && "/give @s minecraft:diamond 2".equals(give.field("command")),
                    "the value does not carry the server's echo: " + give.reply());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIAMOND) == 2, "no diamonds in the inventory");
            Checks.assertTrue(helper, !asked[0], "an allowed command still asked the owner");
            Checks.assertTrue(helper, typo.refused()
                            && typo.outcome().contains("usage: minecraft.run_command(\"give <targets> <item> [<count>]\")"),
                    "a bad argument does not come back with the usage: " + typo.outcome());
            cleanUp(helper, companion, owner);
        });
    }

    /**
     * "执行命令"出厂是问,setblock 不在名单里:动手前问主人,卡上是整行指令;挂着的这些刻世界不变;主人允许后才放下石头,
     * 交回服务器的回显,主人允许了什么写进程序的回执。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_setblock_without_a_rule_asks_the_owner_first(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos target = new BlockPos(8, 3, 8);
        NumenPlayer companion = spawnAt(helper, "gametest_mc_builder", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentSeatedOwner(helper, companion, "gametest_mc_landlord");
        grantOp(owner);
        String line = setblock(helper, target);
        ToolRun run = lua(companion, "minecraft.run_command(\"" + line + "\")");
        int[] waited = new int[1];

        succeedWhen(helper, () -> {
            if (waited[0] < 10) {
                ConsentRequest pending = ConsentDesk.of(companion).pending();
                Checks.assertTrue(helper, pending != null, "setblock did not ask: " + run.outcome());
                ConsentItem item = pending.items().get(0);
                Checks.assertTrue(helper, item.kind() == Verb.COMMAND
                                && item.name().getString().equals("/" + line) && item.icon() == null,
                        "the card does not show the command: " + item);
                Checks.assertTrue(helper, new com.dwinovo.numen.permission.Settings.Entry(Verb.COMMAND, "setblock")
                                .equals(item.remembering()),
                        "remembering would not store the root: " + item.remembering());
                Checks.assertTrue(helper, level.getBlockState(helper.absolutePos(target)).isAir(),
                        "the block was set before the owner answered");
                Checks.assertTrue(helper, !run.done(), "the call settled without an answer");
                if (++waited[0] == 10) {
                    ConsentDesk.of(companion).answer(pending.id(), ConsentAnswer.Decision.ALLOW_ONCE, "");
                }
                Checks.fail(helper, "still waiting on purpose");
            }
            Checks.assertTrue(helper, run.done() && run.succeeded(), "setblock did not finish: " + run.outcome());
            Checks.assertTrue(helper, level.getBlockState(helper.absolutePos(target)).is(Blocks.STONE), "no stone was set");
            Checks.assertTrue(helper, said(run).contains("Changed the block"), "the value lacks the echo: " + run.reply());
            Checks.assertTrue(helper, run.outcome().contains("the owner allowed")
                            && run.receipt().contains("the owner allowed"),
                    "the receipt does not tell what the owner allowed: " + run.receipt());
            cleanUp(helper, companion, owner);
        });
    }

    /** 主人把"执行命令"定成不许:当场如实失败、理由是主人的这一档,不弹卡,世界不变。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_setblock_denied_by_the_tier_fails_with_the_reason(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos target = new BlockPos(8, 3, 8);
        NumenPlayer companion = spawnAt(helper, "gametest_mc_forbidden", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_mc_strict");
        grantOp(owner);
        storeOf(owner).edit(companion.getUUID(), new com.dwinovo.numen.permission.Edit.SetTier(Verb.COMMAND,
                com.dwinovo.numen.permission.Tier.DENY));
        boolean[] asked = new boolean[1];
        helper.onEachTick(() -> asked[0] |= ConsentDesk.of(companion).pending() != null);
        ToolRun run = lua(companion, "minecraft.run_command(\"" + setblock(helper, target) + "\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, run.done(), "setblock has not settled");
            Checks.assertTrue(helper, !run.succeeded() && "denied".equals(run.kind())
                            && run.outcome().contains("setting for command is deny"),
                    "the refusal does not quote the owner's setting: " + run.outcome());
            Checks.assertTrue(helper, !asked[0], "a denied command raised a consent card");
            Checks.assertTrue(helper, level.getBlockState(helper.absolutePos(target)).isAir(), "a denied setblock ran");
            cleanUp(helper, companion, owner);
        });
    }

    /**
     * {@code /numen} 只给玩家:玩家(哪怕是 OP)看得见的里面没有一格是她的 API,整棵树上也没有一种 Numen
     * 自己的参数类型,发给玩家的指令树包造得出来。{@code /numen} 整个根她都用不了:经 {@code minecraft.run_command} 敲玩家的指令,
     * 当场如实失败,不问主人,什么都没发生。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_command")
    public static void command_numen_is_the_players_not_hers(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_mc_viewer", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_mc_viewed");
        var server = helper.getLevel().getServer();
        SuggestionContext player = new ServerPlayerSuggestionContext(owner) {
            @Override
            public net.minecraft.server.permissions.PermissionSet permissions() {
                return net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER;
            }
        };
        CommandNode<SuggestionContext> root = server.getCommands().suggestionBox().parse("", player).parseResults()
                .getContext().getRootNode();
        CommandNode<SuggestionContext> numen = root.getChild(NumenCommands.ROOT);

        Set<String> verbs = usable(numen, player);
        Checks.assertTrue(helper, verbs.containsAll(List.of("settings", "debug", "token", "drive"))
                        && List.of("task", "api", "command", "move", "work").stream().noneMatch(verbs::contains),
                "a player's /numen is not the players' verbs, or carries her API: " + verbs);
        Checks.assertTrue(helper, !numen.canUse(new ServerPlayerSuggestionContext(companion)), "she can use /numen");
        Set<Class<?>> types = new HashSet<>();
        argumentTypes(root, player, types);
        Checks.assertTrue(helper, types.stream().allMatch(SerializableArgument.BrigadierWrapper.class::isAssignableFrom),
                "the MC tree carries an argument type that cannot be sent to a client: " + types);
        server.getCommands().sendCommands(companion);

        ToolRun token = lua(companion, "minecraft.run_command(\"numen token list\")");
        ToolRun drive = lua(companion, "minecraft.run_command(\"numen drive gametest_mc_viewer numen.tasks()\")");
        for (ToolRun refused : List.of(token, drive)) {
            Checks.assertTrue(helper, refused.refused() && refused.outcome().contains("the server does not let you use /numen"),
                    "a player's verb was not refused: " + refused.reply());
        }
        Checks.assertTrue(helper, ConsentDesk.of(companion).pending() == null, "asked the owner about a player's verb");
        cleanUp(helper, companion, owner);
        helper.succeed();
    }

    /** 这个来源用得了的那些格。 */
    private static Set<String> usable(CommandNode<SuggestionContext> node, SuggestionContext source) {
        return node.getChildren().stream().filter(c -> c.canUse(source)).map(CommandNode::getName)
                .collect(Collectors.toSet());
    }

    /** 这个来源用得了的节点上的每种参数类型(发指令树包时每种都要是原版可序列化的那一类)。 */
    private static void argumentTypes(CommandNode<SuggestionContext> node, SuggestionContext source,
                                      Set<Class<?>> found) {
        for (CommandNode<SuggestionContext> child : node.getChildren()) {
            if (!child.canUse(source)) {
                continue;
            }
            if (child instanceof ArgumentCommandNode<SuggestionContext, ?> argument) {
                found.add(argument.getType().getClass());
            }
            argumentTypes(child, source, found);
        }
    }

    /**
     * 与夹具组同名的原生指令:{@code mark <玩家> <词>} 是一条要 OP 2 级的管理指令,能对任何玩家用,词的补全是 alpha、beta。
     * 指令树建一次,所以在建树时登记({@link GameTestCommands})。
     */
    private static void registerNativeTwin(com.mojang.brigadier.CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(TWIN)
                .then(Commands.literal("mark").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("target", EntityArgument.player())
                                .then(Commands.argument("word", StringArgument.word())
                                        .suggests(SuggestionProviders.serverOnly((server, ctx, builder) ->
                                                SuggestionContext.suggest(List.of("alpha", "beta"), builder)))
                                        .executes(ctx -> {
                                            String target = EntityArgument.getPlayer(ctx, "target").getName()
                                                    .getString();
                                            String word = StringArgument.getString(ctx, "word");
                                            ctx.getSource().sendSuccess(
                                                    () -> Component.literal("marked " + target + " " + word), false);
                                            return 1;
                                        })))));
    }

    /**
     * 借服务器的权威:夹具组的 {@code mark} 经 {@link ServerCall#onHer} 执行那条要 OP 的原生管理指令,她没有 OP 也执行得了,补全也
     * 读得到;作用对象是她自己,不问主人。她自己经 {@code minecraft.run_command} 敲同一条,服务器不让。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_command")
    public static void command_a_wrapper_borrows_the_servers_authority_only_on_her(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gt_mc_marked", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gt_mc_marker");
        ToolRun wrapped = lua(companion, "gt." + TWIN + ".mark()");
        ToolRun herself = lua(companion, "minecraft.run_command(\"" + TWIN + " mark gt_mc_marked alpha\")");

        Checks.assertTrue(helper, wrapped.succeeded() && "alpha,beta | marked gt_mc_marked alpha".equals(wrapped.value()),
                "the wrapper did not run on her with the server's authority: " + wrapped.reply());
        Checks.assertTrue(helper, herself.refused(), "she ran the admin command with her own authority: " + herself.reply());
        Checks.assertTrue(helper, ConsentDesk.of(companion).pending() == null, "the wrapper asked the owner");
        cleanUp(helper, companion, owner);
        helper.succeed();
    }

    /**
     * {@code /numen drive <同伴> <程序>} 是人敲的那个前端:同一张登记表、同一个入口,程序跑完的回执说给发 drive 的人听(这里是控制台),
     * 跑得通的跑到底,写不通的停在出错的那一行、说为什么。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_drive_runs_a_program_through_her_entry(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gt_mc_driven", new BlockPos(4, 2, 4), false);
        var server = helper.getLevel().getServer();
        // 这条验的是 drive 把程序交到她的入口,不是要不要问:把"执行命令"定成许
        PermissionStore.of(server, companion.getOwnerUuid()).edit(companion.getUUID(),
                new com.dwinovo.numen.permission.Edit.SetTier(Verb.COMMAND, com.dwinovo.numen.permission.Tier.ALLOW));
        List<String> programs = List.of("numen.tasks()", "numen.taks()", "minecraft.run_command(\"help help\")",
                "minecraft.run_command(\"gvie @s stone\")");
        List<String> heard = new ArrayList<>();
        CommandSourceStack console = console(server, heard);
        // 一只同伴同一刻只跑一段:一段的回执说完,才敲下一段
        Steps sequence = steps(helper);
        for (int i = 0; i < programs.size(); i++) {
            int n = i;
            sequence = sequence
                    .thenExecute(() -> server.getCommands().performPrefixedCommand(console,
                            "/numen drive gt_mc_driven " + programs.get(n)))
                    .thenWaitUntil(() -> Checks.assertTrue(helper, heard.size() > n, "drive has not answered " + programs.get(n)));
        }
        sequence.thenExecute(() -> {
            String name = companion.getName().getString();
            Checks.assertTrue(helper, heard.size() == programs.size(), "drive did not answer every program: " + heard);
            for (int i : new int[]{0, 2}) {
                Checks.assertTrue(helper, heard.get(i).startsWith(name + ": ok · 1 call"),
                        "drive did not run " + programs.get(i) + " to the end: " + heard.get(i));
            }
            Checks.assertTrue(helper, heard.get(1).startsWith(name + ": The script stopped at line 1")
                            && heard.get(1).contains("there is no API function or library numen.taks")
                            && heard.get(1).contains("numen.tasks"),
                    "drive did not say which function it could not find: " + heard.get(1));
            Checks.assertTrue(helper, heard.get(3).startsWith(name + ": The script stopped at line 1")
                            && heard.get(3).contains("bad_argument") && heard.get(3).contains("/gvie"),
                    "drive did not say which command it could not read: " + heard.get(3));
            CompanionFactory.despawn(server, companion);
        }).thenSucceed();
    }

    /** 控制台那样的发令人:她那一段的回执说给它听,一句一条记进 {@code heard}。 */
    private static CommandSourceStack console(net.minecraft.server.MinecraftServer server, List<String> heard) {
        return server.createCommandSourceStack().withSource(GameTestWorld.hearing(message -> heard.add(message.getString())));
    }

    /**
     * 写错了:原版指令的报错仍是 Brigadier 的原话、位置与那一层的用法,最后接上最接近的物品 id;脚本里写错的函数名说没有这个
     * API 函数,接上最接近的那个。写不通的当场失败,不进任务槽。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_command")
    public static void command_a_typo_ends_with_the_nearest_candidate(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_mc_typist", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_mc_typist_owner");
        grantOp(owner);
        ToolRun item = lua(companion, "minecraft.run_command(\"give @s minecraft:dimond\")");
        ToolRun action = lua(companion, "gt.gt_long.lingre(40)");
        String itemSaid = item.outcome();
        String actionSaid = action.outcome();
        Constants.LOG.info("[numen-mc] give @s minecraft:dimond -> {}", itemSaid);
        Constants.LOG.info("[numen-mc] gt.gt_long.lingre(40) -> {}", actionSaid);

        Checks.assertTrue(helper, item.refused()
                        && itemSaid.contains("minecraft:dimond") && itemSaid.contains("<--[HERE]")
                        && itemSaid.contains("\nusage: minecraft.run_command(\"give <targets> <item> [<count>]\")")
                        && itemSaid.endsWith("\nhint: Did you mean: minecraft:diamond?"),
                "the item typo does not end with the nearest item: " + itemSaid);
        Checks.assertTrue(helper, !action.succeeded() && action.task() == null
                        && actionSaid.contains("stopped at line 1")
                        && actionSaid.contains("there is no API function or library gt.gt_long.lingre")
                        && actionSaid.contains("did you mean gt.gt_long.linger?"),
                "the function typo does not end with the nearest function: " + actionSaid);
        cleanUp(helper, companion, owner);
        helper.succeed();
    }
}
