package com.dwinovo.numen.api.client.agent;
import com.dwinovo.numen.api.network.payload.SharedRosterPayload;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedRosterTest {
    @AfterEach void clear() { SharedRoster.clear(); NumenRoster.instance().clear(); }
    @Test void guestCanResolveNamesWithoutGainingAnOwnedCompanion() {
        UUID id = UUID.randomUUID();
        SharedRoster.replace(List.of(new SharedRosterPayload.Entry(id, "OwnersAI", false, true)));
        assertEquals("OwnersAI", NumenRoster.instance().name(id));
        assertTrue(SharedRoster.guest(id));
        assertTrue(NumenRoster.instance().entries().isEmpty());
        SharedRoster.replace(List.of());
        assertNull(NumenRoster.instance().name(id));
        assertFalse(SharedRoster.guest(id));
    }
    @Test void ownersSwitchMetadataDoesNotBecomeAGuestConversation() {
        UUID id = UUID.randomUUID();
        SharedRoster.replace(List.of(new SharedRosterPayload.Entry(id, "Mine", true, true)));
        assertTrue(SharedRoster.enabled(id));
        assertFalse(SharedRoster.guest(id));
        assertTrue(SharedRoster.guests().isEmpty());
    }
    @Test void publicVisibilitySurvivesTheWireWithoutGrantingOwnership() {
        UUID id = UUID.randomUUID();
        var payload = new SharedRosterPayload(List.of(new SharedRosterPayload.Entry(id, "Public AI", false, true, true)));
        var buffer = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
        try {
            payload.write(buffer);
            var decoded = SharedRosterPayload.read(buffer);
            assertEquals(payload, decoded);
            SharedRoster.replace(decoded.entries());
            assertTrue(SharedRoster.publicChat(id));
            assertTrue(SharedRoster.guest(id));
            assertTrue(NumenRoster.instance().entries().isEmpty());
            assertFalse(new SharedRosterPayload.Entry(id, "Old", true, true).publicChat());
        } finally {
            buffer.release();
        }
    }

}
