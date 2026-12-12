package com.dwinovo.numen.api.platform.services;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Collection;

/**
 * 加载器自己的区块编译怎样把一格方块的模型写成四边形。NeoForge 的编译取方块实体的模型数据、由模型据此收集部件;
 * Fabric 跑原版的写法。加载器在这一处不同,所以经这个服务调:遍历盒子、平移、流体的逻辑只有一份在公共代码里,
 * 这里只管一格方块的模型怎么写。分两步,与加载器自己的区块编译一致:客户端线程上取方块实体的数据快照,工作线程上出网格。
 */
public interface IBlockMeshing {

    /** 客户端线程:取这批方块实体此刻的模型数据(这些数据只能在客户端线程上读)。 */
    Mesher prepare(ModelBlockRenderer renderer, BlockStateModelSet models, BlockAndTintGetter level,
                   Collection<BlockEntity> blockEntities);

    interface Mesher {

        /** 工作线程:把 {@code state} 的模型写给 {@code output};{@code x}、{@code y}、{@code z} 是这一格在输出坐标里的位置。 */
        void mesh(BlockState state, BlockPos pos, float x, float y, float z, BlockQuadOutput output);
    }
}
