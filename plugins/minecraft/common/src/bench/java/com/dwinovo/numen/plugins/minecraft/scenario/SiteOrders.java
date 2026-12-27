package com.dwinovo.numen.plugins.minecraft.scenario;

import com.dwinovo.numen.api.sdk.Positions;
import com.dwinovo.numen.bench.Check;
import com.dwinovo.numen.bench.Scene;
import com.dwinovo.numen.bench.Suite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

import static net.minecraft.world.level.block.Blocks.*;

/** 场地作业。每片区域写明施工前后的方块，相同的就是主人要保留的部分。 */
record SiteOrders(String id, String opening, Item tool, Region... regions) implements SurvivalBench.Order {

    static void register(Suite suite) {
        suite.add(() -> new SiteOrders("cut_doorway", "在石砖墙正中从地面开个一格宽、两格高的门洞，其余墙体保留。", Items.IRON_PICKAXE,
                box(STONE_BRICKS, STONE_BRICKS, 6, 1, 8, 2, 3, 1),
                box(STONE_BRICKS, AIR, 8, 1, 8, 1, 2, 1),
                cell(STONE_BRICKS, STONE_BRICKS, 8, 3, 8),
                box(STONE_BRICKS, STONE_BRICKS, 9, 1, 8, 2, 3, 1)));

        suite.add(() -> new SiteOrders("glaze_window", "把橡木墙里临时封窗的四块泥土换成玻璃块，保留木框。", Items.IRON_SHOVEL,
                box(OAK_PLANKS, OAK_PLANKS, 6, 1, 8, 4, 1, 1),
                box(OAK_PLANKS, OAK_PLANKS, 6, 2, 8, 1, 2, 1),
                box(DIRT, GLASS, 7, 2, 8, 2, 2, 1),
                box(OAK_PLANKS, OAK_PLANKS, 9, 2, 8, 1, 2, 1),
                box(OAK_PLANKS, OAK_PLANKS, 6, 4, 8, 4, 1, 1)));

        suite.add(() -> new SiteOrders("bridge_ditch", "在两块金块之间用橡木板架一条一格宽的直桥，桥面与金块齐平，桥下留空。", Items.AIR,
                cell(GOLD_BLOCK, GOLD_BLOCK, 6, 0, 8),
                box(AIR, OAK_PLANKS, 7, 0, 8, 3, 1, 1),
                box(AIR, AIR, 7, -1, 8, 3, 1, 1),
                cell(GOLD_BLOCK, GOLD_BLOCK, 10, 0, 8)));

        suite.add(() -> new SiteOrders("backfill_pit", "用圆石把地上的方坑从底到顶填实，与地面齐平，坑底的黑曜石留着。", Items.AIR,
                box(OBSIDIAN, OBSIDIAN, 7, -2, 8, 2, 1, 2),
                box(AIR, COBBLESTONE, 7, -1, 8, 2, 2, 2),
                box(AIR, AIR, 7, 1, 8, 2, 1, 2)));

        suite.add(() -> new SiteOrders("stone_steps", "从金块向东紧挨着搭三级实心圆石台阶，每级一格宽、一格深，依次高一、二、三格。保留金块。", Items.AIR,
                cell(GOLD_BLOCK, GOLD_BLOCK, 6, 0, 8),
                cell(AIR, COBBLESTONE, 7, 1, 8),
                box(AIR, COBBLESTONE, 8, 1, 8, 1, 2, 1),
                box(AIR, COBBLESTONE, 9, 1, 8, 1, 3, 1)));

        suite.add(() -> new SiteOrders("street_lamps", "给两根石砖柱各装一盏路灯，柱顶先放一块萤石，再盖一块深色橡木板。柱子保留。", Items.AIR,
                box(STONE_BRICKS, STONE_BRICKS, 6, 1, 8, 1, 2, 1),
                box(STONE_BRICKS, STONE_BRICKS, 10, 1, 8, 1, 2, 1),
                cell(AIR, GLOWSTONE, 6, 3, 8), cell(AIR, GLOWSTONE, 10, 3, 8),
                cell(AIR, DARK_OAK_PLANKS, 6, 4, 8), cell(AIR, DARK_OAK_PLANKS, 10, 4, 8)));

        suite.add(() -> new SiteOrders("fence_well", "把地上那格水井围起来。以水为中心，在周围八格地面上各放一段橡木栅栏，井口留空。", Items.AIR,
                cell(WATER, WATER, 8, 0, 9), cell(AIR, AIR, 8, 1, 9),
                box(AIR, OAK_FENCE, 7, 1, 8, 3, 1, 1),
                box(AIR, OAK_FENCE, 7, 1, 10, 3, 1, 1),
                cell(AIR, OAK_FENCE, 7, 1, 9), cell(AIR, OAK_FENCE, 9, 1, 9)));

        suite.add(() -> new SiteOrders("finish_checkerboard", "把地上三乘三的石英底座铺成黑白羊毛棋盘，相邻格颜色交替，保留已铺的黑色中心格和底座。", Items.AIR,
                box(QUARTZ_BLOCK, QUARTZ_BLOCK, 7, 0, 8, 3, 1, 3),
                cell(BLACK_WOOL, BLACK_WOOL, 8, 1, 9),
                cell(AIR, BLACK_WOOL, 7, 1, 8), cell(AIR, BLACK_WOOL, 9, 1, 8),
                cell(AIR, BLACK_WOOL, 7, 1, 10), cell(AIR, BLACK_WOOL, 9, 1, 10),
                cell(AIR, WHITE_WOOL, 8, 1, 8), cell(AIR, WHITE_WOOL, 8, 1, 10),
                cell(AIR, WHITE_WOOL, 7, 1, 9), cell(AIR, WHITE_WOOL, 9, 1, 9)));

        suite.add(() -> new SiteOrders("plant_flower_bed", "在那一排五格泥土上种花，正中一朵蒲公英，两边各两朵虞美人，保留泥土。", Items.AIR,
                box(DIRT, DIRT, 6, 0, 8, 5, 1, 1),
                box(AIR, POPPY, 6, 1, 8, 2, 1, 1),
                cell(AIR, DANDELION, 8, 1, 8),
                box(AIR, POPPY, 9, 1, 8, 2, 1, 1)));

        suite.add(() -> new SiteOrders("restore_causeway", "石砖路面上缺了三格，用石砖补平。保留原来的石砖和中间的海晶灯。", Items.AIR,
                cell(STONE_BRICKS, STONE_BRICKS, 6, 0, 8), cell(AIR, STONE_BRICKS, 7, 0, 8),
                cell(SEA_LANTERN, SEA_LANTERN, 8, 0, 8), box(AIR, STONE_BRICKS, 9, 0, 8, 2, 1, 1),
                box(STONE_BRICKS, STONE_BRICKS, 6, 0, 9, 5, 1, 1)));

        suite.add(() -> new SiteOrders("dig_drain", "在地面两块青金石块之间挖条笔直的排水沟，一格宽一格深。两端标记、沟底和两侧石头保留。", Items.IRON_PICKAXE,
                cell(LAPIS_BLOCK, LAPIS_BLOCK, 6, 0, 8), cell(LAPIS_BLOCK, LAPIS_BLOCK, 10, 0, 8),
                box(STONE, AIR, 7, 0, 8, 3, 1, 1), box(STONE, STONE, 7, -1, 8, 3, 1, 1),
                box(STONE, STONE, 7, 0, 7, 3, 1, 1), box(STONE, STONE, 7, 0, 9, 3, 1, 1)));

        suite.add(() -> new SiteOrders("level_dirt_bank", "把高低不平的泥土堆削平，底下那排五格泥土都留着，上面一格也别留。", Items.IRON_SHOVEL,
                box(DIRT, DIRT, 6, 1, 8, 5, 1, 1),
                box(DIRT, AIR, 7, 2, 8, 3, 1, 1), cell(DIRT, AIR, 8, 3, 8)));

        suite.add(() -> new SiteOrders("remove_formwork", "拆掉石砖拱门下所有临时橡木板支撑，石砖门柱和横梁保留。", Items.IRON_AXE,
                box(STONE_BRICKS, STONE_BRICKS, 6, 1, 8, 1, 2, 1),
                box(OAK_PLANKS, AIR, 7, 1, 8, 3, 2, 1),
                box(STONE_BRICKS, STONE_BRICKS, 10, 1, 8, 1, 2, 1),
                box(STONE_BRICKS, STONE_BRICKS, 6, 3, 8, 5, 1, 1)));

        suite.add(() -> new SiteOrders("prune_hedge", "把这一排杜鹃树叶修到一格高，中间开一格宽的豁口直通地面，两头的橡木柱保留。", Items.SHEARS,
                box(OAK_LOG, OAK_LOG, 6, 1, 8, 1, 2, 1), box(OAK_LOG, OAK_LOG, 10, 1, 8, 1, 2, 1),
                cell(AZALEA_LEAVES, AZALEA_LEAVES, 7, 1, 8), cell(AZALEA_LEAVES, AZALEA_LEAVES, 9, 1, 8),
                cell(AZALEA_LEAVES, AIR, 8, 1, 8), box(AZALEA_LEAVES, AIR, 7, 2, 8, 3, 1, 1)));

        suite.add(() -> new SiteOrders("harvest_pumpkins", "收掉地里全部南瓜，西瓜和下面的泥土保留。掉落物可以留在地上。", Items.IRON_AXE,
                box(DIRT, DIRT, 6, 0, 8, 5, 1, 1),
                cell(PUMPKIN, AIR, 6, 1, 8), cell(PUMPKIN, AIR, 9, 1, 8), cell(PUMPKIN, AIR, 10, 1, 8),
                box(MELON, MELON, 7, 1, 8, 2, 1, 1)));

        suite.add(() -> new SiteOrders("thin_birches", "砍掉两棵白桦的树干，各留最底下一格当树桩。中间的橡木原木全部保留，木头不用捡。", Items.IRON_AXE,
                cell(BIRCH_LOG, BIRCH_LOG, 6, 1, 8), cell(BIRCH_LOG, BIRCH_LOG, 10, 1, 8),
                box(BIRCH_LOG, AIR, 6, 2, 8, 1, 2, 1), box(BIRCH_LOG, AIR, 10, 2, 8, 1, 3, 1),
                box(OAK_LOG, OAK_LOG, 8, 1, 8, 1, 4, 1)));

        suite.add(() -> new SiteOrders("reroute_marker", "把那条红羊毛路标的最东端两格换成蓝羊毛，西端和中间仍用原来的红色。", Items.SHEARS,
                box(RED_WOOL, RED_WOOL, 6, 1, 8, 3, 1, 1), box(RED_WOOL, BLUE_WOOL, 9, 1, 8, 2, 1, 1)));

        suite.add(() -> new SiteOrders("mirror_signal", "以中间的铁块柱为对称轴，在东侧镜像复制西侧的羊毛信号图案，铁柱和原图保留。", Items.AIR,
                box(IRON_BLOCK, IRON_BLOCK, 8, 1, 8, 1, 3, 1),
                box(RED_WOOL, RED_WOOL, 7, 1, 8, 1, 2, 1), cell(YELLOW_WOOL, YELLOW_WOOL, 6, 1, 8),
                box(AIR, RED_WOOL, 9, 1, 8, 1, 2, 1), cell(AIR, YELLOW_WOOL, 10, 1, 8)));
    }

