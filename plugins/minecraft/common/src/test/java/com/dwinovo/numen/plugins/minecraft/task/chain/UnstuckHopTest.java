package com.dwinovo.numen.plugins.minecraft.task.chain;

import org.junit.jupiter.api.Test;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * 脱困的挣脱不把飞着的身体从飞行里跳下来:创造飞行里跳键是升,七刻内连按两下会把飞行关掉;挣脱走着时每五刻跳一下,飞着时一下都
 * 不跳,只转向、往前。
 */
class UnstuckHopTest {

    @Test
    void avoidsUnsafeExitsAndStaysWhenSurrounded() {
        BlockPos here = new BlockPos(-3, 50, -4);
        assertEquals(here.south(), UnstuckChain.exit(here, Direction.NORTH, p -> true));
        assertEquals(here.west(), UnstuckChain.exit(here, Direction.NORTH, p -> p.equals(here.west())));
        assertNull(UnstuckChain.exit(here, Direction.EAST, p -> false));
    }

    @Test
    void aFlyingBodyNeverPressesJumpDuringAWholeBurst() {
        for (int left = 30; left >= 1; left--) {
            assertFalse(UnstuckChain.hops(true, left), "a flying body pressed jump with " + left + " ticks left");
        }
    }

    @Test
    void aWalkingBodyHopsEveryFifthTick() {
        int hops = 0;
        for (int left = 30; left >= 1; left--) {
            hops += UnstuckChain.hops(false, left) ? 1 : 0;
        }
        assertEquals(6, hops);
    }

    @Test void escapeAvoidsAnUnknownEdgeHeatAndExposedDrops() {
        var p = new BlockPos(1, 30, 2);
        assertTrue(UnstuckChain.openExit(p, x -> true, x -> true));
        assertFalse(UnstuckChain.openExit(p, x -> !x.equals(p.east().below()), x -> true));
        assertFalse(UnstuckChain.openExit(p, x -> !x.equals(p.north().above()), x -> true));
        assertFalse(UnstuckChain.openExit(p, x -> true, x -> x.getX() != 0));
    }

}
