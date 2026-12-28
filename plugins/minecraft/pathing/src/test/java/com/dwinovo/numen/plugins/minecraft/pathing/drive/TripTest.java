package com.dwinovo.numen.plugins.minecraft.pathing.drive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dwinovo.numen.plugins.minecraft.pathing.Fixtures;
import com.dwinovo.numen.plugins.minecraft.pathing.TestWorld;
import com.dwinovo.numen.plugins.minecraft.pathing.Vanilla;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.CostModel;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Stance;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goal;
import com.dwinovo.numen.plugins.minecraft.pathing.search.Goals;
import com.dwinovo.numen.plugins.minecraft.pathing.search.SearchClock;
import com.dwinovo.numen.plugins.minecraft.pathing.search.SearchView;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.WorldView;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Kinematics;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** 一趟的规划那一半({@link Trip}):不带身体,身体与世界由测试经 {@link Trip.Ground} 给。 */
class TripTest {

    private static final int Y = 64;

    @BeforeAll
    static void boot() {
        Vanilla.boot();
    }

    /** 身体站在可变的一格上的地面:测试在搜索飞着的时候挪它。 */
    private static final class Standing implements Trip.Ground {

        private final TestWorld world;
        private final CostModel model;
        BlockPos at;
        /** {@link #snapshot} 被调用了几次。 */
        int snapshots;

        Standing(TestWorld world, RouteSpec spec, BlockPos at) {
            this.world = world;
            this.model = Fixtures.model(spec);
            this.at = at;
        }

        @Override
        public SearchView snapshot(BlockPos from) {
            snapshots++;
            return world;
        }

        @Override
        public CostModel model() {
            return model;
        }

        @Override
        public Trip.Standing standing() {
            Stance stance = Stance.at(world, model.body().stats(), at);
            return stance == null ? null : new Trip.Standing(at, stance);
        }

        @Override
        public String body() {
            return at.toShortString();
        }
    }

    private static Trip trip(Standing ground, Goal goal) {
        return new Trip(ground, "test", new Journal(), goal, RouteSpec.defaults(), 0, SearchClock.STEADY);
    }

    private static Trip.Event arrive(Trip trip) throws InterruptedException {
        while (!trip.ready()) {
            Thread.sleep(0, 100_000);
        }
        return trip.poll();
    }

    /**
     * 去处是一片火(出厂规格排除危险格,搜索永远走不进去),身体在搜索飞着的时候被推进了那一片:这次搜索回来说没路,可她已经站在
     * 去处里了——收下的是一条"已经到了"的空路线,不收场。同样的搜索回来时她不在去处里,就照实收场。
     */
    @Test
    void aFailingSearchThatReturnsAfterTheBodySlidInIsArrival() throws InterruptedException {
        TestWorld world = new TestWorld().floor(0, 0, 20, 10, Y - 1);
        world.fill(10, Y, 3, 14, Y, 7, Blocks.FIRE.defaultBlockState());
        Goal goal = Goals.within(Goals.at(new BlockPos(12, Y, 5)), 0, 2);
        BlockPos start = new BlockPos(8, Y, 5);

        Standing slid = new Standing(world, RouteSpec.defaults(), start);
        Trip arrives = trip(slid, goal);
        arrives.fromBody(start, world);
        while (!arrives.ready()) {
            Thread.sleep(0, 100_000);
        }
        slid.at = new BlockPos(12, Y, 5);
        assertEquals(Trip.Event.EXTENDED, arrives.poll());
        assertNull(arrives.halt());
        assertTrue(arrives.course().complete() && arrives.course().finished(), "该是一条到了的空路线");

        Standing stayed = new Standing(world, RouteSpec.defaults(), start);
        Trip gives = trip(stayed, goal);
        gives.fromBody(start, world);
        assertEquals(Trip.Event.HALTED, arrive(gives));
        assertNotNull(gives.halt());
    }

