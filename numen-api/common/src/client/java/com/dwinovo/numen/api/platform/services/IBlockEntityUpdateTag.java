package com.dwinovo.numen.api.platform.services;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * 客户端怎样应用随区块来的方块实体更新数据({@code BlockEntity#getUpdateTag})。NeoForge 的客户端走
 * {@code BlockEntity#handleUpdateTag},模组覆写它来读自己的更新数据(那不是它们的存档格式);Fabric 沿用原版,直接读。
 * 加载器在这一处不同,所以经这个服务调:假世界里重建方块实体的逻辑只有一份,这里只管把更新数据读进去。
 */
public interface IBlockEntityUpdateTag {

    /** 把 {@code updateTag} 读进 {@code blockEntity},与这个加载器的客户端收到区块里的方块实体数据时做的一致。 */
    void apply(BlockEntity blockEntity, CompoundTag updateTag, HolderLookup.Provider registries);
}
