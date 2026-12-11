package com.dwinovo.numen.plugins.minecraft.gametest;

import com.dwinovo.numen.api.gametest.Checks;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.entity.CompanionFactory;
import com.dwinovo.numen.api.entity.NumenPlayer;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import com.dwinovo.numen.api.gametest.BeforeBatch;
import com.dwinovo.numen.api.gametest.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;

import static com.dwinovo.numen.plugins.minecraft.gametest.GameTestKit.*;

/**
 * 钓鱼:库里的 {@code minecraft.work.fish} 对着一格水右键抛竿、看着浮漂等咬钩、右键收线,交回背包里多出来的东西。抛竿收线是
 * {@code minecraft.use} 的右键,浮漂怎样了是 {@code minecraft.scan.entity} 说的。
 */
public class FishGameTests {

    /** 钓鱼批次前置:和平难度 + 正午,不下雨(雨与露不露天改咬钩要等多久)。 */
    @BeforeBatch(batch = "numen_fish")
    public static void prepareFishBatch(ServerLevel level) {
        settleWorld(level, Difficulty.PEACEFUL, NOON);
    }

    /** 那一格水,在石台的正中。 */
    private static final BlockPos WATER = new BlockPos(6, 2, 7);

    /** 地板上一块 3×3 的石台,正中一格是水:一个一格大的水坑。人站在石台西沿上,水就在脚边。 */
    private static void hole(GameTestHelper helper) {
        basin(helper, WATER, 0);
    }

    /** 地板上一块石台,正中是以 centre 为心、向四面各伸 reach 格的一片水,外面围一圈石头。 */
    private static void basin(GameTestHelper helper, BlockPos centre, int reach) {
        ServerLevel level = helper.getLevel();
        for (int x = centre.getX() - reach - 1; x <= centre.getX() + reach + 1; x++) {
            for (int z = centre.getZ() - reach - 1; z <= centre.getZ() + reach + 1; z++) {
                boolean water = Math.abs(x - centre.getX()) <= reach && Math.abs(z - centre.getZ()) <= reach;
                level.setBlockAndUpdate(helper.absolutePos(new BlockPos(x, centre.getY(), z)),
                        water ? Blocks.WATER.defaultBlockState() : Blocks.STONE.defaultBlockState());
            }
        }
    }