    /** 成员停在那儿要付 {@code price} 刻的目标,其余照 {@code base}。 */
    private record Priced(Goal base, double price) implements Goal {

        @Override
        public boolean contains(int x, int y, int z, Stance stance) {
            return base.contains(x, y, z, stance);
        }

        @Override
        public double estimate(int x, int y, int z, Kinematics.Pace pace) {
            return base.estimate(x, y, z, pace);
        }

        @Override
        public double arrival(WorldView level, int x, int y, int z, Stance stance) {
            return price;
        }

        @Override
        public LongSet endCells() {
            return base.endCells();
        }

        @Override
        public Heights heights() {
            return base.heights();
        }

        @Override
        public Anchor anchor(Vec3 from) {
            return base.anchor(from);
        }
    }

    /** 她已经站在目标里、停在那儿不用再付价:不拷快照、不派搜索,装上的是一条到了的空路线。 */
    @Test
    void standingInsideTheGoalInstallsAnArrivedRouteWithoutSearching() {
        TestWorld world = new TestWorld().floor(0, 0, 20, 10, Y - 1);
        BlockPos start = new BlockPos(8, Y, 5);
        Standing ground = new Standing(world, RouteSpec.defaults(), start);
        Trip trip = trip(ground, Goals.at(start));
        trip.fromBody(start, world);
        assertFalse(trip.searching());
        assertEquals(0, ground.snapshots);
        assertTrue(trip.course().complete() && trip.course().finished(), "该是一条到了的空路线");
    }

    /** 她站在目标里,但这个成员停在那儿还要付价:搜索要往外找便宜的,照常派。 */
    @Test
    void standingInsideTheGoalAtAPriceStillSearches() {
        TestWorld world = new TestWorld().floor(0, 0, 20, 10, Y - 1);
        BlockPos start = new BlockPos(8, Y, 5);
        Standing ground = new Standing(world, RouteSpec.defaults(), start);
        Trip trip = trip(ground, new Priced(Goals.at(start), 5));
        trip.fromBody(start, world);
        assertTrue(trip.searching());
        assertEquals(1, ground.snapshots);
    }

    /** 身体没站稳(没有站着的节点):照常派搜索。 */
    @Test
    void notStandingStillSearches() {
        TestWorld world = new TestWorld().floor(0, 0, 20, 10, Y - 1);
        BlockPos start = new BlockPos(8, Y, 5);
        Standing ground = new Standing(world, RouteSpec.defaults(), start.above(5));
        Trip trip = trip(ground, Goals.at(start));
        trip.fromBody(start, world);
        assertTrue(trip.searching());
        assertEquals(1, ground.snapshots);
    }

    // ==================== 目标在动 ====================

    /** 一次搜索最多展开十来个节点就到点的表:近处的路也要分几截才搜得完。 */
    private static final SearchClock HASTY = SearchClock.counting(Allowance.FIRST_NANOS / 12, 0);

    /** 封在石头里的一头牲口,在 {@code x} 这一列:看得见方向,没有路。 */
    private static Goal sealed(int x) {
        return Goals.at(new BlockPos(x, Y - 8, 5));
    }

    /**
     * 目标挪了,手上是没到目标的半程路线:路线留着走,在飞的接续照样收,接在后面。不留的话,一次搜不完的远路遇上每刻都在动的目标,
     * 永远在从脚下重搜,一步也走不出去。
     */
    @Test
    void aPartialRouteIsKeptWhenTheGoalMoves() throws InterruptedException {
        TestWorld world = new TestWorld().floor(0, 0, 60, 10, Y - 1);
        BlockPos start = new BlockPos(3, Y, 5);
        Trip trip = new Trip(new Standing(world, RouteSpec.defaults(), start), "test", new Journal(), Goals.at(new BlockPos(50, Y, 5)),
                RouteSpec.defaults(), 0, HASTY);
        trip.fromBody(start, world);
        assertEquals(Trip.Event.FRESH, arrive(trip));
        assertFalse(trip.course().complete(), "场景要的是一条半程路线");
        int steps = trip.course().size();

        assertTrue(trip.retarget(Goals.at(new BlockPos(51, Y, 5)), world), "半程路线照走");
        trip.continueAhead();
        assertTrue(trip.searching());
        assertTrue(trip.retarget(Goals.at(new BlockPos(52, Y, 5)), world), "在飞的接续照搜");
        assertTrue(trip.searching());
        assertEquals(Trip.Event.EXTENDED, arrive(trip));
        assertTrue(trip.course().size() > steps, "接续接在后面");
    }

