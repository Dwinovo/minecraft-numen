package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.BeforeBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 感知:{@code scan} 组({@code minecraft.block}、{@code minecraft.map}、{@code minecraft.entities}、
 * {@code minecraft.find_blocks})、{@code status} 组({@code minecraft.self}、{@code minecraft.world}、{@code minecraft.owner}),以及
 * {@code minecraft.recipes}。这些不动世界,测的是回执说的是不是眼前的真事;提升成快捷工具的
 * 动作,同一刻从工具与从 {@code command} 读到的一字不差(同源)。
 */
public class PerceptionGameTests {

    // 每个批次都自己定下世界(难度、时刻、天气、模拟距离、权限设置),不继承上一批留下的:批次的先后说不准
    @BeforeBatch(batch = "numen_scan_budget")
    public static void prepareScanBudgetBatch(ServerLevel level) {
        GameTestKit.settleWorld(level, Difficulty.PEACEFUL, GameTestKit.NOON);
    }

    /** 感知批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_perception")
    public static void preparePerceptionBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 看敌对生物那一批的前置:普通难度(和平会把它们当场收走)+ 半夜(白天幻翼会着火)。 */
    @BeforeBatch(batch = "numen_perception_enemies")
    public static void preparePerceptionEnemiesBatch(ServerLevel level) {
        settleWorld(level, Difficulty.NORMAL, MIDNIGHT);
    }

    /** 本地回答的两栏对应主人和同伴各自的实物，查询不改任何一边的物品。 */
    @GameTest(template = "floor16", timeoutTicks = 100, batch = "numen_perception")
    public static void local_question_reads_both_inventories(GameTestHelper helper) {
        var her = spawnAt(helper, "gt_quick", new BlockPos(3, 2, 4), false);
        var owner = presentOwner(helper, her, "gt_ask");
        try {
            owner.getInventory().add(new ItemStack(Items.IRON_INGOT, 3));
            her.getInventory().add(new ItemStack(Items.IRON_INGOT, 5));
            var matches = new java.util.ArrayList<Questions.LocalQuery>();
            Questions.LOCAL_QUERY.askAround(match -> match.apply("我还有多少铁锭？"), (name, query) -> matches.add(query));
            helper.assertTrue(matches.size() == 1, "expected one registered local answer");
            var reply = (TranslatableContents) matches.get(0).answer(owner, her).getContents();
            Object[] args = reply.getArgs();
            helper.assertTrue(reply.getKey().equals("numen_minecraft.quick.count")
                    && args[1].equals(3) && args[2].equals(5) && args[3].equals(8), "wrong local count");
            her.getInventory().add(new ItemStack(Items.COAL));
            matches.clear();
            Questions.LOCAL_QUERY.askAround(match -> match.apply("背包还有几个空位？"), (name, query) -> matches.add(query));
            helper.assertTrue(matches.size() == 1, "expected one registered slot query");
            var slots = (TranslatableContents) matches.get(0).answer(owner, her).getContents();
            helper.assertTrue(slots.getKey().equals("numen_minecraft.quick.space")
                    && slots.getArgs()[0].equals(35) && slots.getArgs()[1].equals(34), "wrong free slot count");
            helper.assertTrue(owner.getInventory().countItem(Items.IRON_INGOT) == 3
                    && her.getInventory().countItem(Items.IRON_INGOT) == 5, "a query moved items");
        } finally {
            leave(owner);
            CompanionFactory.despawn(helper.getLevel().getServer(), her);
        }
        helper.succeed();
    }

