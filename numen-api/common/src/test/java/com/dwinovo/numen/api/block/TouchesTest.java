package com.dwinovo.numen.api.block;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.api.agent.scope.Handle;
import com.mojang.brigadier.exceptions.BuiltInExceptionProvider;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 问一圈"碰了会怎样":各回答者说的事实取并集,一个回答者出错只丢它那一条,登记或撤回会改变版本。需要 MC 注册表(要一个真的方块状态)。
 *
 * <p>引导 MC 时 Brigadier 的内置报错被换成了 MC 的说法;测完换回引导之前的那一份(与 {@code InventoryBlockTest} 同一个做法)。
 */
@Tag("mc")
class TouchesTest {

    private static boolean booted;
    private static BuiltInExceptionProvider brigadierWords;

    @BeforeAll
    static void boot() {
        brigadierWords = CommandSyntaxException.BUILT_IN_EXCEPTIONS;
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
    }

    @AfterAll
    static void restoreBrigadierWords() {
        CommandSyntaxException.BUILT_IN_EXCEPTIONS = brigadierWords;
    }

    private static BlockState stone() {
        assumeTrue(booted, "Minecraft registries could not be bootstrapped");
        return Blocks.STONE.defaultBlockState();
    }

    @Test
    void whatEveryAnswererSaysIsUnitedAndNobodySayingAnythingIsAPlainBlock() {
        BlockState state = stone();
        assertEquals(Set.of(), Touches.of(state));
        List<Handle> handles = List.of(
                Questions.BLOCK_TOUCH.register("gt_hurts", s -> EnumSet.of(Touch.HURTS)),
                Questions.BLOCK_TOUCH.register("gt_both", s -> EnumSet.of(Touch.HURTS, Touch.BREAKS_ON_LANDING)),
                Questions.BLOCK_TOUCH.register("gt_none", s -> null),
                Questions.BLOCK_TOUCH.register("gt_empty", s -> Set.of()));
        try {
            assertEquals(Set.of(Touch.HURTS, Touch.BREAKS_ON_LANDING), Touches.of(state));
        } finally {
            handles.forEach(Handle::close);
        }
        assertEquals(Set.of(), Touches.of(state));
    }

    @Test
    void aThrowingAnswererLosesOnlyItsOwnPart() {
        BlockState state = stone();
        List<Handle> handles = List.of(
                Questions.BLOCK_TOUCH.register("gt_before", s -> EnumSet.of(Touch.TRIGGERS)),
                Questions.BLOCK_TOUCH.register("gt_broken", s -> {
                    throw new IllegalStateException("a broken answerer");
                }),
                Questions.BLOCK_TOUCH.register("gt_after", s -> EnumSet.of(Touch.BREAKS_UNDERFOOT)));
        try {
            assertEquals(Set.of(Touch.TRIGGERS, Touch.BREAKS_UNDERFOOT), Touches.of(state));
        } finally {
            handles.forEach(Handle::close);
        }
    }

    @Test
    void theRevisionChangesWhenAnAnswererComesAndGoes() {
        long start = Touches.revision();
        Handle handle = Questions.BLOCK_TOUCH.register("gt_revision", s -> null);
        long registered = Touches.revision();
        assertNotEquals(start, registered);
        handle.close();
        assertNotEquals(registered, Touches.revision(), "withdrawing changes the revision as well");
    }
}
