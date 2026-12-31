package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Bodies;
import com.dwinovo.numen.plugins.minecraft.combat.Menace;
import com.dwinovo.numen.plugins.minecraft.combat.Swing;
import com.dwinovo.numen.plugins.minecraft.nav.Trip;
import com.dwinovo.numen.plugins.minecraft.task.chain.HostileResponse;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.dwinovo.numen.api.task.TaskRecord;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/** 战斗:走位带与点名攻击({@code attack});她四周的怪:附近栏、被锁定、没了。 */
public class CombatGameTests {

    /** 战斗批次前置:普通难度(和平会把僵尸当场收走)+ 半夜(白天僵尸会被晒死)。 */
    @BeforeBatch(batch = "numen_combat")
    public static void prepareCombatBatch(ServerLevel level) {
        settleWorld(level, Difficulty.NORMAL, MIDNIGHT);
    }

    /**
     * 走位带:她该稳在「它够不着我」与「我够得着它」之间,而且真的能砍到。
     *
     * <p>盯的是两个反复出错的地方:外沿一旦超过她的够到距离,她会停在打不到的位置站着挨打
     * (实测在 4.0~4.8 之间摆、有效血量 8 掉到 5);内沿一旦叠上格量化补偿,带宽从 1.28 压到
     * 0.57,格分辨率装不下,寻路一路失败,她停在边缘不动。
     */
    @GameTest(template = "floor16", timeoutTicks = 405, batch = "numen_combat")
    public static void combat_holds_the_skirmish_band(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(3, 2, 3));
        Zombie zombie = spawnZombie(helper, new BlockPos(11, 2, 11), companion);

