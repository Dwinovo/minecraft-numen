package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/** 插件接口:插件登记的身体状态片段与事件送到她那里。 */
public class PluginGameTests {

    /** 插件批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_plugin")
    public static void preparePluginBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /**
     * 插件听得到她派出去的活收尾:派一件 move,活完成时插件收到一次 {@code TASK_FINISHED},载荷是她的身体、这件活的编号与名字、
     * 状态 done 和她读到的那段结果文字。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_plugin")
    public static void a_plugin_hears_a_task_finish_once_with_its_account(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_task_heard", new BlockPos(4, 2, 4), false);
        java.util.List<com.dwinovo.numen.api.CompanionEvent.TaskFinished> heard =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        com.dwinovo.numen.api.NumenPlugins.register("gt_task_hears", numen -> numen.on(
                com.dwinovo.numen.api.CompanionEvent.TASK_FINISHED, finished -> {
                    if (finished.companion() == companion) {
                        heard.add(finished);
                    }
                }));
        BlockPos target = helper.absolutePos(new BlockPos(8, 2, 4));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(target) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done() && walk.succeeded(), "move to has not finished: " + walk.outcome());
            Checks.assertTrue(helper, heard.size() == 1, "the plugin did not hear the task finish exactly once: " + heard);
            var finished = heard.get(0);
            Checks.assertTrue(helper, finished.status().equals("done") && !finished.taskId().isEmpty()
                            && !finished.task().isEmpty() && !finished.result().isEmpty(),
                    "the payload is incomplete: " + finished);
            com.dwinovo.numen.api.NumenPlugins.roster().withdraw("gt_task_hears");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 插件经那扇门挂上的东西,和 Numen API 自带的走同一条路:测试里登记一个假插件,它是"这只实体怎么样"的一个回答者
     * (只对这只同伴说话、每一轮都问),再登记一种事件并发一条。{@code minecraft.self()} 里有它的字段,每一轮的状态里也有;
     * 那条事件以插件登记的类型进她的收件箱,kind 就是那个类型。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_plugin")
    public static void a_plugins_entity_answer_and_event_reach_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_charmed", new BlockPos(4, 2, 4), false);
        UUID self = companion.getUUID();
        com.dwinovo.numen.api.NumenPlugins.register("gt_charm", numen -> {
            numen.answer(com.dwinovo.numen.api.Questions.ENTITY, "gt_charm",
                    com.dwinovo.numen.api.describe.Describer.<net.minecraft.world.entity.Entity>builder()
                            .field("gt_charm", com.dwinovo.numen.api.sdk.LuaCodecs.of(String.class, "gt_charm"),
                                    "The charm she wears.")
                            .everyTurn()
                            .read((her, entity) -> entity.getUUID().equals(self)
                                    ? java.util.Map.of("gt_charm", "a gametest charm") : null));
            numen.registerEventType("gametest_charm_changed", false);
            numen.emit(companion, "gametest_charm_changed", java.util.Map.of("slot", "neck"),
                    "put on a gametest charm", false);
        });
        ToolRun reply = lua(companion, "minecraft.self()");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, reply.reply() != null, "status_self has not replied");
            var status = dataIn(reply.reply());
            Checks.assertTrue(helper, "a gametest charm".equals(status.has("gt_charm") ? status.get("gt_charm").getAsString() : null),
                    "status_self leaves out what the plugin answers about her: " + reply.reply());
            Checks.assertTrue(helper, com.dwinovo.numen.api.describe.Descriptions
                            .everyTurn(com.dwinovo.numen.api.Questions.ENTITY, companion, companion).containsKey("gt_charm"),
                    "what the plugin answers is not asked for every turn");
            var kept = GameTestKit.events(companion).stream()
                    .filter(e -> e.type().equals("gametest_charm_changed")).toList();
            Checks.assertTrue(helper, kept.size() == 1
                            && kept.get(0).text().startsWith("<event kind=\"gametest_charm_changed\"")
                            && kept.get(0).text().contains("slot=\"neck\""),
                    "the plugin's event did not go out as its own kind: " + GameTestKit.events(companion));
            com.dwinovo.numen.api.NumenPlugins.roster().withdraw("gt_charm");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 玩家收到的最近一张插件表里这一个插件的那一行;没收到表或没有这一行是 {@code null}。 */
    private static com.google.gson.JsonObject pluginRow(java.util.List<?> told, String id) {
        com.google.gson.JsonObject found = null;
        for (Object packet : told) {
            if (packet instanceof com.dwinovo.numen.api.network.payload.LibraryPayload table
                    && com.dwinovo.numen.api.owner.Libraries.PLUGIN.equals(table.kind())) {
                for (var row : com.google.gson.JsonParser.parseString(table.entries()).getAsJsonArray()) {
                    if (id.equals(row.getAsJsonObject().get("id").getAsString())) {
                        found = row.getAsJsonObject();
                    }
                }
            }
        }
        return found;
    }

