package com.dwinovo.numen.plugins.minecraft.tools;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 读一块告示牌({@code minecraft.scan.block} 的回答者与 {@code minecraft.use.sign} 读回来用的那份读法):正反两面各四行字,有没有涂蜡。 */
@Tag("mc")
class SignsTest {

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void bothSidesAndTheWaxAreRead() {
        // 没有世界的告示牌改不了字(改字要通知世界),照存档读进来
        SignBlockEntity sign = new SignBlockEntity(BlockPos.ZERO, Blocks.OAK_SIGN.defaultBlockState());
        net.minecraft.nbt.CompoundTag saved = new net.minecraft.nbt.CompoundTag();
        saved.put("front_text", net.minecraft.world.level.block.entity.SignText.DIRECT_CODEC.encodeStart(
                net.minecraft.nbt.NbtOps.INSTANCE, new net.minecraft.world.level.block.entity.SignText()
                        .setMessage(0, Component.literal("front words"))).getOrThrow(false, error -> { throw new IllegalStateException(error); }));
        saved.put("back_text", net.minecraft.world.level.block.entity.SignText.DIRECT_CODEC.encodeStart(
                net.minecraft.nbt.NbtOps.INSTANCE, new net.minecraft.world.level.block.entity.SignText()
                        .setMessage(1, Component.literal("back words"))).getOrThrow(false, error -> { throw new IllegalStateException(error); }));
        sign.load(saved);
        Signs.Text text = Signs.read(sign);
        assertEquals(List.of("front words", "", "", ""), text.front());
        assertEquals(List.of("", "back words", "", ""), text.back());
        assertFalse(text.waxed());
    }
}
