package com.dwinovo.numen.api.network.payload;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 状态包的字段一个不错位地过去(背包、选中槽、副手、独占身体的本能)。需要 MC 注册表(物品栏的编解码)。
 */
@Tag("mc")
class NumenStatePayloadTest {

    private static final UUID A = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private static boolean booted;

    @BeforeAll
    static void boot() {
        try {
            net.minecraft.SharedConstants.tryDetectVersion();
            net.minecraft.server.Bootstrap.bootStrap();
            booted = true;
        } catch (Throwable t) {
            booted = false;
        }
    }

    private static NumenStatePayload roundTrip(NumenStatePayload p) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        NumenStatePayload.STREAM_CODEC.encode(buf, p);
        return NumenStatePayload.STREAM_CODEC.decode(buf);
    }

    @Test
    void theFieldsComeBackInTheOrderTheyWereWritten() {
        assumeTrue(booted);
        NumenStatePayload sent = new NumenStatePayload(A, true, List.of(), List.of(), 3, ItemStack.EMPTY, null);

        NumenStatePayload back = roundTrip(sent);

        assertEquals(A, back.uuid());
        assertTrue(back.loaded());
        assertEquals(3, back.selectedSlot());
        assertEquals(null, back.hold());
    }

    @Test
    void aHoldRidesAlongAndComesBackWhole() {
        assumeTrue(booted);
        com.dwinovo.numen.api.task.BodyHold hold = new com.dwinovo.numen.api.task.BodyHold("mob_defense",
                "Your body is fighting hostile mobs on its own.",
                com.dwinovo.numen.api.task.Activity.of("numen_minecraft.activity.fighting"), 1234L);
        NumenStatePayload sent = new NumenStatePayload(A, true, List.of(), List.of(), 3, ItemStack.EMPTY, hold);

        assertEquals(hold, roundTrip(sent).hold());
        assertEquals(null, roundTrip(RequestStatePayload.absent(A)).hold());
    }
}
