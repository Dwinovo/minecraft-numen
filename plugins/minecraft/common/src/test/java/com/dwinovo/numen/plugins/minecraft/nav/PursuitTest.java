package com.dwinovo.numen.plugins.minecraft.nav;

import com.dwinovo.numen.plugins.minecraft.pathing.plan.Stance;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goal;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goals;

import net.minecraft.core.BlockPos;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PursuitTest {

    private static final BlockPos HERE = new BlockPos(0, 64, 0);
    private static final Goal AT_HERE = Goals.at(HERE);
    private static final Goal ELSEWHERE = Goals.at(new BlockPos(10, 64, 0));

    /** 记下被调用的情况、按设定回答的一条路。 */
    private static final class FakeLane implements Pursuit.Lane {
        boolean walking;
        Trip.Status next = Trip.Status.RUNNING;
        Goal headed;
        int heads;
        int stops;

        @Override
        public boolean walking() {
            return walking;
        }

        @Override
        public void head(Goal goal, BlockPos toward) {
            walking = true;
            headed = goal;
            heads++;
        }

        @Override
        public Trip.Status tick() {
            return next;
        }

        @Override
        public void stop() {
            walking = false;
            stops++;
        }
    }

    private static Pursuit pursuit(FakeLane lane, Feet feet) {
        return new Pursuit(() -> feet, lane);
    }

    private static Feet feetAt(BlockPos node) {
        return new Feet(node, new Stance(Stance.Kind.GROUND, node.getY(), node.getY() - 1));
    }

    @Test
    void inBandAndNotWalkingIsInPlaceWithoutTouchingTheLane() {
        FakeLane lane = new FakeLane();
        assertEquals(Pursuit.Status.IN_PLACE, pursuit(lane, feetAt(HERE)).tick(ELSEWHERE, AT_HERE, HERE));
        assertEquals(0, lane.heads);
        assertNull(lane.headed);
    }

    @Test
    void outOfBandHeadsForTheArriveGoal() {
        FakeLane lane = new FakeLane();
        assertEquals(Pursuit.Status.MOVING, pursuit(lane, feetAt(HERE)).tick(ELSEWHERE, ELSEWHERE, HERE));
        assertEquals(ELSEWHERE, lane.headed);
    }

    @Test
    void whileWalkingTheGoalKeepsBeingHandedOverEvenInsideTheBand() {
        FakeLane lane = new FakeLane();
        lane.walking = true;
        Pursuit p = pursuit(lane, feetAt(HERE));
        assertEquals(Pursuit.Status.MOVING, p.tick(ELSEWHERE, AT_HERE, HERE));
        assertEquals(1, lane.heads);
        assertFalse(p.inPlace(AT_HERE));
    }

    @Test
    void arrivalStopsTheTripAndIsInPlace() {
        FakeLane lane = new FakeLane();
        lane.next = Trip.Status.ARRIVED;
        Pursuit p = pursuit(lane, feetAt(HERE));
        assertEquals(Pursuit.Status.IN_PLACE, p.tick(ELSEWHERE, ELSEWHERE, HERE));
        assertEquals(1, lane.stops);
        assertFalse(lane.walking);
    }

    @Test
    void failureIsReportedAndTheTripStaysForTheTaskToRead() {
        FakeLane lane = new FakeLane();
        lane.next = Trip.Status.FAILED;
        assertEquals(Pursuit.Status.FAILED, pursuit(lane, feetAt(HERE)).tick(ELSEWHERE, ELSEWHERE, HERE));
        assertEquals(0, lane.stops);
        assertTrue(lane.walking);
    }

    @Test
    void feetInTheAirDrawsNoInPlaceConclusion() {
        FakeLane lane = new FakeLane();
        Pursuit p = pursuit(lane, null);
        assertFalse(p.inPlace(AT_HERE));
        assertEquals(Pursuit.Status.MOVING, p.tick(AT_HERE, AT_HERE, HERE));
        assertEquals(1, lane.heads);
    }
}
