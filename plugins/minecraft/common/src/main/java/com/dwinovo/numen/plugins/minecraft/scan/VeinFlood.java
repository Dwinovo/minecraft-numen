package com.dwinovo.numen.plugins.minecraft.scan;

import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * 一条脉:从起点那一格起,同一种方块、彼此相邻(26 个邻格,对角也算)连成的那些格,先按离起点几步的先后收,至多 {@code count} 格,
 * 离起点不超过 {@code radius} 格(欧氏距离)。只是几何:每一格是什么由调用方的 {@code look} 说,所以读不读世界、加不加载区块不归它管。
 */
public final class VeinFlood {

    private VeinFlood() {}

    /** 一格相对这条脉是什么。 */
    public enum Cell {
        /** 同一种方块。 */
        SAME,
        /** 别的(空气也算)。 */
        OTHER,
        /** 它所在的区块没加载:不知道。 */
        UNLOADED
    }

    /**
     * 一次跟的结果。
     *
     * @param cells        收到的格,起点在最前
     * @param moreByCount  收满 {@code count} 时队里还有没收的
     * @param moreByRadius 有同类的邻格落在半径之外
     * @param moreUnloaded 有邻格在没加载的区块里
     */
    public record Flood(List<BlockPos> cells, boolean moreByCount, boolean moreByRadius, boolean moreUnloaded) {}

    /** 从 {@code start} 起跟,起点本身算一格(调用方先确认过它是这一种)。 */
    public static Flood run(BlockPos start, int radius, int count, Function<BlockPos, Cell> look) {
        long radiusSq = (long) radius * radius;
        List<BlockPos> found = new ArrayList<>();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        BlockPos origin = start.immutable();
        queue.add(origin);
        seen.add(origin);
        boolean moreByCount = false, moreByRadius = false, moreUnloaded = false;
        while (!queue.isEmpty()) {
            if (found.size() >= count) {
                moreByCount = true;
                break;
            }
            BlockPos at = queue.poll();
            found.add(at);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos next = at.offset(dx, dy, dz);
                        if ((dx | dy | dz) == 0 || !seen.add(next)) {
                            continue;
                        }
                        switch (look.apply(next)) {
                            case UNLOADED -> moreUnloaded = true;
                            case SAME -> {
                                if (next.distSqr(origin) > radiusSq) {
                                    moreByRadius = true;
                                } else {
                                    queue.add(next.immutable());
                                }
                            }
                            case OTHER -> { }
                        }
                    }
                }
            }
        }
        return new Flood(List.copyOf(found), moreByCount, moreByRadius, moreUnloaded);
    }
}
