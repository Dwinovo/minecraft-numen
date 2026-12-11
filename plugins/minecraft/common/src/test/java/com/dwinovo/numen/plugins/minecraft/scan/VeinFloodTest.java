package com.dwinovo.numen.plugins.minecraft.scan;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 跟一条脉:相邻(对角也算)的同类格连成一条,只收到 count 与半径为止,没加载的邻格不说"没有"。 */
class VeinFloodTest {

    private static VeinFlood.Flood run(Set<BlockPos> ore, BlockPos start, int radius, int count) {
        return VeinFlood.run(start, radius, count, p -> ore.contains(p) ? VeinFlood.Cell.SAME : VeinFlood.Cell.OTHER);
    }

    private static Set<BlockPos> line(int from, int to) {
        Set<BlockPos> out = new HashSet<>();
        for (int x = from; x <= to; x++) {
            out.add(new BlockPos(x, 64, 0));
        }
        return out;
    }

    @Test
    void diagonalNeighboursTouchButAGapDoesNot() {
        Set<BlockPos> ore = new HashSet<>(Set.of(new BlockPos(0, 64, 0), new BlockPos(1, 65, 1), new BlockPos(2, 66, 2),
                new BlockPos(4, 66, 2)));
        VeinFlood.Flood flood = run(ore, new BlockPos(0, 64, 0), 16, 100);
        assertEquals(3, flood.cells().size(), "起点与两格对角相连的,隔了一格的不算");
        assertEquals(new BlockPos(0, 64, 0), flood.cells().get(0), "起点在最前");
        assertFalse(flood.moreByCount() || flood.moreByRadius() || flood.moreUnloaded());
    }

    @Test
    void stopsAtCountAndSaysThereWasMore() {
        VeinFlood.Flood flood = run(line(0, 9), new BlockPos(0, 64, 0), 16, 4);
        assertEquals(4, flood.cells().size());
        assertTrue(flood.moreByCount());
        assertFalse(run(line(0, 3), new BlockPos(0, 64, 0), 16, 4).moreByCount(), "刚好收完不算还有");
    }

    @Test
    void stopsAtTheRadiusMeasuredFromTheStartAndSaysThereWasMore() {
        VeinFlood.Flood flood = run(line(0, 20), new BlockPos(0, 64, 0), 5, 100);
        assertEquals(6, flood.cells().size(), "0 到 5 格");
        assertTrue(flood.moreByRadius());
        assertFalse(flood.moreByCount());
    }

    @Test
    void aNeighbourInAnUnloadedChunkIsUnknownNotAbsent() {
        VeinFlood.Flood flood = VeinFlood.run(new BlockPos(0, 64, 0), 16, 100,
                p -> p.getX() < 0 ? VeinFlood.Cell.UNLOADED : p.getX() <= 2 && p.getY() == 64 && p.getZ() == 0
                        ? VeinFlood.Cell.SAME : VeinFlood.Cell.OTHER);
        assertEquals(3, flood.cells().size());
        assertTrue(flood.moreUnloaded());
    }
}
