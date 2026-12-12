package com.dwinovo.numen.api.platform;

import com.dwinovo.numen.api.platform.services.IBlockEntityUpdateTag;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Fabric 的 {@link IBlockEntityUpdateTag}:原版客户端收到区块里的方块实体数据就是直接读。 */
public final class FabricBlockEntityUpdateTag implements IBlockEntityUpdateTag {

    @Override
    public void apply(BlockEntity blockEntity, CompoundTag updateTag) {
        blockEntity.load(updateTag);
    }
}