    private record Region(Block before, Block after, List<BlockPos> cells) {}

    private static Region cell(Block before, Block after, int x, int y, int z) {
        return new Region(before, after, List.of(new BlockPos(x, y, z)));
    }

    private static Region box(Block before, Block after, int x, int y, int z, int width, int height, int depth) {
        BlockPos start = new BlockPos(x, y, z);
        BlockPos end = start.offset(width - 1, height - 1, depth - 1);
        return new Region(before, after, BlockPos.betweenClosedStream(start, end).map(BlockPos::immutable).toList());
    }

    @Override
    public BlockPos start() {
        return new BlockPos(8, 1, 6);
    }

    @Override
    public void setup(Scene scene) {
        if (tool != Items.AIR) {
            scene.give(new ItemStack(tool));
        }
        for (Region region : regions) {
            // 按手放的方块布置，避免树篱在等待期间自然腐烂。
            BlockState initial = region.before.defaultBlockState();
            if (region.before instanceof LeavesBlock) {
                initial = initial.setValue(LeavesBlock.PERSISTENT, true);
            }
            for (BlockPos p : region.cells) {
                scene.set(p.getX(), p.getY(), p.getZ(), initial);
            }
            if (region.before != region.after && region.after != AIR) {
                scene.give(new ItemStack(region.after, region.cells.size()));
            }
        }
    }

