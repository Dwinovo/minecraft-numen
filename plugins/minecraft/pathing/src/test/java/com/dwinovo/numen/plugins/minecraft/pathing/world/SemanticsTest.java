package com.dwinovo.numen.plugins.minecraft.pathing.world;

import java.util.EnumSet;
import java.util.Set;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import com.dwinovo.numen.api.block.Touch;
import com.dwinovo.numen.plugins.minecraft.pathing.TestWorld;
import com.dwinovo.numen.plugins.minecraft.pathing.Vanilla;
import com.dwinovo.numen.plugins.minecraft.pathing.world.Semantics.Kind;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 语义:碰撞箱回答不了的那些事。 */
class SemanticsTest {

    private static final BlockPos AT = new BlockPos(0, 64, 0);

    @BeforeAll
    static void boot() {
        Vanilla.boot();
    }

    private static Set<Kind> kinds(BlockState state) {
        return kinds(new TestWorld().set(AT, state), AT);
    }

    /** 这一格的全部种类。 */
    private static Set<Kind> kinds(TestWorld world, BlockPos pos) {
        Set<Kind> out = EnumSet.noneOf(Kind.class);
        for (Kind kind : Kind.values()) {
            if (Semantics.is(world, pos, kind)) {
                out.add(kind);
            }
        }
        return out;
    }

