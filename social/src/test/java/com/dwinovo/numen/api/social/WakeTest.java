package com.dwinovo.numen.api.social;

import org.junit.jupiter.api.Test;

import java.util.List;

import static com.dwinovo.numen.api.social.Fixtures.ALICE;
import static com.dwinovo.numen.api.social.Fixtures.BOB;
import static com.dwinovo.numen.api.social.Fixtures.CAROL;
import static com.dwinovo.numen.api.social.Fixtures.MAID_A;
import static com.dwinovo.numen.api.social.Fixtures.MAID_B;
import static com.dwinovo.numen.api.social.Fixtures.MAID_C;
import static com.dwinovo.numen.api.social.Fixtures.person;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 谁醒:纯函数,不碰库。 */
class WakeTest {

    private static final List<Party> MEMBERS = List.of(person(ALICE), MAID_A, person(BOB), MAID_C, MAID_B, person(CAROL));

    private static Chat group(Responder responder) {
        return new Chat("g", Chat.Shape.GROUP, "g", ALICE, responder, false, 0);
    }

    private static final Chat DIRECT = new Chat("d", Chat.Shape.DIRECT, null, null, null, false, 0);

    @Test
    void directWakesTheOtherPartyOnlyWhenItIsACompanion() {
        List<Party> pair = List.of(person(ALICE), MAID_A);
        assertEquals(List.of(MAID_A), Wake.of(DIRECT, pair, person(ALICE), Addressing.NONE));
        assertEquals(List.of(), Wake.of(DIRECT, pair, MAID_A, Addressing.NONE));
        List<Party> maids = List.of(MAID_A, MAID_C);
        assertEquals(List.of(MAID_C), Wake.of(DIRECT, maids, MAID_A, Addressing.NONE));
    }

    @Test
    void everyoneWakesEveryCompanionButNeverTheAuthor() {
        Chat chat = group(Responder.mentions());
        assertEquals(List.of(MAID_A, MAID_C, MAID_B), Wake.of(chat, MEMBERS, person(CAROL), Addressing.ALL));
        assertEquals(List.of(MAID_C, MAID_B), Wake.of(chat, MEMBERS, MAID_A, Addressing.ALL));
    }

    @Test
    void mentionsWakeOnlyTheMentionedCompanionsWhoAreMembersAndOverrideTheSetting() {
        Chat chat = group(Responder.everyone());
        assertEquals(List.of(MAID_C), Wake.of(chat, MEMBERS, person(ALICE), Addressing.mentioning(MAID_C)));
        // 点了人、点了不在群里的同伴:谁也不醒,也不退回到群的设置
        Party stranger = Party.companion("nobody-here");
        assertEquals(List.of(), Wake.of(chat, MEMBERS, person(ALICE), Addressing.mentioning(person(BOB), stranger)));
        // 同伴点名另一只同伴,对方醒;点名自己不算
        assertEquals(List.of(MAID_C), Wake.of(chat, MEMBERS, MAID_A, Addressing.mentioning(MAID_C, MAID_A)));
    }

    @Test
    void unaddressedPersonMessageFollowsTheSetting() {
        assertEquals(List.of(MAID_A, MAID_C, MAID_B), Wake.of(group(Responder.everyone()), MEMBERS, person(CAROL), Addressing.NONE));
        assertEquals(List.of(MAID_C), Wake.of(group(Responder.lead("maidC")), MEMBERS, person(CAROL), Addressing.NONE));
        assertEquals(List.of(), Wake.of(group(Responder.mentions()), MEMBERS, person(CAROL), Addressing.NONE));
    }

    @Test
    void unaddressedCompanionMessageWakesNobodyWhateverTheSetting() {
        for (Responder responder : List.of(Responder.everyone(), Responder.lead("maidC"), Responder.mentions())) {
            assertEquals(List.of(), Wake.of(group(responder), MEMBERS, MAID_A, Addressing.NONE));
        }
    }
}
