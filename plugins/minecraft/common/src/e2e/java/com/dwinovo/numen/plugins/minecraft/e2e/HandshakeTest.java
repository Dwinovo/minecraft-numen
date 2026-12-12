package com.dwinovo.numen.plugins.minecraft.e2e;

import com.dwinovo.numen.api.network.payload.HelloPayload;
import com.dwinovo.numen.api.network.payload.InstalledPayload;
import com.dwinovo.numen.api.network.payload.ServerHelloPayload;
import com.dwinovo.numen.api.owner.Presence;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.kyori.adventure.text.TranslatableComponent;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 装着 Numen、协议版本却对不上的客户端:它拿得出凭据,进得了世界;一报上自己的版本,服务端就断开它,话里说要装哪一版。
 * 场景扮这样一个客户端:登录阶段表明有凭据频道、进来后登记开场的频道,进来后报一个不同的协议号。
 */
class HandshakeTest extends Scenario {

    @Test
    void a_client_of_another_protocol_is_disconnected_and_told_which_version_to_install() throws Exception {
        Bot other = Bot.join(SPEC, "e2e_other_proto", "en_us",
                List.of(InstalledPayload.ID.toString(), ServerHelloPayload.ID.toString()));

        ByteBuf buf = Unpooled.buffer();
        new HelloPayload(Presence.PROTOCOL + 1).write(new FriendlyByteBuf(buf));
        byte[] hello = new byte[buf.readableBytes()];
        buf.readBytes(hello);
        other.payload(HelloPayload.ID.toString(), hello);

        long until = System.nanoTime() + WAIT.toNanos();
        while (other.refusal() == null) {
            assertTrue(System.nanoTime() < until, "a client of another protocol was not disconnected");
            Thread.sleep(50);
        }
        TranslatableComponent said = assertInstanceOf(TranslatableComponent.class, other.refusal(),
                "the refusal carries no language key: " + other.refusal());
        assertEquals("numen.disconnect.client_required", said.key());
    }
}
