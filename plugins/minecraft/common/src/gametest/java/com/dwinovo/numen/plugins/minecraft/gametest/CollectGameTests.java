package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import net.minecraft.core.BlockPos;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 捡东西:原版玩家走近掉落物就捡起来,所以捡就是走到掉落物跟前——{@code minecraft.scan.entities("item")} 列出地上的,
 * {@code minecraft.move.walk(item)} 走到捡得着它的地方。一件件走由她的程序写;走不到的那一步(寻路)失败,整段如实停在那里。
 */
public class CollectGameTests {

    /** 捡东西批次前置:和平难度 + 正午。 */
    @BeforeBatch(batch = "numen_collect")
    public static void prepareCollectBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 走到离她最近的那件掉落物跟前。 */
    private static final String WALK_TO_NEAREST = "minecraft.move.walk(minecraft.scan.entities(\"item\", {radius = 8})[1])";

    /** 散在两处的铁锭和圆石:扫一遍、一件件走过去,都到了身上,地上一件不剩。 */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_collect")
    public static void walking_to_each_item_picks_up_everything_around_her(GameTestHelper helper) {
        dropOnFloor(helper, new BlockPos(7, 2, 4), Items.IRON_INGOT, 3);
        dropOnFloor(helper, new BlockPos(4, 2, 7), Items.COBBLESTONE, 4);
        NumenPlayer companion = spawnAt(helper, "gametest_sweeper", new BlockPos(2, 2, 2), false);
        ToolRun sweep = lua(companion, "for _, item in ipairs(minecraft.scan.entities(\"item\", {radius = 8})) do "
                + "minecraft.move.walk(item) end");

        succeedWhen(helper, () -> {
import com.dwinovo.numen.api.gametest.Checks;
            Checks.assertTrue(helper, sweep.receipt() != null, "the program has not finished");
            Checks.assertTrue(helper, sweep.ranToTheEnd(), "a walk to an item failed: " + sweep.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_INGOT) == 3
                            && companion.getInventory().countItem(Items.COBBLESTONE) == 4,
                    "not everything was picked up");
            Checks.assertTrue(helper, onFloor(helper, Items.IRON_INGOT) + onFloor(helper, Items.COBBLESTONE) == 0,
                    "something is still on the floor");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 掉落物落在一个只有一格高的坑里(头顶是石头,她挤不进去),躺在坑里远离她的那一侧:坑的这一格不能站,她只能站在坑边那一格——
     * 站格中心够不着,朝物品走到被石头挡住就够着。她就在坑边把它捡起来,不去挖坑顶的石头。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_collect")
    public static void walking_to_an_item_in_a_pocket_reaches_it_from_the_next_cell(GameTestHelper helper) {
        itemInAPocket(helper, "gametest_pocket", 4, 0.45);
    }

    /** 坑是 (8,2,8) 与 (8,2,9) 两格一格高的洞;物品在 (8,2,8) 里朝 z 增大的一侧偏出格中心 {@code offset}。 */
    private static void itemInAPocket(GameTestHelper helper, String name, int spawnZ, double offset) {
        ServerLevel level = helper.getLevel();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = 2; y <= 4; y++) {
                    boolean trench = x == 8 && z >= 3 && z <= 7 && y <= 3;
                    boolean pocket = x == 8 && (z == 8 || z == 9) && y == 2;
                    if (!trench && !pocket) {
                        level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, y, z)), Blocks.STONE.defaultBlockState());
                    }
                }
            }
        }
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(8, 2, 8))).add(0, 0, offset);
        ItemEntity drop = new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.IRON_INGOT, 3));
        drop.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(drop);
        NumenPlayer companion = spawnAt(helper, name, new BlockPos(8, 2, spawnZ), false);
        ToolRun walk = lua(companion, WALK_TO_NEAREST);

        succeedWhen(helper, () -> {
import com.dwinovo.numen.api.gametest.Checks;
            Checks.assertTrue(helper, walk.receipt() != null, "the walk has not finished");
            Checks.assertTrue(helper, walk.ranToTheEnd() && companion.getInventory().countItem(Items.IRON_INGOT) == 3,
                    "the ingots in the pocket were not picked up: " + walk.receipt());
            Checks.assertTrue(helper, level.getBlockState(helper.absolutePos(new BlockPos(8, 3, 8))).is(Blocks.STONE),
                    "she dug the roof of the pocket instead of reaching in from beside it");
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /** 在 rel 那一格的地面上放一堆 {@code count} 个 {@code item},不带初速。 */
    private static void dropOnFloor(GameTestHelper helper, BlockPos rel, Item item, int count) {
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(rel));
        ItemEntity drop = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, new ItemStack(item, count));
        drop.setDeltaMovement(Vec3.ZERO);
        helper.getLevel().addFreshEntity(drop);
    }

    /** 这块场地的地面上还躺着多少个 {@code item}。 */
    private static int onFloor(GameTestHelper helper, Item item) {
        AABB site = new AABB(helper.absolutePos(BlockPos.ZERO)).expandTowards(16, 8, 16);
        return helper.getLevel().getEntitiesOfClass(ItemEntity.class, site, e -> e.getItem().is(item)).stream()
                .mapToInt(e -> e.getItem().getCount()).sum();
    }

    /**
     * 三块铁锭搁在一根三格高的基岩柱顶上(石头她挖得动,从柱身里就够得着),她身上没有垫脚的方块,走不上去:走过去的那一步失败,
     * 整段如实停在那里,回执说是哪一步、为什么;铁锭原样留在柱顶。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_collect")
    public static void walking_to_an_item_with_no_way_to_it_fails(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        for (int y = 2; y <= 4; y++) {
            level.setBlockAndUpdate(helper.absolutePos(new BlockPos(10, y, 10)), Blocks.BEDROCK.defaultBlockState());
        }
        dropOnFloor(helper, new BlockPos(10, 5, 10), Items.IRON_INGOT, 3);
        NumenPlayer companion = spawnAt(helper, "gametest_shortarm", new BlockPos(6, 2, 6), false);
        ToolRun walk = lua(companion, WALK_TO_NEAREST);

        succeedWhen(helper, () -> {
import com.dwinovo.numen.api.gametest.Checks;
            Checks.assertTrue(helper, walk.receipt() != null, "the walk has not finished");
            Checks.assertTrue(helper, !walk.ranToTheEnd() && walk.receipt().contains("minecraft.move.walk: "),
                    "a walk to an item with no way to it did not fail: " + walk.receipt());
            Checks.assertTrue(helper, companion.getInventory().countItem(Items.IRON_INGOT) == 0
                            && onFloor(helper, Items.IRON_INGOT) == 3,
                    "the ingots on the pillar were somehow taken: she holds "
                            + companion.getInventory().countItem(Items.IRON_INGOT) + ", the floor has "
                            + onFloor(helper, Items.IRON_INGOT) + "; " + walk.receipt());
            CompanionFactory.despawn(level.getServer(), companion);
        });
    }

    /**
     * 刚掉下来的东西有一小段拾取冷却(原版方块掉落是 10 刻):三块铁锭就落在她脚边,冷却还没过。走到它跟前的那一步当场就到了,
     * 她站在那儿,冷却一过原版就把它捡起来。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_collect")
    public static void a_fresh_drop_beside_her_is_picked_up_once_its_delay_runs_out(GameTestHelper helper) {
        NumenPlayer companion = spawnAt(helper, "gametest_patient", new BlockPos(5, 2, 5), false);
        Vec3 at = Vec3.atBottomCenterOf(helper.absolutePos(new BlockPos(6, 2, 5)));
        ItemEntity drop = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, new ItemStack(Items.IRON_INGOT, 3));
        drop.setDeltaMovement(Vec3.ZERO);
        drop.setDefaultPickUpDelay();
        helper.getLevel().addFreshEntity(drop);
        ToolRun walk = lua(companion, WALK_TO_NEAREST);

        succeedWhen(helper, () -> {
import com.dwinovo.numen.api.gametest.Checks;
            Checks.assertTrue(helper, walk.receipt() != null, "the walk has not finished");
            Checks.assertTrue(helper, walk.ranToTheEnd() && companion.getInventory().countItem(Items.IRON_INGOT) == 3,
                    "the fresh drop at her feet was not picked up: " + walk.receipt());
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }
}
