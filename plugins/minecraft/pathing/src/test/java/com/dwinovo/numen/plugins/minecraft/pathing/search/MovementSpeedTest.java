package com.dwinovo.numen.plugins.minecraft.pathing.search;

import java.util.List;

import com.dwinovo.numen.plugins.minecraft.pathing.Fixtures;
import com.dwinovo.numen.plugins.minecraft.pathing.TestWorld;
import com.dwinovo.numen.plugins.minecraft.pathing.Vanilla;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.BodySnapshot;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.CostModel;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Edit;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Mobility;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Permit;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Reason;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Stance;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Threat;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.PositionCosts.Use;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec;
import com.dwinovo.numen.plugins.minecraft.pathing.world.BodyStats;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Kinematics;

import net.minecraft.core.BlockPos;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeMap;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementSpeedTest {
    private static final BlockPos START = new BlockPos(0, 64, 0);
    private static final BlockPos NEAR = START.east(3);

    @BeforeAll
    static void boot() {
        Vanilla.boot();
    }

    private static BodyStats stats(double speed) {
        BodyStats s = Vanilla.SURVIVAL;
        return new BodyStats(s.standing(), s.stepHeight(), s.jumpStrength(), s.gravity(), speed, s.blockReach(),
                s.walksOnPowderSnow(), s.frostWalker());
    }

    private static CostModel walker(double speed) {
        return Fixtures.model(RouteSpec.defaults(), Fixtures.body(stats(speed), GameType.SURVIVAL, 20, List.of()));
    }

    private static TestWorld field() {
        return new TestWorld().floor(-8, -8, 8, 8, 63);
    }

    @Test
    void slownessChangesTravelTimeButNotDangerOrThePriceOfDiggingInPlace() {
        var attributes = new AttributeMap(Player.createAttributes().build());
        var speed = attributes.getInstance(Attributes.MOVEMENT_SPEED);
        var slow = MobEffects.MOVEMENT_SLOWDOWN.value();
        var dirt = Blocks.DIRT.defaultBlockState();
        TestWorld world = field().set(NEAR, dirt);
        var threat = new Threat(0.5, 64, 0.5, 2);
        var dig = new Edit.Dig(NEAR, dirt, Permit.ALLOW, false, true);
        var normal = CostModel.of(Fixtures.natural(), Fixtures.body(), Fixtures.ALLOW_ALL, Fixtures.NO_MATERIALS,
                () -> List.of(threat, threat));
        double penalty = normal.extra(Use.PASS, START.asLong());
        assertTrue(penalty > 0 && Double.isFinite(penalty));
        for (int level : new int[]{0, 6, 7, 0}) {
            slow.removeAttributeModifiers(attributes);
            if (level != 0) slow.addAttributeModifiers(attributes, level - 1);
            BodyStats stats = stats(speed.getValue());
            assertEquals(level == 7, speed.getValue() == 0);
            CostModel model = CostModel.of(Fixtures.natural(), Fixtures.body(stats, GameType.SURVIVAL, 20, List.of()),
                    Fixtures.ALLOW_ALL, Fixtures.NO_MATERIALS, () -> List.of(threat, threat));
            assertEquals(penalty, model.extra(Use.PASS, START.asLong()), 1e-9);
            assertTrue(model.admitDig(world, NEAR, dirt).ok());
            assertEquals(normal.digCost(dig), model.digCost(dig));
        }
    }

    @Test
    void alreadyAtTheGoalAndInReachDoNotRequireAStep() {
        var model = walker(0);
        var stats = model.body().stats();
        var dig = Goals.dig(List.of(new Goals.DigTarget(NEAR, 25)), stats);
        var world = field();
        assertEquals(25, dig.arrival(world, 0, 64, 0, Stance.at(world, stats, START, false)));
        for (Goal goal : List.of(Goals.at(START), Goals.reach(NEAR, stats), dig)) {
            var result = Fixtures.search(world, model, START, goal);
            assertTrue(result.arrived(), goal.toString());
            assertEquals(0, result.startEstimate());
            assertTrue(result.route().legs().isEmpty());
        }
    }

    @Test
    void landRequiresPropulsionAndRecoversWithTheNextSnapshot() {
        var world = field();
        var target = Goals.at(NEAR);
        var blocked = Fixtures.search(world, walker(0), START, target);
        assertFalse(blocked.arrived());
        assertTrue(Double.isFinite(blocked.startEstimate()));
        assertNotNull(blocked.blocking());
        assertEquals(Reason.NO_WALK, blocked.blocking().fails().reason());
        for (double speed : new double[]{0.001, 0.05, 0.1}) {
            var result = Fixtures.search(world, walker(speed), START, target);
            assertTrue(result.arrived());
            assertEquals(3 * Kinematics.sprintTicksPerBlock(stats(speed)), result.route().cost(), 1e-6);
        }
    }

    @Test
    void fullWaterEfficiencyUsesLandSpeedEvenWhenItIsZero() {
        var pool = field().fill(-2, 64, -2, 5, 65, 2, Blocks.WATER.defaultBlockState());
        var body = new BodySnapshot(stats(0), GameType.SURVIVAL, 20, 3, 1, 20, 1, List.of(), Fixtures.MINING,
                Fixtures.BREATH, Mobility.WALKER);
        var result = Fixtures.search(pool, Fixtures.model(RouteSpec.defaults(), body), START, Goals.at(NEAR));
        assertFalse(result.arrived());
        assertTrue(Double.isFinite(result.startEstimate()));
        assertEquals(Reason.NO_WALK, result.blocking().fails().reason());
    }

    @Test
    void swimmingAndFlightKeepTheirOwnPropulsion() {
        var pool = field().fill(-2, 64, -2, 5, 65, 2, Blocks.WATER.defaultBlockState());
        var swim = Fixtures.search(pool, walker(0), START, Goals.at(NEAR));
        assertTrue(swim.arrived());
        assertTrue(Double.isFinite(swim.route().cost()));
        var flier = new BodySnapshot(stats(0), GameType.CREATIVE, 20, 3, 1, 20, 0, List.of(), Fixtures.MINING,
                Fixtures.BREATH, new Mobility(true, true, Mobility.VANILLA_FLYING_SPEED, 0, 0, 0));
        var fly = Fixtures.search(field(), Fixtures.model(RouteSpec.defaults(), flier), START.above(), Goals.at(NEAR.above()));
        assertTrue(fly.arrived());
        assertTrue(Double.isFinite(fly.route().cost()));
    }
}
