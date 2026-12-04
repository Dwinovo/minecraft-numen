package com.dwinovo.numen.api.brain;
import com.dwinovo.numen.api.network.payload.*;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import net.minecraft.network.FriendlyByteBuf;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SharedWireTest {
    @Test void requestNonceAndApprovalRoundTripWithoutAcceptingAnOwnerIdentityFromTheClient() {
        var b=new FriendlyByteBuf(Unpooled.buffer());
        try {
            var say=new SharedSayPayload(UUID.randomUUID(),"你好",UUID.randomUUID().toString());
            say.write(b);assertEquals(say,SharedSayPayload.read(b));
            var control=new SharedControlPayload(say.uuid(),say.nonce(),SharedControlPayload.APPROVE);
            control.write(b);assertEquals(control,SharedControlPayload.read(b));assertEquals(0,b.readableBytes());
        } finally {b.release();}
    }
    @Test void historyPayloadSupportsUnicodeAndLargeSnapshotsUsingTheExistingWireFraming() {
        var b=new FriendlyByteBuf(Unpooled.buffer());
        try {
            var json=new JsonObject();json.addProperty("history","中文".repeat(20000));
            var payload=new SharedViewPayload(UUID.randomUUID(),json);payload.write(b);
            assertEquals(payload,SharedViewPayload.read(b));assertEquals(0,b.readableBytes());
        } finally {b.release();}
    }
}