    /** 目标挪了,手上是一条到得了旧目标的路:终点在新目标里就照走,不在就不作数。 */
    @Test
    void aCompleteRouteIsKeptOnlyWhileItsEndStillCounts() throws InterruptedException {
        TestWorld world = new TestWorld().floor(0, 0, 60, 10, Y - 1);
        BlockPos start = new BlockPos(3, Y, 5);
        Trip trip = trip(new Standing(world, RouteSpec.defaults(), start), Goals.within(Goals.at(new BlockPos(20, Y, 5)), 0, 3));
        trip.fromBody(start, world);
        assertEquals(Trip.Event.FRESH, arrive(trip));
        assertTrue(trip.course().complete());
        assertTrue(trip.retarget(Goals.within(Goals.at(new BlockPos(19, Y, 5)), 0, 3), world));
        assertFalse(trip.retarget(Goals.within(Goals.at(new BlockPos(30, Y, 5)), 0, 3), world));
    }

    /** 到不了的目标一直在动:花掉的预算算在一趟里,有用完的时候。每动一次就从头算的话,这一趟永远收不了场。 */
    @Test
    void chasingWhatCannotBeReachedRunsOutOfBudget() throws InterruptedException {
        TestWorld world = new TestWorld().floor(0, 0, 200, 200, Y - 1);
        BlockPos start = new BlockPos(100, Y, 100);
        Standing ground = new Standing(world, RouteSpec.defaults(), start);
        Trip trip = new Trip(ground, "test", new Journal(), sealed(100), RouteSpec.defaults(), 300, HASTY);
        int searches = 0;
        while (!trip.spent() && searches < 300) {
            trip.discard();
            trip.fromBody(start, world);
            arrive(trip);
            assertNull(trip.halt());
            trip.retarget(sealed(100 + ++searches % 5), world);
        }
        assertTrue(trip.spent(), searches + " 次搜索之后预算还没用完");
    }

    /**
     * 接续飞着的时候目标换了,它回来说从路线终点出去到不了旧目标:那是旧目标的死路,不记到新目标头上。新目标就在那一片里,从脚下重搜
     * 走得到。
     */
    @Test
    void aDeadEndForTheOldGoalIsNotOneForTheNewGoal() throws InterruptedException {
        TestWorld world = new TestWorld().floor(0, 0, 60, 10, Y - 1);
        BlockPos start = new BlockPos(3, Y, 5);
        int[] nodes = {12};
        SearchClock clock = nanos -> (expanded, checked) -> expanded >= nodes[0];
        Trip trip = new Trip(new Standing(world, RouteSpec.defaults(), start), "test", new Journal(), sealed(50), RouteSpec.defaults(), 0, clock);
        trip.fromBody(start, world);
        assertEquals(Trip.Event.FRESH, arrive(trip));
        nodes[0] = Integer.MAX_VALUE;
        trip.continueAhead();
        assertTrue(trip.retarget(Goals.at(new BlockPos(50, Y, 5)), world));
        assertEquals(Trip.Event.DISCARDED, arrive(trip), "场景要的是接续证出死路");
        trip.fromBody(start, world);
        assertEquals(Trip.Event.FRESH, arrive(trip));
        assertTrue(trip.course().complete());
    }
}
