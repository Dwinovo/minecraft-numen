package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.entity.Attendance;
import com.dwinovo.numen.api.entity.CompanionOption;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 名册在线上:写出去的读得回来。 */
@Tag("mc")
class CompanionListPayloadTest {

    private static final UUID HER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    void aRosterReadsBackAsWritten() {
        CompanionListPayload sent = new CompanionListPayload("world-1", List.of(
                new CompanionListPayload.Entry(HER, "小焰", true, Attendance.Outside.byServer("挂机"), "skin:steve",
                        Map.of("minecraft.hostile_mobs", "flee")),
                new CompanionListPayload.Entry(UUID.randomUUID(), "阿岩", false, Attendance.Outside.NONE, "", Map.of())),
                List.of(new CompanionOption("minecraft.hostile_mobs", "numen.option.name", "sword",
                        List.of(new CompanionOption.Choice("fight", "numen.option.fight"),
                                new CompanionOption.Choice("flee", "numen.option.flee")), "fight")));

        RegistryFriendlyByteBuf wire = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        CompanionListPayload.STREAM_CODEC.encode(wire, sent);
        CompanionListPayload read = CompanionListPayload.STREAM_CODEC.decode(wire);

        assertEquals(sent, read);
        assertEquals(0, wire.readableBytes(), "读完不该剩字节");
    }
}
