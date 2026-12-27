package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 穿戴与背包:{@code minecraft.wear} / {@code minecraft.hold} / {@code minecraft.take_off}、{@code minecraft.drop} 带出的物品组件、
 * {@code minecraft.craft} 与模块 {@code minecraft.make/store/fetch/smelt}、{@code minecraft.items/count}、{@code minecraft.wait}、
 * {@code minecraft.eat}、换皮回收。
 */
public class InventoryGameTests {

    /** 背包批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_inventory")
    public static void prepareInventoryBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 进食批次前置:普通难度(和平难度下饥饿值自己会回满,测不出吃下去补了多少)+ 正午。 */
    @BeforeBatch(batch = "numen_food")
    public static void prepareFoodBatch(ServerLevel level) {
        settleWorld(level, Difficulty.NORMAL, NOON);
    }

    /**
     * 穿盔甲的回执要说真话:不给 --slot 的 minecraft.wear 自动选位,头盔确实到了头上,
     * 回执必须说 "in head"。曾经用含盔甲槽的总数比对来确认"离开了背包",头盔从手里挪到
     * 头上数量不变,于是判没穿上、兜底报 "holding … in main hand"——穿对了话说错了。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void equip_armor_reply_names_the_slot(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_dresser", new BlockPos(4, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.DIAMOND_HELMET));
        ToolRun wear = lua(companion, "minecraft.wear(\"minecraft:diamond_helmet\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .is(Items.DIAMOND_HELMET), "the helmet is not on her head");
            String said = wear.done() ? wear.outcome() : null;
            Checks.assertTrue(helper, said != null && said.contains("in head"),
                    "the reply must say where it went, got: " + said);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 丢出去的是原物:附魔镐 minecraft.drop 之后,地上的掉落物必须还带着那条附魔。
     * 曾经按数量销毁再按种类重造,附魔/耐久/改名全部蒸发——主人递来的神器一进一出成白板。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void dropped_items_keep_their_components(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_courier", new BlockPos(4, 2, 4), false);
        ItemStack pick = new ItemStack(Items.DIAMOND_PICKAXE);
        var efficiency = level.registryAccess()
                .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.EFFICIENCY);
        pick.enchant(efficiency, 3);
        companion.getInventory().add(pick);
        // 这条测的是丢出去的是不是原物;丢东西要不要问主人另有用例,这里让主人选"全放行"
        com.dwinovo.numen.api.permission.PermissionStore.of(companion.level().getServer(), companion.getOwnerUuid())
                .preset(companion.getUUID(), com.dwinovo.numen.permission.Preset.BYPASS);
        lua(companion, "minecraft.drop(\"minecraft:diamond_pickaxe\", {count = 1})");

        succeedWhen(helper, () -> {
            var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    companion.getBoundingBox().inflate(8));
            Checks.assertTrue(helper, !drops.isEmpty(), "nothing was dropped");
            ItemStack landed = drops.get(0).getItem();
            Checks.assertTrue(helper, landed.is(Items.DIAMOND_PICKAXE), "wrong item dropped: " + landed);
            var enchants = net.minecraft.world.item.enchantment.EnchantmentHelper.getEnchantmentsForCrafting(landed);
            Checks.assertTrue(helper, enchants.getLevel(efficiency) == 3,
                    "the enchantment did not survive the toss: " + enchants);
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 换肤是原地换:她仍是同一个实体对象,GameProfile 挂上新的 textures,背包与手上的任务原样;旁观的玩家不会收到"加入了游戏"
     * (没有重建身体、没有重新入服),只收到玩家信息的移除与重新加入,他的客户端据此刷新她的皮肤。
     */
    @GameTest(template = "floor16", timeoutTicks = 400, batch = "numen_inventory")
    public static void reskin_in_place_keeps_the_body_the_task_and_the_silence(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var server = level.getServer();
        BlockPos spawn = helper.absolutePos(new BlockPos(4, 2, 4));
        NumenPlayer first = com.dwinovo.numen.api.gametest.Bodies.summon(server, UUID.randomUUID(),
                "gametest_reskin", level,
                new Vec3(spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5));
        UUID uuid = first.getUUID();
        first.getInventory().add(new ItemStack(Items.DIAMOND));
        var watcher = GameTestKit.presentPlayer(helper, null, "gametest_reskin_watcher");
        ToolRun wait = lua(first, "return minecraft.wait(30)");
        GameTestKit.said(watcher);

        com.dwinovo.numen.api.entity.Companions.applySkin(server, uuid,
                new com.dwinovo.numen.api.entity.MojangSkins.Skin("ZmFrZQ==", ""), null);

        Checks.assertTrue(helper, NumenPlayer.findByUuid(server, uuid) == first, "she was rebuilt instead of changed in place");
        Checks.assertTrue(helper, first.getGameProfile().properties().containsKey("textures"),
                "the new skin is not on her profile");
        Checks.assertTrue(helper, first.getInventory().hasAnyMatching(s -> s.is(Items.DIAMOND)), "her inventory changed");
        Checks.assertTrue(helper, !wait.done(), "the task in her hands was cut off by the skin change");
        Checks.assertTrue(helper, GameTestKit.said(watcher).stream().noneMatch(s -> s.text().getString().contains("joined")),
                "changing the skin was announced as a join");
        com.dwinovo.numen.api.entity.Companions.applySkin(server, uuid, null, null);
        Checks.assertTrue(helper, !first.getGameProfile().properties().containsKey("textures"), "the skin did not come off");
        GameTestKit.leave(watcher);
        com.dwinovo.numen.api.entity.Companions.dismiss(server, first);
        helper.succeed();
    }

    // ---- craft ----

