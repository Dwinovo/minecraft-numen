package com.dwinovo.numen.plugins.minecraft.scan;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 清点一圈里有哪些方块:球内每一种非空气的方块各有几格、离中心最近的是哪一格。走法与找目标方块是同一个
 * ({@link SectionWalk},入口 {@link BlockSearch#census}):只读已加载的列、按每刻的预算跨 tick、一次最多看
 * {@link SectionWalk#MAX_SECTIONS} 节;这里只是那一遍走法里"一节读成逐格计数"的读法,不经 {@link TargetIndex}
 * (没有目标可登记)。
 */
public final class BlockCensus {

    private BlockCensus() {}

    /**
     * 一种方块。
     *
     * @param block    哪种方块
     * @param count    球内有几格
     * @param nearest  离中心最近的那一格
     * @param state    那一格看到时的状态
     * @param distance 那一格离中心的距离
     */
    public record Kind(Block block, int count, BlockPos nearest, BlockState state, double distance) {}

    /** 一次清点的结果:各种方块由近及远(按各自最近的一格),和覆盖账。 */
    public record Result(List<Kind> kinds, Coverage coverage) {}

    /** 一种方块的累计。 */
    private static final class Acc {
        int count;
        long nearestSq = Long.MAX_VALUE;
        BlockPos nearest;
        BlockState state;
    }

    /** 每一节逐格计数这一种读法。 */
    static final class Tally implements SectionWalk.Reader {
        private final BlockPos center;
        private final int radius;
        private final long radiusSq;
        private final Map<Block, Acc> byBlock = new HashMap<>();

        Tally(BlockPos center, int radius) {
            this.center = center;
            this.radius = radius;
            this.radiusSq = (long) radius * radius;
        }

        @Override
        public boolean read(LevelChunkSection section, int chunkX, int sectionY, int chunkZ, SectionWalk.Permit permit) {
            if (section == null || section.hasOnlyAir()) {
                return true;
            }
            if (!permit.take()) {
                return false;
            }
            int baseX = SectionPos.sectionToBlockCoord(chunkX);
            int baseY = SectionPos.sectionToBlockCoord(sectionY);
            int baseZ = SectionPos.sectionToBlockCoord(chunkZ);
            var states = section.getStates();
            for (int y = 0; y < 16; y++) {
                long dy = baseY + y - center.getY();
                if (dy < -radius || dy > radius) {
                    continue;
                }
                for (int z = 0; z < 16; z++) {
                    long dz = baseZ + z - center.getZ();
                    for (int x = 0; x < 16; x++) {
                        BlockState state = states.get(x, y, z);
                        if (state.isAir()) {
                            continue;
                        }
                        long dx = baseX + x - center.getX();
                        long distSq = dx * dx + dy * dy + dz * dz;
                        if (distSq > radiusSq) {
                            continue;
                        }
                        Acc acc = byBlock.computeIfAbsent(state.getBlock(), b -> new Acc());
                        acc.count++;
                        if (distSq < acc.nearestSq) {
                            acc.nearestSq = distSq;
                            acc.nearest = new BlockPos(baseX + x, baseY + y, baseZ + z);
                            acc.state = state;
                        }
                    }
                }
            }
            return true;
        }

        @Override
        public void finish() {
            // 结果在 result 里按各自最近的一格排好;走完这一步没有别的要做
        }

        @Override
        public String outcome() {
            return byBlock.size() + " block type(s)";
        }

        Result result(Coverage coverage) {
            List<Kind> kinds = new ArrayList<>(byBlock.size());
            byBlock.forEach((block, acc) -> kinds.add(new Kind(block, acc.count, acc.nearest, acc.state,
                    Math.sqrt(acc.nearestSq))));
            kinds.sort(Comparator.comparingDouble(Kind::distance)
                    .thenComparing(k -> BuiltInRegistries.BLOCK.getKey(k.block()).toString()));
            return new Result(List.copyOf(kinds), coverage);
        }
    }
}