    /** 看一格方块:是什么、够不够得着。手边那块石头够得着,场地另一头那块够不着。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void inspect_block_names_the_block_and_its_reach(GameTestHelper helper) {
        BlockPos near = helper.absolutePos(new BlockPos(5, 2, 3));
        BlockPos far = helper.absolutePos(new BlockPos(14, 2, 14));
        helper.getLevel().setBlockAndUpdate(near, Blocks.STONE.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(far, Blocks.STONE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_inspector", new BlockPos(3, 2, 3), false);
        ToolRun atNear = lua(companion, "minecraft.block(" + xyz(near) + ")");
        ToolRun atFar = lua(companion, "minecraft.block(" + xyz(far) + ")");
        ToolRun viaCommand = lua(companion, "minecraft.block({x = " + near.getX() + ", y = " + near.getY() + ", z = " + near.getZ() + "})");

        succeedWhen(helper, () -> {
            JsonObject n = json(atNear);
            JsonObject f = json(atFar);
            helper.assertTrue(n.get("name").getAsString().equals("minecraft:stone") && n.get("in_reach").getAsBoolean(),
                    "the stone beside her is not reported as stone within reach: " + atNear.reply());
            helper.assertTrue(!f.get("in_reach").getAsBoolean(),
                    "the stone across the site is reported within reach: " + atFar.reply());
            helper.assertTrue(atNear.reply().equals(viaCommand.reply()),
                    "scan_block and scan block read differently: " + atNear.reply() + " / " + viaCommand.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 不开界面读箱子:五颗钻石报出来就是五颗钻石;一只箱子从每一面都露出同一份存储,只列一份,面写全,不按面重复。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void inspect_block_storage_lists_a_chest_once_with_all_its_sides(GameTestHelper helper) {
        BlockPos chest = chestWithDiamonds(helper, new BlockPos(5, 2, 3), 5);
        NumenPlayer companion = spawnAt(helper, "gametest_auditor", new BlockPos(3, 2, 3), false);
        ToolRun storage = lua(companion, "minecraft.block(" + xyz(chest) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(storage.succeeded(), "reading the chest failed: " + storage.reply());
            String reply = storage.reply();
            List<?> inventories = storage.field("inventories") instanceof List<?> listed ? listed : List.of();
            helper.assertTrue(inventories.size() == 1 && inventories.get(0) instanceof java.util.Map<?, ?>,
                    "the chest is not listed as exactly one storage: " + reply);
            java.util.Map<?, ?> inventory = (java.util.Map<?, ?>) inventories.get(0);
            helper.assertTrue(List.of("all", "down", "up", "north", "south", "west", "east").equals(inventory.get("sides")),
                    "the chest is not one storage exposed on every side: " + reply);
            helper.assertTrue(List.of(java.util.Map.of("slot", 0L, "item", "minecraft:diamond", "count", 5L))
                            .equals(inventory.get("items")),
                    "the chest's diamonds are not in the reply: " + reply);
            helper.assertTrue(companion.containerMenu == companion.inventoryMenu, "reading the chest opened it");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 俯视图:以她为中心,东边两格的墙是 #,北边两格的台阶是 ^,西边两格的水是 ~。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void look_around_draws_walls_steps_and_water(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(10, 2, 8)), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(10, 3, 8)), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(8, 2, 6)), Blocks.STONE.defaultBlockState());
        // 地板只有一层,底下是空的:先垫一块,水才不会漏下去
        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(6, 0, 8)), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(6, 1, 8)), Blocks.WATER.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_surveyor", new BlockPos(8, 2, 8), false);

        java.util.concurrent.atomic.AtomicReference<ToolRun> map = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ToolRun> viaCommand = new java.util.concurrent.atomic.AtomicReference<>();
        // 图以她脚下那一格为中心,落地之前那一格还没定
        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(companion.onGround(), "she has not landed"))
                .thenExecute(() -> {
                    map.set(lua(companion, "minecraft.map()"));
                    viaCommand.set(lua(companion, "minecraft.map()"));
                })
                .thenWaitUntil(() -> {
                    String m = rows(map.get());
                    helper.assertTrue(cell(m, 2, 0) == '#', "the wall two east is not #: \n" + m);
                    helper.assertTrue(cell(m, 0, -2) == '^', "the step two north is not ^: \n" + m);
                    helper.assertTrue(cell(m, -2, 0) == '~', "the water two west is not ~: \n" + m);
                    helper.assertTrue(m.equals(rows(viaCommand.get())),
                            "two minecraft.map calls draw differently: \n" + m + "\n" + viaCommand.get().reply());
                })
                .thenExecute(() -> CompanionFactory.despawn(helper.getLevel().getServer(), companion))
                .thenSucceed();
    }

    /** 周围的实体:一头猪列在里面,带着能交给 attack 的 id;只看敌对的时候它不在。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void scan_nearby_entities_lists_a_pig_and_filters_by_kind(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(8, 2, 3));
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        pig.setNoAi(true);
        helper.getLevel().addFreshEntity(pig);
        NumenPlayer companion = spawnAt(helper, "gametest_watcher", new BlockPos(3, 2, 3), false);
        ToolRun all = lua(companion, "minecraft.entities(\"all\", {radius = " + 12 + "})");
        ToolRun hostile = lua(companion, "minecraft.entities(\"hostile\", {radius = " + 12 + "})");
        ToolRun viaCommand = lua(companion, "minecraft.entities(\"all\", {radius = 12})");

        succeedWhen(helper, () -> {
            helper.assertTrue(listsEntity(all, pig) && all.reply().contains("pig"),
                    "the pig is not listed with its id: " + all.reply());
            helper.assertTrue(!listsEntity(hostile, pig),
                    "the pig is listed as hostile: " + hostile.reply());
            helper.assertTrue(all.reply().equals(viaCommand.reply()),
                    "scan_entities and scan entities list differently: " + all.reply() + " / "
                            + viaCommand.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 敌对不是按 {@code Monster} 认的:史莱姆、恶魂、幻翼只实现了 {@code Enemy},照样算 hostile——
     * 既在 hostile 的过滤里,每行的 category 也写 hostile,不写成 passive。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception_enemies")
    public static void scan_nearby_entities_counts_enemies_that_are_not_monsters_as_hostile(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Mob> enemies = List.of(
                still(helper, EntityType.SLIME, new BlockPos(8, 2, 3)),
                still(helper, EntityType.GHAST, new BlockPos(8, 5, 8)),
                still(helper, EntityType.PHANTOM, new BlockPos(3, 5, 8)));
        Mob pig = still(helper, EntityType.PIG, new BlockPos(5, 2, 8));
        NumenPlayer companion = spawnAt(helper, "gametest_enemy", new BlockPos(3, 2, 3), false);
        ToolRun all = lua(companion, "minecraft.entities(\"all\", {radius = 12})");
        ToolRun hostile = lua(companion, "minecraft.entities(\"hostile\", {radius = 12})");
        ToolRun passive = lua(companion, "minecraft.entities(\"passive\", {radius = 12})");

        succeedWhen(helper, () -> {
            for (Mob enemy : enemies) {
                String id = enemy.getType().toShortString();
                var row = rowOf(all, enemy);
                helper.assertTrue(row != null && "hostile".equals(row.get("category").getAsString()),
                        "the " + id + " is not listed as hostile: " + all.reply());
                helper.assertTrue(listsEntity(hostile, enemy), "the hostile filter misses the " + id + ": " + hostile.reply());
                helper.assertTrue(!listsEntity(passive, enemy), "the passive filter lists the " + id + ": " + passive.reply());
            }
            helper.assertTrue(!listsEntity(hostile, pig), "the pig is listed as hostile: " + hostile.reply());
            helper.assertTrue(listsEntity(passive, pig), "the passive filter misses the pig: " + passive.reply());
            enemies.forEach(Entity::discard);
            pig.discard();
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 细看一只实体:一个有职业、有等级的村民,{@code profession} 与 {@code trade_level} 两个字段读得出这两样;列一片时的那几样(编号、种类)照样在。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void scan_entity_reads_a_villagers_profession_and_level(GameTestHelper helper) {
        var villager = EntityType.VILLAGER.create(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(8, 2, 3));
        villager.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        villager.setNoAi(true);
        villager.setVillagerData(villager.getVillagerData()
                .setProfession(net.minecraft.world.entity.npc.VillagerProfession.FARMER).setLevel(2));
        helper.getLevel().addFreshEntity(villager);
        NumenPlayer companion = spawnAt(helper, "gametest_census", new BlockPos(3, 2, 3), false);
        ToolRun scan = lua(companion, "minecraft.entity(" + ref(villager) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(scan.succeeded() && "minecraft:villager".equals(scan.field("type"))
                            && com.dwinovo.numen.api.sdk.EntityLabel.of(villager).equals(scan.field("id")),
                    "the villager itself was not read: " + scan.reply());
            helper.assertTrue("minecraft:farmer".equals(scan.field("profession")) && Long.valueOf(2L).equals(scan.field("trade_level")),
                    "the scan does not carry the profession and the level: " + scan.reply());
            villager.discard();
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** {@code minecraft.entities} 的这一页有没有列出这只实体(按它的身份)。 */
    private static boolean listsEntity(ToolRun scan, net.minecraft.world.entity.Entity entity) {
        return rowOf(scan, entity) != null;
    }

