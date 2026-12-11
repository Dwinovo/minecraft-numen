package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Fabric 的 {@link IBlockMeshing}:原版 {@code SectionCompiler} 的写法,层只由方块状态定,不需要方块实体的数据。 */
public final class FabricBlockMeshing implements IBlockMeshing {

    @Override
    public Mesher prepare(BlockRenderDispatcher dispatcher, BlockAndTintGetter level, Collection<BlockEntity> blockEntities) {
        List<BlockModelPart> parts = new ArrayList<>();
        return (state, pos, pose, layers, random) -> {
            random.setSeed(state.getSeed(pos));
            parts.clear();
            dispatcher.getBlockModel(state).collectParts(random, parts);
            dispatcher.renderBatched(state, pos, level, pose, layers.apply(ItemBlockRenderTypes.getChunkRenderType(state)), true, parts);
        };
    }
}
