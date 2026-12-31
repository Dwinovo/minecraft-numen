package com.dwinovo.numen.plugins.minecraft.scenario;

import com.dwinovo.numen.api.sdk.Positions;
import com.dwinovo.numen.bench.Check;
import com.dwinovo.numen.bench.Scene;
import com.dwinovo.numen.bench.Suite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

import java.util.Arrays;
import java.util.List;

import static java.util.List.of;
import static net.minecraft.world.item.Items.*;

/** 原料在包里。只判交货的地点与数量,中间合什么、按什么顺序合由她决定。 */
record CraftOrders(String id, String opening, List<ItemStack> supplies, List<ItemStack> crafts,
                   Goal... goals) implements SurvivalBench.Order {

    private static final BlockPos RED = new BlockPos(2, 1, 5);
    private static final BlockPos BLUE = new BlockPos(5, 1, 2);

    static void register(Suite suite) {
        suite.add(() -> new CraftOrders("craft_sugar_reserve", "做 3 份糖，和剩下的 2 根甘蔗一起留在你的背包里。",
                of(stack(SUGAR_CANE, 5)), of(stack(SUGAR, 3)),
                keep(SUGAR, 3), keep(SUGAR_CANE, 2)));
        suite.add(() -> new CraftOrders("craft_hay_bales", "把背包里的小麦尽量打成干草捆，剩下的小麦和干草捆都带着。",
                of(stack(WHEAT, 26)), of(stack(HAY_BLOCK, 2)),
                keep(HAY_BLOCK, 2), keep(WHEAT, 8)));
        suite.add(() -> new CraftOrders("craft_farm_tools", "做一把剪刀和一个铁桶，放在你的背包里。",
                of(stack(IRON_INGOT, 5)), of(stack(SHEARS, 1), stack(BUCKET, 1)),
                keep(SHEARS, 1), keep(BUCKET, 1)));
        suite.add(() -> new CraftOrders("craft_cake", "做一个蛋糕，蛋糕和三个空桶都留在你的背包里。",
                of(stack(MILK_BUCKET, 1), stack(MILK_BUCKET, 1), stack(MILK_BUCKET, 1),
                        stack(SUGAR_CANE, 2), stack(EGG, 1), stack(WHEAT, 3)),
                of(stack(SUGAR, 2), stack(CAKE, 1)),
                keep(CAKE, 1), keep(BUCKET, 3)));
        suite.add(() -> new CraftOrders("craft_red_bed", "做一张红色床放在包里，先别铺。",
                of(stack(STRING, 12), stack(OAK_LOG, 1), stack(RED_DYE, 1)),
                of(stack(WHITE_WOOL, 3), stack(OAK_PLANKS, 4), stack(WHITE_BED, 1), stack(RED_BED, 1)),
                keep(RED_BED, 1)));
        suite.add(() -> new CraftOrders("craft_bookshelf", "做一个普通书架，留在你的背包里。",
                of(stack(OAK_LOG, 2), stack(SUGAR_CANE, 9), stack(LEATHER, 3)),
                of(stack(OAK_PLANKS, 8), stack(PAPER, 9), stack(BOOK, 3), stack(BOOKSHELF, 1)),
                keep(BOOKSHELF, 1)));
        suite.add(() -> new CraftOrders("craft_sticky_piston", "做一个黏性活塞，做好后带在身上。",
                of(stack(OAK_LOG, 1), stack(COBBLESTONE, 4), stack(IRON_INGOT, 1),
                        stack(REDSTONE, 1), stack(SLIME_BALL, 1)),
                of(stack(OAK_PLANKS, 4), stack(PISTON, 1), stack(STICKY_PISTON, 1)),
                keep(STICKY_PISTON, 1)));
        suite.add(() -> new CraftOrders("craft_lighting_kit", "准备两盏灯笼和两根火把，连同剩下的两颗铁粒一起带着。",
                of(stack(IRON_INGOT, 2), stack(COAL, 1), stack(STICK, 1)),
                of(stack(IRON_NUGGET, 18), stack(TORCH, 4), stack(LANTERN, 2)),
                keep(LANTERN, 2), keep(TORCH, 2), keep(IRON_NUGGET, 2)));

        suite.add(() -> new CraftOrders("craft_stone_pickaxe_to_chest", "做一把石镐，放进红色羊毛旁边的箱子里。",
                of(stack(OAK_LOG, 1), stack(COBBLESTONE, 3)),
                of(stack(OAK_PLANKS, 4), stack(STICK, 4), stack(STONE_PICKAXE, 1)),
                red(STONE_PICKAXE, 1)));
        suite.add(() -> new CraftOrders("craft_campfire", "做一个营火放进蓝色羊毛旁的箱子，背包里留一根木棍。",
                of(stack(OAK_LOG, 4), stack(CHARCOAL, 1)),
                of(stack(OAK_PLANKS, 4), stack(STICK, 4), stack(CAMPFIRE, 1)),
                blue(CAMPFIRE, 1), keep(STICK, 1)));
        suite.add(() -> new CraftOrders("craft_cookie_rations", "做 16 块曲奇，给红色羊毛旁的箱子放 10 块，自己带 6 块。",
                of(stack(WHEAT, 4), stack(COCOA_BEANS, 2)), of(stack(COOKIE, 16)),
                red(COOKIE, 10), keep(COOKIE, 6)));
        suite.add(() -> new CraftOrders("craft_arrow_split", "做 12 支箭，红色羊毛旁的箱子放 5 支，蓝色羊毛旁的箱子放 7 支。",
                of(stack(FLINT, 3), stack(STICK, 3), stack(FEATHER, 3)), of(stack(ARROW, 12)),
                red(ARROW, 5), blue(ARROW, 7)));
        suite.add(() -> new CraftOrders("craft_rail_kit", "做 32 条普通铁轨和一辆矿车，都放到蓝色羊毛旁的箱子里。",
                of(stack(IRON_INGOT, 17), stack(STICK, 2)), of(stack(RAIL, 32), stack(MINECART, 1)),
                blue(RAIL, 32), blue(MINECART, 1)));
        suite.add(() -> new CraftOrders("craft_axe_and_shield", "做一把铁斧和一面盾牌，铁斧放红色羊毛旁的箱子，盾牌放蓝色羊毛旁的箱子。",
                of(stack(OAK_LOG, 2), stack(IRON_INGOT, 4)),
                of(stack(OAK_PLANKS, 8), stack(STICK, 4), stack(IRON_AXE, 1), stack(SHIELD, 1)),
                red(IRON_AXE, 1), blue(SHIELD, 1)));
        suite.add(() -> new CraftOrders("craft_repeaters", "做两个红石中继器，红色和蓝色羊毛旁的箱子各放一个。",
                of(stack(STONE, 6), stack(REDSTONE, 6), stack(STICK, 4)),
                of(stack(REDSTONE_TORCH, 4), stack(REPEATER, 2)),
                red(REPEATER, 1), blue(REPEATER, 1)));
        suite.add(() -> new CraftOrders("craft_crossbow", "做一把弩放在蓝色羊毛旁的箱子里，另放一个绊线钩到红色羊毛旁的箱子里。",
                of(stack(OAK_LOG, 2), stack(STRING, 2), stack(IRON_INGOT, 2)),
                of(stack(OAK_PLANKS, 8), stack(STICK, 4), stack(TRIPWIRE_HOOK, 2), stack(CROSSBOW, 1)),
                blue(CROSSBOW, 1), red(TRIPWIRE_HOOK, 1)));
    }

    private static ItemStack stack(Item item, int count) {
        return new ItemStack(item, count);
    }

    private static Goal keep(Item item, int count) {
        return new Goal(item, count, null);
    }

    private static Goal red(Item item, int count) {
        return new Goal(item, count, RED);
    }

    private static Goal blue(Item item, int count) {
        return new Goal(item, count, BLUE);
    }

    private record Goal(Item item, int count, BlockPos chest) {
        Check check() {
            String where = chest == null ? "背包" : RED.equals(chest) ? "红色羊毛旁的箱子" : "蓝色羊毛旁的箱子";
            String name = where + " " + BuiltInRegistries.ITEM.getKey(item).getPath();
            return Check.success(name + " × " + count, scene -> {
                int actual = chest == null ? scene.her().getInventory().countItem(item)
                        : scene.level().getBlockEntity(scene.pos(chest)) instanceof ChestBlockEntity box
                                ? box.countItem(item) : 0;
                scene.assertTrue(actual == count, name + " 实有 " + actual);
            });
        }
    }

    @Override
    public void setup(Scene scene) {
        scene.set(4, 1, 4, Blocks.CRAFTING_TABLE.defaultBlockState());
        if (Arrays.stream(goals).anyMatch(goal -> goal.chest() != null)) {
            scene.set(RED.getX(), 1, RED.getZ(), Blocks.CHEST.defaultBlockState());
            scene.set(BLUE.getX(), 1, BLUE.getZ(), Blocks.CHEST.defaultBlockState());
            scene.set(1, 1, 5, Blocks.RED_WOOL.defaultBlockState());
            scene.set(5, 1, 1, Blocks.BLUE_WOOL.defaultBlockState());
        }
        supplies.forEach(stack -> scene.give(stack.copy()));
    }

    @Override
    public List<Check> checks() {
        return Arrays.stream(goals).map(Goal::check).toList();
    }

    @Override
    public String solution(Scene scene) {
        StringBuilder lua = new StringBuilder();
        for (ItemStack craft : crafts) {
            lua.append("minecraft.make('%s', %d)\n".formatted(
                    BuiltInRegistries.ITEM.getKey(craft.getItem()), craft.getCount()));
        }
        for (Goal goal : goals) {
            if (goal.chest() != null) {
                lua.append("minecraft.put(%s, '%s', %d)\n".formatted(Positions.literal(scene.pos(goal.chest())),
                        BuiltInRegistries.ITEM.getKey(goal.item()), goal.count()));
            }
        }
        return lua.toString();
    }
}