    /**
     * 站在一格大的水坑边上(#169:旧的钓鱼活嫌水太近,拒绝):对着脚边那格水钓上来一样东西,交回的表点名是什么、几个,背包里
     * 多了它,鱼竿掉了耐久,线收回来了。
     *
     * <p>时限:竿上是饵钓 III,原版把"等鱼来"那一段减掉 300 刻,剩下至多 300 刻,鱼游过来再 20–80 刻,加上抛竿、浮漂落水、收线
     * 和等战利品飞到手,最坏不到 500 刻。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = "numen_fish")
    public static void fish_catches_from_a_one_cell_hole_beside_her(GameTestHelper helper) {
        hole(helper);
        NumenPlayer companion = spawnAt(helper, "gametest_angler", WATER.west().above(), false);
        ItemStack rod = new ItemStack(Items.FISHING_ROD);
        rod.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.LURE), 3);
        companion.getInventory().add(rod);
        ToolRun fish = lua(companion, "return minecraft.work.fish(" + at(helper, WATER) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, fish.done(), "minecraft.work.fish has not finished");
            Checks.assertTrue(helper, fish.ranToTheEnd(), "fishing failed: " + fish.receipt());
            JsonArray caught = fish.data().getAsJsonArray("returned");
            Checks.assertTrue(helper, caught.size() == 1, "it did not return one catch: " + fish.receipt());
            JsonObject one = caught.get(0).getAsJsonObject();
            var inv = companion.getInventory();
            // 钓上来的也可能是一根鱼竿(原版杂物表里有):按交回的那一种在背包里的件数比,竿是原来那一根之外的
            int had = one.get("item").getAsString().equals("minecraft:fishing_rod") ? 1 : 0;
            int has = inv.getNonEquipmentItems().stream().filter(s -> net.minecraft.core.registries.BuiltInRegistries.ITEM
                    .getKey(s.getItem()).toString().equals(one.get("item").getAsString())).mapToInt(ItemStack::getCount).sum();
            Checks.assertTrue(helper, has - had == one.get("count").getAsInt() && has - had > 0,
                    "what it returned is not what came into her pack: " + fish.receipt());
            Checks.assertTrue(helper, inv.getNonEquipmentItems().stream().anyMatch(s -> s.is(Items.FISHING_ROD) && s.getDamageValue() > 0),
                    "the rod took no wear");
            Checks.assertTrue(helper, companion.fishing == null, "the line is still out after the catch");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 站在 3×3 的池子边上,朝两格外正中那格水抛竿:浮漂飞过去砸进水里,先在水面上下弹几下({@code in_water} 跟着来回变)才停稳。
     * 弹的那几下不算"没落进水",照样钓上来一样东西、线收回来。时限同上一条。
     */
    @GameTest(template = "floor16", timeoutTicks = 600, batch = "numen_fish")
    public static void fish_catches_from_the_middle_of_a_pool_two_blocks_out(GameTestHelper helper) {
        BlockPos middle = WATER.east();
        basin(helper, middle, 1);
        NumenPlayer companion = spawnAt(helper, "gametest_pool_angler", WATER.west().above(), false);
        ItemStack rod = new ItemStack(Items.FISHING_ROD);
        rod.enchant(helper.getLevel().registryAccess().lookupOrThrow(Registries.ENCHANTMENT)
                .getOrThrow(Enchantments.LURE), 3);
        companion.getInventory().add(rod);
        ToolRun fish = lua(companion, "return minecraft.work.fish(" + at(helper, middle) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, fish.done(), "minecraft.work.fish has not finished");
            Checks.assertTrue(helper, fish.ranToTheEnd(), "fishing failed: " + fish.receipt());
            Checks.assertTrue(helper, fish.data().getAsJsonArray("returned").size() == 1,
                    "it did not return one catch: " + fish.receipt());
            Checks.assertTrue(helper, companion.fishing == null, "the line is still out after the catch");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /** 对着三格外地板上方的一格空气抛竿:浮漂落在地上、五秒里没进水,按 failed 收场、说浮漂没落进水,线收回来了。 */
    @GameTest(template = "floor16", timeoutTicks = 300, batch = "numen_fish")
    public static void fish_cast_that_lands_on_dry_ground_fails_and_reels_in(GameTestHelper helper) {
        BlockPos feet = new BlockPos(4, 2, 7);
        NumenPlayer companion = spawnAt(helper, "gametest_dry_cast", feet, false);
        companion.getInventory().add(new ItemStack(Items.FISHING_ROD));
        ToolRun fish = lua(companion, "return minecraft.work.fish(" + at(helper, feet.east(3)) + ")");

        succeedWhen(helper, () -> {
            Checks.assertTrue(helper, fish.done(), "minecraft.work.fish has not finished");
            JsonObject error = fish.data().getAsJsonObject("error");
            Checks.assertTrue(helper, error != null && "failed".equals(error.get("kind").getAsString())
                            && error.get("message").getAsString().contains("did not come to rest in water"),
                    "a cast onto dry ground did not fail as one: " + fish.receipt());
            Checks.assertTrue(helper, companion.fishing == null, "the line is still out after the failed cast");
            CompanionFactory.despawn(helper.getLevel().getServer(), companion);
        });
    }

    /**
     * 钓到一半主人按停止:程序当场结束,线留在水里;她再看四周,那只浮漂列在她名下({@code owner} 是 {@code you}),细看说它在水里、
     * 此刻没有鱼咬着。竿上没有饵钓,原版至少要等 120 刻才咬钩,这条用例在那之前就看完了。
     */
    @GameTest(template = "floor16", timeoutTicks = 200, batch = "numen_fish")
    public static void stopped_fishing_leaves_her_line_out_where_she_sees_it_as_hers(GameTestHelper helper) {
        hole(helper);
        NumenPlayer companion = spawnAt(helper, "gametest_recalled", WATER.west().above(), false);
        companion.getInventory().add(new ItemStack(Items.FISHING_ROD));
        LlmToolCall fish = programCall("return minecraft.work.fish(" + at(helper, WATER) + ")");
        Round round = round(helper, companion, fish);
        java.util.concurrent.atomic.AtomicReference<ToolRun> look = new java.util.concurrent.atomic.AtomicReference<>();

        steps(helper)
                .thenWaitUntil(() -> Checks.assertTrue(helper, companion.fishing != null
                                && companion.fishing.level().getFluidState(companion.fishing.blockPosition())
                                        .is(net.minecraft.tags.FluidTags.WATER),
                        "her bobber is not in the water yet"))
                .thenExecute(round::ownerStops)
                .thenWaitUntil(() -> Checks.assertTrue(helper, round.programReceipt() != null,
                        "the program has not handed in its receipt"))
                .thenExecute(() -> {
                    Checks.assertTrue(helper, companion.fishing != null, "the line came in with the stop");
                    look.set(lua(companion, """
                            for _, e in ipairs(minecraft.scan.entities({radius = 16})) do
                              if e.owner == "you" then
                                return minecraft.scan.entity(e).details.fishing
                              end
                            end
                            """));
                })
                .thenWaitUntil(() -> {
                    Checks.assertTrue(helper, look.get().done(), "the look has not finished");
                    JsonObject line = look.get().data().getAsJsonObject("returned");
                    Checks.assertTrue(helper, line != null && line.get("in_water").getAsBoolean()
                                    && !line.get("bite").getAsBoolean() && !line.has("hooked"),
                            "her line is not seen as hers, lying in water with no bite: " + look.get().receipt());
                })
                .thenExecute(() -> CompanionFactory.despawn(helper.getLevel().getServer(), companion))
                .thenSucceed();
    }
}
