package com.dwinovo.numen.plugins.minecraft.gametest;
import com.dwinovo.numen.api.gametest.Checks;

import net.minecraft.world.entity.EntitySpawnReason;
import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.level.block.Blocks;

/**
 * 走路:{@code minecraft.walk} 与 {@code minecraft.move_away} 默认可挖可搭——不改地形走得到就不改,没找到路才挖才垫;路上世界变了接着从当时的位置走,不比对
 * 什么承诺;回执交代这一路(停在哪、还差多远、挖了放了几格);{@code minecraft.dismount} 从船上下来;坐着驾驭不了的东西当场拒绝。都从脚本的入口进。
 */
public class WalkGameTests {

    /** 走、挖、游、到达这几类用例共用一批({@link GameTestKit#ON_FOOT}):和平难度 + 正午。 */
    @BeforeBatch(batch = ON_FOOT)
    public static void prepare(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 木板屋的屋外那一格(屋子围着 7,7,她在屋里)。 */
    private static final BlockPos OUTSIDE = new BlockPos(13, 2, 7);

    /** 整段程序返回的那个值(表)。 */
    private static JsonObject returned(ToolRun run) {
        JsonElement value = run.data().get("returned");
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    /**
     * 关在木板屋里,目标在屋外,什么都没许:她拆墙出去到达,回执如实说拆了什么,路程回执的数字对得上世界里少掉的木板。
     */
    @GameTest(template = "floor16", timeoutTicks = 486, batch = ON_FOOT)
    public static void a_walk_out_of_a_closed_room_digs_its_way_and_says_so(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        roomAround(helper, 7, 7, Blocks.STONE);
        int wallBefore = roomCount(helper, 7, 7, Blocks.STONE);
        NumenPlayer companion = spawnAt(helper, "gametest_keeper", new BlockPos(7, 2, 7), false);
        BlockPos target = helper.absolutePos(OUTSIDE);
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(target) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "move to has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(target) <= 2,
                    "she did not walk out: " + walk.outcome());
            Checks.assertTrue(helper, walk.outcome().contains("En route") && walk.outcome().contains("stone"),
                    "the reply does not say what was broken: " + walk.outcome());
            int broken = wallBefore - roomCount(helper, 7, 7, Blocks.STONE);
            Checks.assertTrue(helper, broken > 0, "no block of the wall was broken");
            JsonObject account = returned(walk);
            Checks.assertTrue(helper, account.get("dug").getAsInt() == broken && account.get("distance_left").getAsDouble() < 2,
                    "the account does not match the world (" + broken + " blocks gone): " + account);
            // 结构化回执给全路上挖掉的每一格坐标(文字回执只列前几个),都是世界里已经空了的格
            var dugAt = account.getAsJsonArray("dug_at");
            Checks.assertTrue(helper, dugAt.size() == broken, "dug_at does not list every broken cell: " + account);
            for (var cell : dugAt) {
                var at = cell.getAsJsonObject();
                BlockPos pos = new BlockPos(at.get("x").getAsInt(), at.get("y").getAsInt(), at.get("z").getAsInt());
                Checks.assertTrue(helper, level.getBlockState(pos).isAir(), "dug_at names " + pos.toShortString() + ", which is not empty");
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 一条全封死的基岩走廊,中段一道两格高的泥土墙。她走起来之后,前面又被人砌了一道两格高的石墙:没有承诺要守,她从当时的位置接着走,
     * 把石墙也挖穿,到达。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = ON_FOOT)
    public static void a_wall_put_in_her_way_mid_walk_is_dug_like_any_other(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 1; x <= 14; x++) {
            for (int z = 6; z <= 8; z++) {
                for (int y = 1; y <= 4; y++) {
                    boolean hollow = z == 7 && x >= 2 && x <= 13 && y >= 2 && y <= 3;
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)),
                            hollow ? Blocks.AIR.defaultBlockState() : Blocks.BEDROCK.defaultBlockState());
                }
            }
        }
        for (int y = 2; y <= 3; y++) {
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(10, y, 7)), Blocks.DIRT.defaultBlockState());
        }
        NumenPlayer companion = spawnAt(helper, "gametest_promiser", new BlockPos(3, 2, 7), false);
        BlockPos start = companion.blockPosition();
        BlockPos goal = helper.absolutePos(new BlockPos(12, 2, 7));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(goal) + ")");
        BlockPos low = helper.absolutePos(new BlockPos(7, 2, 7));
        boolean[] walled = new boolean[1];
        helper.onEachTick(() -> {
            if (!walled[0] && companion.blockPosition().distSqr(start) >= 4) {
                level.setBlockAndUpdate(low, Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(low.above(), Blocks.STONE.defaultBlockState());
                walled[0] = true;
            }
        });

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "move to has not finished");
            Checks.assertTrue(helper, walled[0], "she never set off, so the wall was never put in her way");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(goal) <= 2,
                    "she did not get through: " + walk.outcome());
            Checks.assertTrue(helper, returned(walk).get("dug").getAsInt() >= 4, "the account does not count the stone: " + returned(walk));
            Checks.assertTrue(helper, level.getBlockState(low).isAir() && level.getBlockState(low.above()).isAir(),
                    "the stone wall is still there");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 压力板是普通的格:一条封死的基岩走廊(挖不动),中段一块石压力板。她从一头走到另一头,压力板还在原处。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = ON_FOOT)
    public static void a_pressure_plate_in_a_sealed_corridor_is_walked_over(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 1; x <= 14; x++) {
            for (int z = 6; z <= 8; z++) {
                for (int y = 1; y <= 4; y++) {
                    boolean hollow = z == 7 && x >= 2 && x <= 13 && y >= 2 && y <= 3;
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)),
                            hollow ? Blocks.AIR.defaultBlockState() : Blocks.BEDROCK.defaultBlockState());
                }
            }
        }
        BlockPos plate = helper.absolutePos(new BlockPos(7, 2, 7));
        level.setBlockAndUpdate(plate, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_plate_walker", new BlockPos(3, 2, 7), false);
        BlockPos goal = helper.absolutePos(new BlockPos(12, 2, 7));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(goal) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(goal) <= 2,
                    "she did not get to the far end: " + walk.outcome());
            Checks.assertTrue(helper, level.getBlockState(plate).is(Blocks.STONE_PRESSURE_PLATE), "the pressure plate is gone");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 门里面是一块压力板:木板屋南墙有一扇木门,门里一格的地上是一块石压力板。她开门走出去,屋子的墙一块不少,门和压力板还在。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = ON_FOOT)
    public static void a_pressure_plate_inside_the_door_does_not_make_her_break_the_wall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        plankRoomAround(helper, 7, 7);
        BlockPos doorLow = helper.absolutePos(new BlockPos(7, 2, 9));
        BlockPos doorHigh = doorLow.above();
        var lower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING, net.minecraft.core.Direction.SOUTH);
        level.setBlockAndUpdate(doorLow, lower);
        level.setBlockAndUpdate(doorHigh, lower.setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
        BlockPos plate = helper.absolutePos(new BlockPos(7, 2, 8));
        level.setBlockAndUpdate(plate, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
        int wallBefore = roomCount(helper, 7, 7, Blocks.OAK_PLANKS);
        NumenPlayer companion = spawnAt(helper, "gametest_plate_house", new BlockPos(7, 2, 6), false);
        BlockPos target = helper.absolutePos(new BlockPos(7, 2, 12));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(target) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(target) <= 2,
                    "she did not get outside: " + walk.outcome());
            Checks.assertTrue(helper, roomCount(helper, 7, 7, Blocks.OAK_PLANKS) == wallBefore, "a plank of the house is missing");
            Checks.assertTrue(helper, level.getBlockState(doorLow).is(Blocks.OAK_DOOR) && level.getBlockState(doorHigh).is(Blocks.OAK_DOOR),
                    "the door is gone");
            Checks.assertTrue(helper, level.getBlockState(plate).is(Blocks.STONE_PRESSURE_PLATE), "the pressure plate is gone");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** {@code minecraft.move_away}:离开一处至少几格,停下时离它够远,回执说还差 0。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void away_gets_far_enough_from_a_place(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_skittish", new BlockPos(7, 2, 7), false);
        BlockPos danger = helper.absolutePos(new BlockPos(8, 2, 8));
        ToolRun away = lua(companion, "return minecraft.move_away(" + xyz(danger) + ", 6)");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, away.done(), "away has not finished");
            Checks.assertTrue(helper, away.succeeded(), "away failed: " + away.outcome());
            BlockPos at = companion.blockPosition();
            double dx = at.getX() - danger.getX();
            double dy = at.getY() - danger.getY();
            double dz = at.getZ() - danger.getZ();
            Checks.assertTrue(helper, dx * dx + dy * dy + dz * dz >= 36, "she stopped too close: " + at.toShortString());
            Checks.assertTrue(helper, away.outcome().contains("at least 6 blocks away"), away.outcome());
            Checks.assertTrue(helper, returned(away).get("distance_left").getAsDouble() == 0, "away is done but says it is not: " + returned(away));
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** {@code minecraft.dismount}:坐在船上的她下来,交回下来了什么、站在哪;什么都没坐时是失败。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void dismount_steps_off_the_boat(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_rower", new BlockPos(7, 2, 7), false);
        Boat boat = EntityTypes.OAK_BOAT.create(level, EntitySpawnReason.STRUCTURE);
        BlockPos at = helper.absolutePos(new BlockPos(7, 2, 7));
        boat.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        level.addFreshEntity(boat);
        companion.startRiding(boat, true, true);
        ToolRun[] off = new ToolRun[1];
        ToolRun[] again = new ToolRun[1];

        steps(helper)
                .thenExecute(() -> {
                    Checks.assertTrue(helper, companion.getVehicle() == boat, "she did not board the boat");
                    off[0] = lua(companion, "return minecraft.dismount()");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, off[0].done(), "dismount has not replied"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, off[0].ranToTheEnd() && !companion.isPassenger(),
                            "she is still in the boat: " + off[0].receipt());
                    Checks.assertTrue(helper, returned(off[0]).get("vehicle").getAsString().contains("boat"),
                            "the reply does not say what she stepped off: " + off[0].receipt());
                    again[0] = lua(companion, "minecraft.dismount()");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, again[0].done(), "the second dismount has not replied"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, !again[0].ranToTheEnd() && "failed".equals(again[0].kind()),
                            "riding nothing should fail: " + again[0].receipt());
                    boat.discard();
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 坐着驾驭不了的东西:走路的一趟当场拒绝(没有任务编号、她还坐着),说清下一步是 {@code minecraft.dismount()};从不自己下车。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void a_walk_while_riding_a_minecart_is_refused_and_never_steps_off(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_passenger", new BlockPos(7, 2, 7), false);
        net.minecraft.world.entity.vehicle.minecart.Minecart cart = EntityTypes.MINECART.create(level, EntitySpawnReason.STRUCTURE);
        BlockPos at = helper.absolutePos(new BlockPos(7, 2, 7));
        cart.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        level.addFreshEntity(cart);
        companion.startRiding(cart, true, true);
        ToolRun walk = lua(companion, "minecraft.walk(" + xyz(helper.absolutePos(new BlockPos(12, 2, 12))) + ")");
        ToolRun away = lua(companion, "minecraft.move_away(" + xyz(helper.absolutePos(new BlockPos(9, 2, 9))) + ", 5)");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done() && away.done(), "the refusals have not replied");
            for (ToolRun refused : new ToolRun[] {walk, away}) {
                Checks.assertTrue(helper, !refused.ranToTheEnd() && refused.tasks("minecraft.walk").isEmpty()
                                && refused.receipt().contains("minecraft.dismount()"),
                        "riding should refuse the walk and name minecraft.dismount(): " + refused.receipt());
            }
            Checks.assertTrue(helper, companion.getVehicle() == cart, "the walk stepped off by itself");
            cart.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 寻路模块的长场地(它的套件 numen_pathing 的模板):224 × 24,两百格跨十几个区块,远过一次规划看得清的范围(快照从起点往外 96 格)。 */
    private static final String LONG = "numen_pathing:pathing_long";

    /** 长场地铺一层石头地面(y=0),她站在 y=1。 */
    private static void longFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 224; x++) {
            for (int z = 0; z < 24; z++) {
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 0, z)), Blocks.STONE.defaultBlockState());
            }
        }
    }

    /** 长场地横着砌一整面墙(x 这一列,地面以上到顶、两边到头):要过去只能挖穿它。 */
    private static void wallAcross(GameTestHelper helper, int x, net.minecraft.world.level.block.Block block) {
        for (int y = 1; y < 16; y++) {
            for (int z = 0; z < 24; z++) {
                helper.getLevel().setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)), block.defaultBlockState());
            }
        }
    }

    /** 远途、一格不改:两百格外的一处,一路走到。一截一截规划,不比对什么。 */
    @GameTest(template = LONG, timeoutTicks = 2244, batch = ON_FOOT)
    public static void a_far_walk_that_changes_nothing_walks_all_the_way(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        longFloor(helper);
        NumenPlayer companion = spawnAt(helper, "gametest_wanderer2", new BlockPos(2, 1, 12), false);
        BlockPos far = helper.absolutePos(new BlockPos(210, 1, 12));
        ToolRun walk = lua(companion, "return minecraft.walk({x = " + far.getX() + ", z = " + far.getZ() + "})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.ranToTheEnd(), "the far walk did not arrive: " + walk.receipt());
            Checks.assertTrue(helper, companion.getBlockX() == far.getX() && companion.getBlockZ() == far.getZ(),
                    "she stopped short at " + companion.blockPosition().toShortString());
            Checks.assertTrue(helper, returned(walk).get("dug").getAsInt() == 0 && returned(walk).get("placed").getAsInt() == 0,
                    "a walk on open ground changed the world: " + returned(walk));
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 远途、要改地形:长场地上两面横墙,近的是泥土,远的是石头,都在一次规划看不清的远处。她一截一截走,两面墙都挖穿(各一条两格高的洞),
     * 到达;其余的墙一块不少。
     */
    @GameTest(template = LONG, timeoutTicks = 3312, batch = ON_FOOT)
    public static void a_far_walk_digs_through_walls_beyond_what_one_look_sees(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        longFloor(helper);
        wallAcross(helper, 30, Blocks.DIRT);
        wallAcross(helper, 150, Blocks.STONE);
        NumenPlayer companion = spawnAt(helper, "gametest_pioneer", new BlockPos(2, 1, 12), false);
        BlockPos goal = helper.absolutePos(new BlockPos(210, 1, 12));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(goal) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(goal) <= 2,
                    "she did not get through both walls: " + walk.outcome());
            int stone = 0;
            for (int y = 1; y < 16; y++) {
                for (int z = 0; z < 24; z++) {
                    if (level.getBlockState(helper.absolutePos(new BlockPos(150, y, z))).is(Blocks.STONE)) {
                        stone++;
                    }
                }
            }
            Checks.assertTrue(helper, stone < 15 * 24 && stone >= 15 * 24 - 8, "the stone wall was not dug through by a narrow tunnel: " + stone);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 垫高上去再回到原处:够不着的高处靠一根垫柱上去,走到之后要回出发的地方。回程是不是还有路,看这条用例。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = ON_FOOT)
    public static void a_walk_can_come_back_down_from_a_pillar_she_built(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos perch = helper.absolutePos(new BlockPos(8, 5, 8));
        level.setBlockAndUpdate(perch.below(), Blocks.STONE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_climber", new BlockPos(2, 2, 2), false);
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 32));
        BlockPos home = companion.blockPosition();
        ToolRun[] runs = {null, null};
        steps(helper)
                .thenExecute(() -> runs[0] = lua(companion, "return minecraft.walk(" + xyz(perch) + ")"))
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[0].done(), "the climb has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, runs[0].succeeded() && companion.blockPosition().distSqr(perch) <= 2,
                            "she did not get up: " + runs[0].outcome());
                    runs[1] = lua(companion, "return minecraft.walk(" + xyz(home) + ")");
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, runs[1].done(), "the way back has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, runs[1].succeeded() && companion.blockPosition().distSqr(home) <= 4,
                            "she did not get back down: " + runs[1].outcome());
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 服务端不让放(出生点保护、领地;这里关掉她的建造能力来模拟,规划看不出来):同一处够不着的高处,垫第一块就被退回,这一趟当场以
     * 被拒收场、说出是服务端不让,不去旁边的格挨个再试;圆石一块没少。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void a_walk_the_server_will_not_let_build_ends_at_the_first_refusal(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos perch = helper.absolutePos(new BlockPos(8, 5, 8));
        level.setBlockAndUpdate(perch.below(), Blocks.STONE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_protected_climber", new BlockPos(2, 2, 2), false);
        companion.getAbilities().mayBuild = false;
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 32));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(perch) + ")");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not ended");
            Checks.assertTrue(helper, !walk.succeeded() && walk.outcome().contains("the server would not let me change"),
                    "the walk should end refused by the server: " + walk.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(net.minecraft.world.item.Items.COBBLESTONE) == 32,
                    "cobblestone was used up");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 走得到的地方不改地形:开阔平地上一座石砖屋(墙三格高,木板楼面在第四格;场地的地面是 y=1 那一层,她站在 y=2),楼梯在背面往外伸,
     * 她在正面的墙外、带着镐和圆石,要上楼面。她绕到背面走楼梯上去,一块不垫、一块不挖,圆石一块不少。
     */
    @GameTest(template = "floor52", timeoutTicks = 400, batch = ON_FOOT)
    public static void a_walk_takes_the_stairs_round_the_back_rather_than_pillar_up(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 20; x <= 28; x++) {
            for (int z = 20; z <= 26; z++) {
                boolean wall = x == 20 || x == 28 || z == 20 || z == 26;
                for (int y = 2; y <= 4 && wall; y++) {
                    helper.setBlock(new BlockPos(x, y, z), Blocks.STONE_BRICKS);
                }
                helper.setBlock(new BlockPos(x, 5, z), Blocks.OAK_PLANKS);
            }
        }
        // 背面(东边)往外伸的楼梯:石头垫着四级朝西上的橡木楼梯,从 33,2,23 站的地面走上楼面
        var stair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.WEST);
        for (int step = 0; step < 4; step++) {
            int x = 32 - step;
            for (int y = 2; y < 2 + step; y++) {
                helper.setBlock(new BlockPos(x, y, 23), Blocks.STONE);
            }
            helper.setBlock(new BlockPos(x, 2 + step, 23), stair);
        }
        NumenPlayer companion = spawnAt(helper, "gametest_stairs", new BlockPos(17, 2, 23), false);
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 32));
        BlockPos upstairs = helper.absolutePos(new BlockPos(21, 6, 23));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(upstairs) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(upstairs) <= 2,
                    "she did not get upstairs: " + walk.outcome());
            JsonObject account = returned(walk);
            Checks.assertTrue(helper, account.get("placed").getAsInt() == 0 && account.get("dug").getAsInt() == 0,
                    "she changed terrain where the stairs were walkable: " + account);
            int cobble = companion.getInventory().countItem(net.minecraft.world.item.Items.COBBLESTONE);
            Checks.assertTrue(helper, cobble == 32, "she spent cobblestone on the way: " + cobble + " left");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 麦田里不垫不挖:九乘九的湿耕地上长满熟麦(场地的地面是 y=1 那一层,田挖进去与地面齐平,麦在 y=2),她在田外,带着镐和圆石,
     * 要走到田中间。耕地平着走不坏、麦子没有碰撞箱:她直接走进去,一块不垫、一块不挖,圆石一块不少,八十一块耕地与八十一株麦原样还在。
     */
    @GameTest(template = "floor52", timeoutTicks = 100, batch = ON_FOOT)
    public static void a_walk_into_a_wheat_field_neither_bridges_nor_tramples(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var farmland = Blocks.FARMLAND.defaultBlockState()
                .setValue(net.minecraft.world.level.block.FarmlandBlock.MOISTURE, net.minecraft.world.level.block.FarmlandBlock.MAX_MOISTURE);
        var wheat = Blocks.WHEAT.defaultBlockState()
                .setValue(net.minecraft.world.level.block.CropBlock.AGE, net.minecraft.world.level.block.CropBlock.MAX_AGE);
        for (int x = 20; x <= 28; x++) {
            for (int z = 20; z <= 28; z++) {
                helper.setBlock(new BlockPos(x, 1, z), farmland);
                helper.setBlock(new BlockPos(x, 2, z), wheat);
            }
        }
        NumenPlayer companion = spawnAt(helper, "gametest_field", new BlockPos(17, 2, 24), false);
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 32));
        BlockPos centre = helper.absolutePos(new BlockPos(24, 1, 24));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(centre) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(centre) <= 2,
                    "she did not reach the middle of the field: " + walk.outcome());
            JsonObject account = returned(walk);
            Checks.assertTrue(helper, account.get("placed").getAsInt() == 0 && account.get("dug").getAsInt() == 0,
                    "she changed terrain where the field was walkable: " + account);
            int cobble = companion.getInventory().countItem(net.minecraft.world.item.Items.COBBLESTONE);
            Checks.assertTrue(helper, cobble == 32, "she spent cobblestone on the way: " + cobble + " left");
            for (int x = 20; x <= 28; x++) {
                for (int z = 20; z <= 28; z++) {
                    BlockPos soil = helper.absolutePos(new BlockPos(x, 1, z));
                    Checks.assertTrue(helper, level.getBlockState(soil).is(Blocks.FARMLAND),
                            "the farmland at " + soil.toShortString() + " is now " + level.getBlockState(soil));
                    Checks.assertTrue(helper, level.getBlockState(soil.above()).is(Blocks.WHEAT),
                            "the wheat at " + soil.above().toShortString() + " is now " + level.getBlockState(soil.above()));
                }
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 碰了会怎样是问出来的:一个插件说一种方块伤身(这里是品红色带釉陶瓦,原版里它是普通方块),一条九格长的陶瓦带横在她去目标的直线上,
     * 两头是空地。她绕过去到达,一块不垫、一块不挖,没有一刻站在带上或踩着带;用例收场时撤回这个回答者,不论成败。
     */
    @GameTest(template = "floor52", timeoutTicks = 200, batch = ON_FOOT)
    public static void a_plugins_touch_answer_keeps_her_off_the_strip_it_names(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // 回答者全服的同伴都问得到:只认这一种方块,不论成败都撤掉
        com.dwinovo.numen.api.NumenPlugins.register("gt_touch", numen -> numen.answer(com.dwinovo.numen.api.Questions.BLOCK_TOUCH,
                "gt_spiky", state -> state.is(Blocks.GLAZED_TERRACOTTA.magenta())
                        ? java.util.EnumSet.of(com.dwinovo.numen.api.block.Touch.HURTS) : null));
        com.dwinovo.numen.api.gametest.TestCleanup.whenFinished(helper,
                () -> com.dwinovo.numen.api.NumenPlugins.roster().withdraw("gt_touch"));
        java.util.Set<BlockPos> strip = new java.util.HashSet<>();
        for (int z = 20; z <= 28; z++) {
            BlockPos cell = helper.absolutePos(new BlockPos(24, 1, z));
            helper.setBlock(new BlockPos(24, 1, z), Blocks.GLAZED_TERRACOTTA.magenta());
            strip.add(cell);
        }
        NumenPlayer companion = spawnAt(helper, "gametest_strip", new BlockPos(20, 2, 24), false);
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_PICKAXE));
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COBBLESTONE, 32));
        BlockPos goal = helper.absolutePos(new BlockPos(28, 2, 24));
        ToolRun walk = lua(companion, "return minecraft.walk(" + xyz(goal) + ")");
        boolean[] touched = {false};

        succeedWhen(helper, () -> {
            // 每刻看一眼:站在带上或踩着带都算碰了
            touched[0] |= strip.contains(companion.blockPosition()) || strip.contains(companion.blockPosition().below())
                    || strip.contains(companion.getOnPos());
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, !touched[0], "she stood in or on the strip the plugin's answerer names");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(goal) <= 2,
                    "she did not get round the strip: " + walk.outcome());
            JsonObject account = returned(walk);
            Checks.assertTrue(helper, account.get("placed").getAsInt() == 0 && account.get("dug").getAsInt() == 0,
                    "she changed terrain where there was a way round: " + account);
            int cobble = companion.getInventory().countItem(net.minecraft.world.item.Items.COBBLESTONE);
            Checks.assertTrue(helper, cobble == 32, "she spent cobblestone on the way: " + cobble + " left");
            for (BlockPos cell : strip) {
                Checks.assertTrue(helper, level.getBlockState(cell).is(Blocks.GLAZED_TERRACOTTA.magenta()),
                        "the strip lost " + cell.toShortString());
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

}
