package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.plugins.minecraft.nav.CompanionPorts;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 挖掘:{@code minecraft.dig} 挖点名的格(扫描来的一团、框出来的坑、一格坐标):手够得着的先挖(中间隔着什么不问),够不着的走到
 * 够得着剩下最多格的地方再挖;挖出来的东西落在地上,这件活不捡。挖一块区域的整件事是这条原子命令一轮轮组合
 * ({@link GameTestKit#mine}):树冠上的原木与埋矿。
 */
public class DigGameTests {

    /** 走不动、附近有敌人,手边的活仍能照常报价、受理并完成。 */
    @GameTest(template = "floor16", timeoutTicks = 160, batch = ON_FOOT)
    public static void digs_in_reach_without_walking_speed_near_a_hostile(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos cell = new BlockPos(7, 2, 8);
        level.setBlockAndUpdate(helper.absolutePos(cell), Blocks.DIRT.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_slow_dig", new BlockPos(5, 2, 8), false);
        var hostile = still(helper, EntityType.ZOMBIE, new BlockPos(13, 2, 8));
        helper.assertTrue(!CompanionPorts.dangers(companion).current().isEmpty(), "the threat was not detected");
        companion.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 6));
        Mining mine = mine(companion, "{" + at(helper, cell) + "}", 1);
        succeedWhen(helper, () -> {
            helper.assertTrue(mine.done(), "dig has not finished");
            helper.assertTrue(companion.getAttributeValue(Attributes.MOVEMENT_SPEED) == 0, "the body can walk");
            helper.assertTrue(mine.succeeded() && mine.dug() == 1, "dig failed: " + mine.outcome());
            helper.assertTrue(level.getBlockState(helper.absolutePos(cell)).isAir(), "the target remains");
            hostile.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 树冠上的原木站在地上挖:两根金合欢原木悬在她脚上五格、六格,四周一圈树叶,她身上只有一把斧头,
     * 没有垫脚的方块。爬上去贴着它们是做不到的;站在底下,眼睛离它们在交互距离里——够得着就挖。
     */
    @GameTest(template = "floor16", timeoutTicks = 207, batch = ON_FOOT)
    public static void dig_canopy_logs_from_the_ground(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState leaves = Blocks.ACACIA_LEAVES.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT, true);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                for (int y = 6; y <= 8; y++) {
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(8 + dx, y, 8 + dz)), leaves);
                }
            }
        }
        List<BlockPos> logs = List.of(new BlockPos(8, 7, 8), new BlockPos(8, 8, 8));
        for (BlockPos rel : logs) {
            level.setBlockAndUpdate(helper.absolutePos(rel), Blocks.ACACIA_LOG.defaultBlockState());
        }
        NumenPlayer companion = spawnAt(helper, "gametest_canopy", new BlockPos(4, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.IRON_AXE));
        Mining mine = mineScanned(helper, companion, 9, "minecraft:acacia_log", 2);

        succeedWhen(helper, () -> {
            helper.assertTrue(mine.done(), "dig has not finished");
            helper.assertTrue(mine.succeeded() && mine.dug() >= 2,
                    "the canopy logs were not dug from the ground: " + mine.outcome());
            for (BlockPos rel : logs) {
                helper.assertTrue(level.getBlockState(helper.absolutePos(rel)).isAir(),
                        "a canopy log is still up at " + rel.toShortString());
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 够不着就如实收工:一根去皮白桦原木悬在她脚上八格,站在底下眼睛离它 5.38 格,出了交互距离;她没有垫脚的方块,
     * 爬不上去。任务不该站着一遍遍重搜同一条走不通的路,而是收场、说清楚够不着,原因是寻路给的那一条(要垫方块而身上没有)。
     * 场地要够高:原木得在场地的屏障顶棚底下,垫了方块才真够得着。
     */
    @GameTest(template = "floor20", timeoutTicks = 200, batch = ON_FOOT)
    public static void dig_out_of_reach_ends_instead_of_hanging(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos logRel = new BlockPos(8, 10, 8);
        level.setBlockAndUpdate(helper.absolutePos(logRel), Blocks.STRIPPED_BIRCH_LOG.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_skyward", new BlockPos(7, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.IRON_AXE));
        Mining mine = mineScanned(helper, companion, 9, "minecraft:stripped_birch_log", 1);

        succeedWhen(helper, () -> {
            helper.assertTrue(mine.done(), "dig has not finished");
            String reply = mine.outcome();
            helper.assertTrue(!mine.succeeded() && reply.contains("found no path to target")
                            && reply.contains("every way needs blocks to pillar or bridge with"),
                    "an out-of-reach log did not end as unreachable for want of blocks to pillar with: " + reply);
            helper.assertTrue(level.getBlockState(helper.absolutePos(logRel)).is(Blocks.STRIPPED_BIRCH_LOG),
                    "the out-of-reach log is gone");
            // 悬着的原木收走,后面批次的扫描不会把它当目标
            level.removeBlock(helper.absolutePos(logRel), false);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    // ==================== 真实地形挖掘用例(模板取自实际存档地形)====================

    /**
     * 埋在石头里的钻石:一块九乘九、六层高的深板岩,中间埋着四颗深板岩钻石矿;她站在顶上,手持铁镐
     * 往下挖进去,挖掉 2 颗矿。盯的是埋矿的站位:脚不能高于矿,得一路挖着往下走,再就地挖矿。
     */
    @GameTest(template = "floor20", timeoutTicks = 390, batch = ON_FOOT)
    public static void dig_buried_diamonds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int x = 5; x <= 13; x++) {
            for (int z = 5; z <= 13; z++) {
                for (int y = 2; y <= 7; y++) {
                    level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)),
                            Blocks.DEEPSLATE.defaultBlockState());
                }
            }
        }
        for (BlockPos rel : List.of(new BlockPos(9, 3, 9), new BlockPos(10, 3, 9), new BlockPos(9, 3, 10),
                new BlockPos(9, 4, 9))) {
            level.setBlockAndUpdate(helper.absolutePos(rel), Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState());
        }
        BlockPos spawn = helper.absolutePos(new BlockPos(9, 8, 9));
        NumenPlayer companion = Bodies.spawn(level.getServer(), UUID.randomUUID(),
                "gametest_miner", UUID.randomUUID(), level,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5));
        companion.getInventory().add(new ItemStack(Items.IRON_PICKAXE));

        Mining mine = mineScanned(helper, companion, 8, "minecraft:deepslate_diamond_ore", 2);

        succeedWhen(helper, () -> {
            helper.assertTrue(mine.done(), "dig has not finished");
            helper.assertTrue(mine.succeeded() && mine.dug() >= 2,
                    "companion has not dug 2 diamond ores: " + mine.outcome());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 矿紧挨着岩浆:挖开它岩浆就会淌出来,所以这一格不挖。回执交代它挖不成的原因(贴着流体),矿与岩浆都原样。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void dig_leaves_ore_that_borders_lava(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos ore = helper.absolutePos(new BlockPos(6, 2, 4));
        BlockPos lava = helper.absolutePos(new BlockPos(7, 2, 4));
        // 岩浆关在一个石头兜里,只有挨着矿的那一面敞着
        for (BlockPos wall : List.of(new BlockPos(8, 2, 4), new BlockPos(7, 2, 3), new BlockPos(7, 2, 5),
                new BlockPos(7, 3, 4))) {
            level.setBlockAndUpdate(helper.absolutePos(wall), Blocks.STONE.defaultBlockState());
        }
        level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState());
        level.setBlockAndUpdate(lava, Blocks.LAVA.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_careful", new BlockPos(3, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        Mining mine = mineScanned(helper, companion, 8, "minecraft:iron_ore", 1);

        succeedWhen(helper, () -> {
            helper.assertTrue(mine.done(), "dig has not finished");
            helper.assertTrue(!mine.succeeded() && mine.outcome().contains("can't be dug: breaking it would let liquid in"),
                    "the reply does not say the ore by the lava cannot be broken: " + mine.outcome());
            helper.assertTrue(level.getBlockState(ore).is(Blocks.IRON_ORE)
                            && level.getBlockState(lava).is(Blocks.LAVA),
                    "the ore was broken or the lava got out");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 服务端挖掘状态机里"正在挖一格方块"的私有字段:挖掘器照真客户端发 START/STOP,服务端收没收下这一下只记在它上面,
     * 读它区分"服务端还在挖"与"服务端把这一下退回来了"。GameTest 里的名字是 Mojang 名,各平台一致。
     */
    private static final java.lang.invoke.VarHandle DESTROYING_BLOCK = gameModeField("isDestroyingBlock");

    /** 服务端挖掘状态机里"挂着一格延迟破坏"的私有字段:用例读它确认场景搭对了(鼠标不读)。 */
    private static final java.lang.invoke.VarHandle DELAYED_DESTROY = gameModeField("hasDelayedDestroy");

    private static java.lang.invoke.VarHandle gameModeField(String name) {
        try {
            return java.lang.invoke.MethodHandles
                    .privateLookupIn(net.minecraft.server.level.ServerPlayerGameMode.class, java.lang.invoke.MethodHandles.lookup())
                    .findVarHandle(net.minecraft.server.level.ServerPlayerGameMode.class, name, boolean.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** 服务端这一刻认不认为她正在挖一格方块。 */
    private static boolean digging(NumenPlayer companion) {
        return (boolean) DESTROYING_BLOCK.get(companion.gameMode);
    }

    /**
     * 手里的镐挖不下这种矿(木镐对钻石矿):照挖。矿没了、什么都没掉,回执说什么都没掉、这种矿要对口的工具才掉东西,交回的值里
     * 记着有一格什么都没掉。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = ON_FOOT)
    public static void dig_with_a_tool_that_yields_no_drop_digs_and_says_so(GameTestHelper helper) {
        BlockPos ore = helper.absolutePos(new BlockPos(6, 2, 4));
        helper.getLevel().setBlockAndUpdate(ore, Blocks.DIAMOND_ORE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_underequipped", new BlockPos(3, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.WOODEN_PICKAXE));
        ToolRun dig = lua(companion, "local r = minecraft.dig(" + xyz(ore) + ")\n"
                + "return {dug = r.dug, without_drops = r.without_drops, drops = #r.drops + #r.on_ground}");

        succeedWhen(helper, () -> {
            helper.assertTrue(dig.done(), "dig has not finished");
            helper.assertTrue(dig.succeeded(), "the dig failed: " + dig.receipt());
            com.google.gson.JsonObject returned = dig.data().getAsJsonObject("returned");
            helper.assertTrue(returned.get("dug").getAsInt() == 1 && returned.get("without_drops").getAsInt() == 1
                            && returned.get("drops").getAsInt() == 0,
                    "the value does not say one cell was dug and dropped nothing: " + dig.receipt());
            helper.assertTrue(helper.getLevel().getBlockState(ore).isAir(), "the ore is still there: " + dig.receipt());
            helper.assertTrue(companion.getInventory().countItem(Items.DIAMOND) == 0, "a diamond dropped");
            helper.assertTrue(dig.receipt().contains("Nothing dropped.")
                            && dig.receipt().contains("diamond_ore drops only when dug with a tool that fits it"),
                    "the receipt does not say nothing dropped and why: " + dig.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 点名的方块都不在了:一块绿宝石矿,她看见之后被人挖走了;照看见的样子点名它挖,派发当场拒收,不满世界乱走,如实说点名的都不在了、
     * 下一步照抄哪一行再看。点名的几格本来就只是空气,也当场拒收,说那几格里没有可挖的。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void dig_blocks_that_are_gone_says_so_and_how_to_look_again(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_prospector", new BlockPos(3, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        BlockPos start = helper.absolutePos(new BlockPos(3, 2, 4));
        BlockPos gone = helper.absolutePos(new BlockPos(5, 2, 4));
        BlockPos air = helper.absolutePos(new BlockPos(5, 3, 4));
        ToolRun dig = lua(companion, "minecraft.dig({name = \"minecraft:emerald_ore\", pos = " + xyz(gone) + "})");
        ToolRun dug = lua(companion, "minecraft.dig(" + xyz(air) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(dig.done() && dug.done(), "dig has not finished");
            helper.assertTrue(!dig.succeeded() && dig.task() == null && "not_found".equals(dig.kind())
                            && dig.outcome().contains("the blocks given are all gone or have changed since they were "
                                    + "seen, so I did not start")
                            && "minecraft.find_blocks(\"minecraft:emerald_ore\")".equals(dig.hint()),
                    "the refusal does not say the blocks are gone and how to look again: " + dig.outcome() + " | "
                            + dig.hint());
            helper.assertTrue(!dug.succeeded() && dug.task() == null && "not_found".equals(dug.kind())
                            && dug.outcome().contains("the 1 cell(s) given hold nothing to dig — air or fluid"),
                    "the refusal does not say the cells hold nothing: " + dug.outcome());
            helper.assertTrue(companion.blockPosition().distSqr(start) <= 4, "she wandered off looking for it");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 挖到一半主人按停止:活按主人停止收场,那块黑曜石还在,挖掘的裂纹也收掉了。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void owner_stop_mid_dig_leaves_the_block(GameTestHelper helper) {
        BlockPos block = helper.absolutePos(new BlockPos(5, 2, 4));
        helper.getLevel().setBlockAndUpdate(block, Blocks.OBSIDIAN.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_interrupted", new BlockPos(3, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
        Mining mine = mineScanned(helper, companion, 8, "minecraft:obsidian", 1);

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(digging(companion),
                        "she has not started digging the obsidian"))
                .thenExecute(() -> com.dwinovo.numen.api.task.CompanionTickDispatcher.cancelFor(companion))
                .thenWaitUntil(() -> helper.assertTrue(mine.done() && mine.outcome().startsWith("the owner pressed Stop"),
                        "the dig did not end as stopped by the owner: " + mine.outcome()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(helper.getLevel().getBlockState(block).is(Blocks.OBSIDIAN),
                            "the obsidian was broken after the stop");
                    helper.assertTrue(!digging(companion), "she is still digging after the stop");
                })
                .thenExecute(() -> CompanionFactory.despawn(helper.getLevel().getServer(), companion))
                .thenSucceed();
    }

    /**
     * 要 12 就是 12。够挖 20 块的金块,只要 12 个。金块摆成两排、当中留出走道,她站在走道当中:她够得着每一块,也够得着每一件
     * 掉落物,不必挖穿目标才能走过去。
     *
     * <p>要几格数的是挖掉的格:挖掉 12 块,挖出来的 12 块在她背包里或落在地上,一块不多一块不少(#69)。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = ON_FOOT)
    public static void dig_stops_at_the_requested_count(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        int field = 0;
        for (int x = 4; x <= 13; x++) {
            for (int z : new int[]{6, 10}) {
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, 2, z)),
                        Blocks.GOLD_BLOCK.defaultBlockState());
                field++;
            }
        }
        final int blocks = field;
        NumenPlayer companion = spawnAt(helper, "gametest_counter", new BlockPos(8, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        Mining mine = mineScanned(helper, companion, 7, "minecraft:gold_block", 12);

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(mine.done(), "dig has not finished"))
                .thenWaitUntil(() -> {
                    helper.assertTrue(mine.succeeded(), "dig failed: " + mine.outcome());
                    int held = companion.getInventory().countItem(Items.GOLD_BLOCK);
                    int left = 0;
                    for (int x = 4; x <= 13; x++) {
                        for (int z : new int[]{6, 10}) {
                            if (level.getBlockState(helper.absolutePos(new BlockPos(x, 2, z)))
                                    .is(Blocks.GOLD_BLOCK)) {
                                left++;
                            }
                        }
                    }
                    helper.assertTrue(blocks - left == 12,
                            "asked for 12 blocks, broke " + (blocks - left));
                    long onTheGround = level.getEntitiesOfClass(
                            net.minecraft.world.entity.item.ItemEntity.class,
                            new net.minecraft.world.phys.AABB(helper.absolutePos(new BlockPos(8, 2, 8)))
                                    .inflate(24.0),
                            ie -> ie.getItem().is(Items.GOLD_BLOCK)).stream().mapToInt(ie -> ie.getItem().getCount()).sum();
                    helper.assertTrue(held + onTheGround == 12, "12 blocks were dug, but she holds " + held + " and "
                            + onTheGround + " lie on the ground");
                })
                .thenExecute(() -> CompanionFactory.despawn(level.getServer(), companion))
                .thenSucceed();
    }
    // ==================== 挖点名的格 ====================

    /**
     * 挖一格:点名它的坐标。一捆干草块在她手边,{@code minecraft.dig(pos)} 当场挖掉;挖只管挖,那一捆落在地上、没进背包,
     * 收场说挖了 1 格、挖出了一捆、它还在地上——那段账与交回的 {@code drops}、{@code on_ground} 说的是同一件。她一步没动。
     * 只挖点名的那一格:旁边另一捆没点名的干草原样立着。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void dig_one_cell_by_its_coordinates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos hay = helper.absolutePos(new BlockPos(9, 2, 5));
        level.setBlockAndUpdate(hay, Blocks.HAY_BLOCK.defaultBlockState());
        BlockPos spare = helper.absolutePos(new BlockPos(9, 2, 8));
        level.setBlockAndUpdate(spare, Blocks.HAY_BLOCK.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_one_cell", new BlockPos(6, 2, 5), false);
        BlockPos stand = companion.blockPosition();
        ToolRun dig = lua(companion, "minecraft.dig(" + xyz(hay) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(dig.done(), "work dig has not finished");
            helper.assertTrue(dig.succeeded() && dig.outcome().startsWith("dug 1 cell(s) of hay_block"),
                    "the cell was not dug: " + dig.outcome());
            var result = dig.result(com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.Dug.class);
            helper.assertTrue(result.drops().equals(List.of(new com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.DugOut(
                            "minecraft:hay_block", 1))) && result.onGround().size() == 1
                            && result.onGround().get(0).item().equals("minecraft:hay_block")
                            && result.onGround().get(0).count() == 1
                            && companion.getInventory().countItem(Items.HAY_BLOCK) == 0,
                    "the hay is not told as dug out and lying on the ground: " + result);
            helper.assertTrue(dig.outcome().contains("Dug out: 1 hay_block. Of that, on the ground now: 1 hay_block"),
                    "the reply does not say what was dug out and where it is: " + dig.outcome());
            helper.assertTrue(level.getBlockState(hay).isAir(), "the hay is still there");
            helper.assertTrue(level.getBlockState(spare).is(Blocks.HAY_BLOCK), "the hay that was not named was dug");
            helper.assertTrue(companion.blockPosition().equals(stand), "she moved to dig a cell within her reach");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 服务端把挖到一半的一格挂成延迟破坏:她这头在一个游戏刻里连按,累满 1 就送 STOP,服务端那头才过了零刻、进度远不够,
     * 黑曜石还在。方块还在、键还按着就同一格再挖一轮,方块没了就是挖掉了:中途不报"没让挖",最后报挖掉了,
     * 挖出来的黑曜石落在地上。(场景的前提——第一次 STOP 之后服务端确实挂着延迟破坏——由用例读服务端的记账确认,鼠标不读。)
     */
    @GameTest(template = "floor16", timeoutTicks = 561, batch = ON_FOOT)
    public static void the_mouse_waits_for_the_delayed_destroy_the_server_still_holds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos obsidian = helper.absolutePos(new BlockPos(8, 2, 8));
        level.setBlockAndUpdate(obsidian, Blocks.OBSIDIAN.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_delayed", new BlockPos(6, 2, 8), false);
        companion.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
        com.dwinovo.numen.api.permission.PermissionStore.of(companion.getServer(), companion.getOwnerUuid())
                .preset(companion.getUUID(), com.dwinovo.numen.permission.Preset.BYPASS);
        var mouse = companion.mouse();
        com.dwinovo.numen.api.entity.Mouse.Strike[] refused = {null};

        steps(helper)
                .thenExecute(() -> companion.look().at(Vec3.atCenterOf(obsidian)))
                .thenExecute(() -> {
                    // 一个刻里连按到她这头送出 STOP 为止
                    for (int presses = 0; presses < 2000 && !mouse.stopSent(); presses++) {
                        mouse.dig(obsidian);
                    }
                    helper.assertTrue(level.getBlockState(obsidian).is(Blocks.OBSIDIAN) && mouse.stopSent()
                                    && (boolean) DELAYED_DESTROY.get(companion.gameMode),
                            "the server did not hold the block as a delayed destroy: " + level.getBlockState(obsidian));
                })
                .thenWaitUntil(() -> {
                    var strike = mouse.dig(obsidian);
                    if (strike instanceof com.dwinovo.numen.api.entity.Mouse.Strike.Refused && refused[0] == null) {
                        refused[0] = strike;
                    }
                    helper.assertTrue(refused[0] == null, "the mouse gave up on a block that was still there: " + refused[0]);
                    helper.assertTrue(strike instanceof com.dwinovo.numen.api.entity.Mouse.Strike.Broke,
                            "the obsidian has not broken yet: " + strike);
                    helper.assertTrue(level.getBlockState(obsidian).isAir(), "the block is still there");
                    helper.assertTrue(!level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                                    new net.minecraft.world.phys.AABB(obsidian).inflate(1.5),
                                    item -> item.getItem().is(Items.OBSIDIAN)).isEmpty(),
                            "the obsidian she dug out is not lying where it was dug");
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 服务端把这一格挂成延迟破坏、自己在两次调用之间把它挖掉:挖掉了就是挖掉了,回执报挖到一格、挖出来的东西对得上。
     * 做法:她带着急迫效果挖黑曜石,这一头的进度累得快;累到九成时去掉效果,于是送 STOP 那一刻服务端按没有效果的速度算,进度不够,
     * 挂成延迟破坏。服务端随后在自己的刻里挖掉它——那一刻方块不再"要挖",任务不能把它当"不用挖了"丢掉而报"一格没挖"。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = ON_FOOT)
    public static void dig_counts_a_block_the_server_breaks_as_a_delayed_destroy(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos obsidian = helper.absolutePos(new BlockPos(8, 2, 8));
        level.setBlockAndUpdate(obsidian, Blocks.OBSIDIAN.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_hasty", new BlockPos(6, 2, 8), false);
        companion.getInventory().add(new ItemStack(Items.DIAMOND_PICKAXE));
        companion.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.DIG_SPEED,
                100000, 4, false, false));
        ToolRun dig = lua(companion, "minecraft.dig(" + xyz(obsidian) + ")");

        succeedWhen(helper, () -> {
            if (companion.mouse().progress() >= 0.9f && companion.hasEffect(net.minecraft.world.effect.MobEffects.DIG_SPEED)) {
                companion.removeAllEffects();
            }
            helper.assertTrue(dig.done(), "work dig has not finished");
            helper.assertTrue(dig.succeeded() && dig.outcome().startsWith("dug 1 cell(s) of obsidian"),
                    "the obsidian the server broke was not counted: " + dig.outcome());
            var drops = dig.result(com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.Dug.class).drops();
            helper.assertTrue(drops.equals(List.of(new com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.DugOut("minecraft:obsidian", 1))),
                    "what she dug out does not match: " + drops);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 够得着就挖得动,中间隔着什么不问:铁矿在一堵两格高的石墙后面,她在墙这边,手够得着矿、却看不见它。{@code minecraft.dig} 点名
     * 那块矿:矿挖掉了,墙上一格没少,她一步没动,挖出来的粗铁落在墙那边的地上——回执与交回的 {@code drops}、{@code on_ground}
     * 说的是同一件。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void dig_reaches_through_a_wall_and_the_drop_lies_behind_it(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> wall = new java.util.ArrayList<>();
        for (int z = 11; z <= 13; z++) {
            for (int y = 2; y <= 3; y++) {
                BlockPos cell = helper.absolutePos(new BlockPos(6, y, z));
                level.setBlockAndUpdate(cell, Blocks.STONE.defaultBlockState());
                wall.add(cell);
            }
        }
        BlockPos ore = helper.absolutePos(new BlockPos(7, 2, 12));
        level.setBlockAndUpdate(ore, Blocks.IRON_ORE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_through_wall", new BlockPos(4, 2, 12), false);
        companion.getInventory().add(new ItemStack(Items.IRON_PICKAXE));
        BlockPos stand = companion.blockPosition();
        ToolRun dig = lua(companion, "minecraft.dig(" + xyz(ore) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(dig.done(), "work dig has not finished");
            helper.assertTrue(dig.succeeded() && level.getBlockState(ore).isAir(), "the ore was not dug: " + dig.outcome());
            for (BlockPos cell : wall) {
                helper.assertTrue(level.getBlockState(cell).is(Blocks.STONE), "the wall in between was dug at " + cell);
            }
            helper.assertTrue(companion.blockPosition().equals(stand), "she moved to dig a block within her reach");
            var result = dig.result(com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.Dug.class);
            helper.assertTrue(companion.getInventory().countItem(Items.RAW_IRON) == 0
                            && result.drops().equals(List.of(new com.dwinovo.numen.plugins.minecraft.task.dig.DigCompanionTask.DugOut(
                                    "minecraft:raw_iron", 1))) && result.onGround().size() == 1
                            && result.onGround().get(0).item().equals("minecraft:raw_iron")
                            && dig.outcome().contains("Dug out: 1 raw_iron."),
                    "the raw iron is not told as lying on the ground: " + dig.outcome() + " | " + result);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 挖完去捡:她挖手边一捆干草,交回的 {@code on_ground} 里就是落在地上的那一捆,走到它跟前({@code minecraft.walk(item)})
     * 就捡起来了。挖和捡是她的程序里的两步。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = ON_FOOT)
    public static void walking_to_what_a_dig_left_on_the_ground_picks_it_up(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos hay = helper.absolutePos(new BlockPos(9, 2, 13));
        level.setBlockAndUpdate(hay, Blocks.HAY_BLOCK.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_dig_then_pick", new BlockPos(6, 2, 13), false);
        ToolRun dig = lua(companion, "local r = minecraft.dig(" + xyz(hay) + ")\n"
                + "for _, item in ipairs(r.on_ground) do minecraft.walk(item) end\n"
                + "return #r.on_ground");

        succeedWhen(helper, () -> {
            helper.assertTrue(dig.done(), "the program has not finished");
            helper.assertTrue(dig.succeeded() && dig.data().get("returned").getAsInt() == 1,
                    "the dig did not hand back the one drop on the ground: " + dig.receipt());
            helper.assertTrue(companion.getInventory().countItem(Items.HAY_BLOCK) == 1,
                    "walking to the drop did not pick it up: " + dig.receipt());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 扫描来的一团只挖还是当时那种方块的格:四块铜矿一扫成一团,都在她手边;开挖之前有人把其中一块换成了石头。她照扫描给的方块
     * 原样点名,挖掉另外三块,那块石头原样留着。
     */
    @GameTest(template = "floor16", timeoutTicks = 288, batch = ON_FOOT)
    public static void dig_a_scanned_cluster_digs_what_still_holds_the_scanned_block(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> ores = List.of(new BlockPos(8, 2, 6), new BlockPos(9, 2, 6), new BlockPos(8, 3, 6),
                new BlockPos(9, 2, 7));
        for (BlockPos rel : ores) {
            level.setBlockAndUpdate(helper.absolutePos(rel), Blocks.COPPER_ORE.defaultBlockState());
        }
        BlockPos changed = helper.absolutePos(ores.get(2));
        NumenPlayer companion = spawnAt(helper, "gametest_copper", new BlockPos(6, 2, 6), false);
        companion.getInventory().add(new ItemStack(Items.STONE_PICKAXE));
        ToolRun scanned = scan(companion, 7, "minecraft:copper_ore");
        ToolRun[] dig = new ToolRun[1];

        succeedWhen(helper, () -> {
            if (dig[0] == null) {
                helper.assertTrue(scanned.reply() != null, "the scan has not replied");
                level.setBlockAndUpdate(changed, Blocks.STONE.defaultBlockState());
                dig[0] = lua(companion, "minecraft.dig(" + blocksIn(scanned.reply()) + ")");
            }
            helper.assertTrue(dig[0].done(), "work dig has not finished");
            helper.assertTrue(dig[0].succeeded() && dig[0].outcome().startsWith("dug 3 cell(s) of copper_ore"),
                    "the three copper ores still there were not dug out: " + dig[0].outcome());
            for (BlockPos rel : ores) {
                BlockPos cell = helper.absolutePos(rel);
                helper.assertTrue(cell.equals(changed) ? level.getBlockState(cell).is(Blocks.STONE)
                                : level.getBlockState(cell).isAir(),
                        "the wrong cell was dug or left at " + rel.toShortString());
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 够不着就走过去:一排珠光蛙明灯从她跟前伸到十格外,一扫成一团,整团交给 {@code minecraft.dig}。她挖掉手够得着的那几块,
     * 走到够得着剩下最多块的地方接着挖,全挖掉才收场,回执说挖了几格、没有剩下够不着的。
     */
    @GameTest(template = "floor20", timeoutTicks = 600, batch = ON_FOOT)
    public static void dig_walks_up_to_what_is_out_of_reach_and_digs_it_all(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> vein = new java.util.ArrayList<>();
        for (int x = 6; x <= 18; x++) {
            BlockPos cell = helper.absolutePos(new BlockPos(x, 2, 10));
            level.setBlockAndUpdate(cell, Blocks.PEARLESCENT_FROGLIGHT.defaultBlockState());
            vein.add(cell);
        }
        NumenPlayer companion = spawnAt(helper, "gametest_vein_edge", new BlockPos(7, 2, 8), false);
        BlockPos stand = companion.blockPosition();
        ToolRun scanned = scan(companion, 18, "minecraft:pearlescent_froglight");
        ToolRun[] dig = new ToolRun[1];

        succeedWhen(helper, () -> {
            if (dig[0] == null) {
                helper.assertTrue(scanned.done() && scanned.succeeded(), "the scan has not replied: " + scanned.reply());
                dig[0] = lua(companion, "minecraft.dig(" + blocksIn(scanned.reply()) + ")");
            }
            helper.assertTrue(dig[0].done(), "work dig has not finished");
            String said = dig[0].outcome();
            helper.assertTrue(dig[0].succeeded() && said.startsWith("dug " + vein.size() + " cell(s) of pearlescent_froglight")
                            && !said.contains("out of my reach"),
                    "the reply does not say the whole vein was dug: " + said);
            for (BlockPos cell : vein) {
                helper.assertTrue(level.getBlockState(cell).isAir(), "a froglight is left at " + cell.toShortString());
            }
            helper.assertTrue(companion.blockPosition().distSqr(stand) > 9, "she dug it all without walking along it");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    // ==================== 远处:只报告,怎么过去由模型写 ====================

    /** "x,y,z" 的写法,和回执里点坐标的一样。 */
    private static String coords(BlockPos p) {
        return p.getX() + "," + p.getY() + "," + p.getZ();
    }

    /** 数字(坐标、件数、刻数)抹掉,比两份回执的措辞。 */
    private static String withoutNumbers(String reply) {
        return reply.replaceAll("-?\\d+", "#");
    }
}
