package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockEntityUpdateTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Forge 的 {@link IBlockEntityUpdateTag}:客户端收到区块里的方块实体数据走 {@code handleUpdateTag},模组在那里读自己的更新数据。 */
public final class ForgeBlockEntityUpdateTag implements IBlockEntityUpdateTag {

    @Override
    public void apply(BlockEntity blockEntity, CompoundTag updateTag) {
        blockEntity.handleUpdateTag(updateTag);
    }
}
