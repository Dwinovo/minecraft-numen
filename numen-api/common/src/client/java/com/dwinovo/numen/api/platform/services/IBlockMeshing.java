package com.dwinovo.numen.api.platform.services;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;
import java.util.function.Function;

/**
 * 加载器自己的区块编译怎样把一格方块的模型写进各个区块层。NeoForge 的编译取方块实体的模型数据、让模型自己报要画在哪几层;
 * Fabric 跑原版的写法,层只由方块状态定。加载器在这一处不同,所以经这个服务调:遍历盒子、平移、流体的逻辑只有一份在公共代码里,
 * 这里只管一格方块的模型怎么写。分两步,与加载器自己的区块编译一致:客户端线程上取方块实体的数据快照,工作线程上出网格。
 */
public interface IBlockMeshing {

    /** 客户端线程:取这批方块实体此刻的模型数据(这些数据只能在客户端线程上读)。 */
    Mesher prepare(BlockRenderDispatcher dispatcher, BlockAndTintGetter level, Collection<BlockEntity> blockEntities);

    interface Mesher {

        /**
         * 工作线程:把 {@code state} 的模型写进 {@code layers} 给出的各层。{@code pose} 已经平移到这一格;
         * {@code layers} 给某个区块层的顶点缓冲。
         */
        void mesh(BlockState state, BlockPos pos, PoseStack pose, Function<ChunkSectionLayer, VertexConsumer> layers, RandomSource random);
    }
}
