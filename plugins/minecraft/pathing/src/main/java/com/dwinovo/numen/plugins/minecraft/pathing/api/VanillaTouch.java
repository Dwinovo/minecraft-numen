package com.dwinovo.numen.plugins.minecraft.pathing.api;

import java.util.EnumSet;
import java.util.Set;

import com.dwinovo.numen.api.block.BlockTouch;
import com.dwinovo.numen.api.block.Touch;

import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.TripWireBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;

/**
 * 原版里"身体碰到这种方块会怎样"的回答者:原版那一张名单,和模组的回答者从同一扇门登记
 * ({@code numen.answer(Questions.BLOCK_TOUCH, "vanilla", new VanillaTouch())})。继承原版那几个类的模组方块照样认得,
 * 所以能认的类按类认,其余按方块。
 *
 * <p>寻路模块自己带它:寻路规划评测与寻路的单测看不到 Minecraft 插件的其余部分,它们要的是同一份原版答案。
 */
public final class VanillaTouch implements BlockTouch {

    @Override
    public Set<Touch> touches(BlockState state) {
        Block block = state.getBlock();
        EnumSet<Touch> said = EnumSet.noneOf(Touch.class);
        // 着火的方块沿用原版寻路的同一个判据(火、营火、岩浆、岩浆块、岩浆炼药锅)。朝上的滴水石锥不在其列:原版它没有碰了就伤身的机制,
        // 站上去、走过去都不疼,只在落上去时加重摔伤({@code PointedDripstoneBlock.fallOn}),那归摔伤算({@code BodySnapshot.fallDamage})
        if (NodeEvaluator.isBurningBlock(state) || block == Blocks.CACTUS || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.WITHER_ROSE || block == Blocks.POWDER_SNOW || block == Blocks.COBWEB
                || block == Blocks.END_PORTAL || block == Blocks.END_GATEWAY) {
            said.add(Touch.HURTS);
        }
        if (block instanceof BasePressurePlateBlock || block instanceof TripWireBlock) {
            said.add(Touch.TRIGGERS);
        }
        // 海龟蛋:踩着走每刻百分之一会碎(TurtleEggBlock.stepOn,潜行除外),任何一次落地(TurtleEggBlock.fallOn)也可能
        if (block instanceof TurtleEggBlock) {
            said.add(Touch.BREAKS_UNDERFOOT);
            said.add(Touch.BREAKS_ON_LANDING);
        }
        // 耕地:只在落上去时坏,概率是落差减 0.5(FarmlandBlock.fallOn),平着走永远不坏
        if (block instanceof FarmlandBlock) {
            said.add(Touch.BREAKS_ON_LANDING);
        }
        return said;
    }
}
