package com.dwinovo.numen.api.social;

import org.junit.jupiter.api.Test;

import static com.dwinovo.numen.api.social.Fixtures.ALICE;
import static com.dwinovo.numen.api.social.Fixtures.MAID_A;
import static com.dwinovo.numen.api.social.Fixtures.MAID_C;
import static com.dwinovo.numen.api.social.Fixtures.person;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 接力数:纯函数,不碰库。 */
class RelayTest {

    private static Message.Said said(Party author, int relay) {
        return new Message.Said("g", 1, 1, author, "hi", Addressing.NONE, relay);
    }

    @Test
    void aPersonAlwaysStartsFromZero() {
        assertEquals(0, Relay.count(person(ALICE), null));
        assertEquals(0, Relay.count(person(ALICE), said(MAID_C, 4)));
    }

    @Test
    void aCompanionNotWokenByACompanionStartsFromZero() {
        assertEquals(0, Relay.count(MAID_A, null));
        assertEquals(0, Relay.count(MAID_A, said(person(ALICE), 0)));
    }

    @Test
    void aCompanionWokenByACompanionCountsOneMore() {
        assertEquals(1, Relay.count(MAID_A, said(MAID_C, 0)));
        assertEquals(5, Relay.count(MAID_A, said(MAID_C, 4)));
    }

    @Test
    void theLimitIsRefused() {
        Refusal refusal = assertThrows(Refusal.class, () -> Relay.count(MAID_A, said(MAID_C, Relay.LIMIT - 1)));
        assertEquals(Reason.RELAY_LIMIT_REACHED, refusal.reason());
    }
}