    /** 一组会来会去的函数:管理员关开它所在的插件时,她的函数清单跟着变。 */
    public static final class Dyn {

        private Dyn() {}

        @com.dwinovo.numen.api.sdk.Fn("Answer with seven, to show the group is there.")
        @com.dwinovo.numen.api.sdk.Example("gt_dyn.dyn.ping()")
        public static int ping(com.dwinovo.numen.api.sdk.ServerCall call) {
            return 7;
        }

        @com.dwinovo.numen.api.sdk.Fn("Hold still for a few ticks while the caller waits (a short body job).")
        @com.dwinovo.numen.api.sdk.Example("gt_dyn.dyn.hold()")
        public static com.dwinovo.numen.api.sdk.Pending<Void> hold(com.dwinovo.numen.api.sdk.ServerCall call) {
            return call.sync(new DynRecord(call));
        }
    }

    /** 会来会去的插件带的一种活:它的执行器是经门登记的,插件撤回时一起撤。 */
    private static final class DynRecord extends com.dwinovo.numen.api.task.TaskRecord<Void> {
        DynRecord(com.dwinovo.numen.api.sdk.ServerCall call) {
            super(call, call.her().level().getGameTime() + 100);
        }

        /** 只为问"这种活此刻有没有执行器"造的一条,不派下去。 */
        DynRecord(long deadline) {
            super("gt_dyn.dyn.hold", "probe", deadline);
        }
    }

    private static final class DynTask implements com.dwinovo.numen.api.task.Task {
        private int held;

        @Override
        public String name() {
            return "gt_dyn_hold";
        }

        @Override
        public com.dwinovo.numen.api.task.TaskState tick(NumenPlayer companion) {
            return ++held >= 3 ? com.dwinovo.numen.api.task.TaskState.SUCCESS
                    : com.dwinovo.numen.api.task.TaskState.RUNNING;
        }

        @Override
        public void stop(NumenPlayer companion, StopReason why) {
        }

        @Override
        public com.dwinovo.numen.api.task.TaskResult result(com.dwinovo.numen.api.task.TaskState terminal) {
            return terminal == com.dwinovo.numen.api.task.TaskState.SUCCESS
                    ? com.dwinovo.numen.api.task.TaskResult.ok("held")
                    : com.dwinovo.numen.api.task.TaskResult.fail("stopped after " + held + " ticks");
        }
    }

    /** 这种活此刻有没有登记着执行器(别的用例并行登记的执行器不会混进来,只看这一种)。 */
    private static boolean runnerRegistered(NumenPlayer body) {
        return com.dwinovo.numen.api.task.TaskFactory.create(body, new DynRecord(0L)) instanceof DynTask;
    }

    /** 她这一刻调一次 {@code gt_dyn.dyn.ping()}。 */
    private static ToolRun ping(NumenPlayer companion) {
        return lua(companion, "return gt_dyn.dyn.ping()");
    }

    private static boolean answered(ToolRun run) {
        return run.succeeded() && valueIn(run.reply()).getAsInt() == 7;
    }

    private static boolean listsDyn() {
        return !com.dwinovo.numen.api.sdk.ApiSearch.search("select:gt_dyn.dyn", 0, null).startsWith("No match");
    }

