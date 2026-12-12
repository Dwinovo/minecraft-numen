package com.dwinovo.numen.plugins.minecraft.pathing.search;

import com.dwinovo.numen.plugins.minecraft.pathing.Fixtures;
import com.dwinovo.numen.plugins.minecraft.pathing.TestWorld;
import com.dwinovo.numen.plugins.minecraft.pathing.Vanilla;
import com.dwinovo.numen.plugins.minecraft.pathing.plan.Edit;
import com.dwinovo.numen.plugins.minecraft.pathing.spec.RouteSpec;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static com.dwinovo.numen.plugins.minecraft.pathing.Fixtures.natural;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 改地形排在后面:一座四格高的台子,她站在西边的地上、身上带着圆石,要上台顶。台子东边有楼梯时她绕过去走楼梯,一格不动;
 * 没有楼梯时才垫上去。地板在 {@code Y - 1}。
 */
class ChangesLastTest {

    private static final int Y = 64;
    /** 台顶站的那一层。 */
    private static final int TOP = Y + 4;
    private static final BlockPos WEST = new BlockPos(-3, Y, 3);
    private static final Goal ON_TOP = Goals.at(new BlockPos(1, TOP, 3));
    private static BlockState BRICKS;

    @BeforeAll
    static void boot() {
        Vanilla.boot();
        BRICKS = Blocks.STONE_BRICKS.defaultBlockState();
    }

    /** 平地上一座实心的台子(x 0..8、z 0..6,四格高)。 */
    private static TestWorld platform() {
        return new TestWorld().floor(-6, -6, 16, 12, Y - 1).fill(0, Y, 0, 8, TOP - 1, 6, BRICKS);
    }

    /** 台子东边一级一级的台阶(z=3):从 x=12 的地面走上台顶。 */
    private static TestWorld withStairs(TestWorld world) {
        return world.fill(9, Y, 3, 9, Y + 2, 3, BRICKS).fill(10, Y, 3, 10, Y + 1, 3, BRICKS).set(11, Y, 3, BRICKS);
    }

    private static Search search(TestWorld world, RouteSpec spec) {
        return new Search(world, Fixtures.withCobble(spec), WEST, ON_TOP, Fixtures.BUDGET, Favoring.NONE);
    }

    private static boolean alters(SearchResult result) {
        return result.route().edits().stream().anyMatch(Edit::alters);
    }

    @Test
    void 有楼梯就绕过去走楼梯_一格不动() {
        Search search = search(withStairs(platform()), natural());

        // 前提:只比价钱的一次搜索在这里选了垫上去(绕到东边的楼梯比垫几格贵)
        SearchResult priced = AStar.run(search, () -> false);
        assertTrue(priced.arrived());
        assertTrue(alters(priced), "这座台子上垫上去比绕楼梯便宜:" + priced.route().edits());

        SearchResult result = Fixtures.await(Searches.submit(search, Searches.Urgency.NOW));
        assertTrue(result.arrived(), result.stop().toString());
        assertFalse(alters(result), "走得到的地方她改了地形:" + result.route().edits());
        assertTrue(result.unchanged().answered());
        assertEquals(result.expanded(), result.unchanged().expanded(), "只搜了不改地形的那一遍");
    }

    @Test
    void 没有楼梯才垫上去_两遍都算进展开数() {
        Search search = search(platform(), natural());
        SearchResult priced = AStar.run(search, () -> false);

        SearchResult result = ChangesLast.run(search, () -> false);
        assertTrue(result.arrived(), result.stop().toString());
        assertTrue(result.route().edits().stream().anyMatch(e -> e instanceof Edit.Place), result.route().edits().toString());
        assertEquals(priced.route().edits(), result.route().edits(), "第二遍就是原规格的那一次搜索");
        // 平地有边、台子上不去:不改地形的那一遍把走得到的地方搜空了
        assertEquals(SearchResult.Stop.EXHAUSTED, result.unchanged().stop());
        assertFalse(result.unchanged().answered());
        assertEquals(priced.expanded() + result.unchanged().expanded(), result.expanded());
    }

    @Test
    void 不改地形的那一遍只看规定的节点数() {
        Search search = search(withStairs(platform()), natural());
        SearchResult result = AStar.run(search.withoutChanges(8), () -> false);
        assertEquals(SearchResult.Stop.BUDGET, result.stop());
        assertEquals(8, result.expanded());
    }

    @Test
    void 规格本来就不改地形_只有一遍() {
        SearchResult result = ChangesLast.run(search(withStairs(platform()), RouteSpec.defaults()), () -> false);
        assertTrue(result.arrived(), result.stop().toString());
        assertNull(result.unchanged());
    }
}