    /** {@code minecraft.entities} 的这一页里这只实体的那一行;没列出为 null。 */
    private static com.google.gson.JsonObject rowOf(ToolRun scan, net.minecraft.world.entity.Entity entity) {
        for (var row : valueIn(scan.reply()).getAsJsonArray()) {
            if (row.getAsJsonObject().get("id").getAsString().equals(com.dwinovo.numen.api.sdk.EntityLabel.of(entity))) {
                return row.getAsJsonObject();
            }
        }
        return null;
    }

    /**
     * 列出的狼标出是谁的:她自己驯服的是 {@code you},她主人的是 {@code your owner},别的玩家的(名字查不到)是他的身份,
     * 野狼不写。起了名字的带着名字,没起的不带。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void scan_entities_says_whose_each_wolf_is(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_petcounter", new BlockPos(3, 2, 3), false);
        var hers = InteractGameTests.wolfAt(helper, new BlockPos(6, 2, 3));
        hers.tame(companion);
        var owners = InteractGameTests.wolfAt(helper, new BlockPos(3, 2, 6));
        owners.setTame(true);
        owners.setOwnerUUID(companion.getOwnerUuid());
        owners.setCustomName(net.minecraft.network.chat.Component.literal("Buddy"));
        var strangers = InteractGameTests.wolfAt(helper, new BlockPos(6, 2, 6));
        java.util.UUID stranger = java.util.UUID.randomUUID();
        strangers.setTame(true);
        strangers.setOwnerUUID(stranger);
        var wild = InteractGameTests.wolfAt(helper, new BlockPos(1, 2, 1));
        ToolRun scan = lua(companion, "minecraft.entities(\"passive\", {radius = 8})");

        succeedWhen(helper, () -> {
            var rows = java.util.stream.Stream.of(hers, owners, strangers, wild).map(w -> rowOf(scan, w)).toList();
            helper.assertTrue(rows.stream().allMatch(java.util.Objects::nonNull),
                    "not every wolf is listed: " + scan.reply());
            helper.assertTrue(rows.get(0).has("owner") && rows.get(0).get("owner").getAsString().equals("you"),
                    "her own wolf is not marked as hers: " + rows.get(0));
            helper.assertTrue(rows.get(1).has("owner")
                            && rows.get(1).get("owner").getAsString().equals("your owner"),
                    "her owner's wolf is not marked as his: " + rows.get(1));
            helper.assertTrue(rows.get(1).has("name") && rows.get(1).get("name").getAsString().equals("Buddy")
                            && !rows.get(0).has("name"),
                    "the named wolf does not carry its name, or an unnamed one carries one: " + rows.get(1) + " " + rows.get(0));
            helper.assertTrue(rows.get(2).has("owner")
                            && rows.get(2).get("owner").getAsString().equals("player@" + com.dwinovo.numen.api.sdk.EntityLabel.code(stranger)),
                    "a stranger's wolf does not name its owner: " + rows.get(2));
            helper.assertTrue(!rows.get(3).has("owner"), "a wild wolf is marked as someone's: " + rows.get(3));
            java.util.stream.Stream.of(hers, owners, strangers, wild).forEach(net.minecraft.world.entity.Entity::discard);
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 盯着一只实体,等关于它知道的事里有点名的那个值({@code minecraft.watch}):她的狼站着,盯它最多 30 秒、等它坐下;十刻里它
     * 还站着,还在盯;狼一坐下就交回,交回的那一份里 {@code sitting} 是真——这条用例的时限远短于 30 秒,过得了就是没有等到头。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void time_watch_returns_the_moment_an_entity_is_as_named(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_dogwatcher", new BlockPos(3, 2, 3), false);
        var wolf = InteractGameTests.wolfAt(helper, new BlockPos(6, 2, 3));
        wolf.tame(companion);
        ToolRun watch = lua(companion, "return minecraft.watch(" + ref(wolf)
                + ", {sitting = true}, {timeout = 30}).sitting");

        steps(helper)
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(!watch.done(), "the watch ended while the wolf was still standing: " + watch.receipt());
                    wolf.setOrderedToSit(true);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(watch.done(), "the watch has not returned after the wolf sat down");
                    helper.assertTrue(watch.ranToTheEnd() && watch.data().get("returned").getAsBoolean(),
                            "what the watch returned does not say the wolf sits: " + watch.receipt());
                })
                .thenExecute(() -> {
                    wolf.discard();
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /** 盯着一只猪等它"坐下"(它没有这回事),最多 1 秒:十刻时还在盯,时间到了照样交回它此刻的样子,不算失败。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void time_watch_returns_the_entity_as_it_is_when_the_time_is_up(GameTestHelper helper) {
        Pig pig = EntityType.PIG.create(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(8, 2, 3));
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0.0f, 0.0f);
        pig.setNoAi(true);
        helper.getLevel().addFreshEntity(pig);
        NumenPlayer companion = spawnAt(helper, "gametest_pigwatcher", new BlockPos(3, 2, 3), false);
        ToolRun watch = lua(companion, "return minecraft.watch(" + ref(pig) + ", {tame = {sitting = true}}, {timeout = 1}).type");

        steps(helper)
                .thenIdle(10)
                .thenExecute(() -> helper.assertTrue(!watch.done(), "the watch ended before its second was up: " + watch.receipt()))
                .thenWaitUntil(() -> {
                    helper.assertTrue(watch.done(), "the watch has not returned");
                    helper.assertTrue(watch.ranToTheEnd()
                                    && "minecraft:pig".equals(watch.data().get("returned").getAsString()),
                            "the watch did not hand the pig back when the time was up: " + watch.receipt());
                })
                .thenExecute(() -> {
                    pig.discard();
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /**
     * 她自己的状态:手里的剑、背包空着几格、血与饥饿、朝着哪边都照实报。穿戴位置在 {@code worn} 里(空位也列),
     * 两只手那一栏只有手;敌对生物逼近时身体怎么办,是主人选的那一档。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void get_self_status_reports_what_she_carries(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_selfie", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.IRON_SWORD));
        companion.getInventory().add(new ItemStack(Items.DIAMOND, 3));
        // 朝西、略微低头:朝向这两个值她以前读不到,只能绕道 /data get entity @s Rotation,而那条路被权限层拦下
        companion.setYRot(90.0f);
        companion.setXRot(30.0f);
        ToolRun status = lua(companion, "minecraft.self()");
        ToolRun viaCommand = lua(companion, "minecraft.self()");

        succeedWhen(helper, () -> {
            JsonObject s = json(status);
            helper.assertTrue(s.get("hands").toString().contains("minecraft:iron_sword"),
                    "the sword in her hand is not reported: " + status.reply());
            helper.assertTrue(s.get("empty_slots").getAsInt() == 34,
                    "the backpack does not count 34 empty slots: " + status.reply());
            helper.assertTrue(s.get("hp").getAsFloat() == companion.getHealth(), "hp is not her health");
            helper.assertTrue(s.getAsJsonObject("facing").get("yaw").getAsFloat() == companion.getYRot(),
                    "she cannot read which way she faces: " + status.reply());
            helper.assertTrue(s.getAsJsonObject("facing").get("pitch").getAsFloat() == companion.getXRot(),
                    "she cannot read how far up or down she looks: " + status.reply());
            JsonObject worn = s.getAsJsonObject("worn");
            helper.assertTrue(worn.toString().equals("{\"head\":\"empty\",\"chest\":\"empty\",\"legs\":\"empty\",\"feet\":\"empty\"}"),
                    "worn does not list the four armor slots, empty: " + status.reply());
            helper.assertTrue(!s.getAsJsonObject("hands").has("head"), "the hands report armor beside worn: "
                    + status.reply());
            helper.assertTrue("fight".equals(s.get("on_hostile_mobs").getAsString()),
                    "she is not told what her body does when hostile mobs come: " + status.reply());
            helper.assertTrue(status.reply().equals(viaCommand.reply()),
                    "status_self and status self read differently: " + status.reply() + " / "
                            + viaCommand.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 每一轮挂给她的 {@code <state>}:只写标了"每一轮"的回答者说的字段,JSON 一个对象。站在平地上什么事也没有,只有血量、饥饿、
     * 手上身上的穿戴与主人选的那一档;中了药水效果、坐上船,多出 {@code effects}(整秒)与 {@code riding};没有的字段不出现。
     * 走的是引擎渲染 {@code <runtime_state>} 的同一处({@link RuntimeState}),不是另写一份。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void her_state_every_turn_is_what_the_flagged_answers_say(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_stated", new BlockPos(3, 2, 3), false);
        String calm = stateOf(companion);
        companion.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 405, 1));
        var boat = EntityType.BOAT.create(helper.getLevel());
        boat.moveTo(helper.absoluteVec(new net.minecraft.world.phys.Vec3(5.5, 2, 5.5)));
        helper.getLevel().addFreshEntity(boat);
        companion.startRiding(boat, true);
        String busy = stateOf(companion);
        com.dwinovo.numen.api.Constants.LOG.info("[numen-gametest] <state> at rest: {}", calm);
        com.dwinovo.numen.api.Constants.LOG.info("[numen-gametest] <state> with an effect, in a boat: {}", busy);

        succeedWhen(helper, () -> {
            helper.assertTrue(calm.startsWith("<state>{\"hp\":") && calm.endsWith("}</state>"), "no state at rest: " + calm);
            helper.assertTrue(calm.contains("\"hunger\":") && calm.contains("\"worn\":{\"head\":\"empty\"")
                            && calm.contains("\"on_hostile_mobs\":\"fight\""),
                    "the state at rest leaves out hunger, what she wears or what her body does about mobs: " + calm);
            helper.assertTrue(!calm.contains("effects") && !calm.contains("riding") && !calm.contains("in_water")
                            && !calm.contains("air") && !calm.contains("dimension") && !calm.contains("attributes"),
                    "the state at rest says what there is nothing to say about, or what is not asked every turn: " + calm);
            helper.assertTrue(busy.contains("\"effects\":[{\"id\":\"minecraft:speed\",\"level\":2,\"seconds_left\":21}]")
                            && busy.contains("\"riding\":\"boat@"),
                    "the state does not carry the effect (in whole seconds) and the boat: " + busy);
            companion.stopRiding();
            boat.discard();
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 她这一轮的 {@code <state>}:引擎渲染请求里的状态那一处,只取它。 */
    private static String stateOf(NumenPlayer companion) {
        String runtime = new com.dwinovo.numen.api.agent.request.RuntimeState(companion.getUUID(), () -> companion,
                () -> null, () -> null, () -> 0L, java.util.List::of).xml();
        int from = runtime.indexOf("<state>");
        return from < 0 ? "" : runtime.substring(from, runtime.indexOf("</state>") + "</state>".length());
    }

