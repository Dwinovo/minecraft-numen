package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.social.Chats.Posted;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static com.dwinovo.numen.api.social.Fixtures.ALICE;
import static com.dwinovo.numen.api.social.Fixtures.BOB;
import static com.dwinovo.numen.api.social.Fixtures.CAROL;
import static com.dwinovo.numen.api.social.Fixtures.DIRECTORY;
import static com.dwinovo.numen.api.social.Fixtures.MAID_A;
import static com.dwinovo.numen.api.social.Fixtures.MAID_B;
import static com.dwinovo.numen.api.social.Fixtures.MAID_C;
import static com.dwinovo.numen.api.social.Fixtures.NOW;
import static com.dwinovo.numen.api.social.Fixtures.assertRefused;
import static com.dwinovo.numen.api.social.Fixtures.group;
import static com.dwinovo.numen.api.social.Fixtures.person;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 发话、谁醒(带库)、接力、已读与未读、谁看得到、撤联系人、翻页。 */
class ChatsTest {

    private static Posted post(TestDb db, String chat, Party author, String text, Addressing addressing, MessageRef wokenBy) throws Exception {
        return db.write(tx -> Chats.post(tx, chat, author, text, addressing, wokenBy, NOW));
    }

    private static Posted say(TestDb db, String chat, Party author, String text) throws Exception {
        return post(db, chat, author, text, Addressing.NONE, null);
    }

