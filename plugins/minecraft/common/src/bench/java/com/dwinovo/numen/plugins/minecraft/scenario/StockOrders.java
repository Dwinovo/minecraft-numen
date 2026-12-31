package com.dwinovo.numen.plugins.minecraft.scenario;

import com.dwinovo.numen.api.sdk.Positions;
import com.dwinovo.numen.bench.Check;
import com.dwinovo.numen.bench.Scene;
import com.dwinovo.numen.bench.Suite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static java.util.Map.of;
import static net.minecraft.world.item.Items.*;

/** 仓库里一排容器,从西到东 x 递增。每份订单写清背包和各容器的初存与结存,不限制堆叠或格位。 */
record StockOrders(String id, String opening, Map<Item, Integer> carried, Map<Item, Integer> kept,
                   Bin... bins) implements SurvivalBench.Order {

    private record Bin(int x, Block block, Map<Item, Integer> before, Map<Item, Integer> after) {}

    private StockOrders(String id, String opening, Bin... bins) {
        this(id, opening, of(), of(), bins);
    }

    static void register(Suite suite) {
        suite.add(() -> new StockOrders("store_spare_food", "你包里留两个面包和那把斧头，其余面包放进木桶。",
                of(BREAD, 9, IRON_AXE, 1), of(BREAD, 2, IRON_AXE, 1),
                new Bin(10, Blocks.BARREL, of(), of(BREAD, 7))));
        suite.add(() -> new StockOrders("withdraw_ingots", "从箱子里拿 4 个铁锭放你包里，其余的留在箱里。",
                of(), of(IRON_INGOT, 4),
                new Bin(10, Blocks.CHEST, of(IRON_INGOT, 11, IRON_NUGGET, 4), of(IRON_INGOT, 7, IRON_NUGGET, 4))));
        suite.add(() -> new StockOrders("pack_fishing_kit", "从箱子里拿钓鱼竿、水桶各一个和 3 条熟鲑鱼放进你的背包，其他东西留下。",
                of(), of(FISHING_ROD, 1, WATER_BUCKET, 1, COOKED_SALMON, 3),
                new Bin(10, Blocks.CHEST, of(FISHING_ROD, 1, WATER_BUCKET, 1, COOKED_SALMON, 5, SALMON, 6),
                        of(COOKED_SALMON, 2, SALMON, 6))));
        suite.add(() -> new StockOrders("refill_torches", "用你带的火把把木桶里的火把补到一整组，多的自己留着。",
                of(TORCH, 18), of(TORCH, 7),
                new Bin(10, Blocks.BARREL, of(TORCH, 53), of(TORCH, 64))));
        suite.add(() -> new StockOrders("file_by_contents", "把你带的纸放进装着书的那个箱子，两个箱子原来的东西都留在原处。",
                of(PAPER, 12), of(),
                new Bin(5, Blocks.CHEST, of(MAP, 2), of(MAP, 2)),
                new Bin(15, Blocks.CHEST, of(BOOK, 4), of(BOOK, 4, PAPER, 12))));
        suite.add(() -> new StockOrders("return_empty_buckets", "把箱子里的空桶全放进木桶，木桶里的牛奶桶放回箱子，水桶留在箱子里。",
                new Bin(5, Blocks.CHEST, of(BUCKET, 3, WATER_BUCKET, 1), of(MILK_BUCKET, 1, WATER_BUCKET, 1)),
                new Bin(15, Blocks.BARREL, of(MILK_BUCKET, 1), of(BUCKET, 3))));
        suite.add(() -> new StockOrders("collect_harvest_surplus", "两个箱子各留 2 个胡萝卜作种，其余胡萝卜全归到木桶，马铃薯留在原处。",
                new Bin(5, Blocks.CHEST, of(CARROT, 9, POTATO, 4), of(CARROT, 2, POTATO, 4)),
                new Bin(10, Blocks.BARREL, of(CARROT, 3), of(CARROT, 15)),
                new Bin(15, Blocks.CHEST, of(CARROT, 7), of(CARROT, 2))));
        suite.add(() -> new StockOrders("balance_coal", "把三个箱子里的煤炭调匀，让每箱一样多，木炭留在原处。",
                new Bin(5, Blocks.CHEST, of(COAL, 13), of(COAL, 8)),
                new Bin(10, Blocks.CHEST, of(COAL, 4, CHARCOAL, 3), of(COAL, 8, CHARCOAL, 3)),
                new Bin(15, Blocks.CHEST, of(COAL, 7), of(COAL, 8))));
        suite.add(() -> new StockOrders("share_rations", "你带的烤马铃薯尽量多地均分给三个木桶，分不完的零头留在你包里。",
                of(BAKED_POTATO, 23), of(BAKED_POTATO, 2),
                new Bin(5, Blocks.BARREL, of(), of(BAKED_POTATO, 7)),
                new Bin(10, Blocks.BARREL, of(), of(BAKED_POTATO, 7)),
                new Bin(15, Blocks.BARREL, of(), of(BAKED_POTATO, 7))));
        suite.add(() -> new StockOrders("sort_catch", "把生鱼都存进木桶，熟鱼都存进箱子，两边混放的鱼都要分好。",
                new Bin(5, Blocks.CHEST, of(COD, 6, COOKED_SALMON, 2), of(COOKED_COD, 5, COOKED_SALMON, 2)),
                new Bin(15, Blocks.BARREL, of(SALMON, 4, COOKED_COD, 5), of(COD, 6, SALMON, 4))));
        suite.add(() -> new StockOrders("split_lumber", "把木桶清空，原木全进西边箱子，木板全进东边箱子。",
                new Bin(5, Blocks.CHEST, of(), of(OAK_LOG, 3, BIRCH_LOG, 2)),
                new Bin(10, Blocks.BARREL, of(OAK_LOG, 3, BIRCH_LOG, 2, OAK_PLANKS, 8, BIRCH_PLANKS, 5), of()),
                new Bin(15, Blocks.CHEST, of(), of(OAK_PLANKS, 8, BIRCH_PLANKS, 5))));
        suite.add(() -> new StockOrders("supply_archery_range", "把箱子里所有的箭装进发射器，所有的鸡蛋装进投掷器。原有的弹药都留着。",
                new Bin(5, Blocks.DROPPER, of(EGG, 2), of(EGG, 7)),
                new Bin(10, Blocks.CHEST, of(ARROW, 15, EGG, 5), of()),
                new Bin(15, Blocks.DISPENSER, of(ARROW, 4), of(ARROW, 19))));
        suite.add(() -> new StockOrders("replace_dispenser_load", "发射器满了，把里面的打火石收进你包里，换上你带的 8 个火焰弹。其他东西留在发射器里。",
                of(FIRE_CHARGE, 8), of(FLINT_AND_STEEL, 1),
                new Bin(10, Blocks.DISPENSER,
                        of(FLINT_AND_STEEL, 1, ARROW, 5, EGG, 3, SNOWBALL, 6, BOW, 1, BUCKET, 2, BONE_MEAL, 3, SHEARS, 1, TNT, 1),
                        of(FIRE_CHARGE, 8, ARROW, 5, EGG, 3, SNOWBALL, 6, BOW, 1, BUCKET, 2, BONE_MEAL, 3, SHEARS, 1, TNT, 1))));
        suite.add(() -> new StockOrders("divide_rail_stock", "把你带的铁轨分完，箱子和木桶里的铁轨总数算上原有的，最后箱子里要正好是木桶的两倍。",
                of(RAIL, 14), of(),
                new Bin(5, Blocks.CHEST, of(RAIL, 7), of(RAIL, 16)),
                new Bin(15, Blocks.BARREL, of(RAIL, 3), of(RAIL, 8))));
        suite.add(() -> new StockOrders("pick_largest_cache", "只从绿宝石最多的那个箱子里拿走一半绿宝石放你包里，其余留在原处。",
                of(), of(EMERALD, 9),
                new Bin(5, Blocks.CHEST, of(EMERALD, 8), of(EMERALD, 8)),
                new Bin(10, Blocks.CHEST, of(EMERALD, 18), of(EMERALD, 9)),
                new Bin(15, Blocks.CHEST, of(EMERALD, 12), of(EMERALD, 12))));
        suite.add(() -> new StockOrders("rotate_supplies", "三个箱子里的整批货换个位置，西箱的放中箱，中箱的放东箱，东箱的放西箱。",
                new Bin(5, Blocks.CHEST, of(LEATHER, 4), of(STRING, 8)),
                new Bin(10, Blocks.CHEST, of(FEATHER, 6), of(LEATHER, 4)),
                new Bin(15, Blocks.CHEST, of(STRING, 8), of(FEATHER, 6))));
    }

    @Override
    public BlockPos start() {
        return new BlockPos(10, 1, 4);
    }

    // Map.of 跨进程的遍历顺序会变。固定物品顺序,使槽位和标准解不受分片影响。
    private static List<Item> items(Map<Item, Integer> contents) {
        return contents.keySet().stream().sorted(Comparator.comparing(BuiltInRegistries.ITEM::getKey)).toList();
    }

    @Override
    public void setup(Scene scene) {
        items(carried).forEach(item -> scene.give(new ItemStack(item, carried.get(item))));
        for (Bin bin : bins) {
            scene.set(bin.x, 1, 9, bin.block.defaultBlockState());
            Container container = (Container) scene.level().getBlockEntity(scene.pos(bin.x, 1, 9));
            int slot = 0;
            for (Item item : items(bin.before)) {
                container.setItem(slot++, new ItemStack(item, bin.before.get(item)));
            }
        }
    }

    @Override
    public List<Check> checks() {
        return List.of(Check.success("各容器内的品种和数量正确", scene -> {
            for (Bin bin : bins) {
                BlockPos pos = scene.pos(bin.x, 1, 9);
                scene.assertTrue(scene.level().getBlockState(pos).is(bin.block), pos + " 缺少 " + bin.block);
                verify(scene, pos.toShortString(), (Container) scene.level().getBlockEntity(pos), bin.after);
            }
        }), Check.success("背包结存正确", scene -> verify(scene, "背包", scene.her().getInventory(), kept)));
    }

    private static void verify(Scene scene, String where, Container container, Map<Item, Integer> expected) {
        Map<Item, Integer> actual = new HashMap<>();
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack stack = container.getItem(i);
            if (!stack.isEmpty()) {
                actual.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
        }
        scene.assertTrue(actual.equals(expected), where + " 应有 " + expected + "，实际 " + actual);
    }

    @Override
    public String solution(Scene scene) {
        StringBuilder lua = new StringBuilder();
        // 先取后存,换货时即使目标已满也会腾出空位。
        for (boolean put : new boolean[]{false, true}) {
            for (Bin bin : bins) {
                boolean walked = false;
                for (Item item : items(put ? bin.after : bin.before)) {
                    int delta = bin.after.getOrDefault(item, 0) - bin.before.getOrDefault(item, 0);
                    if (delta == 0 || (delta > 0) != put) {
                        continue;
                    }
                    if (!walked) {
                        lua.append("minecraft.walk(").append(Positions.literal(scene.pos(bin.x, 1, 7))).append(")\n");
                        walked = true;
                    }
                    lua.append("minecraft.%s(%s, \"%s\", %d)\n".formatted(put ? "put" : "take",
                            Positions.literal(scene.pos(bin.x, 1, 9)), BuiltInRegistries.ITEM.getKey(item), Math.abs(delta)));
                }
            }
        }
        return lua.toString();
    }
}