    /** 手上的 2×2 就够:两根橡木原木合出 8 块木板,原木用光,回执说合了多少。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_planks_from_logs_in_hand(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_joiner", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_LOG, 2));
        ToolRun craft = lua(companion, "minecraft.craft(\"minecraft:oak_planks\", {count = 8})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "inv craft has not replied");
            Checks.assertTrue(helper, craft.succeeded() && Long.valueOf(8).equals(craft.field("crafted")),
                    "inv craft did not report 8 planks: " + craft.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.OAK_PLANKS) == 8
                            && companion.getInventory().countItem(Items.OAK_LOG) == 0,
                    "the inventory does not hold 8 planks and no logs");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** minecraft.make 自己找台:够得着的地方没有,它走到 16 格内最近的那张,打开、合出一口箱子,木板用光,界面合上。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void make_walks_to_the_nearest_table(GameTestHelper helper) {
        BlockPos table = helper.absolutePos(new BlockPos(13, 2, 13));
        helper.getLevel().setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_seeker_walks", new BlockPos(2, 2, 2), false);
        companion.getInventory().add(new ItemStack(Items.OAK_PLANKS, 8));
        ToolRun make = lua(companion, "return minecraft.make(\"minecraft:chest\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, make.done(), "inv make has not finished");
            Checks.assertTrue(helper, make.ranToTheEnd(), "make failed: " + make.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.CHEST) == 1
                            && companion.getInventory().countItem(Items.OAK_PLANKS) == 0,
                    "the inventory does not hold the chest with the planks spent");
            Checks.assertTrue(helper, companion.position().distanceTo(Vec3.atCenterOf(table)) < 6,
                    "she did not walk to the table");
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the crafting table was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 附近没有工作台,包里有一张:minecraft.make 把它放在身边一格,打开、合出一口箱子,界面合上,那张台留在原地。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void make_puts_down_the_table_she_carries(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_tablebearer", new BlockPos(7, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.OAK_PLANKS, 8));
        companion.getInventory().add(new ItemStack(Items.CRAFTING_TABLE));
        ToolRun make = lua(companion, "return minecraft.make(\"minecraft:chest\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, make.done(), "inv make has not finished");
            Checks.assertTrue(helper, make.ranToTheEnd(), "make failed: " + make.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.CHEST) == 1
                            && companion.getInventory().countItem(Items.CRAFTING_TABLE) == 0,
                    "the chest was not made at the table she carried");
            boolean placed = false;
            for (BlockPos p : BlockPos.betweenClosed(helper.absolutePos(new BlockPos(5, 2, 5)),
                    helper.absolutePos(new BlockPos(9, 2, 9)))) {
                placed |= helper.getLevel().getBlockState(p).is(Blocks.CRAFTING_TABLE);
            }
            Checks.assertTrue(helper, placed, "no crafting table stands beside her");
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the crafting table was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 材料不够:回执写明缺什么,手里的一块不动。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_short_of_materials_names_the_shortfall(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_skimper", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_PLANKS, 3));
        ToolRun craft = lua(companion, "minecraft.craft(\"minecraft:chest\", {count = 1})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "inv craft has not replied");
            Checks.assertTrue(helper, !craft.succeeded() && craft.outcome().contains("not enough materials")
                            && craft.outcome().contains("missing"),
                    "the reply does not name the shortfall: " + craft.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.OAK_PLANKS) == 3,
                    "the planks were touched although nothing could be crafted");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    // ---- eat ----

    /** 饿了吃面包:吃完才生效,饥饿值涨上去、面包少一个,回执报现在的饥饿值。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_food")
    public static void eat_restores_hunger(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_eater", new BlockPos(3, 2, 3), false);
        companion.getFoodData().setFoodLevel(10);
        companion.getInventory().add(new ItemStack(Items.BREAD, 2));
        ToolRun eat = lua(companion, "minecraft.eat(\"minecraft:bread\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, eat.done(), "inv eat has not finished");
            Checks.assertTrue(helper, eat.succeeded() && eat.outcome().startsWith("ate bread"),
                    "inv eat did not report the meal: " + eat.outcome());
            Checks.assertTrue(helper, companion.getFoodData().getFoodLevel() >= 15
                            && companion.getInventory().countItem(Items.BREAD) == 1,
                    "hunger is " + companion.getFoodData().getFoodLevel() + " with "
                            + companion.getInventory().countItem(Items.BREAD) + " bread left");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 吃饱了还要吃:原版不让,回执如实说吃不下,面包还在。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_food")
    public static void eat_on_a_full_stomach_keeps_the_food(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_sated", new BlockPos(3, 2, 3), false);
        companion.getFoodData().setFoodLevel(20);
        companion.getInventory().add(new ItemStack(Items.BREAD, 2));
        ToolRun eat = lua(companion, "minecraft.eat(\"minecraft:bread\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, eat.done(), "inv eat has not finished");
            Checks.assertTrue(helper, !eat.succeeded() && eat.outcome().contains("already full"),
                    "eating on a full stomach was not refused: " + eat.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.BREAD) == 2, "the bread was eaten");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 没有这个物品的合成配方:minecraft.make 以 not_found 收场、叫她去查配方,背包不动。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_something_without_a_recipe_says_so(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_dreamer", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_PLANKS, 8));
        ToolRun craft = lua(companion, "minecraft.make(\"minecraft:bedrock\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "inv make has not finished");
            Checks.assertTrue(helper, !craft.ranToTheEnd() && craft.receipt().contains("no crafting recipe makes")
                            && craft.receipt().contains("not_found"),
                    "the error does not say there is no recipe: " + craft.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.OAK_PLANKS) == 8, "the planks were touched");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 要穿的东西背包里没有:当场失败,说出缺的是什么。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void equip_something_not_carried_says_so(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_unarmed", new BlockPos(3, 2, 3), false);
        ToolRun equip = lua(companion, "minecraft.wear(\"minecraft:iron_helmet\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, equip.done(), "gear wear has not finished");
            Checks.assertTrue(helper, !equip.succeeded() && equip.outcome().contains("in inventory to equip"),
                    "the failure does not say the item is not carried: " + equip.outcome());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    // ---- minecraft.wear / minecraft.take_off:换下、卸甲、没地方放 ----

    /** 头上已经戴着铁头盔,再戴钻石头盔:钻石的上了头,铁的回到背包里,不掉在地上。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void equip_a_second_helmet_stows_the_first(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_milliner", new BlockPos(4, 2, 4), false);
        companion.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        companion.getInventory().add(new ItemStack(Items.DIAMOND_HELMET));
        ToolRun equip = lua(companion, "minecraft.wear(\"minecraft:diamond_helmet\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, equip.done(), "gear wear has not finished");
            Checks.assertTrue(helper, equip.succeeded() && equip.outcome().contains("in head"),
                    "the reply does not say the helmet went on her head: " + equip.outcome());
            Checks.assertTrue(helper, companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .is(Items.DIAMOND_HELMET), "the diamond helmet is not on her head");
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_HELMET) == 1,
                    "the iron helmet did not go back into her inventory");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 卸甲:{@code slot = "armor"} 时头盔和靴子一起脱下来收进背包,两个槽都空了,回执点名脱了哪两件;{@code --slot} 不写就是盔甲
     * (四件甲),头盔卸进背包,手上的剑不动。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void unequip_armor_takes_every_piece_off(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_undresser", new BlockPos(4, 2, 4), false);
        companion.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        companion.setItemSlot(net.minecraft.world.entity.EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        ToolRun unequip = lua(companion, "minecraft.take_off({slot = \"armor\"})");
        NumenPlayer vague = spawnAt(helper, "gametest_vague", new BlockPos(11, 2, 11), false);
        vague.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        vague.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
        ToolRun noSlot = lua(vague, "minecraft.take_off()");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, unequip.done(), "gear remove has not finished");
            Checks.assertTrue(helper, unequip.succeeded() && unequip.outcome().startsWith("took off")
                            && unequip.outcome().contains("iron_helmet") && unequip.outcome().contains("iron_boots"),
                    "the reply does not name both pieces: " + unequip.outcome());
            Checks.assertTrue(helper, companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty()
                            && companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).isEmpty(),
                    "some armor is still worn");
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_HELMET) == 1
                            && companion.getInventory().countItem(Items.IRON_BOOTS) == 1,
                    "the armor did not go into her inventory");
            Checks.assertTrue(helper, noSlot.done(), "gear remove has not replied");
            Checks.assertTrue(helper, noSlot.succeeded() && noSlot.outcome().contains("took off iron_helmet (head)"),
                    "gear remove without a slot did not take the armor off: " + noSlot.outcome());
            Checks.assertTrue(helper, vague.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).isEmpty()
                            && vague.getInventory().countItem(Items.IRON_HELMET) == 1,
                    "the helmet did not go into the backpack");
            Checks.assertTrue(helper, vague.getMainHandItem().is(Items.IRON_SWORD), "the sword in her hand came off");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
            CompanionFactory.despawn(helper.getLevel().getServer(), vague);
        });
    }

    /** 背包三十六格全满时卸头盔:没地方放就不脱,头盔还戴着,也不扔在地上;回执说背包满了。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void unequip_with_a_full_inventory_keeps_the_armor_on(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_overpacked", new BlockPos(4, 2, 4), false);
        for (int i = 0; i < 36; i++) {
            companion.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        }
        companion.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        ToolRun unequip = lua(companion, "minecraft.take_off({slot = \"head\"})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, unequip.done(), "gear remove has not finished");
            Checks.assertTrue(helper, !unequip.succeeded() && unequip.outcome().contains("inventory is full"),
                    "the failure does not say the inventory is full: " + unequip.outcome());
            Checks.assertTrue(helper, companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .is(Items.IRON_HELMET), "the helmet came off with nowhere to go");
            Checks.assertTrue(helper, helper.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                            companion.getBoundingBox().inflate(4)).isEmpty(), "something was dropped on the ground");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 头上本来就空着还要卸:不算错,回执说没什么可脱。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void unequip_an_empty_slot_says_there_is_nothing(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_bareheaded", new BlockPos(4, 2, 4), false);
        ToolRun unequip = lua(companion, "minecraft.take_off({slot = \"head\"})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, unequip.done(), "gear remove has not finished");
            Checks.assertTrue(helper, unequip.succeeded() && unequip.outcome().startsWith("nothing to take off"),
                    "the reply does not say there was nothing to take off: " + unequip.outcome());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 拿东西不等于用东西:她低头对着地面,minecraft.hold water_bucket 只把桶拿到主手,地上没有水、桶里的水还在;minecraft.hold snowball
     * 之后四个雪球都还在,拿在主手,周围没有飞出去的雪球。倒水、扔雪球都是改世界的动作,只能经权限层裁决,装备这条路上不许有第二个入口。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void holding_an_item_never_uses_it(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_waterbearer", new BlockPos(4, 2, 4), false);
        companion.setXRot(90f);
        companion.getInventory().add(new ItemStack(Items.WATER_BUCKET));
        ToolRun equip = lua(companion, "minecraft.hold(\"minecraft:water_bucket\")");
        NumenPlayer keeper = spawnAt(helper, "gametest_snowkeeper", new BlockPos(11, 2, 11), false);
        keeper.getInventory().add(new ItemStack(Items.SNOWBALL, 4));
        ToolRun hold = lua(keeper, "minecraft.hold(\"minecraft:snowball\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, equip.done(), "gear hold has not finished");
            Checks.assertTrue(helper, equip.succeeded() && equip.outcome().contains("main hand"),
                    "the reply does not say the bucket is in her main hand: " + equip.outcome());
            Checks.assertTrue(helper, companion.getMainHandItem().is(Items.WATER_BUCKET),
                    "the water bucket is not in her main hand: " + companion.getMainHandItem());
            BlockPos feet = companion.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(feet.offset(-3, -2, -3), feet.offset(3, 2, 3))) {
                Checks.assertTrue(helper, helper.getLevel().getFluidState(p).isEmpty(), "water was poured at " + p);
            }
            Checks.assertTrue(helper, hold.done(), "gear hold has not finished");
            Checks.assertTrue(helper, hold.succeeded() && hold.outcome().contains("main hand"),
                    "the reply does not say the snowball is in her main hand: " + hold.outcome());
            Checks.assertTrue(helper, keeper.getInventory().countItem(Items.SNOWBALL) == 4,
                    "a snowball left her inventory: " + keeper.getInventory().countItem(Items.SNOWBALL));
            Checks.assertTrue(helper, helper.getLevel().getEntitiesOfClass(
                            net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball.class,
                            keeper.getBoundingBox().inflate(16)).isEmpty(), "a snowball was thrown");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
            CompanionFactory.despawn(helper.getLevel().getServer(), keeper);
        });
    }

    /** 绑定诅咒的头盔脱不下来:卸下失败,说出原因,头盔还戴着、背包里没多出它。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void unequip_a_cursed_helmet_is_refused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_cursed", new BlockPos(4, 2, 4), false);
        ItemStack helmet = new ItemStack(Items.IRON_HELMET);
        helmet.enchant(level.registryAccess()
                .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.BINDING_CURSE), 1);
        companion.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, helmet);
        ToolRun unequip = lua(companion, "minecraft.take_off({slot = \"head\"})");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, unequip.done(), "gear remove has not finished");
            Checks.assertTrue(helper, !unequip.succeeded() && unequip.outcome().contains("binding"),
                    "the failure does not name the curse of binding: " + unequip.outcome());
            Checks.assertTrue(helper, companion.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)
                    .is(Items.IRON_HELMET), "the cursed helmet came off");
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_HELMET) == 1,
                    "the cursed helmet was duplicated into her inventory");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 盾不是穿戴物:minecraft.hold 不点名哪只手时照原版进副手,回执说在副手。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void equip_a_shield_goes_to_the_offhand(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_shieldbearer", new BlockPos(4, 2, 4), false);
        companion.getInventory().add(new ItemStack(Items.SHIELD));
        ToolRun equip = lua(companion, "minecraft.hold(\"minecraft:shield\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, equip.done(), "gear hold has not finished");
            Checks.assertTrue(helper, equip.succeeded() && equip.outcome().contains("offhand"),
                    "the reply does not say the shield is in her off hand: " + equip.outcome());
            Checks.assertTrue(helper, companion.getOffhandItem().is(Items.SHIELD), "the shield is not in her off hand");
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.SHIELD) == 1, "the shield was duplicated");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 同名的两叠里点名哪一叠:她背着一个空潜影盒(格号靠前,只写 id 取的是它)和一个装着钻石的,把 minecraft.items() 里的字段说它
     * 装着东西(contents)的那一项原样交给 minecraft.hold,拿到主手的是装着钻石的那一个。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void holding_an_entry_of_the_list_takes_that_kind(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_boxpicker", new BlockPos(4, 2, 4), false);
        ItemStack full = new ItemStack(Items.SHULKER_BOX);
        full.set(DataComponents.CONTAINER,
                ItemContainerContents.fromItems(java.util.List.of(new ItemStack(Items.DIAMOND, 3))));
        companion.getInventory().setSelectedSlot(5);   // 主手是空的那格
        companion.getInventory().setItem(0, new ItemStack(Items.SHULKER_BOX));
        companion.getInventory().setItem(1, full);
        ToolRun hold = lua(companion, "for _, s in ipairs(minecraft.items()) do\n"
                + "  if s.contents then minecraft.hold(s) end\nend");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, hold.done(), "gear hold has not finished");
            Checks.assertTrue(helper, hold.succeeded(), "holding the entry failed: " + hold.outcome());
            ItemStack held = companion.getMainHandItem();
            Checks.assertTrue(helper, held.is(Items.SHULKER_BOX)
                            && held.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItemCopyStream()
                                    .anyMatch(s -> s.is(Items.DIAMOND)),
                    "the box in her main hand is not the one holding diamonds: " + held + " " + hold.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.SHULKER_BOX) == 2, "a box left her backpack");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    // ---- eat:叫停 ----

    /** 嚼到一半主人按停止:按主人停止收场;面包一个没少,饥饿值没变,过了整段咀嚼时长也不再生效。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_food")
    public static void owner_stop_mid_meal_keeps_the_food(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_interrupted", new BlockPos(3, 2, 3), false);
        companion.getFoodData().setFoodLevel(10);
        companion.getInventory().add(new ItemStack(Items.BREAD, 2));
        ToolRun eat = lua(companion, "minecraft.eat(\"minecraft:bread\")");

        steps(helper)
                .thenIdle(10)
                .thenExecute(() -> com.dwinovo.numen.api.task.CompanionTickDispatcher.cancelFor(companion))
                .thenWaitUntil(() -> Checks.assertTrue(helper, eat.done() && eat.outcome().startsWith("the owner pressed Stop"),
                        "the meal did not end as stopped by the owner: " + eat.outcome()))
                .thenIdle(40)
                .thenWaitUntil(() -> Checks.assertTrue(helper, companion.getInventory().countItem(Items.BREAD) == 2
                                && companion.getFoodData().getFoodLevel() == 10,
                        "the stopped meal still took effect: " + companion.getInventory().countItem(Items.BREAD)
                                + " bread, hunger " + companion.getFoodData().getFoodLevel()))
                .thenExecute(() -> CompanionFactory.despawn(helper.getLevel().getServer(), companion))
                .thenSucceed();
    }

    /** 箱子的配方认"任意木板":四块橡木加四块白桦木板,在手边的工作台合出一口箱子,两种木板都用光。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_a_chest_from_mixed_planks(GameTestHelper helper) {
        helper.getLevel().setBlockAndUpdate(helper.absolutePos(new BlockPos(5, 2, 3)),
                Blocks.CRAFTING_TABLE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_patchworker", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_PLANKS, 4));
        companion.getInventory().add(new ItemStack(Items.BIRCH_PLANKS, 4));
        ToolRun craft = lua(companion, "return minecraft.make(\"minecraft:chest\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "inv make has not finished");
            Checks.assertTrue(helper, craft.ranToTheEnd(), "craft from mixed planks failed: " + craft.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.CHEST) == 1
                            && companion.getInventory().countItem(Items.OAK_PLANKS) == 0
                            && companion.getInventory().countItem(Items.BIRCH_PLANKS) == 0,
                    "the chest was not made from both kinds of planks");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 背包里有什么、有几件:minecraft.items 按种类合起来列出,minecraft.count 数一种,没有的是 0。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void items_and_count_read_the_backpack(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_counter", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 64));
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 6));
        companion.getInventory().add(new ItemStack(Items.TORCH, 3));
        ToolRun read = lua(companion, "local n = 0\nfor _, s in ipairs(minecraft.items()) do\n"
                + "  if s.item == \"minecraft:cobblestone\" then n = s.count end\nend\n"
                + "return n .. \"/\" .. minecraft.count(\"torch\") .. \"/\" .. minecraft.count(\"minecraft:diamond\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, read.done(), "the program has not finished");
            Checks.assertTrue(helper, read.ranToTheEnd() && read.receipt().contains("70/3/0"),
                    "items and count do not read what she carries: " + read.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 存进箱子再取出来:走过去,minecraft.put 放进 20 块圆石,minecraft.take 取回 5 块;箱子里剩 15,界面合上。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void container_put_and_take_go_through_the_chest(GameTestHelper helper) {
        BlockPos chest = helper.absolutePos(new BlockPos(11, 2, 7));
        helper.getLevel().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_stocker", new BlockPos(3, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 20));
        ToolRun run = lua(companion, "local chest = " + xyz(chest) + "\nminecraft.walk(chest, 4)\nlocal put = minecraft.put(chest, "
                + "\"cobblestone\")\nlocal took = minecraft.take(chest, \"cobblestone\", 5)\nreturn put .. \"/\" .. took");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, run.done(), "the program has not finished");
            Checks.assertTrue(helper, run.ranToTheEnd() && run.receipt().contains("20/5"),
                    "put and take did not move 20 and 5: " + run.receipt());
            var box = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getLevel().getBlockEntity(chest);
            int inChest = 0;
            for (int i = 0; i < box.getContainerSize(); i++) {
                inChest += box.getItem(i).is(Items.COBBLESTONE) ? box.getItem(i).getCount() : 0;
            }
            Checks.assertTrue(helper, inChest == 15 && companion.getInventory().countItem(Items.COBBLESTONE) == 5,
                    "the chest holds " + inChest + ", she carries " + companion.getInventory().countItem(Items.COBBLESTONE));
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the chest was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 往塞满圆石的箱子里放钻石:一颗都放不进,这次调用失败,说它满了;钻石还在她身上,箱子原样,界面合上。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void container_put_into_a_full_chest_says_it_is_full(GameTestHelper helper) {
        BlockPos chest = helper.absolutePos(new BlockPos(5, 2, 7));
        helper.getLevel().setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState());
        var box = (net.minecraft.world.level.block.entity.ChestBlockEntity) helper.getLevel().getBlockEntity(chest);
        for (int i = 0; i < box.getContainerSize(); i++) {
            box.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
        }
        NumenPlayer companion = spawnAt(helper, "gametest_depositor", new BlockPos(3, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.DIAMOND, 5));
        ToolRun put = lua(companion, "minecraft.put(" + xyz(chest) + ", \"diamond\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, put.done(), "the call has not finished");
            Checks.assertTrue(helper, !put.succeeded() && put.outcome().contains("it is full or does not take diamond"),
                    "putting into a full chest does not say it is full: " + put.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIAMOND) == 5
                            && box.countItem(Items.COBBLESTONE) == box.getContainerSize() * 64
                            && box.countItem(Items.DIAMOND) == 0,
                    "something moved between her and the full chest");
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the chest was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 熔炉的三件事各说各的格:原木当燃料放,进的是燃料格(按 Shift 点的话原木会进原料格去烧木炭);粗铁放进原料格;还没烧出来时取产物
     * 交回空表,不算失败。界面每次都合上。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void furnace_fuel_and_input_land_in_their_own_slots(GameTestHelper helper) {
        BlockPos furnace = helper.absolutePos(new BlockPos(5, 2, 7));
        helper.getLevel().setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_stoker", new BlockPos(3, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.OAK_LOG, 4));
        companion.getInventory().add(new ItemStack(Items.RAW_IRON, 2));
        ToolRun run = lua(companion, "local f = " + xyz(furnace) + "\nlocal out = minecraft.furnace_take(f)\n"
                + "local fuel = minecraft.furnace_fuel(f, \"oak_log\", 3)\nlocal input = minecraft.furnace_input(f, \"raw_iron\")\n"
                + "return #out .. \"/\" .. fuel .. \"/\" .. input");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, run.done(), "the program has not finished");
            Checks.assertTrue(helper, run.ranToTheEnd() && run.receipt().contains("0/3/2"),
                    "take, fuel and input did not hand back 0, 3 and 2: " + run.receipt());
            var oven = (net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity) helper.getLevel().getBlockEntity(furnace);
            Checks.assertTrue(helper, oven.getItem(0).is(Items.RAW_IRON) && oven.getItem(0).getCount() == 2,
                    "the input slot holds " + oven.getItem(0));
            // 燃料格里的原木点着一根就少一根:三根里至少还剩两根,而且没有一根进了原料格
            Checks.assertTrue(helper, oven.getItem(1).is(Items.OAK_LOG) && oven.getItem(1).getCount() >= 2
                            && companion.getInventory().countItem(Items.OAK_LOG) == 1,
                    "the fuel slot holds " + oven.getItem(1) + ", she carries "
                            + companion.getInventory().countItem(Items.OAK_LOG) + " log(s)");
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the furnace was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 对着一块打不开界面的方块放东西:开工之前就拒绝,什么都没点下去——手里的圆石没有被右键放到石头上。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void container_put_on_a_block_with_no_window_is_refused_before_any_click(GameTestHelper helper) {
        BlockPos stone = helper.absolutePos(new BlockPos(5, 2, 7));
        helper.getLevel().setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_misplacer", new BlockPos(3, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.COBBLESTONE, 8));
        ToolRun put = lua(companion, "minecraft.put(" + xyz(stone) + ", \"cobblestone\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, put.done(), "the call has not finished");
            Checks.assertTrue(helper, !put.succeeded() && put.outcome().contains("cannot be opened: it is not a container"),
                    "putting into a stone was not refused up front: " + put.outcome());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.COBBLESTONE) == 8
                            && helper.getLevel().getBlockState(stone.above()).isAir()
                            && helper.getLevel().getBlockState(stone.west()).isAir(),
                    "a cobblestone was placed against the stone");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 烧两块粗铁:minecraft.smelt 放进粗铁和一块煤,站着等烧完,取出两块铁锭,界面合上。 */
    @GameTest(template = "floor16", timeoutTicks = 1326, batch = "numen_inventory")
    public static void smelt_loads_waits_and_takes_the_output(GameTestHelper helper) {
        BlockPos furnace = helper.absolutePos(new BlockPos(5, 2, 7));
        helper.getLevel().setBlockAndUpdate(furnace, Blocks.FURNACE.defaultBlockState());
        NumenPlayer companion = spawnAt(helper, "gametest_smelter", new BlockPos(3, 2, 7), false);
        companion.getInventory().add(new ItemStack(Items.RAW_IRON, 2));
        companion.getInventory().add(new ItemStack(Items.COAL, 4));
        ToolRun run = lua(companion, "return minecraft.smelt(" + xyz(furnace) + ", \"raw_iron\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, run.done(), "smelt has not finished");
            Checks.assertTrue(helper, run.ranToTheEnd(), "smelt failed: " + run.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_INGOT) == 2
                            && companion.getInventory().countItem(Items.RAW_IRON) == 0
                            && companion.getInventory().countItem(Items.COAL) == 3,
                    "she does not hold the two ingots with one coal spent");
            Checks.assertTrue(helper, companion.containerMenu == companion.inventoryMenu, "the furnace was left open");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 等一会儿:minecraft.wait(1) 站着等够一秒(至少 20 刻)才回,回的是等了几秒。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void time_wait_stands_for_the_time_given(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_patient", new BlockPos(3, 2, 3), false);
        long start = helper.getLevel().getGameTime();
        long[] ended = {-1};
        ToolRun wait = lua(companion, "return minecraft.wait(1)");
        helper.onEachTick(() -> {
            if (ended[0] < 0 && wait.done()) {
                ended[0] = helper.getLevel().getGameTime();
            }
        });

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, wait.done(), "time wait has not finished");
            Checks.assertTrue(helper, wait.ranToTheEnd() && wait.receipt().contains("1"), "wait failed: " + wait.receipt());
            Checks.assertTrue(helper, ended[0] - start >= 20, "she came back after " + (ended[0] - start) + " ticks");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 木棍不是穿的东西:minecraft.wear 如实失败、叫她用 minecraft.hold,主手不变、木棍还在包里。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void wear_a_stick_says_to_hold_it(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_stickler", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.STICK));
        companion.getInventory().setSelectedSlot(5);
        ToolRun equip = lua(companion, "minecraft.wear(\"minecraft:stick\")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, equip.done(), "gear wear has not finished");
            Checks.assertTrue(helper, !equip.succeeded() && equip.outcome().contains("not something you wear")
                            && equip.outcome().contains("minecraft.hold(\"minecraft:stick\")"),
                    "the failure does not send her to hold it: " + equip.outcome());
            Checks.assertTrue(helper, companion.getMainHandItem().isEmpty(), "her main hand changed");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 背包满是身体的状态,不是一件事:36 格塞满石头,脚边一块泥土——empty_slots 是 0,泥土还放得下 0 个,走过去照样走成,
     * 泥土留在地上,她的收件箱里什么都没有。没满的那一叠算它还差的几个;腾出一格就按一整叠算。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void a_full_backpack_is_something_she_reads_not_something_told(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        NumenPlayer companion = spawnAt(helper, "gametest_packrat", new BlockPos(4, 2, 4), false);
        for (int slot = 0; slot < 36; slot++) {
            companion.getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
        }
        Vec3 feet = companion.position();
        var drop = new net.minecraft.world.entity.item.ItemEntity(level, feet.x, feet.y, feet.z, new ItemStack(Items.DIRT));
        drop.setNoPickUpDelay();
        drop.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(drop);
        String read = """
                local empty = minecraft.self().empty_slots
                local room = minecraft.room_for("minecraft:dirt")
                """;
        ToolRun full = lua(companion, read + """
                minecraft.walk(minecraft.entities("item")[1])
                return empty .. " " .. room""");

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, full.done(), "the walk has not finished"))
                .thenIdle(20)
                .thenExecute(() -> {
                    Checks.assertTrue(helper, full.ranToTheEnd() && "0 0".equals(full.data().get("returned").getAsString()),
                            "a full backpack does not read as full, or the walk failed: " + full.receipt());
                    Checks.assertTrue(helper, drop.isAlive() && drop.getItem().getCount() == 1, "the dirt does not lie there");
                    // server_message 是服务器广播的聊天(同批别的场地的同伴进出服务器),与她的背包无关
                    var told = events(companion).stream()
                            .filter(e -> !com.dwinovo.numen.api.agent.inbox.EventTypes.SERVER_MESSAGE.equals(e.type()))
                            .toList();
                    Checks.assertTrue(helper, told.isEmpty(), "she was told something: " + told);
                    drop.discard();

                    companion.getInventory().setItem(35, new ItemStack(Items.DIRT, 10));
                    ToolRun started = lua(companion, read + "return empty .. \" \" .. room");
                    Checks.assertTrue(helper, "0 54".equals(started.data().get("returned").getAsString()),
                            "a started stack does not count: " + started.receipt());

                    companion.getInventory().setItem(35, new ItemStack(Items.STONE, 64));
                    companion.getInventory().setItem(0, ItemStack.EMPTY);
                    ToolRun freed = lua(companion, read + "return empty .. \" \" .. room");
                    Checks.assertTrue(helper, "1 64".equals(freed.data().get("returned").getAsString()),
                            "an empty slot does not count a full stack: " + freed.receipt());
                    CompanionFactory.despawn(level.getServer(), companion);
                })
                .thenSucceed();
    }

    /** 写书:往书与笔里写两页并署名,再读它——成书署着她的名字、标题和两页字都在。 */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_inventory")
    public static void write_signs_a_book_and_read_reads_it_back(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_author", new BlockPos(5, 2, 5), false);
        companion.getInventory().add(new ItemStack(Items.WRITABLE_BOOK));
        java.util.concurrent.atomic.AtomicReference<ToolRun> read = new java.util.concurrent.atomic.AtomicReference<>();

        Steps steps = steps(helper);
        steps = call(helper, steps, companion,
                "minecraft.write_book({\"Day 1: iron.\", \"Day 2: a house.\"}, {title = \"Diary\"})");
        steps = steps.thenExecute(() -> read.set(lua(companion, "minecraft.read_book(\"minecraft:written_book\")")))
                .thenWaitUntil(() -> Checks.assertTrue(helper, read.get().succeeded() && read.get().reply().contains("\"title\":\"Diary\"")
                                && read.get().reply().contains("Day 2: a house.")
                                && read.get().reply().contains("\"author\":\"gametest_author\""),
                        "inv read does not show the signed book: " + read.get().reply()));
        steps.thenWaitUntil(() -> {
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.WRITTEN_BOOK) == 1
                            && companion.getInventory().countItem(Items.WRITABLE_BOOK) == 0,
                    "the book and quill did not become a written book");
        }).thenExecute(() -> CompanionFactory.despawn(helper.getLevel().getServer(), companion)).thenSucceed();
    }

    private static ItemStack sharpSword(GameTestHelper helper) {
        ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
        sword.enchant(helper.getLevel().registryAccess()
                .lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                .getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 5);
        return sword;
    }

    /**
     * 配方要两把锋利 V 的剑,她有一把锋利的、一把普通的:查可合成、查缺料与真的合说法一致——合不出,缺的是锋利的那把,什么都没动。
     * 补上第二把锋利的,用掉的是两把锋利的,普通的那把还在。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_counts_only_the_kind_the_recipe_takes(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_swordsmith", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.DIAMOND_SWORD));
        companion.getInventory().add(sharpSword(helper));
        String missing = "1x minecraft:diamond_sword{\"enchantments\":{\"minecraft:sharpness\":5}} (need 2, have 1; "
                + "1 you carry are not the kind this recipe takes)";
        ToolRun shortOne = lua(companion, """
                local id = "numen_gametest:two_sharp_swords"
                for _, r in ipairs(minecraft.craftable()) do if r.id == id then error("listed as craftable") end end
                local told
                for _, r in ipairs(minecraft.recipes("minecraft:breeze_rod").recipes) do
                  if r.id == id then told = r.missing[1] end
                end
                local ok, e = pcall(minecraft.craft, id)
                if ok or e.kind ~= "no_material" then error("it did not fail for materials") end
                if told ~= e.data.missing[1] then error("two different shortfalls: " .. told) end
                return told
                """);
        java.util.concurrent.atomic.AtomicReference<ToolRun> made = new java.util.concurrent.atomic.AtomicReference<>();
        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, shortOne.done(), "the first program has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, shortOne.ranToTheEnd() && missing.equals(shortOne.data().get("returned").getAsString()),
                            "the shortfall is not told: " + shortOne.receipt());
                    Checks.assertTrue(helper, companion.getInventory().countItem(Items.DIAMOND_SWORD) == 2, "a sword is gone");
                    companion.getInventory().add(sharpSword(helper));
                    made.set(lua(companion, "return minecraft.craft(\"numen_gametest:two_sharp_swords\")"));
                })
                .thenWaitUntil(() -> Checks.assertTrue(helper, made.get().done(), "the craft has not finished"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, companion.getInventory().countItem(Items.BREEZE_ROD) == 1
                                    && companion.getInventory().countItem(Items.DIAMOND_SWORD) == 1
                                    && companion.getInventory().getNonEquipmentItems().stream()
                                    .noneMatch(s -> s.is(Items.DIAMOND_SWORD) && s.isEnchanted()),
                            "it did not use the two sharp swords: " + made.get().receipt());
                    CompanionFactory.despawn(helper.getLevel().getServer(), companion);
                })
                .thenSucceed();
    }

    /** 两格抢同一种料:一格只收煤炭,一格煤炭木炭都收,她各有一块,合得出。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_shares_materials_between_cells(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_collier", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.COAL));
        companion.getInventory().add(new ItemStack(Items.CHARCOAL));
        ToolRun craft = lua(companion, "return minecraft.craft(\"numen_gametest:coal_and_either\")");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the craft has not finished");
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.BLAZE_POWDER) == 1
                            && companion.getInventory().countItem(Items.COAL) == 0
                            && companion.getInventory().countItem(Items.CHARCOAL) == 0,
                    "one coal and one charcoal did not make it: " + craft.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 两条配方的料一模一样:点名哪一条就合出哪一样,一次要几件就是几件,拿走一份之后不变成另一条。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_makes_the_named_recipe_of_two_with_the_same_inputs(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_chooser", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.DIRT, 8));
        companion.getInventory().add(new ItemStack(Items.STICK, 8));
        ToolRun craft = lua(companion, """
                local a = minecraft.craft("numen_gametest:same_inputs_a", {count = 3}).crafted
                local b = minecraft.craft("numen_gametest:same_inputs_b", {count = 3}).crafted
                return a .. " and " .. b""");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the crafts have not finished");
            Checks.assertTrue(helper, craft.receipt().contains("3 and 3")
                            && companion.getInventory().countItem(Items.BLAZE_ROD) == 3
                            && companion.getInventory().countItem(Items.GHAST_TEAR) == 3,
                    "the two named recipes did not make three each: " + craft.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 料一模一样、出的也是同一种物品,只是个数不同:连合几份,每一份都照点名的那条。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_stays_with_the_named_recipe_when_another_makes_the_same_item(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_steady", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.GRAVEL, 8));
        companion.getInventory().add(new ItemStack(Items.STICK, 8));
        ToolRun craft = lua(companion, """
                local one = minecraft.craft("numen_gametest:same_item_one", {count = 3}).crafted
                local two = minecraft.craft("numen_gametest:same_item_two", {count = 6}).crafted
                return one .. " and " .. two""");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the crafts have not finished");
            Checks.assertTrue(helper, craft.receipt().contains("3 and 6")
                            && companion.getInventory().countItem(Items.GRAVEL) == 2,
                    "some of it was made by the other recipe: " + craft.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 合到一半背包装不下了:合好的留着,没用上的料收回来,说为什么没合够;minecraft.make 半路失败时也说前面合了几件。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_cut_short_by_a_full_inventory_says_so(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_stuffed", new BlockPos(3, 2, 3), false);
        NumenPlayer maker = spawnAt(helper, "gametest_stuffed_maker", new BlockPos(6, 2, 3), false);
        for (NumenPlayer full : java.util.List.of(companion, maker)) {
            for (int slot = 0; slot < 34; slot++) {
                full.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
            }
            full.getInventory().setItem(34, new ItemStack(Items.OAK_PLANKS, 56));
            full.getInventory().setItem(35, new ItemStack(Items.OAK_LOG, 4));
        }
        ToolRun craft = lua(companion, """
                local made = minecraft.craft("minecraft:oak_planks", {count = 12})
                return made.crafted .. " made, " .. made.stopped""");
        ToolRun make = lua(maker, "minecraft.make(\"minecraft:oak_planks\", 12)");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done() && make.done(), "the crafts have not finished");
            Checks.assertTrue(helper, craft.receipt().contains("8 made, your inventory has no room"),
                    "it does not say why it made fewer: " + craft.receipt());
            Checks.assertTrue(helper, make.receipt().contains("made 8 of 12 minecraft:oak_planks")
                    && make.receipt().contains("no room"), "it does not say what it made before: " + make.receipt());
            for (NumenPlayer full : java.util.List.of(companion, maker)) {
                Checks.assertTrue(helper, full.getInventory().countItem(Items.OAK_LOG) == 2
                        && full.getInventory().countItem(Items.OAK_PLANKS) == 64, "the logs it did not use are not back");
                CompanionFactory.despawn(helper.getLevel().getServer(), full);
            }
        });
    }

    /** 剩下的料连原来那格都被成品占了:掉在脚边,说掉了什么,不算作用掉的;她自己的格子空着留下。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_tells_what_did_not_fit_back(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_spiller", new BlockPos(3, 2, 3), false);
        for (int slot = 0; slot < 35; slot++) {
            companion.getInventory().setItem(slot, new ItemStack(Items.COBBLESTONE, 64));
        }
        companion.getInventory().setItem(35, new ItemStack(Items.OAK_LOG, 17));
        ToolRun craft = lua(companion, """
                local made = minecraft.craft("minecraft:oak_planks", {count = 68})
                return made.crafted .. " from " .. made.used[1] .. ", " .. made.stopped""");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the craft has not finished");
            Checks.assertTrue(helper, craft.receipt().contains("64 from 16x minecraft:oak_log, ")
                    && craft.receipt().contains("1x minecraft:oak_log did not fit back"),
                    "the log on the ground is not told: " + craft.receipt());
            Checks.assertTrue(helper, companion.inventoryMenu.getCraftSlots().isEmpty(), "something is left in her grid");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 料只够一部分:合出够的那些,说还差什么;正好合够的没有这一句。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_out_of_materials_says_what_is_missing(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_short", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_LOG, 3));
        ToolRun craft = lua(companion, """
                local all = minecraft.craft("minecraft:oak_planks", {count = 4})
                local some = minecraft.craft("minecraft:oak_planks", {count = 20})
                return tostring(all.stopped) .. ", " .. some.crafted .. " made, " .. some.stopped""");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the crafts have not finished");
            Checks.assertTrue(helper, craft.receipt().contains("nil, 8 made, not enough materials for more")
                    && craft.receipt().contains("(need 1, have 0)"), "the shortfall is not told: " + craft.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 格里搁着东西:不合,说搁着什么;格里的和她背着的都没动。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_inventory")
    public static void craft_leaves_what_lies_in_the_grid_alone(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_tidier", new BlockPos(3, 2, 3), false);
        companion.getInventory().add(new ItemStack(Items.OAK_LOG));
        companion.inventoryMenu.getCraftSlots().setItem(3, new ItemStack(Items.EMERALD, 2));
        ToolRun craft = lua(companion, "return minecraft.craft(\"minecraft:oak_planks\")");
        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, craft.done(), "the craft has not finished");
            Checks.assertTrue(helper, !craft.ranToTheEnd() && craft.receipt().contains("already holds 2x minecraft:emerald"),
                    "it does not say what lies there: " + craft.receipt());
            Checks.assertTrue(helper, companion.inventoryMenu.getCraftSlots().getItem(3).getCount() == 2
                            && companion.getInventory().countItem(Items.EMERALD) == 0
                            && companion.getInventory().countItem(Items.OAK_LOG) == 1, "something was moved");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }
}