        double inner = Menace.rawDangerRadius(zombie, companion);
        double outer = Swing.reachTo(
                companion.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE),
                zombie.getBbWidth());
        float startHealth = zombie.getHealth();

        int[] insideBand = {0};
        succeedWhen(helper, () -> {
            helper.assertTrue(companion.isAlive(), "companion died to a single zombie");
            double d = companion.distanceTo(zombie);
            if (d >= inner && d <= outer) {
                insideBand[0]++;
            }
            // 砍掉血就说明外沿确实在够得着的范围内 —— 站在打不到的地方是这条最先抓的病。
            helper.assertTrue(zombie.getHealth() < startHealth || !zombie.isAlive()
                            || insideBand[0] < 200,
                    "companion never landed a hit: distance " + String.format("%.2f", d)
                            + " band [" + String.format("%.2f", inner) + ", "
                            + String.format("%.2f", outer) + "]");
            // 倒下、而且最后伤它的是她:被收走或被别的东西弄死的僵尸也"不在了",那不算她打赢
            helper.assertTrue(zombie.isDeadOrDying() && zombie.getLastHurtByMob() == companion,
                    "zombie still up, or it did not fall to her");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 够得比她还远的怪(原版里是十四号往上的史莱姆:它的击打范围随身宽按对角放大,她的够到距离只加半个身宽):打得着
     * 又挨不着的那条带不存在,走位环的内沿归零,她照样走进够得着的地方砍它,而不是在编走位目标时出错收场。史莱姆不动
     * 不还手,测的只是她走不走过去打。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void attack_walks_in_on_a_creature_that_outreaches_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(2, 2, 2));
        var slime = EntityType.SLIME.create(level);
        helper.assertTrue(slime != null, "slime did not spawn");
        slime.setSize(14, true);
        BlockPos at = helper.absolutePos(new BlockPos(11, 2, 11));
        slime.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        slime.setNoAi(true);
        level.addFreshEntity(slime);
        helper.assertTrue(Menace.rawDangerRadius(slime, companion) >= Swing.reachTo(
                        companion.getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE), slime.getBbWidth()),
                "this slime does not outreach her, the scene tests nothing");
        float startHealth = slime.getHealth();
        TaskRecord<?> record = lua(companion, "minecraft.attack(" + ref(slime) + ")").task();

        succeedWhen(helper, () -> {
            helper.assertTrue(record.getResult() == null || !record.getResult().message().contains("internal error"),
                    "the attack broke down: " + record.getResult());
            helper.assertTrue(slime.getHealth() < startHealth && slime.getLastHurtByMob() == companion,
                    "she never walked in to hit the slime");
            slime.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 目标站在它那一格的远边上:她那一格离它那一格三格整,可她眼睛到它碰撞箱有三格多,手够不着。走位说到了、出手说够不着,
     * 她就站在原地一刀不挥,直到任务超时;走位与出手问的是同一个"够得着",她就会再往前走一格去打。僵尸不动不还手,测的只是
     * 她走不走进够得着的地方。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void attack_steps_in_on_a_target_at_the_far_edge_of_its_cell(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(5, 2, 8));
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(8, 2, 8));
        zombie.moveTo(at.getX() + 0.95, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        float startHealth = zombie.getHealth();
        ToolRun attack = lua(companion, "minecraft.attack(" + ref(zombie) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(attack.task() != null, "the attack was not accepted: " + attack.reply());
            helper.assertTrue(zombie.getHealth() < startHealth && zombie.getLastHurtByMob() == companion,
                    "she stood " + String.format("%.2f", companion.distanceTo(zombie))
                            + " away and never hit the zombie: " + attack.task().getResult());
            zombie.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 要打的那只一刻不停地在原地晃(真的怪围着主人打时就是这样):走位的目标跟着它每刻都变,从她脚下派出去的那次搜索得搜完,
     * 不能每变一次就作废重派——那样一次也搜不完,她站在远处一步不动。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void attack_closes_in_on_a_target_that_never_stands_still(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(2, 2, 8));
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(12, 2, 8));
        zombie.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        zombie.setNoAi(true);
        level.addFreshEntity(zombie);
        float startHealth = zombie.getHealth();
        // 每刻在它那一格里挪一点,不出格;按这条用例自己的刻数挪,不按全服的时间(那要看前面的用例跑了多久)
        helper.onEachTick(() -> zombie.setPos(at.getX() + 0.5 + 0.2 * Math.sin(helper.getTick() * 0.7),
                zombie.getY(), at.getZ() + 0.5 + 0.2 * Math.cos(helper.getTick() * 0.7)));
        ToolRun attack = lua(companion, "minecraft.attack(" + ref(zombie) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(attack.task() != null, "the attack was not accepted: " + attack.reply());
            helper.assertTrue(zombie.getHealth() < startHealth && zombie.getLastHurtByMob() == companion,
                    "she is still " + String.format("%.2f", companion.distanceTo(zombie))
                            + " away and never hit the jittering zombie: " + attack.task().getResult());
            zombie.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 站在够得着的位置上砍一只不动的怪:到位期间一趟路也不开。站位到了就是到了,不是"到了就拆、下一刻再开一趟"——那样站着砍
     * 的每三刻就派一次搜索。怪血很厚,砍的过程里它不会倒;观察的是第一下命中之后,连着四十刻她手上没有一趟路,且这期间还在砍。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_combat")
    public static void attack_in_place_opens_no_trip(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(3, 2, 8));
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(5, 2, 8));
        zombie.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        zombie.setNoAi(true);
        zombie.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2000.0);
        zombie.setHealth(2000.0f);
        level.addFreshEntity(zombie);
        float startHealth = zombie.getHealth();
        ToolRun attack = lua(companion, "minecraft.attack(" + ref(zombie) + ")");

        int[] idleTicks = {0};
        float[] healthWhenIdleBegan = {0};
        succeedWhen(helper, () -> {
            helper.assertTrue(attack.task() != null, "the attack was not accepted: " + attack.reply());
            boolean hit = zombie.getHealth() < startHealth;
            if (!hit || Trip.current(companion) != null) {
                idleTicks[0] = 0;
            } else if (idleTicks[0]++ == 0) {
                healthWhenIdleBegan[0] = zombie.getHealth();
            }
            helper.assertTrue(idleTicks[0] >= 40 && zombie.getHealth() < healthWhenIdleBegan[0],
                    "she never settled into place and kept hitting without a trip in hand (idle ticks "
                            + idleTicks[0] + ")");
            zombie.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 离真玩家很远时,要打的那只站在隔壁区块里:邻区块得和她脚下这块一样在跑实体刻,否则那只是冻住的——挨了
     * 第一下之后受击无敌帧永远不退,她一直等着出第二刀,它也打不死。GameTest 的场地区块是钉住的,这里搬到两千格外、高处
     * 一块没人钉的地方现搭一条石台,让她作为玩家带起来的区块成为那里唯一的票据。僵尸不动,测的只是她能不能把它打死。
     */
    @GameTest(template = "floor16", timeoutTicks = 480, batch = "numen_combat")
    public static void attack_finishes_a_target_across_a_chunk_border_far_from_players(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // 她站在区块 cx 的东边沿上,僵尸站在隔壁区块 cx + 1 的西边沿上
        BlockPos near = helper.absolutePos(BlockPos.ZERO);
        int cx = (near.getX() >> 4) + 128;
        int cz = near.getZ() >> 4;
        int y = 200;
        int z = cz * 16 + 7;
        // 两块和它们周围的区块先阻塞着生成完:要等的"进实体刻"只看刻数,生成慢一点就超时(见 GameTestKit.generateChunks)
        GameTestKit.generateChunks(level, new BlockPos(cx * 16, y, z), 2);
        GameTestKit.generateChunks(level, new BlockPos((cx + 1) * 16, y, z), 2);
        for (int x = cx * 16 + 10; x <= cx * 16 + 20; x++) {
            level.setBlockAndUpdate(new BlockPos(x, y - 1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        }
        NumenPlayer companion = Bodies.spawn(level.getServer(), java.util.UUID.randomUUID(),
                "gametest_far_fighter", java.util.UUID.randomUUID(), level,
                new net.minecraft.world.phys.Vec3(cx * 16 + 13.5, y, z + 0.5));
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");
        ToolRun[] attack = new ToolRun[1];

        // 等她带起来的区块把两块都立起来、跑上实体刻,放下僵尸;世界里找得到它了再下命令
        steps(helper)
                .thenWaitUntil(() -> {
                    helper.assertTrue(level.isPositionEntityTicking(companion.blockPosition()),
                            "her own chunk is not entity-ticking yet");
                    helper.assertTrue(level.isPositionEntityTicking(new BlockPos(cx * 16 + 16, y, z)),
                            "the chunk across the border is not entity-ticking yet");
                })
                .thenExecute(() -> {
                    zombie.moveTo(cx * 16 + 16.5, y, z + 0.5, 0.0f, 0.0f);
                    zombie.setNoAi(true);
                    level.addFreshEntity(zombie);
                })
                .thenWaitUntil(() -> helper.assertTrue(level.getEntity(zombie.getId()) == zombie,
                        "the zombie never showed up in the world; she is at " + companion.blockPosition()
                                + " in chunk " + companion.chunkPosition()))
                .thenExecute(() -> attack[0] = lua(companion, "minecraft.attack(" + ref(zombie) + ")"))
                .thenWaitUntil(() -> {
                    helper.assertTrue(attack[0].task() != null, "the attack was not accepted: " + attack[0].reply());
                    helper.assertTrue(zombie.isDeadOrDying() && zombie.getLastHurtByMob() == companion,
                            "the zombie across the chunk border is still up (health " + zombie.getHealth()
                                    + ", hurt time " + zombie.hurtTime + "): " + attack[0].task().getResult());
                })
                .thenExecute(() -> {
                    zombie.discard();
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 点名打不敌对的东西:一头猪,附近一只怪都没有。她必须走过去把它打掉——走位目标由
     * "有没有目标"决定,不由"附近有没有怪"决定;后者只是躲避场。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void attack_hunts_a_named_passive_target(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(2, 2, 2));
        var pig = EntityType.PIG.create(level);
        helper.assertTrue(pig != null, "pig did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(13, 2, 13));
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        pig.setNoAi(true);   // 站着别跑,这条测的是她走不走过去,不是追逐
        level.addFreshEntity(pig);
        TaskRecord<?> record = lua(companion, "minecraft.attack(" + ref(pig) + ")").task();

        succeedWhen(helper, () -> {
            helper.assertTrue(pig.isDeadOrDying() && pig.getLastHurtByMob() == companion,
                    "the pig is still alive — she never walked over to hit it");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 点名攻击按身份(种类@UUID 前六位)认目标:认得到就受理,认不到当场失败。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void attack_finds_its_target_by_id_or_fails_at_once(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        var pig = EntityType.PIG.create(level);
        helper.assertTrue(pig != null, "pig did not spawn");
        BlockPos at = helper.absolutePos(new BlockPos(13, 2, 13));
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        pig.setNoAi(true);
        level.addFreshEntity(pig);
        BlockPos spawn = helper.absolutePos(new BlockPos(2, 2, 2));
        NumenPlayer companion = com.dwinovo.numen.api.gametest.Bodies.summon(server, java.util.UUID.randomUUID(),
                "gametest_uuid_hunter", level, new net.minecraft.world.phys.Vec3(spawn.getX() + 0.5, spawn.getY(),
                        spawn.getZ() + 0.5));
        ToolRun nobody = lua(companion, "minecraft.attack(\"pig@999998\")");
        ToolRun attack = lua(companion, "minecraft.attack(" + ref(pig) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(nobody.done() && !nobody.succeeded() && nobody.outcome().contains("999998"),
                    "naming only missing entities did not fail on the spot: " + nobody.reply());
            helper.assertTrue(attack.task() != null, "the attack was not accepted: " + attack.reply());
            com.dwinovo.numen.api.entity.Companions.dismiss(server, companion);
            pig.discard();
        });
    }

    /** 两只同码的生物(UUID 前六位一样):点名它们的短码被拒绝,回执并列出是哪几只,不猜其中一只。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_combat")
    public static void two_mobs_with_the_same_code_are_refused_naming_both(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var first = EntityType.PIG.create(level);
        var second = EntityType.COW.create(level);
        helper.assertTrue(first != null && second != null, "the mobs did not spawn");
        second.setUUID(new java.util.UUID(first.getUUID().getMostSignificantBits() ^ 1L,
                first.getUUID().getLeastSignificantBits()));
        BlockPos at = helper.absolutePos(new BlockPos(13, 2, 13));
        first.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        second.moveTo(at.getX() - 2.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        level.addFreshEntity(first);
        level.addFreshEntity(second);
        NumenPlayer companion = spawnAt(helper, "gametest_same_code", new BlockPos(3, 2, 3), false);
        ToolRun attack = lua(companion, "minecraft.attack(" + ref(first) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(attack.done() && !attack.succeeded() && attack.task() == null
                            && attack.outcome().contains("names 2 entities")
                            && attack.outcome().contains(com.dwinovo.numen.api.sdk.EntityLabel.of(first))
                            && attack.outcome().contains(com.dwinovo.numen.api.sdk.EntityLabel.of(second)),
                    "a shared code was not refused with both candidates: " + attack.reply());
            first.discard();
            second.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 库里的 {@code minecraft.clear_hostiles}:四周两只僵尸,一次 {@code minecraft.attack} 打一只,打到范围里一只不剩,返回打了几场。两只都倒在
     * 她手下,一场一个 minecraft.attack。半径给小,不扫到隔壁场地。
     */
    @GameTest(template = "floor16", timeoutTicks = 315, batch = "numen_combat")
    public static void fight_clear_fights_every_hostile_around_her_one_at_a_time(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(8, 2, 8));
        List<Zombie> zombies = List.of(still(helper, EntityType.ZOMBIE, new BlockPos(4, 2, 8)), still(helper, EntityType.ZOMBIE, new BlockPos(12, 2, 9)));
        ToolRun clear = lua(companion, "return minecraft.clear_hostiles(7)");

        succeedWhen(helper, () -> {
            helper.assertTrue(clear.receipt() != null, "minecraft.clear_hostiles has not finished");
            helper.assertTrue(clear.ranToTheEnd() && clear.receipt().contains("\\nreturned: 2"),
                    "minecraft.clear_hostiles did not end after two fights: " + clear.receipt());
            helper.assertTrue(clear.tasks("minecraft.attack").size() == 2,
                    "not one minecraft.attack per zombie: " + clear.receipt());
            for (Zombie zombie : zombies) {
                helper.assertTrue(zombie.isDeadOrDying() && zombie.getLastHurtByMob() == companion,
                        "a zombie is still up, or it did not fall to her");
            }
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 主人选了"躲避",可跑不掉就就地还手:手里有剑,一只僵尸追着她,脚下是悬在半空的一块 5×5 石台——四下
     * 三十二格内没有能站的落点。这一场应对先躲,找不到落点就改成还手,僵尸挨了她的剑,整场只留一份账,账里写的是战斗而不是躲开。
     * 石台搬到两千格外、高处一块没人钉的地方,和隔壁场地不沾边,所以四下确实无处可去;她周围的区块由她这个玩家自己带起来,等她脚下进了实体刻再开始。本能事件进她的收件箱,读得到。
     */
    @GameTest(template = "floor16", timeoutTicks = 500, batch = "numen_combat")
    public static void a_body_told_to_run_with_nowhere_to_go_fights_back(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos near = helper.absolutePos(BlockPos.ZERO);
        // 石台在场地东面两千多格外,远在真玩家之外;再按场地在批里的位置拉开,相邻场地的石台隔着六十格以上(她要的是三十二格内没有别的落点,
        // 同一用例铺几份并行时也一样),不靠坐标的绝对大小,总在世界边界之内
        int cx = (near.getX() + 2560 + Math.floorMod(near.getX(), 8192) * 2) >> 4;
        int cz = (near.getZ() + Math.floorMod(near.getZ(), 8192) * 2) >> 4;
        int y = 200;
        int x0 = cx * 16 + 6;
        int z0 = cz * 16 + 6;
        // 她脚下的区块和周围先阻塞着生成完:要等的"进实体刻"只看刻数,生成慢一点就超时(见 GameTestKit.generateChunks)
        GameTestKit.generateChunks(level, new BlockPos(x0, y, z0), 2);
        for (int x = x0; x < x0 + 5; x++) {
            for (int z = z0; z < z0 + 5; z++) {
                level.setBlockAndUpdate(new BlockPos(x, y - 1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
            }
        }
        NumenPlayer companion = Bodies.spawn(level.getServer(),
                java.util.UUID.randomUUID(), "gametest_cornered", java.util.UUID.randomUUID(), level,
                new net.minecraft.world.phys.Vec3(x0 + 3.5, y, z0 + 2.5));
        companion.getRandom().setSeed(ENTITY_SEED);
        companion.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        companion.getFoodData().setFoodLevel(20);
        chooseResponse(companion, HostileResponse.FLEE);
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(level.isPositionEntityTicking(companion.blockPosition()),
                        "the chunk she stands in is not entity-ticking yet"))
                .thenIdle(40)
                .thenExecute(() -> {
                    // 进世界时血是满的:站稳了僵尸才来
                    // 她和僵尸都不吃击退(由用例摆):一击会把挨打的推开两格多,石台只有 5×5,谁从两百格高处掉下去
                    // 都不是这条要看的"跑不掉就还手"了——掉下去的是僵尸,她就成了追一只往下掉的怪;
                    // 僵尸照常追着打(随机数定了种子,见 GameTestKit#ENTITY_SEED)
                    companion.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)
                            .setBaseValue(1.0);
                    zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE)
                            .setBaseValue(1.0);
                    zombie.getRandom().setSeed(ENTITY_SEED);
                    zombie.moveTo(x0 + 0.5, y, z0 + 2.5, 0.0f, 0.0f);
                    zombie.setTarget(companion);
                    level.addFreshEntity(zombie);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(zombie.getLastHurtByMob() == companion,
                            "cornered, she did not fight back (zombie health " + zombie.getHealth() + ")");
                    var accounts = accountsOf(companion);
                    helper.assertTrue(accounts.size() == 1 && accounts.get(0).text().contains("shown=\"numen_minecraft.reflex.fight_"),
                            "not exactly one account saying she fought: " + events(companion));
                })
                .thenExecute(() -> {
                    zombie.discard();
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 原版玩家刚进世界的 60 刻里不受伤害,打她要等这段过去。 */
    private static final long SPAWN_PROTECTION_TICKS = 70;

    /** 一次普通击退(力度 0.4)在平地上把站着的她推开的距离,停稳后向东量,单位格:下限。 */
    private static final double KNOCKBACK_MIN = 1.5;
    /** 同上,上限。 */
    private static final double KNOCKBACK_MAX = 2.5;

    /** 等她落地、水平速度归零,再断言她向东退开的距离在 {@link #KNOCKBACK_MIN} 到 {@link #KNOCKBACK_MAX} 之间。 */
    private static void assertKnockedBackAndSettled(GameTestHelper helper, NumenPlayer companion, Vec3 start) {
        Vec3 v = companion.getDeltaMovement();
        helper.assertTrue(companion.onGround() && v.x == 0 && v.z == 0, "she has not settled yet: velocity=" + v);
        double dx = companion.getX() - start.x;
        helper.assertTrue(dx >= KNOCKBACK_MIN && dx <= KNOCKBACK_MAX,
                "knockback distance out of range: dx=" + dx + ", expected " + KNOCKBACK_MIN + ".." + KNOCKBACK_MAX);
    }

    /**
     * 玩家打她一下,她被击退。原版玩家打玩家时把击退发包给目标客户端、再把服务端速度撤回;她没有客户端,
     * 挨打时 {@code NumenPlayer.hurt} 清掉 {@code hurtMarked},原版不走那一支,击退留在她身上(ADR body 0013)。
     * 攻击者站在她西边,她该被推向东,停稳后退开的距离在原版一次普通击退的范围里。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void a_players_hit_knocks_her_back(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "knocked_by_player", new BlockPos(8, 2, 8), false);
        var attacker = presentPlayer(helper, null, "gametest_puncher");
        Vec3 start = companion.position();
        attacker.teleportTo(level, start.x - 1.0, start.y, start.z, 270.0f, 0.0f);
        // 测试服务器默认不许玩家互相伤害(专用服务器读 server.properties 的 pvp)
        boolean pvp = level.getServer().isPvpAllowed();
        level.getServer().setPvpAllowed(true);
        // 全服的开关:不论这条成败都放回去,后面的用例不继承
        com.dwinovo.numen.api.gametest.TestCleanup.whenFinished(helper, () -> level.getServer().setPvpAllowed(pvp));
        boolean[] hit = {false};
        long ready = level.getGameTime() + SPAWN_PROTECTION_TICKS;
        succeedWhen(helper, () -> {
            helper.assertTrue(level.getGameTime() >= ready, "she is still under spawn protection");
            if (!hit[0]) {
                hit[0] = true;
                attacker.attack(companion);
            }
            assertKnockedBackAndSettled(helper, companion, start);
            leave(attacker);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 怪打她,击退照旧:服务端上的速度本来就是对的,和玩家打她停稳后退开的距离一样。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void a_zombies_hit_knocks_her_back(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "knocked_by_zombie", new BlockPos(8, 2, 8), false);
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(7, 2, 8));
        Vec3 start = companion.position();
        boolean[] hit = {false};
        long ready = level.getGameTime() + SPAWN_PROTECTION_TICKS;
        succeedWhen(helper, () -> {
            helper.assertTrue(level.getGameTime() >= ready, "she is still under spawn protection");
            if (!hit[0]) {
                hit[0] = true;
                zombie.doHurtTarget(companion);
            }
            assertKnockedBackAndSettled(helper, companion, start);
            zombie.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 她此刻请求里的 {@code <nearby>} 一栏;半径里什么都没有是空串。 */
    private static String nearbyOf(NumenPlayer companion) {
        String state = com.dwinovo.numen.api.seat.ServerSeats.state(companion.getUUID()).text();
        int from = state.indexOf("<nearby");
        return from < 0 ? "" : state.substring(from, state.indexOf("</nearby>") + "</nearby>".length());
    }

    /**
     * 附近栏逐个列出和她有关系的(盯着她的、她名下的)、敌对的、叫得出名字或有主的,先后照这个次序;锁定了她的注明,有主的写是谁的,
     * 起了名字的带着名字;其余按种类计数,不逐个列。请求里每次现取,她四周什么样它就什么样。
     */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_combat")
    public static void nearby_lists_what_matters_and_counts_the_rest(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_nearby_list", new BlockPos(8, 2, 8), false);
        Zombie hunter = still(helper, EntityType.ZOMBIE, new BlockPos(11, 2, 8));
        hunter.setTarget(companion);
        Zombie idle = still(helper, EntityType.ZOMBIE, new BlockPos(8, 2, 13));
        var wolf = EntityType.WOLF.create(level);
        BlockPos wolfAt = helper.absolutePos(new BlockPos(6, 2, 8));
        wolf.moveTo(wolfAt.getX() + 0.5, wolfAt.getY(), wolfAt.getZ() + 0.5, 0.0f, 0.0f);
        wolf.setNoAi(true);
        wolf.tame(companion);
        level.addFreshEntity(wolf);
        // 她主人的狗,起了名字:不是她的、不敌对,叫得出名字又有主,所以逐个列出
        var buddy = InteractGameTests.wolfAt(helper, new BlockPos(8, 2, 4));
        buddy.setTame(true, true);
        buddy.setOwnerUUID(companion.getOwnerUuid());
        buddy.setCustomName(net.minecraft.network.chat.Component.literal("Buddy"));
        for (int i = 0; i < 5; i++) {
            var cow = EntityType.COW.create(level);
            BlockPos at = helper.absolutePos(new BlockPos(2 + i, 2, 2));
            cow.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
            cow.setNoAi(true);
            level.addFreshEntity(cow);
        }
        for (int i = 0; i < 2; i++) {
            BlockPos at = helper.absolutePos(new BlockPos(12, 2, 3 + i));
            // 不带原版给的随机初速(照主流:清零速度):两根挨着放的木棍漂到一起会并成一堆,"两件"就成了一件
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, at.getX() + 0.5, at.getY(),
                    at.getZ() + 0.5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK), 0, 0, 0));
        }

        succeedWhen(helper, () -> {
            String nearby = nearbyOf(companion);
            String wolfId = com.dwinovo.numen.api.sdk.EntityLabel.of(wolf);
            String hunterId = com.dwinovo.numen.api.sdk.EntityLabel.of(hunter);
            String idleId = com.dwinovo.numen.api.sdk.EntityLabel.of(idle);
            helper.assertTrue(nearby.startsWith("<nearby radius=\"16\">"), "no nearby block: " + nearby);
            helper.assertTrue(nearby.contains(hunterId + " 20/20 HP, 3 blocks east, targeting you"),
                    "the mob after her is not listed as such: " + nearby);
            String wolfLine = nearby.lines().filter(line -> line.startsWith(wolfId)).findFirst().orElse("");
            helper.assertTrue(wolfLine.endsWith(" HP, 2 blocks west, owned by you"), "her wolf is not listed as hers: " + nearby);
            String buddyLine = nearby.lines().filter(line -> line.startsWith(
                    com.dwinovo.numen.api.sdk.EntityLabel.of(buddy) + " (Buddy) ")).findFirst().orElse("");
            helper.assertTrue(buddyLine.endsWith(" HP, 4 blocks north, owned by your owner"),
                    "her owner's named dog is not listed with its name and whose it is: " + nearby);
            helper.assertTrue(nearby.indexOf(idleId) < nearby.indexOf(com.dwinovo.numen.api.sdk.EntityLabel.of(buddy)),
                    "the named one does not come after the hostile ones: " + nearby);
            helper.assertTrue(nearby.contains(idleId + " 20/20 HP, 5 blocks south\n"),
                    "the idle hostile is not listed plain: " + nearby);
            helper.assertTrue(nearby.indexOf(wolfId) < nearby.indexOf(hunterId) && nearby.indexOf(hunterId) < nearby.indexOf(idleId),
                    "related first, then hostile, each nearest first: " + nearby);
            helper.assertTrue(nearby.contains("cow×5") && nearby.contains("item×2") && !nearby.contains("cow@"),
                    "the rest is not counted by kind: " + nearby);
            hunter.discard();
            idle.discard();
            wolf.discard();
            buddy.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    private static Zombie spawnZombie(GameTestHelper helper, BlockPos rel, NumenPlayer target) {
        ServerLevel level = helper.getLevel();
        Zombie zombie = EntityType.ZOMBIE.create(level);
        helper.assertTrue(zombie != null, "zombie did not spawn");
        BlockPos at = helper.absolutePos(rel);
        zombie.getRandom().setSeed(ENTITY_SEED);
        zombie.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        zombie.setTarget(target);
        level.addFreshEntity(zombie);
        return zombie;
    }

    /** 主人替她选了遇到敌对生物时的做法。 */
    private static void chooseResponse(NumenPlayer companion, HostileResponse response) {
        boolean set = com.dwinovo.numen.api.entity.CompanionOptions.set(companion.level().getServer(),
                companion.getUUID(), HostileResponse.OPTION, response.id());
        if (!set) {
            throw new AssertionError("the hostile-mobs option is not declared");
        }
    }

    /** 身体应对敌对生物那一条本能交到她手里的账。 */
    private static List<com.dwinovo.numen.api.agent.inbox.EventQueue.Entry> accountsOf(NumenPlayer companion) {
        return eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.REFLEX).stream()
                .filter(e -> e.text().contains("reflex=\"mob_defense\"")).toList();
    }

    /** 此刻送到她手里的急件。 */
    private static List<com.dwinovo.numen.api.agent.inbox.EventQueue.Entry> urgentOf(NumenPlayer companion) {
        return events(companion).stream().filter(com.dwinovo.numen.api.agent.inbox.EventQueue.Entry::urgent).toList();
    }

    /** 她收件箱里此刻某种类型的事件。 */
    private static List<com.dwinovo.numen.api.agent.inbox.EventQueue.Entry> eventsOf(NumenPlayer companion, String type) {
        return events(companion).stream().filter(e -> e.type().equals(type)).toList();
    }

    /**
     * 打她的怪倒下:关注集里的对象(打了她的)被移出世界,发一次不急的 gone,附原因(死了)和打倒它的是谁;她自己打倒的写 you。
     * 主人选了"不动",身体不接管,倒下是用例自己动的手。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_combat")
    public static void a_mob_in_her_focus_that_dies_is_reported_gone_with_who_killed_it(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_gone_killed", new BlockPos(8, 2, 8), false);
        chooseResponse(companion, HostileResponse.NOTHING);
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(11, 2, 8));
        String id = com.dwinovo.numen.api.sdk.EntityLabel.of(zombie);

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(zombie.damageSources().mobAttack(zombie), 1.0f))
                .thenIdle(5)
                .thenExecute(() -> zombie.hurt(companion.damageSources().playerAttack(companion), 100.0f))
                .thenIdle(40)
                .thenExecute(() -> {
                    var gone = eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.GONE);
                    helper.assertTrue(gone.size() == 1 && !gone.get(0).urgent()
                                    && gone.get(0).text().contains("mob=\"" + id + "\"")
                                    && gone.get(0).text().contains("reason=\"killed\"")
                                    && gone.get(0).text().contains("by=\"you\""),
                            "no gone event with the cause and the killer: " + gone);
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 走出半径不发 gone:关注集里的怪(打了她的)走远了(还在世界里)什么都不说;它之后被移出世界(消失)才发一次,原因写消失。
     * 主人选了"不动",身体不接管。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_combat")
    public static void leaving_the_radius_is_not_gone_but_vanishing_is(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_gone_vanished", new BlockPos(8, 2, 8), false);
        chooseResponse(companion, HostileResponse.NOTHING);
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(11, 2, 8));

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(zombie.damageSources().mobAttack(zombie), 1.0f))
                .thenIdle(5)
                .thenExecute(() -> {
                    zombie.setNoGravity(true);
                    zombie.teleportTo(companion.getX() + 20.0, zombie.getY(), companion.getZ());
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.GONE).isEmpty(),
                            "walking out of the radius was announced as gone: " + events(companion));
                    zombie.discard();
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    var gone = eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.GONE);
                    helper.assertTrue(gone.size() == 1 && gone.get(0).text().contains("reason=\"vanished\""),
                            "no vanished event: " + gone);
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /** 她挨打的事件里,攻击者是短码、带方位。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void being_hit_names_the_attacker_by_its_id_and_says_which_way(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_hurt_label", new BlockPos(8, 2, 8), false);
        chooseResponse(companion, HostileResponse.NOTHING);
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(8, 2, 3));
        String id = com.dwinovo.numen.api.sdk.EntityLabel.of(zombie);

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(zombie.damageSources().mobAttack(zombie), 3.0f))
                .thenIdle(5)
                .thenExecute(() -> {
                    var hurt = eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.COMPANION_HURT);
                    helper.assertTrue(hurt.size() == 1 && hurt.get(0).urgent()
                                    && hurt.get(0).text().contains("by=\"" + id + "\"")
                                    && hurt.get(0).text().contains("bearing=\"north\"")
                                    && hurt.get(0).text().contains(id + " hit you for 3"),
                            "the hurt event does not name the attacker and the way: " + hurt);
                    zombie.discard();
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 她正自己把水平速度往回收(每刻把速度抵成零,像收脚时那样)也照样被打飞:击退带着她走到落地为止,那一段她不改自己的速度。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void a_hit_carries_her_off_even_while_she_holds_herself_still(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_knocked", new BlockPos(8, 2, 8), false);
        chooseResponse(companion, HostileResponse.NOTHING);
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(8, 2, 3));
        net.minecraft.world.phys.Vec3 stood = companion.position();
        helper.onEachTick(() -> {
            var motion = companion.getDeltaMovement();
            companion.controls().impulse(-motion.x, -motion.z);
        });

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(zombie.damageSources().mobAttack(zombie), 1.0f))
                .thenIdle(25)
                .thenExecute(() -> {
                    double carried = Math.hypot(companion.getX() - stood.x, companion.getZ() - stood.z);
                    helper.assertTrue(carried >= 1.0, "the knock did not carry her: she moved " + carried);
                    zombie.discard();
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /** 一只拿着弓、盯着她的骷髅。 */
    private static net.minecraft.world.entity.monster.Skeleton archer(GameTestHelper helper, BlockPos rel, NumenPlayer target) {
        var skeleton = EntityType.SKELETON.create(helper.getLevel());
        helper.assertTrue(skeleton != null, "skeleton did not spawn");
        BlockPos at = helper.absolutePos(rel);
        skeleton.getRandom().setSeed(ENTITY_SEED);
        skeleton.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 90.0f, 0.0f);
        skeleton.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND,
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW));
        skeleton.setTarget(target);
        helper.getLevel().addFreshEntity(skeleton);
        return skeleton;
    }

    /**
     * 十二格外的骷髅射她:它从没走进过击打距离,可它打了她,所以是危险。身体自己去打倒它,她挨的每一箭都有人应付,
     * 不叫醒模型(没有 companion_hurt,也不再有"盯上她"的事件),整场只交一份账。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = "numen_combat")
    public static void a_far_archer_is_fought_down_without_waking_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(2, 2, 8));
        var skeleton = archer(helper, new BlockPos(14, 2, 8), companion);

        succeedWhen(helper, () -> {
            helper.assertTrue(skeleton.isDeadOrDying() && skeleton.getLastHurtByMob() == companion,
                    "the archer is still up, or it did not fall to her");
            helper.assertTrue(accountsOf(companion).size() == 1, "no single account yet: " + events(companion));
            helper.assertTrue(eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.COMPANION_HURT).isEmpty()
                            && events(companion).stream().noneMatch(e -> e.type().equals("targeted")),
                    "she was told about the arrows while her body dealt with them: " + events(companion));
            helper.assertTrue(urgentOf(companion).isEmpty(), "an urgent event woke her: " + urgentOf(companion));
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 落入两格深坑且无远程武器时被坑外骷髅打中:反击任务判寻路不可达后,本能压制这只目标并立刻收场放手,不再下一刻无限重启寻路;
     * 放手后再次挨打时 {@code companion_hurt} 照常送达以叫醒模型。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_combat")
    public static void an_unreachable_attacker_yields_the_body_and_subsequent_hits_wake_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                helper.setBlock(new BlockPos(8 + dx, 2, 8 + dz), net.minecraft.world.level.block.Blocks.STONE);
                helper.setBlock(new BlockPos(8 + dx, 3, 8 + dz), net.minecraft.world.level.block.Blocks.STONE);
            }
        }
        NumenPlayer companion = armedCompanion(helper, new BlockPos(8, 2, 8));
        var skeleton = still(helper, EntityType.SKELETON, new BlockPos(13, 2, 8));
        skeleton.setTarget(companion);
        int[] releasedTicks = {0};

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(skeleton.damageSources().mobAttack(skeleton), 1.0f))
                .thenWaitUntil(() -> {
                    helper.assertTrue(accountsOf(companion).size() == 1
                                    && com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                            "her body did not give up on the unreachable attacker: accounts=" + accountsOf(companion)
                                    + ", hold=" + com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                            "mob_defense re-took the body for the suppressed unreachable attacker");
                    helper.assertTrue(accountsOf(companion).size() == 1,
                            "mob_defense opened another episode: " + accountsOf(companion));
                    helper.assertTrue(++releasedTicks[0] >= 30,
                            "verifying she stays yielded for 30 ticks (" + releasedTicks[0] + ")");
                })
                .thenExecute(() -> companion.hurt(skeleton.damageSources().mobAttack(skeleton), 1.0f))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                            "mob_defense re-took the body on a follow-up hit from the suppressed attacker");
                    helper.assertTrue(accountsOf(companion).size() == 1,
                            "mob_defense opened another episode after the follow-up hit: " + accountsOf(companion));
                    helper.assertTrue(!eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.COMPANION_HURT).isEmpty(),
                            "the follow-up hit did not wake her after her body yielded: " + events(companion));
                    skeleton.discard();
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 她手上有一件长活(等 30 秒)时尸壳一只接一只来:身体接管、打完、放手,槽里的活还是那一件、没有收尾,过程里没有急件;
     * 先后走上来的三只是同一场,放手时只有一份账,账里是三只。
     */
    @GameTest(template = "floor16", timeoutTicks = 500, batch = "numen_combat")
    public static void husks_arriving_one_after_another_do_not_disturb_a_job_she_holds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(8, 2, 8));
        ToolRun wait = lua(companion, "minecraft.wait(30)");
        TaskRecord<?> job = wait.task();
        helper.assertTrue(job != null, "the wait was not accepted: " + wait.reply());
        List<net.minecraft.world.entity.monster.Husk> husks = new java.util.ArrayList<>();
        int[] arrived = {0};
        helper.onEachTick(() -> {
            long tick = helper.getTick();
            if (arrived[0] < 3 && tick >= 5 + 40L * arrived[0]) {
                var husk = EntityType.HUSK.create(level);
                BlockPos at = helper.absolutePos(new BlockPos(arrived[0] % 2 == 0 ? 2 : 14, 2, 8));
                husk.getRandom().setSeed(ENTITY_SEED);
                husk.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
                husk.setTarget(companion);
                level.addFreshEntity(husk);
                husks.add(husk);
                arrived[0]++;
            }
        });

        succeedWhen(helper, () -> {
            helper.assertTrue(arrived[0] == 3 && husks.stream().allMatch(h -> h.isDeadOrDying()),
                    "not every husk is down yet");
            helper.assertTrue(com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                    "her body has not let go yet");
            var accounts = accountsOf(companion);
            helper.assertTrue(accounts.size() == 1 && accounts.get(0).text().contains("shown_args=\"minecraft:husk 3|"),
                    "not exactly one account naming the three husks: " + events(companion));
            helper.assertTrue(urgentOf(companion).isEmpty(), "an urgent event woke her: " + urgentOf(companion));
            helper.assertTrue(wait.task() == job && !job.getState().isTerminal(),
                    "the job she held was replaced or ended: " + job.getState());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 主人选了"躲避":僵尸追她,她往远处跑、一剑不还;追她的东西没了(这里是被收走),整场只留一份账,说的是她躲开了。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_combat")
    public static void told_to_run_she_runs_and_reports_that_she_got_away(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(8, 2, 8));
        chooseResponse(companion, HostileResponse.FLEE);
        Zombie zombie = spawnZombie(helper, new BlockPos(11, 2, 8), companion);
        Vec3 start = zombie.position();
        float full = zombie.getHealth();

        steps(helper)
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(zombie.getHealth() == full, "she hit the zombie instead of running");
                    helper.assertTrue(companion.distanceTo(zombie) > 0 && accountsOf(companion).isEmpty(),
                            "the account came before the chase was over: " + events(companion));
                    helper.assertTrue(com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) != null,
                            "her body does not say it is running");
                    zombie.discard();
                })
                .thenWaitUntil(() -> {
                    var accounts = accountsOf(companion);
                    helper.assertTrue(accounts.size() == 1
                                    && accounts.get(0).text().contains("shown=\"numen_minecraft.reflex.fled\""),
                            "not exactly one account saying she got away: " + events(companion));
                })
                .thenExecute(() -> CompanionFactory.despawn(level.getServer(), companion))
                .thenSucceed();
    }

    /**
     * 主人选了"不动":僵尸打她,她不还手、身体不接管、没有本能的账;每一下挨打都照常叫醒模型。
     */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_combat")
    public static void told_to_do_nothing_she_stands_and_every_hit_reaches_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = armedCompanion(helper, new BlockPos(8, 2, 8));
        chooseResponse(companion, HostileResponse.NOTHING);
        Zombie zombie = spawnZombie(helper, new BlockPos(11, 2, 8), companion);
        float full = zombie.getHealth();

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenWaitUntil(() -> helper.assertTrue(
                        !eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.COMPANION_HURT).isEmpty(),
                        "the zombie's hit did not reach her"))
                .thenExecute(() -> {
                    helper.assertTrue(zombie.getHealth() == full, "she fought back although she was told not to");
                    helper.assertTrue(eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.REFLEX).isEmpty()
                                    && com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                            "her body took over although she was told to do nothing: " + events(companion));
                    zombie.discard();
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 打她的怪是她不许打的(主人把"打实体"定成不许):不是危险,身体不接管;她站着被打,这一下照常叫醒模型。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_combat")
    public static void a_mob_she_may_not_fight_hits_her_and_reaches_her(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_forbidden_foe", new BlockPos(8, 2, 8), false);
        var owner = presentSeatedOwner(helper, companion, "gametest_pacifist");
        com.dwinovo.numen.api.permission.PermissionStore.of(level.getServer(), owner.getUUID()).edit(companion.getUUID(),
                new com.dwinovo.numen.permission.Edit.SetTier(com.dwinovo.numen.permission.Verb.ATTACK,
                        com.dwinovo.numen.permission.Tier.DENY));
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(8, 2, 6));

        steps(helper)
                .thenIdle(70)   // 刚进世界的玩家有一小段出生保护
                .thenExecute(() -> companion.hurt(zombie.damageSources().mobAttack(zombie), 3.0f))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.COMPANION_HURT).size() == 1,
                            "the hit did not reach her: " + events(companion));
                    helper.assertTrue(eventsOf(companion, com.dwinovo.numen.api.agent.inbox.EventTypes.REFLEX).isEmpty()
                                    && com.dwinovo.numen.api.task.CompanionTickDispatcher.holdOf(companion) == null,
                            "her body took over against a mob she may not fight: " + events(companion));
                    zombie.discard();
                    leave(owner);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 只带远程武器的她:背包清空,换成 {@code items}。 */
    private static NumenPlayer shooter(GameTestHelper helper, BlockPos rel, net.minecraft.world.item.ItemStack... items) {
        NumenPlayer companion = armedCompanion(helper, rel);
        companion.getInventory().clearContent();
        for (var item : items) {
            companion.getInventory().add(item);
        }
        return companion;
    }

    /**
     * 原版的弓是远程武器的一个提供者:只带弓和箭的她点名打一只站着不动的僵尸,弓拉开、对准、松手,箭把它射倒。
     * 提供者表里的弓与弩是 Numen 自己登记的两个,和模组的枪走同一条路。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_combat")
    public static void attack_shoots_a_zombie_with_a_bow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = shooter(helper, new BlockPos(2, 2, 8), new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, 64));
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(11, 2, 8));
        lua(companion, "minecraft.attack(" + ref(zombie) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(zombie.isDeadOrDying() && zombie.getLastHurtByMob() == companion,
                    "the zombie is still up — her bow never brought it down");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 测试用的命中扫描武器(一根烈焰棒):每次起手就是一发,打在目标身上,数着打了几发。 */
    private static final class TestGun implements com.dwinovo.numen.api.combat.RangedWeapon {
        final java.util.concurrent.atomic.AtomicInteger shots = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public String name() {
            return "test gun";
        }

        @Override
        public boolean handles(net.minecraft.world.item.ItemStack stack) {
            return stack.is(net.minecraft.world.item.Items.BLAZE_ROD);
        }

        @Override
        public Readiness readiness(NumenPlayer body, net.minecraft.world.item.ItemStack stack) {
            return Readiness.READY;
        }

        @Override
        public com.dwinovo.numen.api.combat.Flight flight(NumenPlayer body, net.minecraft.world.item.ItemStack stack) {
            return new com.dwinovo.numen.api.combat.Flight.Hitscan();
        }

        @Override
        public com.dwinovo.numen.api.combat.Handling handling(NumenPlayer body, net.minecraft.world.item.ItemStack stack) {
            return new com.dwinovo.numen.api.combat.Handling(3.0, 14.0, 30.0);
        }

        @Override
        public Shot begin(NumenPlayer body, net.minecraft.world.item.ItemStack stack) {
            return new Shot() {
                private boolean fired;

                @Override
                public com.dwinovo.numen.api.combat.Flight flight() {
                    return new com.dwinovo.numen.api.combat.Flight.Hitscan();
                }

                @Override
                public boolean aboutToRelease() {
                    return true;
                }

                @Override
                public boolean tick(com.dwinovo.numen.api.combat.Aim aim, net.minecraft.world.entity.Entity target) {
                    if (!aim.aligned(body.getViewVector(1.0f))) {
                        return false;
                    }
                    target.hurt(body.damageSources().playerAttack(body), 6.0f);
                    shots.incrementAndGet();
                    fired = true;
                    return true;
                }

                @Override
                public boolean fired() {
                    return fired;
                }

                @Override
                public void abort() {
                }
            };
        }

        @Override
        public String misfireText() {
            return "the test gun did not fire";
        }
    }

    /**
     * 插件登记的远程武器:没有提供者时一根烈焰棒什么也不是(她挑不到远程武器);经插件的门登记了提供者,同一个她点名打同一只僵尸,
     * 攻击任务挑了它、站在它的环里、用它的命中扫描瞄准,一发发打倒目标。权限照旧由任务提出、权限层裁决。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_combat")
    public static void attack_uses_a_ranged_weapon_a_plugin_provides(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = shooter(helper, new BlockPos(2, 2, 8),
                new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLAZE_ROD));
        Zombie zombie = still(helper, EntityType.ZOMBIE, new BlockPos(11, 2, 8));
        helper.assertTrue(com.dwinovo.numen.plugins.minecraft.combat.Loadout.forTarget(companion, zombie).ranged() == null,
                "she found a ranged weapon in a blaze rod before any plugin provided one");
        TestGun gun = new TestGun();
        com.dwinovo.numen.api.NumenPlugins.register("gt_gun", numen -> numen.rangedWeapon(gun));
        // 插件给的武器全服的同伴都看得见:不论这条成败都撤掉
        com.dwinovo.numen.api.gametest.TestCleanup.whenFinished(helper,
                () -> com.dwinovo.numen.api.NumenPlugins.roster().withdraw("gt_gun"));
        helper.assertTrue(com.dwinovo.numen.plugins.minecraft.combat.Loadout.forTarget(companion, zombie).ranged() != null,
                "she did not pick the plugin's weapon once it was provided");
        lua(companion, "minecraft.attack(" + ref(zombie) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(zombie.isDeadOrDying() && zombie.getLastHurtByMob() == companion && gun.shots.get() >= 1,
                    "the plugin's weapon did not bring the zombie down (shots " + gun.shots.get() + ")");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }
}