    @Test
    void waterInTheMiddleOfAStillPoolIsStill() {
        TestWorld pool = new TestWorld();
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                pool.set(x, 64, z, Blocks.WATER.defaultBlockState()).set(x, 63, z, Blocks.STONE.defaultBlockState());
            }
        }
        assertEquals(Set.of(Kind.WATER), kinds(pool, AT));
    }

    @Test
    void waterThatPushesTheBodyIsFlowing() {
        BlockState lower = Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, 3);
        // 一格源头旁边是流淌的水:原版算出的水流不为零,池边的源头也在流
        TestWorld edge = new TestWorld().set(AT, Blocks.WATER.defaultBlockState()).set(AT.east(), lower)
                .set(AT.below(), Blocks.STONE.defaultBlockState()).set(AT.east().below(), Blocks.STONE.defaultBlockState());
        assertEquals(Set.of(Kind.FLOWING_WATER), kinds(edge, AT));
        assertTrue(Semantics.is(edge, AT.east(), Kind.FLOWING_WATER));
    }

    @Test
    void aBubbleColumnPushesTheBodySoItIsFlowingWater() {
        TestWorld column = new TestWorld().set(AT, Blocks.BUBBLE_COLUMN.defaultBlockState())
                .set(AT.below(), Blocks.MAGMA_BLOCK.defaultBlockState());
        assertTrue(Semantics.is(column, AT, Kind.FLOWING_WATER));
        assertFalse(Semantics.is(column, AT, Kind.WATER));
    }

    @Test
    void lavaIsLavaAndAHazard() {
        assertEquals(Set.of(Kind.LAVA, Kind.HAZARD), kinds(Blocks.LAVA.defaultBlockState()));
    }

    @Test
    void climbablesFollowTheVanillaTagAndTheLadderTrapdoor() {
        for (BlockState state : new BlockState[] {Blocks.LADDER.defaultBlockState(), Blocks.VINE.defaultBlockState(),
                Blocks.SCAFFOLDING.defaultBlockState(), Blocks.TWISTING_VINES.defaultBlockState(),
                Blocks.CAVE_VINES.defaultBlockState()}) {
            assertTrue(kinds(state).contains(Kind.CLIMBABLE), state + " 可攀爬");
        }
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH);
        BlockState trapdoor = Blocks.OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, Direction.NORTH);
        TestWorld open = new TestWorld().set(AT.below(), ladder).set(AT, trapdoor.setValue(TrapDoorBlock.OPEN, true));
        assertTrue(Semantics.is(open, AT, Kind.CLIMBABLE), "开着、接在同向梯子上的活板门当梯子");
        TestWorld closed = new TestWorld().set(AT.below(), ladder).set(AT, trapdoor);
        assertFalse(Semantics.is(closed, AT, Kind.CLIMBABLE));
        TestWorld turned = new TestWorld().set(AT.below(), ladder)
                .set(AT, trapdoor.setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING, Direction.EAST));
        assertFalse(Semantics.is(turned, AT, Kind.CLIMBABLE), "朝向不同的不算");
    }

    @Test
    void aWaterloggedLadderIsBothWaterAndClimbable() {
        TestWorld world = new TestWorld().set(AT, Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true))
                .set(AT.below(), Blocks.STONE.defaultBlockState());
        assertTrue(Semantics.is(world, AT, Kind.CLIMBABLE));
        assertTrue(Semantics.is(world, AT, Kind.WATER) || Semantics.is(world, AT, Kind.FLOWING_WATER));
    }

    @Test
    void woodenDoorsGatesAndTrapdoorsOpenByHandIronOnesDoNot() {
        for (BlockState state : new BlockState[] {Blocks.OAK_DOOR.defaultBlockState(), Blocks.OAK_FENCE_GATE.defaultBlockState(),
                Blocks.OAK_TRAPDOOR.defaultBlockState(), Blocks.CRIMSON_DOOR.defaultBlockState()}) {
            assertTrue(Semantics.openableByHand(state), state + " 能用手开");
            assertTrue(kinds(state).contains(Kind.DOOR));
            assertTrue(Semantics.toggled(state).getValue(BlockStateProperties.OPEN), "开关一下就开了");
        }
        for (BlockState state : new BlockState[] {Blocks.IRON_DOOR.defaultBlockState(), Blocks.IRON_TRAPDOOR.defaultBlockState()}) {
            assertFalse(Semantics.openableByHand(state), state + " 只能靠红石");
            assertFalse(kinds(state).contains(Kind.DOOR));
            assertThrows(IllegalArgumentException.class, () -> Semantics.toggled(state));
        }
    }

    @Test
    void hazards() {
        for (BlockState state : new BlockState[] {Blocks.FIRE.defaultBlockState(), Blocks.SOUL_FIRE.defaultBlockState(),
                Blocks.CACTUS.defaultBlockState(), Blocks.SWEET_BERRY_BUSH.defaultBlockState(),
                Blocks.MAGMA_BLOCK.defaultBlockState(), Blocks.POWDER_SNOW.defaultBlockState(),
                Blocks.COBWEB.defaultBlockState(), Blocks.WITHER_ROSE.defaultBlockState(),
                Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, true), Blocks.END_PORTAL.defaultBlockState(),
                Blocks.END_GATEWAY.defaultBlockState()}) {
            assertTrue(kinds(state).contains(Kind.HAZARD), state + " 危险");
        }
        assertFalse(kinds(Blocks.CAMPFIRE.defaultBlockState().setValue(CampfireBlock.LIT, false)).contains(Kind.HAZARD),
                "熄了的营火不烫");
        assertTrue(kinds(Blocks.STONE.defaultBlockState()).isEmpty());
    }

    @Test
    void fallingTriggersAndFragile() {
        assertTrue(kinds(Blocks.SAND.defaultBlockState()).contains(Kind.FALLING));
        assertTrue(kinds(Blocks.GRAVEL.defaultBlockState()).contains(Kind.FALLING));
        assertTrue(kinds(Blocks.STONE_PRESSURE_PLATE.defaultBlockState()).contains(Kind.TRIGGER));
        assertTrue(kinds(Blocks.OAK_PRESSURE_PLATE.defaultBlockState()).contains(Kind.TRIGGER));
        assertTrue(kinds(Blocks.HEAVY_WEIGHTED_PRESSURE_PLATE.defaultBlockState()).contains(Kind.TRIGGER));
        assertTrue(kinds(Blocks.TRIPWIRE.defaultBlockState()).contains(Kind.TRIGGER));
        assertTrue(kinds(Blocks.FARMLAND.defaultBlockState()).contains(Kind.TRAMPLED));
        assertFalse(kinds(Blocks.FARMLAND.defaultBlockState()).contains(Kind.FRAGILE), "耕地平着走不坏");
        assertTrue(kinds(Blocks.TURTLE_EGG.defaultBlockState()).contains(Kind.FRAGILE));
        assertTrue(kinds(Blocks.TURTLE_EGG.defaultBlockState()).contains(Kind.TRAMPLED));
    }

    /**
     * 碰了会怎样是问出来的:一个回答者说一块普通的羊毛伤身,语义里它就是危险、标志字里它就是有害的;撤回那个回答者,两处都回到普通方块。
     * 先问一次再登记、再撤回,证明按状态记着的答案(语义表与由它推出来的标志表)随登记表作废,不是停在第一次问到的样子。
     */
    @Test
    void anAnswererAddedOrWithdrawnChangesWhatABlockIsEverywhereItIsRemembered() {
        BlockState wool = Blocks.WOOL.magenta().defaultBlockState();
        assertTrue(kinds(wool).isEmpty());
        assertEquals(0, CellFlags.of(wool) & CellFlags.HARMFUL);
        Handle spikes = Questions.BLOCK_TOUCH.register("gt_spiky_wool",
                state -> state.is(Blocks.WOOL.magenta()) ? EnumSet.of(Touch.HURTS) : null);
        try {
            assertEquals(Set.of(Kind.HAZARD), kinds(wool));
            assertEquals(CellFlags.HARMFUL, CellFlags.of(wool) & CellFlags.HARMFUL);
            assertTrue(kinds(Blocks.WOOL.white().defaultBlockState()).isEmpty(), "只说了那一种");
        } finally {
            spikes.close();
        }
        assertTrue(kinds(wool).isEmpty());
        assertEquals(0, CellFlags.of(wool) & CellFlags.HARMFUL);
    }

    /**
     * 只问方块状态的掩码({@link Semantics#stateMask})是整格掩码的一部分:凡是不用看邻格的种类(岩浆、危险、机关、易碎、会塌、门……)两边一样,
     * 空气一律没有任何种类。对注册表里的每一种方块状态逐个核对。
     */
    @Test
    void theMaskThatReadsOnlyTheStateAgreesWithTheWholeMaskOnEveryState() {
        int needsNeighbours = Semantics.bit(Kind.WATER) | Semantics.bit(Kind.FLOWING_WATER) | Semantics.bit(Kind.CLIMBABLE);
        int checked = 0;
        for (BlockState state : net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY) {
            TestWorld world = new TestWorld().set(AT, state);
            int whole = Semantics.mask(world, AT);
            int byState = Semantics.stateMask(state);
            assertEquals(whole & ~needsNeighbours, byState & ~needsNeighbours, state.toString());
            if (state.isAir()) {
                assertEquals(0, whole, state.toString());
            }
            checked++;
        }
        assertTrue(checked > 20_000);
    }

    @Test
    void theBlocksWhoseCollisionFollowsTheWorldOrTheBodyAreNamed() {
        for (BlockState state : new BlockState[] {Blocks.SCAFFOLDING.defaultBlockState(), Blocks.POWDER_SNOW.defaultBlockState(),
                Blocks.BAMBOO.defaultBlockState(), Blocks.POINTED_DRIPSTONE.defaultBlockState(),
                Blocks.SHULKER_BOX.defaultBlockState(), Blocks.MOVING_PISTON.defaultBlockState()}) {
            assertTrue(Semantics.dynamicCollision(state), state.toString());
        }
        assertFalse(Semantics.dynamicCollision(Blocks.OAK_STAIRS.defaultBlockState()));
    }

    @Test
    void honeyHalvesTheJumpFactor() {
        TestWorld honey = new TestWorld().set(AT, Blocks.HONEY_BLOCK.defaultBlockState());
        assertEquals(0.5, Semantics.jumpFactor(honey, 0, 64 + 15 / 16.0, 0), 1e-6);
        TestWorld stone = new TestWorld().set(AT, Blocks.STONE.defaultBlockState());
        assertEquals(1.0, Semantics.jumpFactor(stone, 0, 65, 0), 1e-6);
    }

    @Test
    void soulSandSlowsTheFeetAndWaterOverTheEyesIsNoticed() {
        TestWorld sand = new TestWorld().set(AT.below(), Blocks.SOUL_SAND.defaultBlockState());
        assertEquals(0.4, Semantics.speedFactor(sand, 0, AT.getY() - 0.125, 0), 1e-6);
        assertEquals(1.0, Semantics.speedFactor(new TestWorld().set(AT.below(), Blocks.STONE.defaultBlockState()), 0, AT.getY(), 0));
        TestWorld pool = new TestWorld().set(AT, Blocks.WATER.defaultBlockState()).set(AT.above(), Blocks.WATER.defaultBlockState());
        assertTrue(Semantics.eyeInWater(pool, 0.5, AT.getY() + 1.62, 0.5));
        TestWorld shallow = new TestWorld().set(AT, Blocks.WATER.defaultBlockState());
        assertFalse(Semantics.eyeInWater(shallow, 0.5, AT.getY() + 1.62, 0.5), "浅水只没过脚");
    }
}
