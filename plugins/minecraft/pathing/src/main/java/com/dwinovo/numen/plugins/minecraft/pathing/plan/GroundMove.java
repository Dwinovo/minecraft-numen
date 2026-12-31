package com.dwinovo.numen.plugins.minecraft.pathing.plan;

import com.dwinovo.numen.plugins.minecraft.pathing.world.Kinematics;
import net.minecraft.core.BlockPos;

/**
 * 需要地面推进的走法。向下挖和垫柱也要先走到这一列正中停稳。快判断与活世界复核都在问地形之前判身体能力。
 */
abstract class GroundMove implements Move {
    @Override
    public final boolean propelled(BodySnapshot body) {
        return Kinematics.canWalk(body.stats());
    }

    @Override
    public final Premise premise(CostModel model, WorldView view, BlockPos from, Stance stance, Heading heading) {
        return propelled(model.body()) ? onFoot(model, view, from, stance, heading) : Premise.fail(from, Reason.NO_WALK);
    }

    @Override
    public final int quick(Quick q, Heading heading) {
        return propelled(q.model().body()) ? onFoot(q, heading) : Quick.REJECT;
    }

    abstract Premise onFoot(CostModel model, WorldView view, BlockPos from, Stance stance, Heading heading);

    abstract int onFoot(Quick q, Heading heading);
}