    /**
     * 管理员当场关掉一个只经门登记的插件,不用重启:她的函数清单里它那一组没了、调它得 no_function;再打开,那一组回来、能调。
     * 管理员收到的那一行是已关闭、不标重启。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_plugin")
    public static void an_admin_switches_a_plugin_off_and_her_function_listing_loses_its_group(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        NumenPlayer companion = spawnAt(helper, "gametest_dynamic", new BlockPos(4, 2, 4), false);
        com.dwinovo.numen.api.NumenPlugins.register("gt_dyn", numen -> {
            numen.library("dyn", "Test fixture: a group that comes and goes with its plugin.", Dyn.class);
            numen.taskRunner(DynRecord.class, (body, record) -> new DynTask());
        });
        Checks.assertTrue(helper, runnerRegistered(companion), "the plugin's task runner was not registered");
        var admin = GameTestKit.presentPlayer(helper, null, "gametest_plugin_toggler");
        server.getPlayerList().getOps().add(new net.minecraft.server.players.ServerOpListEntry(new net.minecraft.server.players.NameAndId(admin.getGameProfile()),
                net.minecraft.server.permissions.LevelBasedPermissionSet.OWNER, false));
        com.dwinovo.numen.api.owner.Replies.hello(admin, com.dwinovo.numen.api.owner.Presence.PROTOCOL);
        GameTestKit.received(admin);

        Checks.assertTrue(helper, listsDyn(), "her listing lacks the group before it was switched off");
        ToolRun on = ping(companion);
        Checks.assertTrue(helper, answered(on), "the group's function did not answer: " + on.outcome());

        com.dwinovo.numen.api.owner.Replies.library(admin, com.dwinovo.numen.api.owner.Libraries.PLUGIN, "disable",
                "{\"id\":\"gt_dyn\"}", 0);
        var row = pluginRow(GameTestKit.received(admin), "gt_dyn");
        Checks.assertTrue(helper, row != null && row.get("disabled").getAsBoolean() && !row.get("pending").getAsBoolean()
                        && "disabled".equals(row.get("status").getAsString()),
                "the admin was not shown the plugin as off at once, without a restart: " + row);
        Checks.assertTrue(helper, !listsDyn(), "her listing still has the group after the plugin was switched off");
        ToolRun off = ping(companion);
        Checks.assertTrue(helper, !off.succeeded() && "no_function".equals(off.kind()),
                "her program could still call the switched-off group: " + off.outcome());

        com.dwinovo.numen.api.owner.Replies.library(admin, com.dwinovo.numen.api.owner.Libraries.PLUGIN, "enable",
                "{\"id\":\"gt_dyn\"}", 0);
        row = pluginRow(GameTestKit.received(admin), "gt_dyn");
        Checks.assertTrue(helper, row != null && !row.get("disabled").getAsBoolean() && "loaded".equals(row.get("status").getAsString()),
                "the admin was not shown the plugin as on again: " + row);
        Checks.assertTrue(helper, listsDyn(), "her listing did not get the group back");
        ToolRun back = ping(companion);
        Checks.assertTrue(helper, answered(back), "the group's function did not answer after switching on: " + back.outcome());

        // 再关再开一轮:任务执行器不留尸体、也不登记两份
        com.dwinovo.numen.api.owner.Replies.library(admin, com.dwinovo.numen.api.owner.Libraries.PLUGIN, "disable",
                "{\"id\":\"gt_dyn\"}", 0);
        GameTestKit.received(admin);
        Checks.assertTrue(helper, !runnerRegistered(companion), "the task runner stayed registered after the plugin was switched off");
        com.dwinovo.numen.api.owner.Replies.library(admin, com.dwinovo.numen.api.owner.Libraries.PLUGIN, "enable",
                "{\"id\":\"gt_dyn\"}", 0);
        GameTestKit.received(admin);
        Checks.assertTrue(helper, runnerRegistered(companion), "the task runner did not come back after switching the plugin on again");
        server.getPlayerList().deop(new net.minecraft.server.players.NameAndId(admin.getGameProfile()));
        GameTestKit.leave(admin);

        java.util.concurrent.atomic.AtomicReference<ToolRun> held = new java.util.concurrent.atomic.AtomicReference<>();
        steps(helper)
                .thenExecute(() -> held.set(lua(companion, "gt_dyn.dyn.hold()")))
                .thenWaitUntil(() -> Checks.assertTrue(helper, held.get().succeeded(),
                        "the switched-on plugin's task did not run: " + held.get().outcome()))
                // 她手上正跑着这个插件的活时插件被关掉:活被叫停、说是因为插件关了,不会留着去碰已经过期的门
                .thenExecute(() -> held.set(lua(companion, "gt_dyn.dyn.hold()")))
                .thenExecute(() -> com.dwinovo.numen.api.NumenPlugins.roster().setDisabled("gt_dyn", true))
                .thenWaitUntil(() -> Checks.assertTrue(helper, held.get().done() && !held.get().succeeded()
                                && held.get().outcome().contains("switched off or reloaded"),
                        "the running task of a switched-off plugin was not stopped for that reason: "
                                + held.get().outcome()))
                .thenExecute(() -> com.dwinovo.numen.api.NumenPlugins.roster().setDisabled("gt_dyn", false))
                .thenExecute(() -> CompanionFactory.despawn(server, companion))
                .thenSucceed();
    }
}
