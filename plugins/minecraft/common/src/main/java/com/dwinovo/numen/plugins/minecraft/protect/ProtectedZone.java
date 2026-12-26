package com.dwinovo.numen.plugins.minecraft.protect;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** 保护区在服务端主线程按同伴和维度取样，搜索与执行按相同的规则裁决。 */
public final class ProtectedZone {

    private ProtectedZone() {}

    /** 一个盒子的最大半径(格),防止一条指令圈进整个世界。 */
    public static final int MAX_RADIUS = 256;
    /** 一个存档最多几个盒子。 */
    public static final int MAX_ZONES = 32;

    private static final Set<String> BUILDING_MATERIALS = Set.of(
            "cobblestone", "mossy_cobblestone", "cobbled_deepslate", "blackstone",
            "bricks", "mud_bricks", "smooth_stone", "sandstone", "red_sandstone",
            "smooth_sandstone", "smooth_red_sandstone", "quartz_block", "quartz_pillar",
            "smooth_quartz", "bamboo_block", "bamboo_mosaic");

    /**
     * 一个保护区盒子(轴对齐,含边界)。
     *
     * @param dimension 生效维度;别的维度里这个盒子不存在
     * @param strict    true = 盒内一切方块都禁挖;false = 只禁人造方块(见 {@link #isPlayerBuilt})
     * @param label     建区玩家的名字,用于列清单
     */
    public record Box(ResourceKey<Level> dimension,
                      int minX, int minY, int minZ,
                      int maxX, int maxY, int maxZ,
                      boolean strict, String label) {

        /** 由中心与半径(切比雪夫,每轴 |Δ| ≤ radius)构造。 */
        public static Box around(ResourceKey<Level> dimension, BlockPos center, int radius,
                                 boolean strict, String label) {
            int r = Math.max(0, Math.min(MAX_RADIUS, radius));
            return new Box(dimension,
                    center.getX() - r, center.getY() - r, center.getZ() - r,
                    center.getX() + r, center.getY() + r, center.getZ() + r,
                    strict, label);
        }

        public boolean covers(int x, int y, int z) {
            return x >= minX && x <= maxX
                    && y >= minY && y <= maxY
                    && z >= minZ && z <= maxZ;
        }

        public boolean covers(BlockPos pos) {
            return covers(pos.getX(), pos.getY(), pos.getZ());
        }

        /** 盒内格数,给 command 回执用。 */
        public long volume() {
            return (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        }
    }

    /**
     * 冻结快照:只装<b>一个维度</b>的盒子,构造时在主线程取样,之后只读。
     * 成本模型每查一格走一遍这个列表 —— 通常 0 个盒子,循环体不进。
     */
    public record Snapshot(List<Box> boxes) {

        public Snapshot { boxes = List.copyOf(boxes); }

        public static final Snapshot EMPTY = new Snapshot(List.of());

        public boolean isEmpty() {
            return boxes.isEmpty();
        }

        /** 命中该格的第一个盒子,没有则 null。 */
        public Box firstHit(int x, int y, int z) {
            for (int i = 0; i < boxes.size(); i++) {
                Box b = boxes.get(i);
                if (b.covers(x, y, z)) {
                    return b;
                }
            }
            return null;
        }

        public boolean blocksAutonomousBreak(int x, int y, int z, BlockState state) {
            return breakVetoAt(x, y, z, state) != null;
        }

        /** 重叠区域从严,不能让先加入的普通区掩盖后加入的严格区。 */
        public Box breakVetoAt(int x, int y, int z, BlockState state) {
            for (Box box : boxes) {
                if (box.covers(x, y, z) && (box.strict() || isPlayerBuilt(state))) return box;
            }
            return null;
        }

        /**
         * 该格要不要禁放。只有 {@code strict} 盒禁放 —— 默认口径下"在自家盖东西"
         * 是正当请求,把放置一起禁掉会误伤建造。
         */
        public boolean blocksPlacement(int x, int y, int z) {
            for (Box box : boxes) {
                if (box.strict() && box.covers(x, y, z)) return true;
            }
            return false;
        }

        /** 命中格的盒子名,给拒绝话术用;没命中返回 null。 */
        public Box hitBox(int x, int y, int z) {
            return firstHit(x, y, z);
        }
    }

    /**
     * "这是人造的"判定 —— 保护区的默认口径。
     *
     * <p>两类:结构件(木料/石砖/玻璃/羊毛这些玩家砌出来的东西),
     * 和一切带方块实体的功能方块(箱子/熔炉/漏斗/潜影盒/告示牌……)。
     * 后者用 {@link BlockState#hasBlockEntity()} 一次问清,比分标签可靠:
     * mod 加的功能方块天然跟上。
     *
     * <p>这是建材识别,不是“由谁放置”的证明。标签、方块类及标准注册名都要覆盖;
     * 原石/泥土等天然方块造的房子,或无法识别的模组建材,应使用 strict 保护区。
     */
    public static boolean isPlayerBuilt(BlockState state) {
        if (state == null || state.isAir()) {
            return false;
        }
        // 功能方块:一切有方块实体的东西。箱子/熔炉/漏斗/潜影盒/告示牌/刷怪笼……
        if (state.hasBlockEntity()) {
            return true;
        }
        // 结构件:玩家砌出来的建材。引用原版标签而不逐个列成员 —— 新版本加新木头
        // 自动跟上(与 ModBlockTagData 的同一条理由)。
        if (state.is(BlockTags.PLANKS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_FENCES)
                || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.WOODEN_BUTTONS)
                || state.is(BlockTags.WOODEN_PRESSURE_PLATES)
                || state.is(BlockTags.STONE_BRICKS)
                || state.is(BlockTags.STONE_BUTTONS)
                || state.is(BlockTags.STONE_PRESSURE_PLATES)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.ALL_SIGNS)
                || state.is(BlockTags.BANNERS)
                || state.is(BlockTags.IMPERMEABLE)      // 玻璃与染色玻璃
                || state.is(BlockTags.TERRACOTTA)
                || state.is(BlockTags.LOGS)
                || state.is(BlockTags.STAIRS)
                || state.is(BlockTags.SLABS)
                || state.is(BlockTags.WALLS)
                || state.is(BlockTags.FENCES)) {
            return true;
        }
        var block = state.getBlock();
        // 类判定覆盖模组楼梯/台阶/栏杆;注册名兜底覆盖未加载标签的建材与实心石材。
        if (block instanceof net.minecraft.world.level.block.StairBlock
                || block instanceof net.minecraft.world.level.block.SlabBlock
                || block instanceof net.minecraft.world.level.block.WallBlock
                || block instanceof net.minecraft.world.level.block.FenceBlock
                || block instanceof net.minecraft.world.level.block.DoorBlock
                || block instanceof net.minecraft.world.level.block.TrapDoorBlock
                || block instanceof net.minecraft.world.level.block.FenceGateBlock
                || block instanceof net.minecraft.world.level.block.IronBarsBlock
                || block instanceof net.minecraft.world.level.block.AbstractGlassBlock
                || block instanceof net.minecraft.world.level.block.CarpetBlock) {
            return true;
        }
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return BUILDING_MATERIALS.contains(path)
                || path.endsWith("_planks") || path.endsWith("_log") || path.endsWith("_wood")
                || path.endsWith("_stem") || path.endsWith("_hyphae") || path.startsWith("stripped_")
                || path.endsWith("_bricks") || path.endsWith("_tiles")
                || path.startsWith("polished_") || path.startsWith("chiseled_")
                || path.equals("glass") || path.endsWith("_glass") || path.endsWith("_glass_pane")
                || path.endsWith("_concrete") || path.endsWith("_concrete_powder")
                || path.endsWith("_wool") || path.endsWith("_carpet")
                || path.equals("terracotta") || path.endsWith("_terracotta");
    }

    /** 把 {@code boxes} 里属于 {@code dimension} 的那些挑出来做快照。 */
    public static Snapshot snapshotFor(List<Box> boxes, ResourceKey<Level> dimension) {
        List<Box> mine = new ArrayList<>(Math.min(4, boxes.size()));
        for (int i = 0; i < boxes.size(); i++) {
            Box b = boxes.get(i);
            if (b.dimension().equals(dimension)) {
                mine.add(b);
            }
        }
        return mine.isEmpty() ? Snapshot.EMPTY : new Snapshot(List.copyOf(mine));
    }
}