    /** 世界信息:主世界、白天、晴天。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void get_world_info_tells_day_and_clear_weather(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_skywatcher", new BlockPos(3, 2, 3), false);
        ToolRun info = lua(companion, "minecraft.world()");

        succeedWhen(helper, () -> {
            JsonObject w = json(info);
            helper.assertTrue(w.get("dimension").getAsString().equals("minecraft:overworld")
                            && w.get("is_bright_outside").getAsBoolean()
                            && w.get("weather").getAsString().equals("clear"),
                    "the world info is not overworld, day and clear: " + info.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 主人不在线就说不在线;主人在场就报名字和离她多远。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void get_owner_status_reports_whether_the_owner_is_here(GameTestHelper helper) {
        NumenPlayer alone = spawnAt(helper, "gametest_orphan", new BlockPos(3, 2, 3), false);
        NumenPlayer companion = spawnAt(helper, "gametest_ward", new BlockPos(3, 2, 8), false);
        net.minecraft.server.level.ServerPlayer owner = presentOwner(helper, companion, "gametest_guardian");
        ToolRun absent = lua(alone, "minecraft.owner()");
        ToolRun present = lua(companion, "minecraft.owner()");
        ToolRun viaCommand = lua(companion, "minecraft.owner()");

        succeedWhen(helper, () -> {
            helper.assertTrue(!json(absent).get("online").getAsBoolean(),
                    "an absent owner is reported online: " + absent.reply());
            JsonObject p = json(present);
            helper.assertTrue(p.get("online").getAsBoolean() && p.get("name").getAsString().equals("gametest_guardian")
                            && p.has("distance"),
                    "the present owner is not reported with name and distance: " + present.reply());
            helper.assertTrue(present.reply().equals(viaCommand.reply()),
                    "status_owner and status owner read differently: " + present.reply() + " / "
                            + viaCommand.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), alone);
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
            leave(owner);
        });
    }

    /**
     * 一段程序(知识动词是 Lua 模块函数,里面逐个问来源)跑到最后交回的那张表。{@code ToolRun#reply} 是程序<b>最后一次 API 调用</b>的回执,
     * 不是程序交回的值,所以动词的结果要读结局里的 {@code returned}。
     */
    private static JsonObject returned(GameTestHelper helper, ToolRun run) {
        helper.assertTrue(run.receipt() != null, "the program has not ended");
        helper.assertTrue(run.ranToTheEnd(), "the program did not run to the end: " + run.receipt());
        return run.data().getAsJsonObject("returned");
    }