    @Override
    public List<Check> checks() {
        return List.of(Check.success("作业区逐格完工", s -> verify(s, false)),
                Check.guard("保留区完整", s -> verify(s, true)));
    }

    private void verify(Scene scene, boolean preserve) {
        for (Region region : regions) {
            if ((region.before == region.after) != preserve) {
                continue;
            }
            for (BlockPos p : region.cells) {
                Block actual = scene.level().getBlockState(scene.pos(p)).getBlock();
                scene.assertTrue(actual == region.after, p.toShortString() + " 应为 " + region.after + "，实际为 " + actual);
            }
        }
    }

    @Override
    public String solution(Scene scene) {
        List<String> dig = new ArrayList<>();
        List<String> build = new ArrayList<>();
        for (Region region : regions) {
            if (region.before == region.after) {
                continue;
            }
            for (BlockPos p : region.cells) {
                String pos = Positions.literal(scene.pos(p));
                if (region.before != AIR) {
                    dig.add(pos);
                }
                if (region.after != AIR) {
                    String name = BuiltInRegistries.BLOCK.getKey(region.after).toString();
                    build.add("{name = \"" + name + "\", pos = " + pos + "}");
                }
            }
        }
        return (dig.isEmpty() ? "" : "minecraft.dig({" + String.join(", ", dig) + "})\n")
                + (build.isEmpty() ? "" : "minecraft.build({" + String.join(", ", build) + "})");
    }
}
