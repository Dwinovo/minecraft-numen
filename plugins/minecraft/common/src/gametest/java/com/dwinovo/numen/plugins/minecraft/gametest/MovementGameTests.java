package com.dwinovo.numen.plugins.minecraft.gametest;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntitySpawnReason;
import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.InputDriver;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 移动:{@code minecraft.walk}、开门、垫脚上高台、水与岩浆、{@code minecraft.follow}、
 * 载具,以及任务与编号跨重建的延续。走路本身(默认可挖可搭、回执、坐着载具)见 {@link WalkGameTests}。
 */
public class MovementGameTests {

    // 每个批次都自己定下世界(难度、时刻、天气、模拟距离、权限设置),不继承上一批留下的:批次的先后说不准
    /** 冒烟批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_smoke")
    public static void prepareSmokeBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 地形许可批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_terrain")
    public static void prepareTerrainBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 载具批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_vehicle")
    public static void prepareVehicleBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /**
     * 冒烟:同伴能在测试世界里存活并走完一段路。验证的是整条链路——假玩家生成
     * (载档→入场→落位)、任务入队、后台 A* 搜索、逐 tick 执行——在无头环境下全通。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_smoke")
    public static void companion_goto(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos spawn = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos target = helper.absolutePos(new BlockPos(13, 2, 13));

        NumenPlayer companion = Bodies.spawn(level.getServer(), UUID.randomUUID(),
                "gametest_scout", UUID.randomUUID(), level,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5));

        TaskRecord<?> record = lua(companion, "minecraft.walk(" + xyz(target) + ")").task();

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, companion.blockPosition().distSqr(target) <= 2 * 2,
                    "companion has not reached the goto target");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 开门出屋:同伴被关在四面石墙(3 高、无顶但空背包无从垫高、徒手拆墙
     * 代价高昂)的屋里,唯一出口是一扇关着的橡木门——goto 屋外目标必须
     * 走"规划穿门 + 执行层右键开门"这条链。守的是 MovementTraverse 的
     * 门交互与 canWalkThroughBlockState 的木门可通行假定,以及回执里说出她开了哪扇门。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_smoke")
    public static void goto_through_closed_door(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // 周界石墙 rel x,z ∈ [1,5]、y 2..4;南墙中央 (3,*,5) 留门洞
        for (int x = 1; x <= 5; x++) {
            for (int z = 1; z <= 5; z++) {
                boolean perimeter = x == 1 || x == 5 || z == 1 || z == 5;
                if (!perimeter) continue;
                for (int y = 2; y <= 4; y++) {
                    if (x == 3 && z == 5 && y <= 3) continue;   // 门占的两格
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)),
                            Blocks.STONE.defaultBlockState());
                }
            }
        }
        BlockPos doorLow = helper.absolutePos(new BlockPos(3, 2, 5));
        var lower = Blocks.OAK_DOOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.DoorBlock.FACING,
                        net.minecraft.core.Direction.SOUTH);
        level.setBlockAndUpdate(doorLow, lower);
        level.setBlockAndUpdate(doorLow.above(), lower.setValue(
                net.minecraft.world.level.block.DoorBlock.HALF,
                net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));

        NumenPlayer companion = spawnAt(helper, "gametest_shutin", new BlockPos(3, 2, 3), false);
        BlockPos target = helper.absolutePos(new BlockPos(13, 2, 13));
        ToolRun walk = lua(companion, "minecraft.walk(" + xyz(target) + ")");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, companion.blockPosition().distSqr(target) <= 2 * 2,
                    "companion has not escaped through the door");
            // 门是她的身体推开的:回执要告诉她开了哪一扇、现在还开着,关不关由她定
            Checks.assertTrue(helper, walk.done() && walk.outcome().contains("open 1 oak_door (" + doorLow.getX() + ","
                            + doorLow.getY() + "," + doorLow.getZ() + "), still open"),
                    "the receipt does not say which door she left open: " + walk.outcome());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 驾船横渡:右键船坐上去,去一处位置,她把船开过水面到离目标最近的水边;再 {@code minecraft.dismount()} 下船、走完最后
     * 一段。守的是整条载具链——右键上船、服务端权威开关(没有它船每刻被清零)、桨物理驱动、水面 A*、靠岸后下船与步行接力都由她的程序写明。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_vehicle")
    public static void boat_goto_pilots_across_water(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // 把地板挖成一条水道(x 5..11 × z 5..11),两岸是原地板
        for (int x = 5; x <= 11; x++) {
            for (int z = 5; z <= 11; z++) {
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 1, z)),
                        Blocks.WATER.defaultBlockState());
            }
        }
        // 船放在水面高度(rel y1 的水,面在 +0.9),别沉进水里被浮力弹上天
        BlockPos boatAt = helper.absolutePos(new BlockPos(6, 2, 8));
        var boat = EntityType.OAK_BOAT.create(level, EntitySpawnReason.STRUCTURE);
        boat.snapTo(boatAt.getX() + 0.5, boatAt.getY() - 1 + 0.9, boatAt.getZ() + 0.5, 0, 0);
        level.addFreshEntity(boat);

        NumenPlayer companion = spawnAt(helper, "gametest_pilot", new BlockPos(3, 2, 8), false);
        BlockPos target = helper.absolutePos(new BlockPos(14, 2, 8));
        double boatStartDist = boat.position().distanceTo(Vec3.atCenterOf(target));
        helper.runAfterDelay(2, () -> lua(companion, "minecraft.use_entity(" + ref(boat) + ")\nminecraft.walk(" + xyz(target)
                + ")\nminecraft.dismount()\nminecraft.walk(" + xyz(target) + ")"));

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, companion.blockPosition().distSqr(target) <= 2 * 2,
                    "companion has not crossed the water to the target");
            Checks.assertTrue(helper, !companion.isPassenger(), "companion is still in the boat");
            // 结构可旋转,方向断言必须与坐标系无关:船开过就是离目标近了一大截
            double now = boat.position().distanceTo(Vec3.atCenterOf(target));
            Checks.assertTrue(helper, now < boatStartDist - 3.0,
                    "the boat never drove toward the target (start " + boatStartDist
                            + ", now " + now + ")");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 骑马:她驾驶的马由服务端来动,朝她转向的那边跑;而她对别的代码始终是一位普通的服务端玩家,不自称本机玩家
     * (别的模组拿 {@code isLocalPlayer} 判断是不是客户端,答是会让专用服去加载客户端的类而崩溃)。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_vehicle")
    public static void a_horse_she_rides_runs_on_the_server(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(3, 2, 8));
        var horse = net.minecraft.world.entity.EntityType.HORSE.create(level, EntitySpawnReason.STRUCTURE);
        horse.snapTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 0.0f, 0.0f);
        horse.setTamed(true);
        horse.setItemSlot(net.minecraft.world.entity.EquipmentSlot.SADDLE, new ItemStack(Items.SADDLE));
        level.addFreshEntity(horse);

        NumenPlayer companion = spawnAt(helper, "gametest_rider", new BlockPos(3, 2, 6), false);
        Vec3 target = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(12, 2, 8)));
        companion.startRiding(horse, true);
        helper.onEachTick(() -> {
            if (companion.getVehicle() == horse) {
                InputDriver.steerVehicle(companion, target);
            }
        });

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, horse.position().distanceTo(target) < 3.0, "the horse has not run to the target");
            Checks.assertTrue(helper, !companion.isLocalPlayer(), "she claims to be a client's own player on the server");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 自载具守卫:对自己坐着的船再按右键必须立刻了结,不许挂死同步槽。
     * 证据链用第三个动作闭合——守卫失效时按压永远等不到准星确认,后续的
     * 同步破块也就永远轮不上;石头碎了 = 槽是活的。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_vehicle")
    public static void interact_own_vehicle_ends_immediately(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 6; x <= 9; x++) {
            for (int z = 6; z <= 9; z++) {
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 1, z)),
                        Blocks.WATER.defaultBlockState());
            }
        }
        BlockPos boatAt = helper.absolutePos(new BlockPos(7, 2, 7));
        var boat = EntityType.OAK_BOAT.create(level, EntitySpawnReason.STRUCTURE);
        boat.snapTo(boatAt.getX() + 0.5, boatAt.getY() - 1, boatAt.getZ() + 0.5, 0, 0);
        level.addFreshEntity(boat);
        BlockPos stone = helper.absolutePos(new BlockPos(7, 2, 5));
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());

        NumenPlayer companion = spawnAt(helper, "gametest_seated", new BlockPos(7, 2, 4), true);
        helper.runAfterDelay(2, () -> {
            companion.startRiding(boat, true);
            lua(companion, "minecraft.use_entity(" + ref(boat) + ")");
        });
        helper.runAfterDelay(30, () -> {
            lua(companion, "minecraft.hit(" + xyz(stone) + ")");
        });

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, level.getBlockState(stone).isAir(),
                    "the follow-up dig never ran — the self-click press hung the sync slot");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 盔甲架立在一根 4 高的柱子顶上:不垫不挖就够不着。 */
    private static net.minecraft.world.entity.decoration.ArmorStand standOnPillar(GameTestHelper helper,
                                                                                     net.minecraft.world.level.block.Block block) {
        ServerLevel level = helper.getLevel();
        for (int y = 2; y <= 5; y++) {
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(10, y, 8)), block.defaultBlockState());
        }
        BlockPos top = helper.absolutePos(new BlockPos(10, 6, 8));
        var stand = new net.minecraft.world.entity.decoration.ArmorStand(
                level, top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
        level.addFreshEntity(stand);
        return stand;
    }

    /** 跟不上也说清:目标在够不着的基岩柱顶,她一块能垫的方块也没有——受理当场回,说每条路都要垫方块、她没带料。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_terrain")
    public static void follow_without_blocks_to_build_with_is_refused_at_once(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var stand = standOnPillar(helper, Blocks.BEDROCK);
        NumenPlayer companion = spawnAt(helper, "gametest_tailless", new BlockPos(3, 2, 8), false);
        ToolRun follow = lua(companion, "minecraft.follow(" + ref(stand) + ", {distance = 3})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, follow.done() && !follow.succeeded() && follow.task() == null,
                    "follow should be refused at once, got: " + follow.outcome());
            Checks.assertTrue(helper, follow.outcome().contains("can't keep up") && follow.outcome().contains("blocks"),
                    "the reason must say she has no blocks to build with: " + follow.outcome());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    // ---- 地形边界:高台、水沟 ----

    /**
     * 一座三格高、3×3 的基岩台,台顶是 (11,5,7)。基岩挖不动,想上去只能垫方块(黑曜石原版空手也挖得动,只是慢,
     * 寻路照样会挖出台阶上去)。
     */
    private static BlockPos bedrockTower(GameTestHelper helper) {
        for (int x = 10; x <= 12; x++) {
            for (int z = 6; z <= 8; z++) {
                for (int y = 2; y <= 4; y++) {
                    helper.getLevel().setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)),
                            Blocks.BEDROCK.defaultBlockState());
                }
            }
        }
        return helper.absolutePos(new BlockPos(11, 5, 7));
    }

    /** 允许改地形,但身上没有能垫的方块:上不去,回执说清楚缺的是垫脚的方块。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_terrain")
    public static void goto_up_a_tower_without_materials_says_so(GameTestHelper helper) {
        BlockPos top = bedrockTower(helper);
        NumenPlayer companion = spawnAt(helper, "gametest_grounded", new BlockPos(3, 2, 7), false);
        ToolRun walk = lua(companion, "minecraft.walk(" + xyz(top) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "the walk has not finished");
            Checks.assertTrue(helper, !walk.succeeded() && walk.outcome().contains("blocks this walk may spend"),
                    "the failure does not say she has nothing to pillar with: " + walk.outcome());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    // ---- y 给得不对:水底、岩浆 ----

    /**
     * 场地垫高一层,中间一道一格宽的岩浆沟横着拦住大半边,只在一头留出通路:她绕过去到达目标,
     * 一路上没着过火、没掉过血。
     */
    @GameTest(template = "floor16", timeoutTicks = 213, batch = "numen_terrain")
    public static void goto_goes_around_a_lava_channel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                boolean lava = x == 8 && z >= 1 && z <= 12;
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 2, z)),
                        lava ? Blocks.LAVA.defaultBlockState() : Blocks.STONE.defaultBlockState());
            }
        }
        BlockPos target = helper.absolutePos(new BlockPos(13, 3, 7));
        NumenPlayer companion = spawnAt(helper, "gametest_firewalker", new BlockPos(3, 3, 7), false);
        ToolRun walk = lua(companion, "minecraft.walk(" + xyz(target) + ")");
        boolean[] burned = new boolean[1];
        helper.onEachTick(() -> burned[0] |= companion.isOnFire() || companion.getHealth() < companion.getMaxHealth());

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, walk.done(), "goto has not finished");
            Checks.assertTrue(helper, walk.succeeded() && companion.blockPosition().distSqr(target) <= 2,
                    "she did not get past the lava: " + walk.outcome());
            Checks.assertTrue(helper, !burned[0], "she was burned on the way");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    // ---- follow:跟主人、跟的东西没了 ----

    /** 跟着主人:主人挪到场地另一头,她跟过去停在身边;跟上了也不收场,跟到时长到了才收。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_terrain")
    public static void follow_the_owner_keeps_up_when_they_move(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_shadow", new BlockPos(4, 2, 4), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_wanderer");
        ToolRun follow = lua(companion, "minecraft.follow()");
        BlockPos far = helper.absolutePos(new BlockPos(13, 2, 13));

        steps(helper)
                .thenIdle(20)
                .thenExecute(() -> owner.snapTo(far.getX() + 0.5, far.getY(), far.getZ() + 0.5))
                .thenWaitUntil(() -> Checks.assertTrue(helper, companion.distanceTo(owner) <= 4.5,
                        "she did not catch up with the owner: " + companion.distanceTo(owner)))
                .thenExecute(() -> Checks.assertTrue(helper, !follow.ended(),
                        "follow ended before its time was up: " + follow.outcome()))
                .thenExecute(() -> {
                    CompanionFactory.despawn(level.getServer(), companion);
                    leave(owner);
                })
                .thenSucceed();
    }

    /** 跟着一头猪:跟到了身边,猪没了,跟随自己收场,回执说跟的东西不在了。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_terrain")
    public static void follow_an_entity_ends_when_it_is_gone(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = net.minecraft.world.entity.EntityType.PIG.create(level, EntitySpawnReason.STRUCTURE);
        BlockPos at = helper.absolutePos(new BlockPos(11, 2, 11));
        pig.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        pig.setNoAi(true);
        level.addFreshEntity(pig);
        NumenPlayer companion = spawnAt(helper, "gametest_swinefollower", new BlockPos(3, 2, 3), false);
        ToolRun follow = lua(companion, "minecraft.follow(" + ref(pig) + ")");

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, companion.distanceTo(pig) <= 4.5,
                        "she did not catch up with the pig: " + companion.distanceTo(pig)))
                .thenExecute(pig::discard)
                .thenWaitUntil(() -> Checks.assertTrue(helper, follow.ended() && !follow.succeeded()
                                && follow.outcome().contains("is gone"),
                        "follow did not end when the pig was gone: " + follow.outcome()))
                .thenExecute(() -> CompanionFactory.despawn(level.getServer(), companion))
                .thenSucceed();
    }
}
