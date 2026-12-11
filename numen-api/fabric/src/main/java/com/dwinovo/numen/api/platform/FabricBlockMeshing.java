package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockMeshing;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.Collection;

/** Fabric 的 {@link IBlockMeshing}:原版 {@code SectionCompiler} 的写法,不需要方块实体的数据。 */
public final class FabricBlockMeshing implements IBlockMeshing {

    @Override
    public Mesher prepare(ModelBlockRenderer renderer, BlockStateModelSet models, BlockAndTintGetter level,
                          Collection<BlockEntity> blockEntities) {
        return (state, pos, x, y, z, output) ->
                renderer.tesselateBlock(output, x, y, z, level, pos, state, models.get(state), state.getSeed(pos));
    }
}