    /**
     * 查配方:铁锭既能炼(熔炉)也能合(铁块、铁粒),两种都列出来并标明在哪做;脚本拿到的每一条带着编号和类别。合成、烧炼都做不出来的
     * 东西(末影珍珠)交回空表。查用途:下界合金锭既合成下界合金块、也是锻造下界合金装备的那一格料,两个类别都列出来。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void lookup_recipe_lists_every_category(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_scholar", new BlockPos(3, 2, 3), false);
        ToolRun recipe = lua(companion, """
                local pearl = minecraft.recipes("minecraft:ender_pearl")
                if #pearl.recipes ~= 0 then error("ender pearls are given a recipe") end
                local block, pickaxe = false, false
                for _, x in ipairs(minecraft.uses("minecraft:netherite_ingot").recipes) do
                  block = block or (x.category == "minecraft:crafting" and x.item == "minecraft:netherite_block")
                  pickaxe = pickaxe or (x.category == "minecraft:smithing" and x.item == "minecraft:netherite_pickaxe")
                end
                if not (block and pickaxe) then error("the netherite ingot's uses are not both there") end
                return minecraft.recipes("minecraft:iron_ingot")
                """);

        succeedWhen(helper, () -> {
            java.util.Set<String> categories = new java.util.HashSet<>();
            for (var one : returned(helper, recipe).getAsJsonArray("recipes")) {
                var r = one.getAsJsonObject();
                helper.assertTrue(r.get("id").getAsString().contains(":")
                                && r.get("item").getAsString().equals("minecraft:iron_ingot"),
                        "a recipe has no id or names another item: " + r);
                categories.add(r.get("category").getAsString());
            }
            helper.assertTrue(categories.contains("minecraft:smelting") && categories.contains("minecraft:crafting"),
                    "the recipes' categories are not both there: " + categories);
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 同源:找方块从 scan_blocks 与 minecraft.find_blocks 读到同一份结果。标签照原版写法({@code #minecraft:logs})认,一个 id 一个标签
     * 同一次找;只是看,不存、没有编号,两份回执一字不差。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void scan_blocks_reads_the_same_from_the_tool_and_the_command(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos gold = helper.absolutePos(new BlockPos(6, 2, 3));
        BlockPos log = helper.absolutePos(new BlockPos(3, 2, 7));
        level.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(log, Blocks.OAK_LOG.defaultBlockState());
        // 扫描球伸出场地、到了缝里的区块;那几块先阻塞着生成完,两次扫描读到的"有几列没加载"才不看区块按墙钟什么时候到
        generateChunks(level, helper.absolutePos(new BlockPos(3, 2, 3)), 1);
        NumenPlayer companion = spawnAt(helper, "gametest_twin_eyes", new BlockPos(3, 2, 3), false);
        java.util.concurrent.atomic.AtomicReference<ToolRun> viaTool = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ToolRun> viaCommand = new java.util.concurrent.atomic.AtomicReference<>();

        // 搜索的中心是她脚下那一格,落地之前那一格还没定
        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(companion.onGround(), "she has not landed"))
                .thenExecute(() -> viaTool.set(lua(companion, "minecraft.find_blocks(\"minecraft:gold_block\", \"#minecraft:logs\", {radius = " + 8 + "})")))
                .thenWaitUntil(() -> helper.assertTrue(viaTool.get().reply() != null, "scan_blocks has not answered"))
                .thenExecute(() -> viaCommand.set(lua(companion, "minecraft.find_blocks(\"minecraft:gold_block\", \"#minecraft:logs\", {radius = 8})")))
                .thenWaitUntil(() -> {
                    String tool = viaTool.get().reply();
                    String line = viaCommand.get().reply();
                    helper.assertTrue(line != null, "scan blocks has not answered");
                    helper.assertTrue(found(tool, gold) && found(tool, log),
                            "the gold block and the log are not both found: " + tool);
                    helper.assertTrue(tool.equals(line),
                            "scan_blocks and scan blocks find differently: " + tool + " / " + line);
                })
                .thenExecute(() -> {
                    level.removeBlock(gold, false);
                    level.removeBlock(log, false);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 这次调用交给脚本的数据。 */
    private static JsonObject json(ToolRun run) {
        return dataIn(run.reply());
    }

    /** {@code minecraft.map} 交回的图,一行一行。 */
    private static String rows(ToolRun map) {
        return map.field("rows") instanceof List<?> rows
                ? String.join("\n", rows.stream().map(String::valueOf).toList()) : "";
    }

    /**
     * 俯视图里离她 {@code (dx, dz)} 的那一格:东为 +x、南为 +z。图的每一行格子之间隔一个空格,{@code @} 所在的
     * 那一行、那一列就是她。
     */
    private static char cell(String map, int dx, int dz) {
        List<String> rows = map.lines().filter(l -> !l.isEmpty() && l.charAt(1) == ' '
                && !l.startsWith("scan_around") && !l.startsWith("legend")).toList();
        int row = -1;
        int col = -1;
        for (int r = 0; r < rows.size(); r++) {
            int c = rows.get(r).indexOf('@');
            if (c >= 0) {
                row = r;
                col = c;
            }
        }
        return rows.get(row + dz).charAt(col + 2 * dx);
    }