    private static void contacts(TestDb db, String id, Party a, Party b) throws Exception {
        db.run(tx -> Chats.openDirect(tx, id, a, b, NOW));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aDirectChatWakesTheCompanionSideAndNumbersMessagesFromOne(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            contacts(db, "d", MAID_A, person(BOB));
            Posted first = say(db, "d", person(BOB), "hello");
            assertEquals(List.of(MAID_A), first.wake());
            assertEquals(1, first.message().seq());
            assertEquals(List.of(), say(db, "d", MAID_A, "hi").wake());
            assertEquals(2, db.read(r -> Chats.require(r, "d")).lastSeq());
            assertRefused(Reason.NOT_A_MEMBER, () -> say(db, "d", person(CAROL), "psst"));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aGroupWakesBySettingAndByAddressingAndEventsShareTheSequence(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, MAID_A, person(BOB), MAID_C);
            // 建群与三次进群各占一个编号
            assertEquals(4, db.read(r -> Chats.require(r, "g")).lastSeq());

            assertEquals(List.of(MAID_A, MAID_C), say(db, "g", person(BOB), "anyone?").wake());
            assertEquals(List.of(MAID_C), post(db, "g", person(BOB), "you", Addressing.mentioning(MAID_C), null).wake());
            assertEquals(List.of(MAID_A, MAID_C), post(db, "g", person(ALICE), "all", Addressing.ALL, null).wake());
            assertEquals(List.of(), say(db, "g", MAID_A, "to nobody in particular").wake());

            db.run(tx -> Groups.setResponder(tx, "g", ALICE, Responder.lead("maidC")));
            assertEquals(List.of(MAID_C), say(db, "g", person(BOB), "lead?").wake());
            db.run(tx -> Groups.setResponder(tx, "g", ALICE, Responder.mentions()));
            assertEquals(List.of(), say(db, "g", person(BOB), "silence").wake());

            assertRefused(Reason.NOT_A_MEMBER, () -> post(db, "g", person(BOB), "x", Addressing.mentioning(MAID_B), null));
            assertEquals(List.of(1L, 2L, 3L, 4L, 5L),
                    db.read(r -> Messages.from(r, "g", 1, 5)).stream().map(Message::seq).toList());
            assertEquals(Message.Code.JOINED, ((Message.Event) db.read(r -> Messages.from(r, "g", 3, 1)).get(0)).code());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theRelayCountChainsThroughCompanionMessagesAndTheLimitIsNotStored(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, MAID_A, MAID_B);
            Posted last = post(db, "g", person(ALICE), "start", Addressing.mentioning(MAID_A), null);
            assertEquals(0, last.message().relay());
            Party[] pair = {MAID_A, MAID_B};
            for (int turn = 0; turn < Relay.LIMIT; turn++) {
                // 每一轮:上一条点名了她,她被它叫醒,又点名对方;第一只被人的话叫醒所以是 0,之后每一轮加 1
                Party speaker = pair[turn % 2];
                Party other = pair[(turn + 1) % 2];
                MessageRef woke = new MessageRef("g", last.message().seq());
                last = post(db, "g", speaker, "turn " + turn, Addressing.mentioning(other), woke);
                assertEquals(turn, last.message().relay());
            }
            long stored = db.read(r -> Chats.require(r, "g")).lastSeq();
            MessageRef woke = new MessageRef("g", last.message().seq());
            assertRefused(Reason.RELAY_LIMIT_REACHED, () -> post(db, "g", pair[0], "too far", Addressing.mentioning(pair[1]), woke));
            assertEquals(stored, db.read(r -> Chats.require(r, "g")).lastSeq());

            // 有人再开口,数从 0 重新起;她被这句人话叫醒,回的话又是 0
            Posted person = post(db, "g", person(ALICE), "back", Addressing.mentioning(MAID_A), null);
            assertEquals(0, post(db, "g", MAID_A, "ok", Addressing.NONE, new MessageRef("g", person.message().seq())).message().relay());
            // 不是被话叫醒的一轮也是 0;"被哪条叫醒"必须是一句真有的话
            assertEquals(0, post(db, "g", MAID_A, "own idea", Addressing.NONE, null).message().relay());
            assertRefused(Reason.UNKNOWN_MESSAGE, () -> post(db, "g", MAID_A, "x", Addressing.NONE, new MessageRef("g", 999)));
            assertRefused(Reason.UNKNOWN_MESSAGE, () -> post(db, "g", MAID_A, "x", Addressing.NONE, new MessageRef("g", 1)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void readPositionMovesOnlyForwardNeverPastTheEndAndNewMembersStartAtTheEnd(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE);
            say(db, "g", person(ALICE), "one");
            say(db, "g", person(ALICE), "two");
            Party bob = person(BOB);
            db.run(tx -> Groups.admit(tx, DIRECTORY, "g", bob, NOW));
            // 新成员从进来时的最后一条起读;进来之前的话不算他的未读
            assertEquals(0, (long) db.read(r -> Chats.unread(r, "g", bob)));
            say(db, "g", person(ALICE), "three");
            say(db, "g", bob, "mine");
            // 自己的话与事件都不算未读:alice 只差 bob 的那句,bob 只差进来之后 alice 的 three
            assertEquals(1, (long) db.read(r -> Chats.unread(r, "g", person(ALICE))));
            assertEquals(1, (long) db.read(r -> Chats.unread(r, "g", bob)));

            assertEquals(6, (long) db.write(tx -> Chats.markRead(tx, "g", bob, 6)));
            assertEquals(6, (long) db.write(tx -> Chats.markRead(tx, "g", bob, 2)));
            assertEquals(0, (long) db.read(r -> Chats.unread(r, "g", bob)));
            assertRefused(Reason.BEYOND_LAST_MESSAGE, () -> db.write(tx -> Chats.markRead(tx, "g", bob, 7)));
            assertRefused(Reason.NOT_A_MEMBER, () -> db.write(tx -> Chats.markRead(tx, "g", person(CAROL), 1)));
            assertEquals(6, db.read(r -> Chats.members(r, "g")).stream()
                    .filter(m -> m.party().equals(bob)).findFirst().orElseThrow().readSeq());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void summariesListAPartysChatsWithMembersSettingsAndUnread(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            contacts(db, "d", MAID_A, person(BOB));
            group(db, "g", ALICE, MAID_A);
            group(db, "other", CAROL);
            say(db, "d", person(BOB), "hi");
            say(db, "d", person(BOB), "hello?");
            say(db, "g", person(ALICE), "team");

            List<Summary> maid = db.read(r -> Chats.summaries(r, MAID_A));
            assertEquals(List.of("d", "g"), maid.stream().map(s -> s.chat().id()).toList());
            Summary direct = maid.get(0);
            assertEquals(Chat.Shape.DIRECT, direct.chat().shape());
            assertEquals(2, direct.unread());
            assertEquals(2, direct.chat().lastSeq());
            assertEquals(List.of(MAID_A, person(BOB)), direct.members().stream().map(Member::party).toList());
            Summary group = maid.get(1);
            assertEquals(Responder.everyone(), group.chat().responder());
            assertEquals(ALICE, group.chat().owner());
            // 进群事件不是话:只有 alice 那句 team 算未读
            assertEquals(1, group.unread());
            assertEquals(List.of("other"), db.read(r -> Chats.summaries(r, person(CAROL))).stream().map(x -> x.chat().id()).toList());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPersonSeesTheirChatsAndThoseOfTheirCompanionsOnly(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            contacts(db, "d", MAID_A, person(BOB));
            group(db, "g", CAROL, person(BOB));
            assertTrue(canSee(db, ALICE, "d"));
            assertTrue(canSee(db, BOB, "d"));
            assertFalse(canSee(db, CAROL, "d"));
            assertFalse(canSee(db, ALICE, "g"));
            assertTrue(canSee(db, BOB, "g"));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removingAContactDeletesEverythingInItAndIsAllowedToTheSamePeopleWhoCanSeeIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            contacts(db, "d", MAID_A, person(BOB));
            say(db, "d", person(BOB), "hi");
            group(db, "g", ALICE);
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> Chats.removeContact(tx, DIRECTORY, "d", CAROL)));
            assertRefused(Reason.NOT_A_CONTACT, () -> db.run(tx -> Chats.removeContact(tx, DIRECTORY, "g", ALICE)));
            // 同伴的主人可以替她撤
            db.run(tx -> Chats.removeContact(tx, DIRECTORY, "d", ALICE));
            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "d")));
            assertEquals(List.of(), db.read(r -> Messages.from(r, "d", 1, 10)));
            assertEquals(List.of(), db.read(r -> Chats.members(r, "d")));
            // 之后可以重新结成
            contacts(db, "d2", MAID_A, person(BOB));
            assertEquals(Optional.of("d2"), db.read(r -> Chats.direct(r, person(BOB), MAID_A)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void pagingGoesForwardFromASeqAndBackBeforeOne(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            contacts(db, "d", MAID_A, person(BOB));
            for (int i = 1; i <= 10; i++) {
                post(db, "d", person(BOB), "m" + i, i == 3 ? Addressing.mentioning(MAID_A) : Addressing.NONE, null);
            }
            assertEquals(List.of(4L, 5L, 6L), seqs(db.read(r -> Messages.from(r, "d", 4, 3))));
            assertEquals(List.of(7L, 8L, 9L), seqs(db.read(r -> Messages.before(r, "d", 10, 3))));
            assertEquals(List.of(1L, 2L), seqs(db.read(r -> Messages.before(r, "d", 3, 50))));
            assertEquals(List.of(), seqs(db.read(r -> Messages.from(r, "d", 11, 5))));
            Message.Said third = (Message.Said) db.read(r -> Messages.from(r, "d", 3, 1)).get(0);
            assertEquals(Addressing.mentioning(MAID_A), third.addressing());
            assertEquals("m3", third.text());
        }
    }

    @Test
    void viewersAreTheMembersWhoArePeopleAndTheOwnersOfTheMembersWhoAreCompanions() {
        assertEquals(java.util.Set.of(ALICE, BOB), Chats.viewers(List.of(MAID_A, person(BOB), person(ALICE)), DIRECTORY));
        assertEquals(java.util.Set.of(), Chats.viewers(List.of(), DIRECTORY));
    }

    private static boolean canSee(TestDb db, String person, String chat) throws Exception {
        return db.read(r -> Chats.canSee(r, DIRECTORY, person, chat));
    }

    private static List<Long> seqs(List<Message> messages) {
        return messages.stream().map(Message::seq).toList();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aCompanionCanOnlyBeWokenByAMessageInAChatSheIsIn(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE);
            group(db, "h", BOB, MAID_C);
            Posted spoken = say(db, "g", person(ALICE), "hi");
            assertRefused(Reason.NOT_A_MEMBER, () -> post(db, "h", MAID_C, "x", Addressing.NONE, new MessageRef("g", spoken.message().seq())));
        }
    }
}
