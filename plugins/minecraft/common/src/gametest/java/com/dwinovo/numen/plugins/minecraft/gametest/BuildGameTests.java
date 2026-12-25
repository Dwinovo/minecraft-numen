package com.dwinovo.numen.plugins.minecraft.gametest;
import com.dwinovo.numen.api.gametest.Checks;

import com.dwinovo.numen.plugins.minecraft.task.build.BuildCompanionTask;
import com.dwinovo.numen.plugins.minecraft.task.build.BuildTaskRecord;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskDispatch;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/** 建造:{@code minecraft.build} 与 {@code minecraft.build_diff}、{@code minecraft.shape} 画的格、材料账、整栋房子。 */
public class BuildGameTests {

    /** 建造批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_build")
    public static void prepareBuildBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 一串交给 {@code minecraft.build} 的圆石格:她、那段程序、目标格。判据由用例自己定。 */
    private record Raised(NumenPlayer companion, ToolRun run, List<BlockPos> cells) {}

    /** 把 {@code cells} 在 {@code anchorRel} 交给 {@code minecraft.build}:rel 出生、按需发圆石。 */
    private static Raised placeCells(GameTestHelper helper, String name, BlockPos spawnRel, BlockPos anchorRel,
                                java.util.function.Function<BlockPos, String> cells, List<BlockPos> relCells,
                                int cobbleStacks) {
        NumenPlayer companion = spawnAt(helper, name, spawnRel, false);
        for (int i = 0; i < cobbleStacks; i++) {
            companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));
        }
        ToolRun run = lua(companion, "minecraft.build(" + cells.apply(helper.absolutePos(anchorRel)) + ")");
        return new Raised(companion, run, relCells.stream().map(helper::absolutePos).toList());
    }

    /** 一个圆石的长方体:{@code sx} 列、{@code sy} 层、{@code sz} 行,最低西北角在落点。 */
    private static java.util.function.Function<BlockPos, String> cobbleBox(int sx, int sy, int sz) {
        return o -> "minecraft.shape.cuboid(" + xyz(o) + ", " + xyz(o.offset(sx - 1, sy - 1, sz - 1)) + "):set(\"cobblestone\")";
    }

    /**
     * 分段施工 + 精确续建:料只给一半,建到没料;补齐后<b>原样再发一次同一个调用</b>,
     * 从断点接上,最终逐格全中。
     *
     * <p>这是整幢图纸能不能盖的前提。满背包顶天两千来块,而一栋房子几千格、上百
     * 种方块——<b>一趟本来就运不完</b>,"料不齐就整批拒绝"等于大房子永远开不了工。
     *
     * <p>之所以分段不留废墟:待建集每一遍都从"图纸与世界当下的差集"重算,已经建
     * 对的格自动跳过。计划不需要存——<b>世界本身就是进度</b>。这条一旦坏掉,续建
     * 会变成在旧墙上叠新墙,所以必须有回归锁。
     */
    /**
     * 素面格落进高草下半格:写下去的邻居更新会把上半截草打碎,不留孤儿草悬在工作台头顶(#63)。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void plain_cell_into_tall_grass_breaks_the_top(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos lower = helper.absolutePos(new BlockPos(6, 2, 6));
        level.setBlock(lower, Blocks.TALL_GRASS.defaultBlockState(), 3);
        level.setBlock(lower.above(), Blocks.TALL_GRASS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.DOUBLE_BLOCK_HALF,
                        net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
        NumenPlayer companion = spawnAt(helper, "gametest_mower", new BlockPos(4, 2, 6), false);
        companion.getInventory().add(new ItemStack(Items.CRAFTING_TABLE, 1));
        var ctx = TaskDispatch.ctx("gametest-tallgrass", companion);
        TaskDispatch.setTask(companion, buildJob(ctx.toolCallId(), ctx.deadline(4000L),
                List.of(new BuildTaskRecord.Target(Blocks.CRAFTING_TABLE, Items.CRAFTING_TABLE,
                        lower, "crafting_table")), true));
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, level.getBlockState(lower).is(Blocks.CRAFTING_TABLE), "工作台没放上");
            Checks.assertTrue(helper, !level.getBlockState(lower.above()).is(Blocks.TALL_GRASS),
                    "孤儿草还悬在工作台头顶: " + level.getBlockState(lower.above()));
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 方向 → 栅栏臂属性(CrossCollisionBlock 的映射表是 protected,用公开常量自建)。 */
    private static net.minecraft.world.level.block.state.properties.BooleanProperty fenceArm(
            net.minecraft.core.Direction d) {
        return switch (d) {
            case NORTH -> net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH;
            case SOUTH -> net.minecraft.world.level.block.state.properties.BlockStateProperties.SOUTH;
            case EAST -> net.minecraft.world.level.block.state.properties.BlockStateProperties.EAST;
            case WEST -> net.minecraft.world.level.block.state.properties.BlockStateProperties.WEST;
            default -> throw new IllegalArgumentException(String.valueOf(d));
        };
    }

    /**
     * 栅栏连接:写下去的邻居更新让栅栏按真实邻居算好连接形状——三根一排,中间那根必须向两侧邻居伸臂。
     * 方向按坐标差现算,不咬绝对东西(结构旋转免疫)。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void volume_fences_connect_after_build(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_fencer", new BlockPos(7, 2, 6), false);
        List<BuildTaskRecord.Target> targets = new ArrayList<>();
        for (int x = 6; x <= 8; x++) {
            targets.add(new BuildTaskRecord.Target(Blocks.OAK_FENCE, Items.OAK_FENCE,
                    helper.absolutePos(new BlockPos(x, 2, 8)), "oak_fence"));
        }
        companion.getInventory().add(new ItemStack(Items.OAK_FENCE, 3));
        var ctx = TaskDispatch.ctx("gametest-fence-row", companion);
        TaskDispatch.setTask(companion, buildJob(ctx.toolCallId(), ctx.deadline(4000L),
                targets, true));
        BlockPos mid = helper.absolutePos(new BlockPos(7, 2, 8));
        BlockPos west = helper.absolutePos(new BlockPos(6, 2, 8));
        BlockPos east = helper.absolutePos(new BlockPos(8, 2, 8));
        succeedWhen(helper, () -> {
            BlockState m = level.getBlockState(mid);
            Checks.assertTrue(helper, m.is(Blocks.OAK_FENCE), "中间那格不是栅栏");
            for (BlockPos nb : new BlockPos[]{west, east}) {
                var d = net.minecraft.core.Direction.getNearest(
                        nb.getX() - mid.getX(), 0, nb.getZ() - mid.getZ(), net.minecraft.core.Direction.NORTH);
                var prop = fenceArm(d);
                Checks.assertTrue(helper, m.getValue(prop), "中间栅栏没向 " + d + " 伸臂: " + m);
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 边界贴旧墙:世界里已有的栅栏,新栅栏要伸手去贴,旧的也要伸回来。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void built_fence_grabs_existing_neighbour(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(new BlockPos(6, 2, 6), Blocks.OAK_FENCE);
        NumenPlayer companion = spawnAt(helper, "gametest_edger", new BlockPos(7, 2, 4), false);
        BlockPos oldPos = helper.absolutePos(new BlockPos(6, 2, 6));
        BlockPos newPos = helper.absolutePos(new BlockPos(7, 2, 6));
        List<BuildTaskRecord.Target> targets = List.of(
                new BuildTaskRecord.Target(Blocks.OAK_FENCE, Items.OAK_FENCE,
                        newPos, "oak_fence"));
        companion.getInventory().add(new ItemStack(Items.OAK_FENCE, 1));
        var ctx = TaskDispatch.ctx("gametest-fence-edge", companion);
        TaskDispatch.setTask(companion, buildJob(ctx.toolCallId(), ctx.deadline(4000L),
                targets, true));
        succeedWhen(helper, () -> {
            BlockState built = level.getBlockState(newPos);
            BlockState old = level.getBlockState(oldPos);
            Checks.assertTrue(helper, built.is(Blocks.OAK_FENCE), "新栅栏没立起来");
            var toOld = net.minecraft.core.Direction.getNearest(
                    oldPos.getX() - newPos.getX(), 0, oldPos.getZ() - newPos.getZ(), net.minecraft.core.Direction.NORTH);
            Checks.assertTrue(helper, built.getValue(
                    fenceArm(toOld)),
                    "新栅栏没伸手贴旧邻居: " + built);
            Checks.assertTrue(helper, old.getValue(
                    fenceArm(toOld.getOpposite())),
                    "旧栅栏没伸回来: " + old);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 让路的四档:每一档让到什么程度。
     *
     * <p>当前工具层只发最高和最低两档,中间两档走不到——<b>正因为走不到才要测</b>,
     * 不然等图纸层把档位开放给玩家时,它们已经烂了而没人知道。
     *
     * <p>"软"用 {@code canBeReplaced()} 判(草、花、雪层、火):原版自己判断"能不能
     * 直接盖上去"用的就是它,不必另立一套近似判据。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void replace_modes_let_through_what_they_say(GameTestHelper helper) {
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState soft = Blocks.SHORT_GRASS.defaultBlockState();
        BlockState solid = Blocks.STONE.defaultBlockState();
        BlockState torch = Blocks.TORCH.defaultBlockState();

        record Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode mode, BlockState current,
                   BlockState desired, boolean want, String why) {}
        for (Row row : List.of(
                // 最低档:只往空地和软方块上补,既有建筑一格不碰,也不清空
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.DONT_REPLACE, air, solid, true,
                        "empty ground is always fair game"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.DONT_REPLACE, soft, solid, true,
                        "grass is replaceable, vanilla lets you build straight over it"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.DONT_REPLACE, solid, solid, false,
                        "this mode exists so an existing building is never touched"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.DONT_REPLACE, solid, air, false,
                        "no mode below the top one clears anything"),
                // 中档:实心可以压实心,但细软件不能顶掉墙
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_SOLID, solid, solid, true,
                        "structure may push through structure"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_SOLID, solid, torch, false,
                        "a torch must not knock out a wall"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_SOLID, soft, torch, true,
                        "but it may go where there was only grass"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_SOLID, solid, air, false,
                        "still no clearing"),
                // 高档:挡路的一律顶掉,但空气格只当"不管这一格"
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_ANY, solid, torch, true,
                        "anything in the way gives way"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_ANY, solid, air, false,
                        "an air cell here means 'leave this one alone', not 'dig it out'"),
                // 顶档:连该空的地方也挖空
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_EMPTY, solid, air, true,
                        "this is the mode where an air cell is a dig order"),
                new Row(com.dwinovo.numen.plugins.minecraft.task.build.ReplaceMode.REPLACE_EMPTY, solid, torch, true,
                        "and everything else gives way too"))) {
            boolean got = row.mode().allows(row.current(), row.desired());
            Checks.assertTrue(helper, got == row.want(), row.mode() + ": " + row.why()
                    + " — expected " + row.want() + ", got " + got);
        }
        helper.succeed();
    }

    /** 当场回的那一行必须成功,否则把回执原样报出来。 */
    private static void requireOk(ToolRun run) {
        if (!run.succeeded()) {
            throw com.dwinovo.numen.api.gametest.Checks.failure("not accepted: " + run.reply());
        }
    }

    /**
     * 被外力挪进要盖的格里:一块 8×8 的圆石平台放到一半,她被推进还没放的一格里;轮到那一格时她自己走出来再放,一遍放齐。
     */
    @GameTest(template = "floor20", timeoutTicks = 600, batch = "numen_build")
    public static void build_finishes_the_cells_she_was_pushed_into(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Raised build = placeCells(helper, "gametest_shoved", new BlockPos(2, 2, 2), new BlockPos(8, 2, 8),
                cobbleBox(8, 1, 8), boxCells(new BlockPos(8, 2, 8), 8, 1, 8, false), 1);
        BlockPos[] shovedInto = {null};
        helper.onEachTick(() -> {
            if (shovedInto[0] != null
                    || build.cells().stream().filter(c -> level.getBlockState(c).is(Blocks.COBBLESTONE)).count() < 5) {
                return;
            }
            // 挑离她最远、还是空气的那格,把她整个人挪进去——脚就踩在自己要放的那格里
            BlockPos feet = build.companion().blockPosition();
            BlockPos target = null;
            for (BlockPos cell : build.cells()) {
                if (level.getBlockState(cell).isAir()
                        && (target == null || cell.distSqr(feet) > target.distSqr(feet))) {
                    target = cell;
                }
            }
            if (target == null) {
                return;
            }
            build.companion().teleportTo(target.getX() + 0.5, target.getY(), target.getZ() + 0.5);
            shovedInto[0] = target;
        });
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, shovedInto[0] != null, "she was never pushed in - the case did not run");
            Checks.assertTrue(helper, build.run().done(), "the build has not finished");
            for (BlockPos cell : build.cells()) {
                Checks.assertTrue(helper, level.getBlockState(cell).is(Blocks.COBBLESTONE),
                        "structure incomplete at " + cell.toShortString() + ": " + build.run().outcome());
            }
            CompanionFactory.despawn(level.getServer(), build.companion());
        });
    }

    // ---- 当场的一次放:小活不演、站着清与换、缺格清单 ----

    /**
     * 生存模式下要放的格里立着别的方块:{@code minecraft.build} 只放不挖,一行三格的空气当场拒,说这三格要先挖开、
     * 给出挖的那一行;照着用 {@code minecraft.dig} 挖掉——真挖(徒手挖一块泥土要十五刻),再走到掉下来的泥土跟前把它们捡回包里。
     */
    @GameTest(template = "floor16", timeoutTicks = 276, batch = "numen_build")
    public static void survival_build_digs_out_what_must_go(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> dirt = List.of(helper.absolutePos(new BlockPos(8, 2, 8)), helper.absolutePos(new BlockPos(9, 2, 8)),
                helper.absolutePos(new BlockPos(10, 2, 8)));
        for (BlockPos pos : dirt) {
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
        NumenPlayer companion = spawnAt(helper, "gametest_clearer", new BlockPos(9, 2, 6), false);
        long[] sentAt = {0};
        ToolRun[] runs = {null, null};
        steps(helper)
                .thenExecute(() -> runs[0] = lua(companion, "minecraft.build(minecraft.shape.line({" + xyz(dirt.get(0)) + ", "
                        + xyz(dirt.get(2)) + "}, \"air\"))"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[0].done(), "the build has not replied"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, runs[0].refused() && runs[0].outcome().contains("3 cell(s) hold another block that "
                                    + "must be dug out first") && runs[0].outcome().contains("minecraft.dig("),
                            "the build did not refuse and point at minecraft.dig: " + runs[0].outcome());
                    Checks.assertTrue(helper, dirt.stream().allMatch(p -> level.getBlockState(p).is(Blocks.DIRT)),
                            "a refused build touched the dirt");
                    sentAt[0] = helper.getTick();
                    runs[1] = lua(companion, "local r = minecraft.dig(" + xyz(dirt.get(0)) + ", " + xyz(dirt.get(1)) + ", "
                            + xyz(dirt.get(2)) + ")\nfor _, item in ipairs(r.on_ground) do pcall(minecraft.walk, item) end");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[1].receipt() != null, "the dig has not finished"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIRT) == 3,
                        "the dug dirt did not end up in her pack: " + companion.getInventory().countItem(Items.DIRT)
                                + "; " + runs[1].receipt()))
                .thenExecute(() -> {
                    long took = helper.getTick() - sentAt[0];
                    Checks.assertTrue(helper, runs[1].ranToTheEnd(), "the dig did not clear the three cells: " + runs[1].receipt());
                    for (BlockPos pos : dirt) {
                        Checks.assertTrue(helper, level.getBlockState(pos).isAir(), "dirt still stands at " + pos.toShortString());
                    }
                    Checks.assertTrue(helper, took >= 3 * 15, "three blocks of dirt went in " + took + " ticks — not dug by hand");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 创造模式直接替换:原版创造一下就碎。一行三块泥土上放一行石头,另一行三块泥土上放一行空气({@code minecraft.shape.line})——
     * 她站在两行中间,几刻之内一行成了石头、一行成了空气,地上没有掉落物;回执说换了三格、清了三格。创造免耗材:背包从头到尾是空的。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void creative_build_replaces_what_stands_there_at_once(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> toStone = new ArrayList<>();
        List<BlockPos> toAir = new ArrayList<>();
        for (int x = 8; x <= 10; x++) {
            toStone.add(helper.absolutePos(new BlockPos(x, 2, 6)));
            toAir.add(helper.absolutePos(new BlockPos(x, 2, 10)));
        }
        for (BlockPos pos : toStone) {
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
        for (BlockPos pos : toAir) {
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
        }
        NumenPlayer companion = spawnAt(helper, "gametest_creator", new BlockPos(9, 2, 8), true);
        ToolRun[] runs = {null, null};
        steps(helper)
                .thenExecute(() -> runs[0] = lua(companion, "minecraft.build(minecraft.shape.line({" + xyz(toStone.get(0)) + ", "
                        + xyz(toStone.get(2)) + "}, \"stone\"))"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[0].done(), "the stone line has not finished"))
                .thenExecute(() -> runs[1] = lua(companion, "minecraft.build(minecraft.shape.line({" + xyz(toAir.get(0)) + ", "
                        + xyz(toAir.get(2)) + "}, \"air\"))"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[1].done(), "the air line has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, runs[0].succeeded() && runs[0].outcome().contains("3 replacing what stood there"),
                            "the stone line did not replace the dirt: " + runs[0].outcome());
                    Checks.assertTrue(helper, runs[1].succeeded() && runs[1].outcome().contains("cleared 3"),
                            "the air line did not clear the dirt: " + runs[1].outcome());
                    for (BlockPos pos : toStone) {
                        Checks.assertTrue(helper, level.getBlockState(pos).is(Blocks.STONE), "no stone at " + pos.toShortString());
                    }
                    for (BlockPos pos : toAir) {
                        Checks.assertTrue(helper, level.getBlockState(pos).isAir(), "dirt still stands at " + pos.toShortString());
                    }
                    long drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(9, 2, 8))).inflate(6)).size();
                    Checks.assertTrue(helper, drops == 0, drops + " drop(s) lie around after a creative build");
                    Checks.assertTrue(helper, companion.getInventory().isEmpty(),
                            "a free-material build touched her empty inventory");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 要放的格里两朵虞美人落在石头上:原版不让它们立在那儿。一次放里先放下石头,再轮到虞美人,它们问方块自己站不站得住,
     * 排到队尾重试一次仍站不住,就放弃;这不是失败,回执的 {@code unplaced} 把两朵归在 {@code nothing_holds_it} 下,说明点出是虞美人、
     * 在哪两格、周围是什么。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void cells_vanilla_will_not_hold_are_reported_one_by_one(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_unheld", new BlockPos(9, 2, 6), true);
        BlockPos o = helper.absolutePos(new BlockPos(8, 2, 8));
        BlockPos first = o.offset(0, 1, 0);
        BlockPos second = o.offset(2, 1, 0);
        String place = "minecraft.build(minecraft.shape.line({" + xyz(o) + ", " + xyz(o.offset(2, 0, 0))
                + "}, \"stone\"):union({{name = \"poppy\", pos = " + xyz(first) + "}, {name = \"poppy\", pos = "
                + xyz(second) + "}}))";
        ToolRun build = lua(companion, place);

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "the build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "a partly built design is not a failure: " + build.outcome());
            var group = build.result(BuildCompanionTask.Placed.class).unplaced();
            Checks.assertTrue(helper, group.size() == 1 && group.get(0).kind().equals("nothing_holds_it") && group.get(0).cells() == 2,
                    "the two flowers are not one group of nothing_holds_it: " + group);
            String says = group.get(0).says();
            Checks.assertTrue(helper, says.contains("poppy at " + first.getX() + "," + first.getY() + "," + first.getZ())
                            && says.contains("poppy at " + second.getX() + "," + second.getY() + "," + second.getZ())
                            && says.contains("down ") && says.contains("is stone"),
                    "the sentence does not name both flowers, where they are, and the stone under them: " + says);
            Checks.assertTrue(helper, level.getBlockState(o).is(Blocks.STONE), "the stone under them was not built");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 一份格里有石头也有水:石头放好,水格不放,{@code place} 不整份拒掉;回执 {@code liquid} 一类把三种情形各数出来(要放的水两格、
     * 含水的楼梯一格去掉了水),世界里没有多出水。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void liquid_cells_are_reported_and_the_rest_of_the_design_goes_in(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_liquid", new BlockPos(9, 2, 6), true);
        BlockPos o = helper.absolutePos(new BlockPos(8, 2, 8));
        String place = "minecraft.build({{name = \"stone\", pos = " + xyz(o) + "}, {name = \"stone\", pos = " + xyz(o.east())
                + "}, {name = \"water\", pos = " + xyz(o.south()) + "}, {name = \"water\", pos = " + xyz(o.south().east())
                + "}, {name = \"oak_stairs[waterlogged=true]\", pos = " + xyz(o.east(2)) + "}})";
        ToolRun build = lua(companion, place);

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "the build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "liquid cells must not fail the whole design: " + build.outcome());
            var groups = build.result(BuildCompanionTask.Placed.class).unplaced();
            Checks.assertTrue(helper, groups.size() == 1 && groups.get(0).kind().equals("liquid") && groups.get(0).cells() == 3,
                    "the two water cells and the dry stairs are one liquid group: " + groups);
            String says = groups.get(0).says();
            Checks.assertTrue(helper, says.contains("2 cell(s): the design wants water or lava there")
                            && says.contains("1 cell(s): the block was placed without the water it holds"),
                    "the sentence counts each kind: " + says);
            Checks.assertTrue(helper, groups.get(0).hint().orElse("").contains("minecraft.use_block"), "the hint names the bucket");
            Checks.assertTrue(helper, level.getBlockState(o).is(Blocks.STONE) && level.getBlockState(o.east()).is(Blocks.STONE)
                            && level.getBlockState(o.east(2)).is(Blocks.OAK_STAIRS), "the rest of the design stands");
            Checks.assertTrue(helper, level.getBlockState(o.south()).isAir() && level.getBlockState(o.south().east()).isAir()
                            && level.getFluidState(o.east(2)).isEmpty(), "no water appeared");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * drain 交回的格(水换成空气)交给 {@code place}:她手挖不掉水,三格水都归 {@code liquid},不整份失败,水还在;{@code diff} 把它们单列,
     * 不算在还剩的格与材料里。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void liquid_cells_from_drain_are_left_for_the_player(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_drained", new BlockPos(9, 2, 6), true);
        BlockPos o = helper.absolutePos(new BlockPos(8, 2, 8));
        for (int i = 0; i < 3; i++) {
            level.setBlock(o.east(i), Blocks.WATER.defaultBlockState(), 2);
        }
        String drained = "minecraft.shape.drain(" + xyz(o.east()) + ", 2)";
        ToolRun diff = lua(companion, "return minecraft.build_diff(" + drained + ")");
        Checks.assertTrue(helper, diff.ranToTheEnd(), "diff failed: " + diff.receipt());
        var got = diff.data().getAsJsonObject("returned");
        Checks.assertTrue(helper, got.get("liquid").getAsInt() == 3 && got.get("left").getAsInt() == 0 && got.get("skipped").getAsInt() == 0
                        && (got.get("materials").toString().equals("[]") || got.get("materials").toString().equals("{}")),
                "diff lists the water on its own: " + got);
        ToolRun build = lua(companion, "minecraft.build(" + drained + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "draining must not fail the call: " + build.outcome());
            var groups = build.result(BuildCompanionTask.Placed.class).unplaced();
            Checks.assertTrue(helper, groups.size() == 1 && groups.get(0).kind().equals("liquid") && groups.get(0).cells() == 3,
                    "the three water cells are one liquid group: " + groups);
            Checks.assertTrue(helper, level.getBlockState(o).is(Blocks.WATER) && level.getBlockState(o.east(2)).is(Blocks.WATER),
                    "she does not drain by hand: the water is still there");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 放下一格会让原版按邻居重算,把旁边一格原版托不住的(安山岩上的粉红花簇)带掉:这一次放下了石头,就是做成了——
     * {@code minecraft.build} 不因为被带掉的花簇当失败收场;花簇的事回执另说。花簇先摆在场景里(原版的放置规则不让它放上去)。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void a_pass_that_places_a_cell_is_not_failed_for_the_neighbour_it_knocks_out(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_knocker", new BlockPos(4, 2, 6), false);
        companion.getInventory().add(new ItemStack(Items.PINK_PETALS, 4));
        companion.getInventory().add(new ItemStack(Items.STONE, 4));
        BlockPos petals = helper.absolutePos(new BlockPos(6, 2, 6));
        BlockPos stone = petals.east();
        level.setBlockAndUpdate(petals.below(), Blocks.ANDESITE.defaultBlockState());
        level.setBlock(petals, Blocks.PINK_PETALS.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS);
        String flower = "{name = \"pink_petals\", pos = " + xyz(petals) + "}";
        String cells = "{" + flower + ", {name = \"stone\", pos = " + xyz(stone) + "}}";
        AtomicReference<ToolRun> second = new AtomicReference<>();

        steps(helper)
                .thenExecute(() -> second.set(lua(companion, "minecraft.build(" + cells + ")")))
                .thenWaitUntil(() -> Checks.assertTrue(helper, second.get().receipt() != null, "the placement has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, second.get().succeeded() && level.getBlockState(stone).is(Blocks.STONE),
                            "a pass that placed the stone was failed for the petals it knocked out: " + second.get().reply());
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    // ---- 从脚本入口:minecraft.build、diff 与建成的房子 ----

    /**
     * 放一格工作台:生存按格扣料;派下的活叫那个函数的名字。一格的放是一个动作:几刻之内放完收工,
     * 她站在原地不绕圈。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void build_place_puts_one_block_down_now(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_placer", new BlockPos(4, 2, 6), false);
        companion.getInventory().add(new ItemStack(Items.CRAFTING_TABLE));
        BlockPos at = helper.absolutePos(new BlockPos(6, 2, 6));
        long[] sentAt = {0};
        Vec3[] from = {null};
        ToolRun[] place = {null};
        steps(helper)
                .thenExecute(() -> {
                    sentAt[0] = helper.getTick();
                    from[0] = companion.position();
                    place[0] = lua(companion, "minecraft.build({{name = \"crafting_table\", pos = " + xyz(at) + "}})");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, place[0].done(), "the build place has not finished"))
                .thenExecute(() -> {
                    long took = helper.getTick() - sentAt[0];
                    Checks.assertTrue(helper, place[0].task() != null && place[0].task().getToolName().equals("minecraft.build"),
                            "the placement is not named after the command: " + place[0].reply());
                    Checks.assertTrue(helper, place[0].succeeded(), "place failed: " + place[0].outcome());
                    Checks.assertTrue(helper, level.getBlockState(at).is(Blocks.CRAFTING_TABLE), "no crafting table at the cell");
                    Checks.assertTrue(helper, companion.getInventory().countItem(Items.CRAFTING_TABLE) == 0,
                            "the crafting table was not taken from her inventory");
                    Checks.assertTrue(helper, took <= 20, "a one-cell build place took " + took + " ticks");
                    double moved = Math.hypot(companion.getX() - from[0].x, companion.getZ() - from[0].z);
                    Checks.assertTrue(helper, moved < 0.5, "she walked " + moved + " blocks for a one-cell build place");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 要盖的样子已经立在那儿就不是一件活:{@code minecraft.build} 不派活,当场交回一份全是零的账(要盖零格、还差零格)。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void placing_what_already_stands_dispatches_nothing(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_idle_builder", new BlockPos(2, 2, 2), false);
        BlockPos at = helper.absolutePos(new BlockPos(6, 2, 6));
        helper.getLevel().setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        ToolRun build = lua(companion, "minecraft.build({{name = \"stone\", pos = " + xyz(at) + "}})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.task() == null, "a building that already stands was dispatched");
            Checks.assertTrue(helper, build.succeeded() && Long.valueOf(0).equals(build.field("requested"))
                            && Long.valueOf(0).equals(build.field("left")) && Long.valueOf(0).equals(build.field("placed")),
                    "the reply does not say nothing is left to build: " + build.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 要盖的格离她十几格远:她走到跟前才放第一块,放的时候离每一块水平都不超过五格;九格圆石放齐,按格扣,回执说她现在站在哪。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_build")
    public static void far_cells_are_placed_after_walking_up_to_them(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_far_builder", new BlockPos(1, 2, 1), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 9));
        BlockPos o = helper.absolutePos(new BlockPos(11, 2, 11));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cuboid(" + xyz(o) + ", " + xyz(o.offset(2, 0, 2))
                + "):set(\"cobblestone\"))");
        List<BlockPos> seen = new ArrayList<>();
        String[] tooFar = {null};
        helper.onEachTick(() -> BlockPos.betweenClosedStream(o, o.offset(2, 0, 2)).map(BlockPos::immutable)
                .filter(p -> !seen.contains(p) && level.getBlockState(p).is(Blocks.COBBLESTONE)).forEach(p -> {
                    seen.add(p);
                    double away = Math.hypot(p.getX() + 0.5 - companion.getX(), p.getZ() + 0.5 - companion.getZ());
                    // 五格按脚所在的格量;她在格里站偏一点,按身体位置量最多多出不到一格
                    if (away > 6 && tooFar[0] == null) {
                        tooFar[0] = p.toShortString() + " was placed from " + away + " blocks away";
                    }
                }));

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "minecraft.build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "building a far spot failed: " + build.outcome());
            var result = build.result(BuildCompanionTask.Placed.class);
            Checks.assertTrue(helper, seen.size() == 9 && result.placed() == 9
                            && companion.getInventory().countItem(Items.COBBLESTONE) == 0,
                    "the nine cells were not all placed, or the cobblestone does not match: " + build.outcome());
            Checks.assertTrue(helper, tooFar[0] == null, String.valueOf(tooFar[0]));
            Checks.assertTrue(helper, result.at().isPresent() && result.at().get().distManhattan(companion.blockPosition()) <= 1,
                    "the receipt does not say where she stands: " + result.at() + ", she is at " + companion.blockPosition());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 走不到工地跟前:她关在石头围起来的一格里,要盖的格在外面。没有路不是停工的理由:从站着的地方放齐,她没动围墙、没挪地方,
     * 回执说清是隔着放的。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_build")
    public static void cells_she_cannot_walk_up_to_are_placed_from_where_she_stands(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos cage = new BlockPos(2, 2, 2);
        List<BlockPos> bars = new ArrayList<>();
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            bars.add(cage.relative(side));
            bars.add(cage.relative(side).above());
        }
        bars.add(cage.above(2));
        bars.forEach(p -> helper.setBlock(p, Blocks.STONE));
        NumenPlayer companion = spawnAt(helper, "gametest_caged_builder", cage, false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 9));
        BlockPos o = helper.absolutePos(new BlockPos(11, 2, 11));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cuboid(" + xyz(o) + ", " + xyz(o.offset(2, 0, 2))
                + "):set(\"cobblestone\"))");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "minecraft.build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "building from inside the cage failed: " + build.outcome());
            Checks.assertTrue(helper, BlockPos.betweenClosedStream(o, o.offset(2, 0, 2))
                    .allMatch(p -> level.getBlockState(p).is(Blocks.COBBLESTONE)), "not all placed: " + build.outcome());
            bars.forEach(p -> helper.assertBlockPresent(Blocks.STONE, p));
            Checks.assertTrue(helper, companion.blockPosition().equals(helper.absolutePos(cage)), "she left the cage");
            Checks.assertTrue(helper, build.task().getResult().message().contains("could not walk up to all of it"),
                    "the receipt does not say it was placed from afar: " + build.task().getResult().message());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 盖好的门是关着的:一道横贯场地的墙正中一扇门,两格高的墙砌好之后那头还有一格要放,过去的路只有这扇门。她不从自己刚装的门里走,那一格
     * 照样放好,门按图纸关着。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = "numen_build")
    public static void she_does_not_walk_through_the_door_she_just_built(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_porter", new BlockPos(8, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 32));
        companion.getInventory().add(new ItemStack(Items.OAK_DOOR));
        BlockPos door = helper.absolutePos(new BlockPos(8, 2, 7));
        BlockPos beyond = helper.absolutePos(new BlockPos(8, 3, 14));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cuboid(" + at(helper, new BlockPos(1, 2, 7)) + ", "
                + at(helper, new BlockPos(14, 3, 7)) + "):set(\"cobblestone\"):union({{name = \"oak_door[facing=south]\", pos = "
                + xyz(door) + "}, {name = \"cobblestone\", pos = " + xyz(beyond) + "}}))");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "minecraft.build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "build failed: " + build.outcome());
            Checks.assertTrue(helper, level.getBlockState(beyond).is(Blocks.COBBLESTONE), "the cell beyond the wall is missing: "
                    + build.outcome());
            BlockState hung = level.getBlockState(door);
            Checks.assertTrue(helper, hung.is(Blocks.OAK_DOOR) && !hung.getValue(
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN),
                    "the door is not there or was left open: " + hung);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 站在要盖的地方中间开工:一块 9×9 的平台,她正站在正中那一格。周围放完、最后从那一格里走出来把它补上,一格不缺。
     */
    @GameTest(template = "floor16", timeoutTicks = 500, batch = "numen_build")
    public static void a_platform_she_stands_in_the_middle_of_is_finished(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Raised build = placeCells(helper, "gametest_middle", new BlockPos(7, 2, 7), new BlockPos(3, 2, 3),
                cobbleBox(9, 1, 9), boxCells(new BlockPos(3, 2, 3), 9, 1, 9, false), 2);
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.run().done(), "the build has not finished");
            for (BlockPos cell : build.cells()) {
                Checks.assertTrue(helper, level.getBlockState(cell).is(Blocks.COBBLESTONE),
                        "structure incomplete at " + cell.toShortString() + ": " + build.run().outcome());
            }
            CompanionFactory.despawn(level.getServer(), build.companion());
        });
    }

    /**
     * 生存模式,照模型的写法画好再开工:一圈两格高的圆石墙,再在南墙正中装一扇门(合起来时门盖掉墙的那一格)。
     * 墙一格不缺,门的上下两半都在,圆石按格扣。
     */
    @GameTest(template = "floor16", timeoutTicks = 459, batch = "numen_build")
    public static void walls_with_a_door_are_built_at_a_spot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_waller", new BlockPos(6, 2, 9), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 32));
        companion.getInventory().add(new ItemStack(Items.OAK_DOOR));
        BlockPos min = helper.absolutePos(new BlockPos(5, 2, 5));
        BlockPos max = helper.absolutePos(new BlockPos(7, 3, 7));
        BlockPos door = helper.absolutePos(new BlockPos(6, 2, 7));
        // 门只写下半格:另一半由原版的放置回调自己补,和图纸那条入口同一条纪律
        ToolRun build = lua(companion, "local walls = minecraft.shape.layer(" + xyz(min) + ", {\"###\", \"#.#\", \"###\"}, "
                + "{[\"#\"] = \"cobblestone\"})\n"
                + "minecraft.build(walls:union(walls:shift(0, 1, 0)):union({{name = \"oak_door[facing=south]\", pos = "
                + xyz(door) + "}}))");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done(), "build has not finished");
            Checks.assertTrue(helper, build.succeeded(), "build failed: " + build.outcome());
            for (int x = min.getX(); x <= max.getX(); x++) {
                for (int z = min.getZ(); z <= max.getZ(); z++) {
                    boolean ring = x == min.getX() || x == max.getX() || z == min.getZ() || z == max.getZ();
                    for (int y = min.getY(); y <= max.getY(); y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (p.getX() == door.getX() && p.getZ() == door.getZ()) {
                            Checks.assertTrue(helper, level.getBlockState(p).is(Blocks.OAK_DOOR),
                                    "the door is not at " + p.toShortString());
                        } else if (ring) {
                            Checks.assertTrue(helper, level.getBlockState(p).is(Blocks.COBBLESTONE),
                                    "the wall is missing at " + p.toShortString());
                        } else {
                            Checks.assertTrue(helper, level.getBlockState(p).isAir(), "the inside is not clear at "
                                    + p.toShortString());
                        }
                    }
                }
            }
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.COBBLESTONE) == 32 - 14
                            && companion.getInventory().countItem(Items.OAK_DOOR) == 0,
                    "the materials spent do not match the cells built");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 生存模式料不够:有料的格放、缺的不放,回执如实说缺什么、多少;她手上的圆石一块不剩(都放了出去),放了几格就是几块。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void cells_short_of_materials_place_what_is_paid_for_and_say_what_is_missing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_skint", new BlockPos(2, 2, 2), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 3));
        BlockPos o = helper.absolutePos(new BlockPos(6, 2, 6));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cuboid(" + xyz(o) + ", " + xyz(o.offset(2, 0, 2))
                + "):set(\"cobblestone\"))");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "a partly paid build is not a failure: " + build.outcome());
            var result = build.result(BuildCompanionTask.Placed.class);
            Checks.assertTrue(helper, BlockPos.betweenClosedStream(o, o.offset(2, 0, 2))
                            .filter(p -> level.getBlockState(p).is(Blocks.COBBLESTONE)).count() == 3
                            && companion.getInventory().countItem(Items.COBBLESTONE) == 0,
                    "she should have placed exactly the three cells her stock paid for: " + build.outcome());
            Checks.assertTrue(helper, result.unplaced().size() == 1 && result.unplaced().get(0).kind().equals("short_of_material")
                            && result.unplaced().get(0).cells() == 6
                            && result.unplaced().get(0).says().contains("cobblestone"),
                    "the six she could not pay for are not reported as short of cobblestone: " + result.unplaced());
            Checks.assertTrue(helper, result.stillShort().isPresent() && result.stillShort().get().contains("cobblestone"),
                    "the receipt does not say what is still short: " + result.stillShort());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 干着干着断料,要<b>当场</b>认账,不是溜达一圈再说。开工时料是够的,头一刻放下三十格后背包被人清空(她付不起剩下的格):接着
     * 就带着回执收场(不是失败),要快(给一个远大于"当场"的刻数上限),回执把剩下的格归在缺料下,并说清还要凑什么。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void running_out_of_materials_is_reported_at_once(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_starve", new BlockPos(7, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.STONE, 60));
        List<BuildTaskRecord.Target> targets = new ArrayList<>();
        for (int x = 3; x <= 12; x++) {
            for (int z = 6; z <= 11; z++) {
                targets.add(new BuildTaskRecord.Target(Blocks.STONE, Items.STONE,
                        helper.absolutePos(new BlockPos(x, 2, z)), "stone"));
            }
        }
        var ctx = TaskDispatch.ctx("gametest-starve", companion);
        var rec = buildJob(ctx.toolCallId(), ctx.deadline(6000L), targets, true);
        TaskDispatch.setTask(companion, rec);

        long[] startTick = {level.getGameTime()};
        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, rec.placed() >= 2,
                        "she should have laid a couple of stones by now, placed=" + rec.placed()))
                .thenExecute(() -> {
                    var inv = companion.getInventory();
                    for (int i = 0; i < inv.getContainerSize(); i++) {
                        if (inv.getItem(i).is(Items.STONE)) {
                            inv.setItem(i, ItemStack.EMPTY);
                        }
                    }
                    startTick[0] = level.getGameTime();
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, 
                        rec.getState() == com.dwinovo.numen.api.task.TaskState.SUCCESS,
                        "the task should have come back with its receipt by now, state=" + rec.getState()))
                .thenExecute(() -> {
                    long spent = level.getGameTime() - startTick[0];
                    Checks.assertTrue(helper, spent <= 120,
                            "running out should be reported at once, but it took " + spent
                                    + " ticks after the stock was gone — she was wandering");
                    var receipt = (BuildCompanionTask.Placed) rec.getResult().value();
                    Checks.assertTrue(helper, receipt.unplaced().stream().anyMatch(g -> g.kind().equals("short_of_material"))
                                    && receipt.stillShort().isPresent(),
                            "the reason must be materials and must say what to gather, got: "
                                    + receipt.unplaced() + " / " + receipt.stillShort());
                })
                .thenSucceed();
    }

    /**
     * 把她放的一格 A 换成 B:生存模式下先 {@code minecraft.dig} 拆那块石头(没主人的方块,出厂设置放行)、再
     * {@code minecraft.build} 放玻璃({@code place(!hazard_item)}),主人在场,全程一张卡都不弹。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void swapping_a_block_she_placed_asks_nobody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_swapper", new BlockPos(5, 2, 7), false);
        // 生存换一格是先把原来那块挖掉:石头要镐才挖得下
        companion.getInventory().add(new ItemStack(Items.WOODEN_PICKAXE));
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_patron");
        companion.getInventory().add(new ItemStack(Items.STONE));
        companion.getInventory().add(new ItemStack(Items.GLASS));
        boolean[] asked = new boolean[1];
        helper.onEachTick(() -> asked[0] |= com.dwinovo.numen.api.permission.ConsentDesk.of(companion).pending() != null);
        BlockPos o = helper.absolutePos(new BlockPos(7, 2, 7));
        String stone = "{{name = \"stone\", pos = " + xyz(o) + "}}";
        String glass = "{{name = \"glass\", pos = " + xyz(o) + "}}";
        AtomicReference<ToolRun> run = new AtomicReference<>(lua(companion, "minecraft.build(" + stone + ")"));

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, run.get().done() && run.get().succeeded(),
                        "the first build did not finish: " + run.get().outcome()))
                .thenExecute(() -> run.set(lua(companion, "minecraft.dig(" + xyz(o) + ")\nminecraft.build(" + glass + ")")))
                .thenWaitUntil(() -> Checks.assertTrue(helper, run.get().done(), "the swap has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, run.get().ranToTheEnd() && level.getBlockState(o).is(Blocks.GLASS),
                            "her stone was not swapped for glass: " + run.get().receipt());
                    Checks.assertTrue(helper, !asked[0], "swapping a block she placed asked the owner");
                    CompanionFactory.despawn(level.getServer(), companion);
                    leave(owner);
                })
                .thenSucceed();
    }

    /**
     * 技能里"方块朝哪"的说法在真世界里核一遍(形状在单测 {@code BlockFacingTest} 里核):楼梯高背在 {@code facing} 那一侧,
     * 南坡朝北才从南边踩得上去;梯子挂在与 {@code facing} 相反那一侧的方块上;挂着的灯笼要上面有东西;床头落在
     * {@code facing} 那一格。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_build")
    public static void block_facing_in_the_skill_holds_in_the_world(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState stone = Blocks.STONE.defaultBlockState();

        BlockPos stair = helper.absolutePos(new BlockPos(2, 2, 2));
        level.setBlockAndUpdate(stair, Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.NORTH));
        var shape = level.getBlockState(stair).getCollisionShape(level, stair).toAabbs();
        Checks.assertTrue(helper, shape.stream().anyMatch(b -> b.contains(0.5, 0.75, 0.25))
                        && shape.stream().noneMatch(b -> b.contains(0.5, 0.75, 0.75)),
                "a north-facing stair does not have its tall back to the north: " + shape);

        BlockPos ladder = helper.absolutePos(new BlockPos(6, 2, 6));
        BlockState northLadder = Blocks.LADDER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LadderBlock.FACING, net.minecraft.core.Direction.NORTH);
        level.setBlockAndUpdate(ladder.south(), stone);
        Checks.assertTrue(helper, northLadder.canSurvive(level, ladder), "ladder[facing=north] does not hang on the block south");
        level.setBlockAndUpdate(ladder.south(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(ladder.north(), stone);
        Checks.assertFalse(helper, northLadder.canSurvive(level, ladder), "ladder[facing=north] hangs on the block north");

        BlockPos lantern = helper.absolutePos(new BlockPos(10, 2, 10));
        BlockState hanging = Blocks.LANTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true);
        Checks.assertFalse(helper, hanging.canSurvive(level, lantern), "a hanging lantern holds with nothing above");
        level.setBlockAndUpdate(lantern.above(), stone);
        Checks.assertTrue(helper, hanging.canSurvive(level, lantern), "a hanging lantern does not hang from the block above");

        BlockPos foot = helper.absolutePos(new BlockPos(2, 2, 10));
        BlockState bed = Blocks.RED_BED.defaultBlockState()
                .setValue(net.minecraft.world.level.block.BedBlock.FACING, net.minecraft.core.Direction.EAST);
        level.setBlockAndUpdate(foot, bed);
        bed.getBlock().setPlacedBy(level, foot, bed, null, new ItemStack(Items.RED_BED));
        Checks.assertTrue(helper, level.getBlockState(foot.east()).is(Blocks.RED_BED) && level.getBlockState(foot.east())
                        .getValue(net.minecraft.world.level.block.BedBlock.PART)
                        == net.minecraft.world.level.block.state.properties.BedPart.HEAD,
                "the head of red_bed[facing=east] is not one cell east of its foot");
        helper.succeed();
    }

    /**
     * 生存模式砌一块 12×12 的圆石平台,放下几格后主人按停止:活按主人停止收场;停下之后不再多砌一格,
     * 背包里少掉的圆石正好是砌上去的格数。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void owner_stop_mid_build_keeps_what_is_built(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_paused_mason", new BlockPos(8, 2, 1), false);
        for (int i = 0; i < 3; i++) {
            companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));
        }
        BlockPos min = helper.absolutePos(new BlockPos(2, 2, 3));
        BlockPos max = helper.absolutePos(new BlockPos(13, 2, 14));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cuboid(" + xyz(min) + ", " + xyz(max)
                + "):set(\"cobblestone\"))");
        java.util.function.IntSupplier placed = () -> (int) BlockPos.betweenClosedStream(min, max)
                .filter(p -> level.getBlockState(p).is(Blocks.COBBLESTONE)).count();
        int[] atStop = new int[1];

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, placed.getAsInt() >= 3, "she has not laid a few cells yet"))
                .thenExecute(() -> com.dwinovo.numen.api.task.CompanionTickDispatcher.cancelFor(companion))
                .thenWaitUntil(() -> Checks.assertTrue(helper, build.done() && build.outcome().startsWith("the owner pressed Stop"),
                        "the build did not end as stopped by the owner: " + build.outcome()))
                .thenExecute(() -> atStop[0] = placed.getAsInt())
                .thenIdle(20)
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, placed.getAsInt() == atStop[0] && atStop[0] < 144,
                            "cells kept appearing after the stop: " + atStop[0] + " then " + placed.getAsInt());
                    Checks.assertTrue(helper, companion.getInventory().countItem(Items.COBBLESTONE) == 3 * 64 - atStop[0],
                            "the cobblestone spent does not match the " + atStop[0] + " cells laid");
                })
                .thenExecute(() -> CompanionFactory.despawn(level.getServer(), companion))
                .thenSucceed();
    }

    // ---- minecraft.shape 画的格:网格、转向 ----

    /**
     * 画好的一段带楼梯的墙转半圈再放:方块跟着转,楼梯的朝向一起转过去,不是原样照抄。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void turned_cells_turn_their_stairs(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_copyist", new BlockPos(10, 2, 7), true);
        BlockPos at = helper.absolutePos(new BlockPos(9, 2, 5));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.cells({{name = \"stone_bricks\", pos = "
                + xyz(at) + "}, {name = \"stone_brick_stairs[facing=east]\", pos = " + xyz(at.offset(1, 0, 0))
                + "}}, " + xyz(at) + "):rotate(180))");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "build failed: " + build.outcome());
            Checks.assertTrue(helper, level.getBlockState(at).is(Blocks.STONE_BRICKS), "the cell turned about moved");
            var stair = level.getBlockState(at.offset(-1, 0, 0));
            Checks.assertTrue(helper, stair.is(Blocks.STONE_BRICK_STAIRS)
                            && stair.getValue(net.minecraft.world.level.block.StairBlock.FACING)
                            == net.minecraft.core.Direction.WEST,
                    "turning half round must turn the stair to face west, got " + stair);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 一排带朝向的方块(楼梯上下两种、原木、告示牌、合成器、门、一段铁轨)用 {@code layer} 画出来,{@code rotate(90)} 之后经
     * {@code minecraft.build} 放下:每一格落在转过去的位置,方块状态逐格等于原版 {@code BlockState.rotate} 转出来的那一个。
     * 判据取原版的结果、不取我们自己的算法;格与格之间留空,楼梯的内外角、铁轨的拐弯这类跟邻居走的属性不会被邻居改掉。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void a_rotated_shape_is_built_as_vanilla_rotates_it(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_turner", new BlockPos(5, 2, 1), true);
        BlockPos o = helper.absolutePos(new BlockPos(3, 2, 1));
        String legend = "{A = \"oak_stairs[facing=north,half=top]\", B = \"oak_stairs[facing=east,half=bottom]\", "
                + "L = \"oak_log[axis=x]\", S = \"oak_sign[rotation=3]\", C = \"crafter[orientation=north_up]\", "
                + "D = \"oak_door[facing=east,half=lower,hinge=left,open=false]\", R = \"rail[shape=east_west]\"}";
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.layer(" + xyz(o) + ", {\"A.B.L.S.C.D.RRR\"}, " + legend
                + "):rotate(90))");
        String row = "A.B.L.S.C.D.RRR";
        java.util.Map<Character, String> written = java.util.Map.of('A', "oak_stairs[facing=north,half=top]",
                'B', "oak_stairs[facing=east,half=bottom]", 'L', "oak_log[axis=x]", 'S', "oak_sign[rotation=3]",
                'C', "crafter[orientation=north_up]", 'D', "oak_door[facing=east,half=lower,hinge=left,open=false]",
                'R', "rail[shape=east_west]");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "build failed: " + build.outcome());
            for (int i = 0; i < row.length(); i++) {
                if (row.charAt(i) == '.') {
                    continue;
                }
                BlockState expected = com.dwinovo.numen.plugins.minecraft.build.BuildStates.resolve(written.get(row.charAt(i))).state()
                        .rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90);
                BlockPos at = o.offset(0, 0, i);
                Checks.assertTrue(helper, level.getBlockState(at) == expected,
                        "cell " + i + " (" + row.charAt(i) + ") is " + level.getBlockState(at) + ", vanilla turns it into "
                                + expected);
            }
            Checks.assertTrue(helper, level.getBlockState(o.offset(1, 0, 0)).isAir() && level.getBlockState(o.offset(0, 0, 1)).isAir(),
                    "the row stayed where it was drawn or filled the gaps");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 建完的红石要能用:直接写带着原版的方块更新,红石线放下去就连上;建完的电路得是通的。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void a_built_redstone_line_actually_powers_the_lamp(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_sparky", new BlockPos(7, 2, 10), true);
        BlockPos o = helper.absolutePos(new BlockPos(5, 2, 8));
        ToolRun build = lua(companion, "minecraft.build(minecraft.shape.layer(" + xyz(o) + ", {\"B####L\"}, "
                + "{B = \"redstone_block\", [\"#\"] = \"redstone_wire\", L = \"redstone_lamp\"}))");

        // 只在"她报完工"那一刻判一次。用 succeedWhen 每刻重试的话,量到的是"最终有没有
        // 连上"——收尾补水、摆设生成、旁边的动静都可能事后把线碰连,断言迟早会过。
        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, build.done(), "build has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, build.succeeded(), "build failed: " + build.outcome());
                    var wire = level.getBlockState(o.offset(2, 0, 0));
                    Checks.assertTrue(helper, wire.is(Blocks.REDSTONE_WIRE), "the wire is not there: " + wire);
                    var east = wire.getValue(net.minecraft.world.level.block.RedStoneWireBlock.EAST);
                    var west = wire.getValue(net.minecraft.world.level.block.RedStoneWireBlock.WEST);
                    Checks.assertTrue(helper, 
                            east == net.minecraft.world.level.block.state.properties.RedstoneSide.SIDE
                                    && west == net.minecraft.world.level.block.state.properties.RedstoneSide.SIDE,
                            "the wire stayed a dot: east=" + east + " west=" + west);
                    Checks.assertTrue(helper, level.getBlockState(o.offset(5, 0, 0))
                                    .getValue(net.minecraft.world.level.block.RedstoneLampBlock.LIT),
                            "the lamp did not light: the built circuit is dead");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 红石线与玻璃板各放一排(线在北、板在南):邻居当场按原版规则连上,不留一个个孤点。 */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void build_rows_are_connected_after_placement(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_wires", new BlockPos(8, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.REDSTONE, 4));
        companion.getInventory().add(new ItemStack(Items.GLASS_PANE, 4));
        List<String> cells = new ArrayList<>();
        for (int x = 6; x <= 9; x++) {
            cells.add("{name = \"redstone_wire\", pos = " + xyz(helper.absolutePos(new BlockPos(x, 2, 6))) + "}");
            cells.add("{name = \"glass_pane\", pos = " + xyz(helper.absolutePos(new BlockPos(x, 2, 10))) + "}");
        }
        ToolRun build = lua(companion, "minecraft.build({" + String.join(", ", cells) + "})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "build failed: " + build.outcome());
            var side = net.minecraft.world.level.block.state.properties.RedstoneSide.SIDE;
            for (int x = 6; x <= 9; x++) {
                var wire = level.getBlockState(helper.absolutePos(new BlockPos(x, 2, 6)));
                var east = wire.getValue(net.minecraft.world.level.block.RedStoneWireBlock.EAST);
                var west = wire.getValue(net.minecraft.world.level.block.RedStoneWireBlock.WEST);
                Checks.assertTrue(helper, x == 9 || east == side, "the wire at x=" + x + " is not joined to the east: " + wire);
                Checks.assertTrue(helper, x == 6 || west == side, "the wire at x=" + x + " is not joined to the west: " + wire);
                var pane = level.getBlockState(helper.absolutePos(new BlockPos(x, 2, 10)));
                Checks.assertTrue(helper, x == 9 || pane.getValue(net.minecraft.world.level.block.IronBarsBlock.EAST),
                        "the pane at x=" + x + " is not joined to the east: " + pane);
                Checks.assertTrue(helper, x == 6 || pane.getValue(net.minecraft.world.level.block.IronBarsBlock.WEST),
                        "the pane at x=" + x + " is not joined to the west: " + pane);
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 清单里火把写在它贴着的那面墙前面,她站在火把这一侧、火把比墙近:火把先轮到,墙还没有,问方块自己站不站得住,站不住,
     * 排到队尾;墙放下之后再问一次,火把也放上了。回执里什么都不剩,两样料都扣了。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_build")
    public static void a_torch_listed_before_its_wall_is_placed_after_it(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_torchbearer", new BlockPos(8, 2, 10), false);
        companion.getInventory().add(new ItemStack(Items.TORCH, 1));
        companion.getInventory().add(new ItemStack(Items.STONE, 1));
        BlockPos wall = helper.absolutePos(new BlockPos(8, 2, 6));
        BlockPos torch = wall.south();
        ToolRun build = lua(companion, "minecraft.build({{name = \"wall_torch[facing=south]\", pos = " + xyz(torch)
                + "}, {name = \"stone\", pos = " + xyz(wall) + "}})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, build.done() && build.succeeded(), "build failed: " + build.outcome());
            var result = build.result(BuildCompanionTask.Placed.class);
            Checks.assertTrue(helper, level.getBlockState(wall).is(Blocks.STONE) && level.getBlockState(torch).is(Blocks.WALL_TORCH),
                    "the wall and the torch on it do not both stand: " + level.getBlockState(wall) + ", "
                            + level.getBlockState(torch));
            Checks.assertTrue(helper, result.completed() == 2 && result.left() == 0 && result.unplaced().isEmpty(),
                    "something was left over: " + build.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.TORCH) == 0
                            && companion.getInventory().countItem(Items.STONE) == 0,
                    "the stock does not match the two cells placed");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 火把在空中、贴墙火把没有墙:问方块自己,站不住,排到队尾重试一次仍站不住,就放弃。两格都没有写进世界,背包里的火把一支没少;回执的
     * {@code unplaced} 把它们归在 {@code nothing_holds_it} 下,说明点出是哪种方块、在哪一格、它周围六格是什么。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void build_gives_up_on_cells_that_cannot_stay_and_spends_nothing_on_them(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_torches", new BlockPos(8, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.TORCH, 2));
        BlockPos air = helper.absolutePos(new BlockPos(8, 5, 6));
        BlockPos wall = helper.absolutePos(new BlockPos(8, 2, 5));
        ToolRun[] run = {null};
        steps(helper)
                .thenExecute(() -> run[0] = lua(companion, "minecraft.build({{name = \"torch\", pos = " + xyz(air)
                        + "}, {name = \"wall_torch[facing=south]\", pos = " + xyz(wall) + "}})"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, run[0].done(), "minecraft.build has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, run[0].succeeded(), "a partial build is not a failure: " + run[0].outcome());
                    var result = run[0].result(BuildCompanionTask.Placed.class);
                    Checks.assertTrue(helper, result.completed() == 0 && result.left() == 2 && result.placed() == 0,
                            "the receipt does not say that none was placed: " + run[0].outcome());
                    Checks.assertTrue(helper, result.unplaced().size() == 1
                                    && result.unplaced().get(0).kind().equals("nothing_holds_it")
                                    && result.unplaced().get(0).cells() == 2,
                            "the cells that cannot stay are not one group of two: " + result.unplaced());
                    String says = result.unplaced().get(0).says();
                    Checks.assertTrue(helper, says.contains("torch at " + air.getX() + "," + air.getY() + "," + air.getZ())
                                    && says.contains("wall_torch at " + wall.getX() + "," + wall.getY() + "," + wall.getZ())
                                    && says.contains("nothing holds it") && says.contains("down "),
                            "the sentence does not name the blocks, where, and what is around them: " + says);
                    Checks.assertTrue(helper, !level.getBlockState(air).is(Blocks.TORCH) && !level.getBlockState(wall).is(Blocks.WALL_TORCH),
                            "a torch with nothing to hold it was written into the world");
                    Checks.assertTrue(helper, companion.getInventory().countItem(Items.TORCH) == 2,
                            "torches were taken for cells that were not placed");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 生存模式下一格立着别的方块:别的格照放,那一格归在 {@code dig_first} 下,说明点出挡着的方块与位置,下一步是挖它的那一行。 */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void build_reports_the_block_to_dig_first(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos dirt = helper.absolutePos(new BlockPos(8, 2, 6));
        level.setBlockAndUpdate(dirt, Blocks.DIRT.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_digfirst", new BlockPos(8, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.STONE, 2));
        BlockPos free = helper.absolutePos(new BlockPos(10, 2, 8));
        ToolRun[] run = {null};
        steps(helper)
                .thenExecute(() -> run[0] = lua(companion, "minecraft.build({{name = \"stone\", pos = " + xyz(free)
                        + "}, {name = \"stone\", pos = " + xyz(dirt) + "}})"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, run[0].done(), "minecraft.build has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, run[0].succeeded(), "a partial build is not a failure: " + run[0].outcome());
                    var result = run[0].result(BuildCompanionTask.Placed.class);
                    Checks.assertTrue(helper, level.getBlockState(free).is(Blocks.STONE) && result.completed() == 1,
                            "the free cell was not placed: " + run[0].outcome());
                    Checks.assertTrue(helper, result.unplaced().size() == 1
                                    && result.unplaced().get(0).kind().equals("dig_first")
                                    && result.unplaced().get(0).first().equals(List.of(dirt)),
                            "the dirt cell is not the one group of dig_first: " + result.unplaced());
                    var group = result.unplaced().get(0);
                    Checks.assertTrue(helper, group.says().contains("dirt") && group.says().contains(
                                    dirt.getX() + "," + dirt.getY() + "," + dirt.getZ()),
                            "the sentence does not name the dirt and where it is: " + group.says());
                    Checks.assertTrue(helper, group.hint().isPresent() && group.hint().get().contains("minecraft.dig("),
                            "no dig hint: " + group.hint());
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 没有自己物品的方块(盆栽):照常进设计、不让整次调用抛错,别的格照放;它归在 {@code no_item} 下,说明点出它在哪、它是花盆里种了哪株花、
     * 该先放什么。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_build")
    public static void build_reports_a_block_no_item_can_place(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_potter", new BlockPos(8, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.STONE, 2));
        BlockPos stone = helper.absolutePos(new BlockPos(8, 2, 6));
        BlockPos pot = helper.absolutePos(new BlockPos(10, 2, 6));
        ToolRun[] run = {null};
        steps(helper)
                .thenExecute(() -> run[0] = lua(companion, "minecraft.build({{name = \"stone\", pos = " + xyz(stone)
                        + "}, {name = \"potted_poppy\", pos = " + xyz(pot) + "}})"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, run[0].done(), "minecraft.build has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, run[0].succeeded(), "one cell no item can place failed the whole call: " + run[0].outcome());
                    Checks.assertTrue(helper, level.getBlockState(stone).is(Blocks.STONE), "the other cell was not placed");
                    var groups = run[0].result(BuildCompanionTask.Placed.class).unplaced();
                    Checks.assertTrue(helper, groups.size() == 1 && groups.get(0).kind().equals("no_item")
                                    && groups.get(0).first().equals(List.of(pot)),
                            "the potted plant is not the one no_item group: " + groups);
                    String says = groups.get(0).says();
                    Checks.assertTrue(helper, says.contains("potted_poppy") && says.contains("flower_pot") && says.contains("poppy")
                                    && says.contains(pot.getX() + "," + pot.getY() + "," + pot.getZ()),
                            "the sentence does not say which block, where, and what it is made of: " + says);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

}