    /** 看一块石头和一格空气:没人认得更多,没有告示牌的字、熔炉的进度、存储这些字段;方块本身的事照常读得出来。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void inspect_block_storage_on_stone_and_on_air(GameTestHelper helper) {
        BlockPos stone = helper.absolutePos(new BlockPos(5, 2, 3));
        helper.getLevel().setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        BlockPos air = helper.absolutePos(new BlockPos(5, 3, 3));
        NumenPlayer companion = spawnAt(helper, "gametest_prober", new BlockPos(3, 2, 3), false);
        ToolRun onStone = lua(companion, "minecraft.block(" + xyz(stone) + ")");
        ToolRun onAir = lua(companion, "minecraft.block(" + xyz(air) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(onStone.succeeded() && onStone.field("front") == null && onStone.field("inventories") == null
                            && onStone.field("fuel_seconds") == null && onStone.field("details") == null,
                    "stone was not reported with nothing more known: " + onStone.reply());
            helper.assertTrue(onAir.succeeded() && Boolean.TRUE.equals(onAir.field("is_air"))
                            && onAir.field("front") == null && onAir.field("details") == null,
                    "air was not reported as air with nothing more known: " + onAir.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * "这是什么"问的是登记着的回答者(control 0021):一块写了字的告示牌,原版的回答者说出牌上的字,插件登记的回答者说的字段和它们摊在
     * 同一层;旁边一个抛异常的回答者只丢它自己那一条,这次看照常读出来。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void a_plugins_describer_adds_its_entry_to_what_a_block_scan_says(GameTestHelper helper) {
        BlockPos sign = helper.absolutePos(new BlockPos(5, 2, 3));
        helper.getLevel().setBlockAndUpdate(sign, Blocks.OAK_SIGN.defaultBlockState());
        var entity = (net.minecraft.world.level.block.entity.SignBlockEntity) helper.getLevel().getBlockEntity(sign);
        entity.updateText(t -> t.setMessage(0, net.minecraft.network.chat.Component.literal("Keep")), true);
        NumenPlayer companion = spawnAt(helper, "gametest_reader", new BlockPos(3, 2, 3), false);
        // 回答者全服的同伴都问得到:只认这一条用例的那一格,不论成败都撤掉
        com.dwinovo.numen.api.NumenPlugins.register("gt_describe", numen -> {
            var text = com.dwinovo.numen.api.sdk.LuaCodecs.of(String.class, "gt");
            numen.answer(com.dwinovo.numen.api.Questions.BLOCK, "gt_broken",
                    com.dwinovo.numen.api.describe.Describer.<BlockPos>builder().field("gt_broken", text, "Never said.")
                            .read((her, pos) -> {
                                if (sign.equals(pos)) {
                                    throw new IllegalStateException("a broken describer");
                                }
                                return null;
                            }));
            numen.answer(com.dwinovo.numen.api.Questions.BLOCK, "gt_describe",
                    com.dwinovo.numen.api.describe.Describer.<BlockPos>builder().field("gt_note", text, "A note.")
                            .read((her, pos) -> sign.equals(pos)
                                    ? java.util.Map.of("gt_note", "gt_describe knows this sign") : null));
        });
        com.dwinovo.numen.api.gametest.TestCleanup.whenFinished(helper,
                () -> com.dwinovo.numen.api.NumenPlugins.roster().withdraw("gt_describe"));
        ToolRun scan = lua(companion, "minecraft.block(" + xyz(sign) + ")");

        succeedWhen(helper, () -> {
            helper.assertTrue(scan.succeeded() && "minecraft:oak_sign".equals(scan.field("name")),
                    "the sign itself was not read: " + scan.reply());
            helper.assertTrue(List.of("Keep", "", "", "").equals(scan.field("front"))
                            && List.of("", "", "", "").equals(scan.field("back")) && Boolean.FALSE.equals(scan.field("waxed")),
                    "the scan does not carry the sign's text: " + scan.reply());
            helper.assertTrue("gt_describe knows this sign".equals(scan.field("gt_note")) && scan.field("gt_broken") == null,
                    "the scan does not carry what the plugin's answerer said, flat beside the others: " + scan.reply());
            helper.assertTrue(scan.field("details") == null, "the scan still has a details level: " + scan.reply());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * {@code minecraft.sight}:她眼前一块金块,中间什么都没有,看得见;一堵石墙后面的金块与一头牛都看不见,挡着的是那堵墙的一格。
     * 只读:墙与金块原样。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void scan_sight_says_what_is_in_the_way(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos open = helper.absolutePos(new BlockPos(6, 2, 7));
        BlockPos hidden = helper.absolutePos(new BlockPos(10, 2, 3));
        level.setBlockAndUpdate(open, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(hidden, Blocks.GOLD_BLOCK.defaultBlockState());
        int wallX = helper.absolutePos(new BlockPos(8, 2, 0)).getX();
        for (int y = 2; y <= 5; y++) {
            for (int z = 0; z <= 9; z++) {
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(8, y, z)), Blocks.STONE.defaultBlockState());
            }
        }
        var cow = net.minecraft.world.entity.EntityType.COW.create(level);
        helper.assertTrue(cow != null, "the cow did not spawn");
        BlockPos pen = helper.absolutePos(new BlockPos(11, 2, 6));
        cow.moveTo(pen.getX() + 0.5, pen.getY(), pen.getZ() + 0.5, 0.0f, 0.0f);
        cow.setNoAi(true);
        level.addFreshEntity(cow);
        NumenPlayer companion = spawnAt(helper, "gametest_lookout", new BlockPos(3, 2, 7), false);
        ToolRun seen = lua(companion, "return {open = minecraft.sight(" + xyz(open) + "), hidden = minecraft.sight("
                + xyz(hidden) + "), cow = minecraft.sight(" + ref(cow) + ")}");

        succeedWhen(helper, () -> {
            helper.assertTrue(seen.receipt() != null, "minecraft.sight has not answered");
            helper.assertTrue(seen.ranToTheEnd(), "minecraft.sight failed: " + seen.receipt());
            var got = seen.data().getAsJsonObject("returned");
            helper.assertTrue(got.getAsJsonObject("open").get("visible").getAsBoolean()
                            && !got.getAsJsonObject("open").has("blocked_by"),
                    "the gold block right in front of her is not seen: " + got);
            for (String behind : List.of("hidden", "cow")) {
                var one = got.getAsJsonObject(behind);
                helper.assertTrue(!one.get("visible").getAsBoolean() && one.has("blocked_by")
                                && "minecraft:stone".equals(one.getAsJsonObject("blocked_by").get("name").getAsString())
                                && one.getAsJsonObject("blocked_by").getAsJsonObject("pos").get("x").getAsInt() == wallX,
                        "the " + behind + " behind the wall is not reported as hidden by it: " + got);
            }
            helper.assertTrue(level.getBlockState(hidden).is(Blocks.GOLD_BLOCK)
                    && level.getBlockState(helper.absolutePos(new BlockPos(8, 2, 3))).is(Blocks.STONE), "looking changed the world");
            CompanionFactory.despawn(level.getServer(), companion);
            cow.discard();
        });
    }

    /** 查物品事实:金苹果能吃(给出饱食值),一叠 64,不是方块物品。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void lookup_item_info_reports_what_the_game_knows(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_inspector", new BlockPos(3, 2, 3), false);
        ToolRun info = lua(companion, "return minecraft.item_info(\"minecraft:golden_apple\")");

        succeedWhen(helper, () -> {
            JsonObject whole = returned(helper, info);
            JsonObject facts = whole.getAsJsonObject("facts");
            helper.assertTrue(facts.get("item").getAsString().equals("minecraft:golden_apple")
                            && facts.get("max_stack").getAsInt() == 64
                            && facts.getAsJsonObject("food").get("nutrition").getAsInt() == 4
                            && !facts.has("places"),
                    "the facts are not the golden apple's: " + whole);
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 找方块的搜索按工作量收工,和每刻分到多少时间无关:每一刻都先让别的搜索把整刻的时间上限吃光,她这次
     * 查询照样在有限的刻数里回来,带着结论(看满节数上限而截断,或走完)——不会因为机器慢、别人忙而永远挂着。
     * mine"图回来之前不下够不着的结论"靠的就是这一条:图一定会回来。
     *
     * <p>单独一个批次:这条用例每刻都把共享的时间上限耗尽,和别的用例同批会拖慢它们的搜索。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_scan_budget")
    public static void a_block_search_returns_even_when_every_tick_is_already_spent(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos sponge = helper.absolutePos(new BlockPos(12, 2, 12));
        level.setBlockAndUpdate(sponge, Blocks.SPONGE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_starved", new BlockPos(3, 2, 3), false);
        java.util.concurrent.atomic.AtomicReference<com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.ScanResult> result =
                new java.util.concurrent.atomic.AtomicReference<>();
        // 测试刻在服务端刻里先于刻末的找方块推进:这里先把本刻的时间上限整个耗掉
        helper.onEachTick(() -> {
            if (result.get() != null) {
                return;
            }
            try (com.dwinovo.numen.plugins.minecraft.scan.SearchBudget.Slice hog =
                         com.dwinovo.numen.plugins.minecraft.scan.SearchBudget.slice(level.getServer())) {
                while (com.dwinovo.numen.plugins.minecraft.scan.SearchBudget.withinTime()) {
                    Thread.onSpinWait();
                }
            }
        });
        com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.start(companion.getUUID(), level, companion.blockPosition(), 24,
                com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.MAX_COLLECT, java.util.Set.of(Blocks.SPONGE), result::set);

        succeedWhen(helper, () -> {
            var res = result.get();
            helper.assertTrue(res != null, "the search never came back while every tick was already spent");
            helper.assertTrue(res.matches().stream().anyMatch(h -> h.pos().equals(sponge)),
                    "the sponge on the site was not found");
            var coverage = res.coverage();
            helper.assertTrue(coverage.sectionCapHit() || !coverage.stoppedEarly() && !coverage.collectCapHit(),
                    "the search came back without a conclusion about its coverage");
            level.removeBlock(sponge, false);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 热索引的正确性不押在方块变更挂点上(有的平台没有等价的通用事件):方块被不经挂点的办法改走,
     * 下一次搜索也不会把已经不是目标的格交出来——取用索引条目时按这一格此刻的方块现读现核。
     * 这里直接改 section 里的方块,绕开 {@code ServerLevel.onBlockStateChange}。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void a_block_search_never_returns_a_cell_that_stopped_being_the_target(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos gone = helper.absolutePos(new BlockPos(10, 2, 10));
        BlockPos kept = helper.absolutePos(new BlockPos(12, 2, 12));
        level.setBlockAndUpdate(gone, Blocks.SPONGE.defaultBlockState());
        level.setBlockAndUpdate(kept, Blocks.SPONGE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_stale_index", new BlockPos(3, 2, 3), false);
        java.util.Set<net.minecraft.world.level.block.Block> targets = java.util.Set.of(Blocks.SPONGE);
        com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.hold(level, targets);   // 整个用例持有登记,条目建好后一直是热的
        var first = new java.util.concurrent.atomic.AtomicReference<com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.ScanResult>();
        var second = new java.util.concurrent.atomic.AtomicReference<com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.ScanResult>();
        var bypassed = new java.util.concurrent.atomic.AtomicBoolean();
        com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.start(companion.getUUID(), level, companion.blockPosition(), 24,
                com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.MAX_COLLECT, targets, first::set);

        succeedWhen(helper, () -> {
            var before = first.get();
            helper.assertTrue(before != null, "the first search has not come back");
            helper.assertTrue(before.matches().stream().anyMatch(h -> h.pos().equals(gone)),
                    "the first search did not see the sponge, so the index never held it");
            if (bypassed.compareAndSet(false, true)) {
                var chunk = level.getChunkAt(gone);
                chunk.getSection(chunk.getSectionIndex(gone.getY())).setBlockState(
                        gone.getX() & 15, gone.getY() & 15, gone.getZ() & 15, Blocks.AIR.defaultBlockState(), false);
                com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.start(companion.getUUID(), level, companion.blockPosition(), 24,
                        com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.MAX_COLLECT, targets, second::set);
            }
            var after = second.get();
            helper.assertTrue(after != null, "the second search has not come back");
            helper.assertTrue(after.matches().stream().noneMatch(h -> h.pos().equals(gone)),
                    "the search returned a cell that is no longer the target");
            helper.assertTrue(after.matches().stream().anyMatch(h -> h.pos().equals(kept)),
                    "the search lost the sponge that is still there");
            com.dwinovo.numen.plugins.minecraft.scan.BlockSearch.release(level, targets);
            level.removeBlock(kept, false);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 最近的一个:几个里给最近的那一块 Block;半径里没有就是 nil。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void nearest_block_is_the_nearest_one_or_nil(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos near = helper.absolutePos(new BlockPos(6, 2, 3));
        BlockPos far = helper.absolutePos(new BlockPos(9, 2, 3));
        level.setBlockAndUpdate(near, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(far, Blocks.GOLD_BLOCK.defaultBlockState());
        generateChunks(level, helper.absolutePos(new BlockPos(3, 2, 3)), 1);
        NumenPlayer companion = spawnAt(helper, "gametest_nearest_eyes", new BlockPos(3, 2, 3), false);
        java.util.concurrent.atomic.AtomicReference<ToolRun> some = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ToolRun> none = new java.util.concurrent.atomic.AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(companion.onGround(), "she has not landed"))
                .thenExecute(() -> {
                    some.set(lua(companion, "minecraft.find_block(\"minecraft:gold_block\", {radius = 8})"));
                    none.set(lua(companion, "minecraft.find_block(\"minecraft:emerald_block\", {radius = 8})"));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(some.get().reply() != null && none.get().reply() != null, "no answer yet");
                    JsonObject block = valueIn(some.get().reply()).getAsJsonObject();
                    helper.assertTrue(block.get("name").getAsString().equals("minecraft:gold_block")
                                    && block.get("pos").equals(com.dwinovo.numen.script.JsonValues.toJson(
                                    com.dwinovo.numen.api.sdk.Positions.value(near))),
                            "not the nearest gold block: " + some.get().reply());
                    helper.assertTrue(valueIn(none.get().reply()).isJsonNull(), "nothing to find is nil: " + none.get().reply());
                })
                .thenExecute(() -> {
                    level.removeBlock(near, false);
                    level.removeBlock(far, false);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 清点种类:每种方块的格数与最近的一块,最近的种类在前。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void block_types_counts_every_kind_nearest_first(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos gold = helper.absolutePos(new BlockPos(4, 3, 3));
        BlockPos diamondA = helper.absolutePos(new BlockPos(6, 3, 3));
        BlockPos diamondB = helper.absolutePos(new BlockPos(7, 3, 3));
        level.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(diamondA, Blocks.DIAMOND_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(diamondB, Blocks.DIAMOND_BLOCK.defaultBlockState());
        generateChunks(level, helper.absolutePos(new BlockPos(3, 2, 3)), 1);
        NumenPlayer companion = spawnAt(helper, "gametest_census_eyes", new BlockPos(3, 2, 3), false);
        java.util.concurrent.atomic.AtomicReference<ToolRun> census = new java.util.concurrent.atomic.AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(companion.onGround(), "she has not landed"))
                .thenExecute(() -> census.set(lua(companion, "minecraft.block_types({radius = 6})")))
                .thenWaitUntil(() -> {
                    helper.assertTrue(census.get().reply() != null, "block_types has not answered");
                    var kinds = valueIn(census.get().reply()).getAsJsonArray();
                    int goldAt = -1, diamondAt = -1;
                    for (int i = 0; i < kinds.size(); i++) {
                        JsonObject kind = kinds.get(i).getAsJsonObject();
                        switch (kind.get("name").getAsString()) {
                            case "minecraft:gold_block" -> {
                                goldAt = i;
                                helper.assertTrue(kind.get("count").getAsInt() == 1, "gold count: " + kind);
                            }
                            case "minecraft:diamond_block" -> {
                                diamondAt = i;
                                helper.assertTrue(kind.get("count").getAsInt() == 2, "diamond count: " + kind);
                                helper.assertTrue(kind.getAsJsonObject("nearest").get("pos").equals(
                                                com.dwinovo.numen.script.JsonValues.toJson(
                                                        com.dwinovo.numen.api.sdk.Positions.value(diamondA))),
                                        "diamond nearest: " + kind);
                            }
                            default -> { }
                        }
                    }
                    helper.assertTrue(goldAt >= 0 && diamondAt > goldAt, "gold then diamond expected: " + census.get().reply());
                })
                .thenExecute(() -> {
                    level.removeBlock(gold, false);
                    level.removeBlock(diamondA, false);
                    level.removeBlock(diamondB, false);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 一条脉:挨着的(对角也算)同类连在一起,隔开的不算;到 count 停并在回执里说还有。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_perception")
    public static void vein_follows_touching_blocks_and_says_when_it_stops(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> vein = List.of(new BlockPos(6, 2, 3), new BlockPos(7, 3, 3), new BlockPos(8, 3, 4)).stream()
                .map(helper::absolutePos).toList();
        BlockPos apart = helper.absolutePos(new BlockPos(12, 2, 3));
        vein.forEach(p -> level.setBlockAndUpdate(p, Blocks.GOLD_BLOCK.defaultBlockState()));
        level.setBlockAndUpdate(apart, Blocks.GOLD_BLOCK.defaultBlockState());
        generateChunks(level, helper.absolutePos(new BlockPos(3, 2, 3)), 1);
        NumenPlayer companion = spawnAt(helper, "gametest_vein_eyes", new BlockPos(3, 2, 3), false);
        java.util.concurrent.atomic.AtomicReference<ToolRun> whole = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ToolRun> cut = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<ToolRun> gone = new java.util.concurrent.atomic.AtomicReference<>();
        String start = xyz(vein.get(1));

        steps(helper)
                .thenWaitUntil(() -> helper.assertTrue(companion.onGround(), "she has not landed"))
                .thenExecute(() -> {
                    whole.set(lua(companion, "minecraft.vein(" + start + ")"));
                    cut.set(lua(companion, "minecraft.vein(" + start + ", {count = 2})"));
                    gone.set(lua(companion, "minecraft.vein({name = \"minecraft:iron_ore\", pos = " + start + "})"));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(whole.get().reply() != null && cut.get().reply() != null
                            && gone.get().reply() != null, "no answer yet");
                    var all = blocksFound(whole.get().reply());
                    helper.assertTrue(all.size() == 3 && vein.stream().allMatch(p -> found(whole.get().reply(), p))
                                    && !found(whole.get().reply(), apart),
                            "the vein is the three touching blocks: " + whole.get().reply());
                    helper.assertTrue(blocksFound(cut.get().reply()).size() == 2
                                    && cut.get().reply().contains("stopped at 2 blocks"),
                            "count 2 stops and says so: " + cut.get().reply());
                    helper.assertTrue(blocksFound(gone.get().reply()).isEmpty(),
                            "a Block whose cell holds something else is empty: " + gone.get().reply());
                })
                .thenExecute(() -> {
                    vein.forEach(p -> level.removeBlock(p, false));
                    level.removeBlock(apart, false);
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }
}
