package com.dwinovo.numen.plugins.minecraft.gametest;

import net.minecraft.world.entity.EntitySpawnReason;
import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.sdk.ClientCall;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.plugins.minecraft.Constants;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.network.Wire;
import com.dwinovo.numen.api.program.CallObserver;
import com.dwinovo.numen.api.program.ServerPrograms;
import com.dwinovo.numen.api.seat.ServerSeats;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.task.CompanionTickDispatcher;
import com.dwinovo.numen.api.task.TaskRecord;
import com.dwinovo.numen.api.task.TaskState;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import net.minecraft.world.Difficulty;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 程序从入口跑:模型一次回复里的一段程序,经内脑派发的同一个顺序({@link GameTestKit#round})逐个派 API 调用——占身体的等它收尾
 * 再往下走;成功直接返回值、失败抛错,程序按它分支;主人停止或开口时停在调用之间,回执如实写停在哪一行;一段程序扫到
 * 埋在石头里的矿、交给 minecraft.dig 挖空;计划写进回执,对话流据此画清单。
 */
public class ScriptGameTests {

    // 每个批次都自己定下世界(难度、时刻、天气、模拟距离、权限设置),不继承上一批留下的:批次的先后说不准
    @BeforeBatch(batch = "numen_scripts")
    public static void prepareScriptsBatch(ServerLevel level) {
        GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON);
    }

    private static JsonObject receipt(Round round, LlmToolCall call) {
        return JsonParser.parseString(round.result(call)).getAsJsonObject();
    }

    private static String message(Round round, LlmToolCall call) {
        return receipt(round, call).get("message").getAsString();
    }

    /** 两行 {@code minecraft.build}:一行做完(那件活收尾)才派下一行,两格都拆掉;回执按行各一句,点出那件活的收尾。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void a_program_runs_its_calls_in_order(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_order", new BlockPos(2, 2, 2), true);
        BlockPos first = helper.absolutePos(new BlockPos(4, 2, 2));
        BlockPos second = helper.absolutePos(new BlockPos(2, 2, 4));
        level.setBlockAndUpdate(first, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(second, Blocks.STONE.defaultBlockState());
        LlmToolCall script = programCall("""
                minecraft.build({{name = "air", pos = %s}})
                minecraft.build({{name = "air", pos = %s}})
                """.formatted(xyz(first), xyz(second)));
        Round round = round(helper, her, script);

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, round.hasSettled(), "the script has not finished");
            String msg = message(round, script);
            Checks.assertTrue(helper, receipt(round, script).get("success").getAsBoolean(), "the script failed: " + msg);
            Checks.assertTrue(helper, level.getBlockState(first).isAir() && level.getBlockState(second).isAir(),
                    "not both cells were cleared: " + msg);
            Checks.assertTrue(helper, msg.startsWith("ok · 2 calls"), msg);
            Checks.assertTrue(helper, msg.matches("(?s).*\nstderr:\nline 1 minecraft\\.build: .*\nline 2 minecraft\\.build: .*"),
                    "a line did not wait for its task to finish and report its account: " + msg);
            CompanionFactory.despawn(level.getServer(), her);
        });
    }

    /** 走在路上时主人按停止:脚本停在调用之间,回执写明停在第 1 行、那件活一起停了;后面那一行没跑,身体闲下来。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void the_owner_stopping_her_ends_the_script_between_calls(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_stop", new BlockPos(2, 2, 2), false);
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));
        BlockPos kept = helper.absolutePos(new BlockPos(4, 2, 2));
        level.setBlockAndUpdate(kept, Blocks.STONE.defaultBlockState());
        LlmToolCall script = programCall("""
                minecraft.walk({x = %d, z = %d})
                minecraft.build({{name = "air", pos = %s}})
                """.formatted(far.getX(), far.getZ(), xyz(kept)));
        Round round = round(helper, her, script);

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, CompanionTickDispatcher.currentTaskFor(her.getUUID()) != null,
                        "the walk has not started"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, round.result(script) == null, "the script ended before the walk did");
                    round.ownerStops();
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, CompanionTickDispatcher.currentTaskFor(her.getUUID()) == null,
                        "her body is still busy after the stop"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.programReceipt() != null,
                        "the program has not handed in its receipt"))
                .thenExecute(() -> {
                    // 切断时客户端放弃了这一批(模型从历史里的切断点知道);服务端上的程序当场停下,它的回执写明停在哪
                    Checks.assertTrue(helper, round.result(script) == null, "the cut-off turn was handed a result");
                    String msg = JsonParser.parseString(round.programReceipt()).getAsJsonObject().get("message")
                            .getAsString();
                    Checks.assertTrue(helper, msg.matches("(?s)The script stopped at line 1 \\(minecraft\\.walk\\) after 1 call: "
                            + "this turn was cut off; t\\d+ was stopped too\\. Nothing after that ran\\..*"), msg);
                    Checks.assertTrue(helper, level.getBlockState(kept).is(Blocks.STONE), "the line after the stop ran");
                    Checks.assertTrue(helper, round.lateEvents().size() == 1 && round.lateEvents().get(0).type().equals("program_ended")
                                    && !round.lateEvents().get(0).urgent() && round.lateEvents().get(0).text()
                                    .contains("this turn was cut off"),
                            "the receipt of the cut-off program did not come as a quiet event: " + round.lateEvents());
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 走在路上时主人开口:等的那次调用以"转到后台"结算,程序和在走的那段路都不停,接着走完;程序自己结束时回执作为一条
     * {@code program_ended} 事件交给她(自己结束的,是急件)。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_scripts")
    public static void the_owner_speaking_moves_the_script_to_the_background_and_it_runs_on(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_spoken", new BlockPos(2, 2, 2), false);
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));
        LlmToolCall script = programCall("""
                minecraft.walk({x = %d, z = %d})
                minecraft.walk({x = %d, z = %d})
                return "both legs"
                """.formatted(far.getX(), far.getZ(), far.getX() - 6, far.getZ()));
        Round round = round(helper, her, script);

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, CompanionTickDispatcher.currentTaskFor(her.getUUID()) != null,
                        "the walk has not started"))
                .thenExecute(() -> round.ownerSays("wait, come back"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.hasSettled(), "the call did not settle when the owner spoke"))
                .thenExecute(() -> {
                    String msg = message(round, script);
                    Checks.assertTrue(helper, msg.matches("(?s)your owner spoke; program \\S+ moved to the background and keeps "
                            + "running; its receipt arrives as a program_ended event\\."), msg);
                    Checks.assertTrue(helper, round.lateEvents().isEmpty(), "the program has not ended yet");
                    Checks.assertTrue(helper, round.programsRunning() == 1, "the program is not running in the background");
                    TaskRecord<?> now = CompanionTickDispatcher.currentTaskFor(her.getUUID());
                    Checks.assertTrue(helper, now != null && now.getToolName().equals("minecraft.walk"),
                            "the walk is no longer running: " + now);
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, !round.lateEvents().isEmpty(),
                        "the program did not end by itself and hand in its receipt as an event"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, round.lateEvents().size() == 1, "one receipt, one event: " + round.lateEvents());
                    EventQueue.Entry event = round.lateEvents().get(0);
                    Checks.assertTrue(helper, event.type().equals("program_ended") && event.urgent(),
                            "a program that ended by itself is an urgent event: " + event);
                    Checks.assertTrue(helper, event.text().contains("both legs") && event.text().contains("2 calls"), event.text());
                    Checks.assertTrue(helper, round.programsRunning() == 0, "the program is still counted as running");
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 放在后台的程序:服务端受理那一刻这次调用就结算,这一轮结算;程序和它的那段路继续在后台跑。接着写的只读的程序和它并行,
     * 当场跑完,那段路不受影响,后台的程序自己走完、回执作为一条叫醒她的 {@code program_ended} 事件交出来。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_scripts")
    public static void a_background_program_and_a_program_that_only_reads_run_side_by_side(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_background", new BlockPos(2, 2, 2), false);
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));
        LlmToolCall walk = backgroundProgramCall("minecraft.walk({x = " + far.getX() + ", z = " + far.getZ()
                + "})\nreturn \"walked\"");
        LlmToolCall look = programCall("return #numen.tasks().programs");
        Round round = round(helper, her, walk);
        Round[] reading = new Round[1];
        TaskRecord<?>[] job = new TaskRecord<?>[1];

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.hasSettled()
                        && CompanionTickDispatcher.currentTaskFor(her.getUUID()) != null,
                        "the background program did not settle its call while its walk runs"))
                .thenExecute(() -> {
                    String msg = message(round, walk);
                    Checks.assertTrue(helper, msg.matches("(?s)Program p[0-9a-f]{6} is running in the background\\. Its receipt "
                            + "arrives as an <event kind=\"program_ended\"> when it ends.*"), msg);
                    Checks.assertTrue(helper, round.programsRunning() == 1 && round.lateEvents().isEmpty(),
                            "the program should still run: " + round.lateEvents());
                    job[0] = CompanionTickDispatcher.currentTaskFor(her.getUUID());
                    reading[0] = round(helper, her, look);
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, reading[0].hasSettled(),
                        "the reading program did not run to its end beside the background one"))
                .thenExecute(() -> {
                    String msg = message(reading[0], look);
                    Checks.assertTrue(helper, msg.startsWith("ok · 1 call") && msg.contains("returned: 2"),
                            "both programs should have been running when it looked: " + msg);
                    Checks.assertTrue(helper, round.programsRunning() == 1 && round.lateEvents().isEmpty(),
                            "the background program was touched: " + round.lateEvents());
                    Checks.assertTrue(helper, CompanionTickDispatcher.currentTaskFor(her.getUUID()) == job[0]
                                    && job[0].getState() != TaskState.CANCELLED,
                            "the walk was not left alone: " + job[0].getState());
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, !round.lateEvents().isEmpty(),
                        "the background program did not end by itself"))
                .thenExecute(() -> {
                    EventQueue.Entry event = round.lateEvents().get(0);
                    Checks.assertTrue(helper, event.type().equals("program_ended") && event.urgent()
                                    && event.text().contains("walked") && event.text().contains("1 call"),
                            "the background program's receipt: " + event);
                    Checks.assertTrue(helper, round.data().get("status").getAsString().equals("ok"), round.data().toString());
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 身体一次一件:第二段程序派了新的活,顶掉第一段程序在等的那件;第一段在等它的那次调用处拿到 {@code interrupted},没接住就此结束,
     * 结局是 stopped,回执作为一条不叫醒她的事件交出来;第二段照常走完。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_scripts")
    public static void a_second_program_that_starts_a_job_replaces_the_first_programs_job(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_replaced", new BlockPos(2, 2, 2), false);
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));
        BlockPos near = helper.absolutePos(new BlockPos(2, 2, 10));
        LlmToolCall first = backgroundProgramCall("minecraft.walk({x = " + far.getX() + ", z = " + far.getZ()
                + "})\nreturn \"unreachable\"");
        LlmToolCall second = programCall("minecraft.walk({x = " + near.getX() + ", z = " + near.getZ()
                + "})\nreturn \"went near\"");
        Round round = round(helper, her, first);
        Round[] next = new Round[1];
        TaskRecord<?>[] job = new TaskRecord<?>[1];

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.hasSettled()
                        && CompanionTickDispatcher.currentTaskFor(her.getUUID()) != null,
                        "the first program's walk has not started"))
                .thenExecute(() -> {
                    job[0] = CompanionTickDispatcher.currentTaskFor(her.getUUID());
                    next[0] = round(helper, her, second);
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, !round.lateEvents().isEmpty(),
                        "the first program did not end when its job was replaced"))
                .thenExecute(() -> {
                    EventQueue.Entry event = round.lateEvents().get(0);
                    Checks.assertTrue(helper, event.type().equals("program_ended") && !event.urgent(),
                            "a program stopped under its own call is a quiet event: " + event);
                    Checks.assertTrue(helper, event.text().contains("stopped at line 1 after 1 call")
                                    && event.text().contains("interrupted") && !event.text().contains("unreachable"),
                            "the receipt does not say the walk was interrupted at its line: " + event.text());
                    Checks.assertTrue(helper, round.data().get("status").getAsString().equals("stopped"), round.data().toString());
                    Checks.assertTrue(helper, job[0].getState() == TaskState.CANCELLED, "the first walk was not replaced");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, next[0].hasSettled(), "the replacing program did not run to its end"))
                .thenExecute(() -> {
                    String msg = message(next[0], second);
                    Checks.assertTrue(helper, msg.startsWith("ok · 1 call") && msg.contains("returned: went near"), msg);
                    Checks.assertTrue(helper, round.lateEvents().size() == 1, "one receipt, one event: " + round.lateEvents());
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 按编号停:{@code numen.stop({id = "<程序编号>"})} 当场停下那段程序,连它在等的那件活一起叫停;回执照实写,作为一条不叫醒她的事件交出来。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_scripts")
    public static void numen_stop_with_a_program_id_stops_that_program_and_its_job(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_stopped_by_id", new BlockPos(2, 2, 2), false);
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));
        LlmToolCall walk = backgroundProgramCall("minecraft.walk({x = " + far.getX() + ", z = " + far.getZ()
                + "})\nreturn \"unreachable\"");
        Round round = round(helper, her, walk);
        TaskRecord<?>[] job = new TaskRecord<?>[1];
        ToolRun[] stop = new ToolRun[1];

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.hasSettled()
                        && CompanionTickDispatcher.currentTaskFor(her.getUUID()) != null,
                        "the program's walk has not started"))
                .thenExecute(() -> {
                    job[0] = CompanionTickDispatcher.currentTaskFor(her.getUUID());
                    java.util.regex.Matcher id = java.util.regex.Pattern.compile("Program (p[0-9a-f]{6}) is running")
                            .matcher(message(round, walk));
                    Checks.assertTrue(helper, id.find(), "the receipt does not name the program: " + message(round, walk));
                    stop[0] = lua(her, "numen.stop({id = \"" + id.group(1) + "\"})");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, stop[0].ranToTheEnd() && !round.lateEvents().isEmpty(),
                        "the program was not stopped: " + stop[0].receipt()))
                .thenExecute(() -> {
                    EventQueue.Entry event = round.lateEvents().get(0);
                    Checks.assertTrue(helper, event.type().equals("program_ended") && !event.urgent()
                                    && event.text().matches("(?s).*stopped at line 1 \\(minecraft\\.walk\\) after 1 call: "
                                    + "you stopped it with numen\\.stop; t\\d+ was stopped too\\..*"),
                            "the receipt of the program stopped by id: " + event);
                    Checks.assertTrue(helper, round.data().get("status").getAsString().equals("stopped"), round.data().toString());
                    Checks.assertTrue(helper, job[0].getState() == TaskState.CANCELLED
                                    && job[0].getStopCause() == TaskRecord.StopCause.TASK_STOP,
                            "the walk it waited for was not stopped: " + job[0].getState());
                    Checks.assertTrue(helper, round.programsRunning() == 0, "the program is still counted as running");
                    CompanionFactory.despawn(level.getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 扫到的一团原样交给挖:四颗铁矿埋在一块石头里,一段程序扫到它们,把那一团交给 {@code minecraft.dig}——它自己走到够得着的
     * 地方,把交给它的挖到一格不剩,交回的 {@code dug} 是挖了几格;挖出来的落在地上,程序再一件件走过去,铁都进了包。
     */
    @GameTest(template = "floor20", timeoutTicks = 366, batch = "numen_scripts")
    public static void program_digs_out_scanned_ore_buried_in_stone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 6; x <= 12; x++) {
            for (int z = 6; z <= 12; z++) {
                for (int y = 2; y <= 6; y++) {
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)), Blocks.STONE.defaultBlockState());
                }
            }
        }
        List<BlockPos> ores = List.of(new BlockPos(9, 3, 9), new BlockPos(10, 3, 9), new BlockPos(9, 3, 10),
                new BlockPos(9, 4, 9)).stream().map(helper::absolutePos).toList();
        ores.forEach(ore -> level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState()));
        NumenPlayer her = spawnAt(helper, "gametest_lua_mine", new BlockPos(9, 7, 9), false);
        her.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        LlmToolCall run = programCall("""
                local r = minecraft.dig(minecraft.vein(minecraft.find_block("minecraft:iron_ore", {radius = 8})))
                for _, item in ipairs(r.on_ground) do pcall(minecraft.walk, item) end
                return r.dug""");
        Round[] round = new Round[1];

        steps(helper)
                .thenExecute(() -> round[0] = round(helper, her, run))
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, round[0].hasSettled(), "minecraft.dig has not finished");
                    String msg = message(round[0], run);
                    Checks.assertTrue(helper, msg.startsWith("ok · "), msg);
                    Checks.assertTrue(helper, round[0].data().get("returned").getAsInt()
                            >= ores.size(), "minecraft.dig did not return the cells it dug: " + msg);
                    for (BlockPos ore : ores) {
                        Checks.assertTrue(helper, !level.getBlockState(ore).is(Blocks.IRON_ORE),
                                "ore left at " + ore + ": " + msg);
                    }
                    Checks.assertTrue(helper, her.getInventory().countItem(Items.RAW_IRON) == ores.size(),
                            "she carries " + her.getInventory().countItem(Items.RAW_IRON) + " raw iron of "
                                    + ores.size() + ": " + msg);
                })
                .thenExecute(() -> CompanionFactory.despawn(level.getServer(), her))
                .thenSucceed();
    }

    /**
     * 形状里要游戏在场才答得出的两件:图案的标签({@code ##logs} 是标签里每个方块的默认状态,{@code ##*oak_logs} 是它们的每一种状态)读自这个世界
     * 加载好的数据包,{@code expand_vert} 把选区拉到这个维度的最低到最高一格。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void shape_reads_the_worlds_tags_and_height(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_shape_reader", new BlockPos(2, 2, 2), false);
        ToolRun run = lua(her, """
                local logs = minecraft.shape.pattern("##logs")[1].blocks
                local oak = false
                for _, b in ipairs(logs) do
                  oak = oak or b == "minecraft:oak_log[axis=y]"
                end
                local tall = minecraft.shape.cuboid({x = 0, y = 64, z = 0}, {x = 1, y = 65, z = 1}):expand_vert():cells()
                return {logs = #logs, oak = oak, oak_states = #minecraft.shape.pattern("##*oak_logs")[1].blocks,
                        count = #tall, lowest = tall[1].y, highest = tall[#tall].y}
                """);
        Checks.assertTrue(helper, run.ranToTheEnd(), "the shape program failed: " + run.receipt());
        var got = run.data().getAsJsonObject("returned");
        Checks.assertTrue(helper, got.get("logs").getAsInt() >= 20 && got.get("oak").getAsBoolean(),
                "##logs is every log of the tag, in its default state: " + got);
        Checks.assertTrue(helper, got.get("oak_states").getAsInt() == 12, "##*oak_logs is 4 blocks of 3 axes: " + got);
        int height = level.getMaxY() + 1 - level.getMinY();
        Checks.assertTrue(helper, got.get("count").getAsInt() == 4 * height && got.get("lowest").getAsInt() == level.getMinY()
                        && got.get("highest").getAsInt() == level.getMaxY(),
                "expand_vert reaches from the lowest to the highest block: " + got);
        CompanionFactory.despawn(level.getServer(), her);
        helper.succeed();
    }

    /** 一只实体原样就是一处地方:{@code minecraft.entities} 列出的那头牛交给 {@code minecraft.walk},她走到牛跟前。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void an_entity_a_scan_found_is_a_place_to_walk_to(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer her = spawnAt(helper, "gametest_lua_herder", new BlockPos(2, 2, 2), false);
        var cow = net.minecraft.world.entity.EntityTypes.COW.create(level, EntitySpawnReason.STRUCTURE);
        Checks.assertTrue(helper, cow != null, "the cow did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(12, 2, 12));
        cow.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        cow.setNoAi(true);
        level.addFreshEntity(cow);
        LlmToolCall script = programCall("""
                local cow = minecraft.entities("passive", {radius = 20})[1]
                minecraft.walk(cow)
                return cow.id
                """);
        Round round = round(helper, her, script);

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, round.hasSettled(), "the script has not finished");
            JsonObject receipt = receipt(round, script);
            Checks.assertTrue(helper, receipt.get("success").getAsBoolean()
                            && round.data().get("returned").getAsString().equals(com.dwinovo.numen.api.sdk.EntityLabel.of(cow)),
                    "the walk to the cow failed: " + receipt);
            Checks.assertTrue(helper, her.distanceTo(cow) <= 4, "she did not get to the cow: " + her.distanceTo(cow));
            cow.discard();
            CompanionFactory.despawn(level.getServer(), her);
        });
    }

    /** 夹具组 {@code gt.gt_client}:只有主人的客户端答得了的函数(客户端函数)。 */
    public static final class ClientFns {

        private ClientFns() {}

        public record Text(@Doc("Any text.") String text) {}

        @Fn("Say hello from the owner's client.")
        @Example("gt.gt_client.hello()")
        public static String hello(ClientCall call) {
            return "hello from the client";
        }

        @Fn("Return how long the text it was given is.")
        @Example("gt.gt_client.length(\"abc\")")
        public static int length(ClientCall call, Text args) {
            return args.text().length();
        }
    }

    static {
        if (GameTestKit.numenTestsEnabled()) {
            NumenPlugins.register("gt", numen -> numen.library("gt_client",
                    "Test fixture: functions only the owner's client answers.", ClientFns.class));
        }
    }

    /** 夹具组 {@code gtcm.pad}:目标模组只在客户端的联动的函数,主人的客户端报了它才有。 */
    public static final class PadFns {

        private PadFns() {}

        @Fn("Read the pad of the client-only mod.")
        @Example("gtcm.pad.read()")
        public static String read(ClientCall call) {
            return "the pad";
        }
    }

    static {
        if (GameTestKit.numenTestsEnabled()) {
            NumenPlugins.registerForClientMod("gtcm", "gametest_pad_mod", numen -> numen.library("pad",
                    "Test fixture: a client-only mod's functions.", PadFns.class));
        }
    }

    /**
     * 程序里的客户端函数经座位向主人的连接发 {@code client/call}:主人的连接是 {@code OwnerLine}(没有客户端),这里扮他的客户端
     * ({@code OwnerSeat})坐上她的座位、答复,答复经服务端真实的上行入口回来。服务端从包进到包出的路——认主人、坐座位、量大小、
     * 反向请求、答复——都真走一遍,只是没有网线。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void a_client_function_is_asked_over_the_owners_connection_and_answered_by_his_client(
            GameTestHelper helper) {
        NumenPlayer her = spawnAt(helper, "gametest_wire", new BlockPos(2, 2, 2), false);
        ServerPlayer owner = presentOwner(helper, her, "gametest_wire_owner");
        OwnerSeat seat = OwnerSeat.sit(her, owner, "gametest_wire");
        AtomicReference<Program.Outcome> result = new AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, seat.seated(), "her seat is not open");
                })
                .thenExecute(() -> ServerPrograms.run(her, her.getUUID(), owner.getUUID(),
                        new ServerPrograms.Request("wire-" + UUID.randomUUID(), """
                        local me = minecraft.self()
                        local words = gt.gt_client.hello()
                        return me.name .. ":" .. words
                        """, "A test program", Modules.of(her.getUUID()), true), ServerSeats.transport(), CallObserver.NONE, () -> { }, result::set))
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, result.get() != null, "the receipt has not come back");
                })
                .thenExecute(() -> {
                    String receipt = result.get().receipt();
                    JsonObject data = JsonParser.parseString(receipt).getAsJsonObject();
                    Checks.assertTrue(helper, data.get("success").getAsBoolean()
                                    && data.get("message").getAsString().endsWith("\nreturned: gametest_wire:hello from the client"),
                            "the program did not run with its client function answered over the wire: " + receipt);
                    Checks.assertTrue(helper, result.get().calls().size() == 2,
                            "the calls' outcomes did not come back: " + receipt);
                    seat.leave(owner, her);
                    CompanionFactory.despawn(helper.getLevel().getServer(), her);
                })
                .thenSucceed();
    }

    /** 夹具:主人客户端上的一个查询函数,答一条机器配方和一条合成配方。 */
    public static final class LookupClient {

        private LookupClient() {}

        public record Query(@Doc("The item.") net.minecraft.world.item.Item item) {}

        @Fn("Fixture: a recipe lookup on the owner's client.")
        public static com.dwinovo.numen.api.knowledge.RecipePage recipes(ClientCall call, Query args) {
            return com.dwinovo.numen.api.knowledge.RecipePage.of(List.of(
                    new com.dwinovo.numen.api.knowledge.Recipe(java.util.Optional.of("gt:press_sticks"), "gt:press",
                            java.util.Optional.of("Press"), "minecraft:stick", 4, List.of("250mB water"),
                            List.of("oak_log"), List.of("gt_press"), java.util.Optional.empty(),
                            java.util.Optional.empty(), java.util.Optional.empty()),
                    new com.dwinovo.numen.api.knowledge.Recipe(java.util.Optional.of("minecraft:stick"),
                            "minecraft:crafting", java.util.Optional.of("Crafting"), "minecraft:stick", 4, List.of(),
                            List.of(), List.of("minecraft:crafting_table"), java.util.Optional.empty(),
                            java.util.Optional.empty(), java.util.Optional.empty())));
        }
    }

    /**
     * 一个客户端上的配方查询是登记它的插件自己的函数:她按它的名字调,答复经客户端调用通道从主人的客户端回来;目标模组主人没装的那个插件,
     * 她调它当场以 {@code no_function} 失败、说明缺哪个模组。撤回插件后函数不在。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void a_plugins_lookup_is_called_by_its_own_name_and_answered_by_the_owners_client(GameTestHelper helper) {
        NumenPlayer her = spawnAt(helper, "gametest_sourced", new BlockPos(2, 2, 2), false);
        ServerPlayer owner = presentOwner(helper, her, "gametest_sourced_owner");
        OwnerSeat seat = OwnerSeat.sit(her, owner, "gametest_sourced");
        NumenPlugins.register("gtk", numen -> numen.library("lookup", "Fixture lookups.", LookupClient.class));
        NumenPlugins.registerForClientMod("gtm", "gametest_machine_mod",
                numen -> numen.library("lookup", "Fixture lookups of a mod the owner lacks.", LookupClient.class));
        AtomicReference<Program.Outcome> result = new AtomicReference<>();
        Runnable run = () -> ServerPrograms.run(her, her.getUUID(), owner.getUUID(),
                new ServerPrograms.Request("sources-" + UUID.randomUUID(), """
                local r = gtk.lookup.recipes("minecraft:stick")
                local machine
                for _, x in ipairs(r.recipes) do
                  if x.category == "gt:press" then machine = x.category_name .. ":" .. x.catalysts[1] end
                end
                local ok, err = pcall(gtm.lookup.recipes, "minecraft:stick")
                return tostring(machine) .. "|" .. tostring(ok) .. "|" .. tostring(err.kind)
                """, "A test program", Modules.of(her.getUUID()), true), ServerSeats.transport(), CallObserver.NONE, () -> { }, result::set);

        steps(helper)
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, seat.seated(), "her seat is not open");
                })
                .thenExecute(run)
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, result.get() != null, "the receipt has not come back");
                })
                .thenExecute(() -> {
                    String said = JsonParser.parseString(result.get().receipt()).getAsJsonObject().get("message")
                            .getAsString();
                    Checks.assertTrue(helper, said.endsWith("returned: Press:gt_press|false|no_function"),
                            "the lookup was not answered by name, or the missing mod's one was not refused: " + said);
                    NumenPlugins.roster().withdraw("gtk");
                    NumenPlugins.roster().withdraw("gtm");
                    seat.leave(owner, her);
                    CompanionFactory.despawn(helper.getLevel().getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 目标模组只在客户端的联动:主人的客户端报到时没报它,她调它当场以 {@code no_function} 失败、说明缺哪个模组,什么也没发给主人的客户端;
     * 她的系统提示里也没有它。报了它之后,同一个调用走到主人的客户端,提示里也有了。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void a_client_only_mods_functions_exist_for_her_only_when_the_owners_client_reports_it(
            GameTestHelper helper) {
        NumenPlayer her = spawnAt(helper, "gametest_padded", new BlockPos(2, 2, 2), false);
        ServerPlayer owner = presentOwner(helper, her, "gametest_pad_owner");
        // 她的主人以名册为准(和模块库、技能库一样):按真实流程把她记进名册,他的客户端坐上她的座位
        OwnerSeat seat = OwnerSeat.sit(her, owner, "gametest_padded");
        AtomicReference<Program.Outcome> refused = new AtomicReference<>();
        AtomicReference<Program.Outcome> answered = new AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, seat.seated(), "her seat is not open");
                })
                .thenExecute(() -> {
                    Checks.assertFalse(helper, com.dwinovo.numen.api.sdk.ApiDocs.namespaces(her.getUUID()).contains("gtcm"),
                            "the plugin list has a client-only mod the owner's client did not report");
                    ServerPrograms.run(her, her.getUUID(), owner.getUUID(), new ServerPrograms.Request(
                            "padless-" + UUID.randomUUID(), "return pcall(gtcm.pad.read)", "A test program", Modules.of(her.getUUID()), true),
                            ServerSeats.transport(), CallObserver.NONE, () -> { }, refused::set);
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, refused.get() != null, "the refusal has not come back"))
                .thenExecute(() -> {
                    String receipt = refused.get().receipt();
                    Checks.assertTrue(helper, receipt.contains("no_function") && receipt.contains("needs the mod gametest_pad_mod on"),
                            "the missing mod was not named: " + receipt);
                    seat.pump();
                    Checks.assertTrue(helper, seat.clientCalls == 0, "a call for a mod the client lacks was sent to it");
                    // 主人的客户端报了它(版本在先,能力在后,到齐才算报到)
                    com.dwinovo.numen.api.owner.Replies.hello(owner, com.dwinovo.numen.api.owner.Presence.PROTOCOL,
                            java.util.Set.of("gtcm"));
                    seat.pump();
                    Checks.assertTrue(helper, com.dwinovo.numen.api.sdk.ApiDocs.namespaces(her.getUUID()).contains("gtcm"),
                            "the plugin list does not have a client-only mod the owner's client reported");
                    ServerPrograms.run(her, her.getUUID(), owner.getUUID(), new ServerPrograms.Request(
                            "padded-" + UUID.randomUUID(), "return gtcm.pad.read()", "A test program", Modules.of(her.getUUID()), true),
                            ServerSeats.transport(), CallObserver.NONE, () -> { }, answered::set);
                })
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, answered.get() != null, "the receipt has not come back");
                })
                .thenExecute(() -> {
                    Checks.assertTrue(helper, seat.clientCalls == 1 && answered.get().receipt().contains("returned: the pad"),
                            "the call did not reach the owner's client: " + answered.get().receipt());
                    seat.leave(owner, her);
                    CompanionFactory.despawn(helper.getLevel().getServer(), her);
                })
                .thenSucceed();
    }

    /**
     * 下行也分片:程序给客户端函数一段 1.5 MB 的文字,反向请求(座位上的一条 {@code client/call})超过一个下行的包(1 MB),真实的
     * {@code NumenNetwork.sendToPlayer} 把它切成片经主人的连接({@code OwnerLine})发出;这里扮主人的客户端,收件箱拼回、
     * 交给客户端执行体,答复经上行回到服务端,程序跑到最后。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scripts")
    public static void a_request_over_one_downward_packet_reaches_the_owners_client_in_fragments(
            GameTestHelper helper) {
        NumenPlayer her = spawnAt(helper, "gametest_big_request", new BlockPos(2, 2, 2), false);
        ServerPlayer owner = presentOwner(helper, her, "gametest_big_request_owner");
        OwnerSeat seat = OwnerSeat.sit(her, owner, "gametest_big_request");
        String text = "z".repeat(Wire.TO_CLIENT.bytes() + Wire.TO_CLIENT.bytes() / 2);
        AtomicReference<Program.Outcome> result = new AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, seat.seated(), "her seat is not open");
                })
                .thenExecute(() -> ServerPrograms.run(her, her.getUUID(), owner.getUUID(),
                        new ServerPrograms.Request("big-" + UUID.randomUUID(),
                                "return gt.gt_client.length([==[" + text + "]==])", "A test program", Modules.of(her.getUUID()), true),
                        ServerSeats.transport(), CallObserver.NONE, () -> { }, result::set))
                .thenWaitUntil(() -> {
                    seat.pump();
                    Checks.assertTrue(helper, result.get() != null, "the receipt has not come back");
                })
                .thenExecute(() -> {
                    String receipt = result.get().receipt();
                    Checks.assertTrue(helper, seat.fragments > 1, "the request did not come down as fragments: " + seat.fragments);
                    Checks.assertTrue(helper, receipt.contains("returned: " + text.length()),
                            "the program did not run to the end with the whole text: " + receipt);
                    seat.leave(owner, her);
                    CompanionFactory.despawn(helper.getLevel().getServer(), her);
                })
                .thenSucceed();
    }

    private static void sample(String what, ToolRun run) {
        Constants.LOG.info("[numen-sample] {} ({} characters of message) -> {}", what,
                JsonParser.parseString(run.receipt()).getAsJsonObject().get("message").getAsString().length(),
                run.receipt());
    }
}
