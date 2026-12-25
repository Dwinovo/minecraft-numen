package com.dwinovo.numen.plugins.minecraft.task;

import com.dwinovo.numen.api.entity.Reach;
import com.dwinovo.numen.plugins.minecraft.task.base.Precondition;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** 够不着时叫她走到几格以内({@link Precondition#CLOSE}):照着走到了,就一定够得着。 */
class PreconditionTest {

    /** 生存模式点得到方块的最远距离:方块交互距离 4.5 加原版服务端的一格宽限。 */
    private static final double CLICK = 5.5;

    @Test
    void everyCellWithinTheSuggestedWalkIsInReach() {
        Vec3 eye = new Vec3(0.5, 1.62, 0.5);
        int far = Precondition.CLOSE;
        for (BlockPos cell : BlockPos.betweenClosed(-far, -far, -far, far, far, far)) {
            if (cell.distSqr(BlockPos.ZERO) <= far * far) {
                assertTrue(Reach.reaches(eye, cell, CLICK), "out of reach after the walk: " + cell);
            }
        }
    }
}
