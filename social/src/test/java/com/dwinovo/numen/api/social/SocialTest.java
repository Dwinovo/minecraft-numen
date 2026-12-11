package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.social.Action.MakeContacts;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static com.dwinovo.numen.api.social.Fixtures.ALICE;
import static com.dwinovo.numen.api.social.Fixtures.BOB;
import static com.dwinovo.numen.api.social.Fixtures.DIRECTORY;
import static com.dwinovo.numen.api.social.Fixtures.MAID_A;
import static com.dwinovo.numen.api.social.Fixtures.MAID_B;
import static com.dwinovo.numen.api.social.Fixtures.MAID_C;
import static com.dwinovo.numen.api.social.Fixtures.NOW;
import static com.dwinovo.numen.api.social.Fixtures.group;
import static com.dwinovo.numen.api.social.Fixtures.person;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** 部件登记在库里、重开不丢,以及忘掉一只同伴。 */
class SocialTest {

    @ParameterizedTest
    @EnumSource(Engine.class)
    void dataSurvivesReopeningAndTheVersionIsRecorded(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, MAID_A);
            db.run(tx -> Chats.post(tx, "g", person(ALICE), "kept", Addressing.mentioning(MAID_A), null, NOW));
            db.reopen();
            assertEquals(List.of(1), db.read(r -> r.query("SELECT version FROM numen_schema WHERE component = 'social'", x -> x.getInt("version"))));
            Message.Said said = (Message.Said) db.read(r -> Messages.from(r, "g", 3, 1)).get(0);
            assertEquals("kept", said.text());
            assertEquals(Addressing.mentioning(MAID_A), said.addressing());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void forgettingACompanionRemovesHerFromEverywhereAndLeavesTheRest(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            db.run(tx -> Requests.open(tx, DIRECTORY, "c1", ALICE, new MakeContacts(MAID_A, person(BOB)), NOW));
            db.run(tx -> Requests.accept(tx, DIRECTORY, "c1", BOB, NOW));
            db.run(tx -> Requests.open(tx, DIRECTORY, "c2", ALICE, new MakeContacts(MAID_B, MAID_A), NOW));
            db.run(tx -> Requests.accept(tx, DIRECTORY, "c2", ALICE, NOW));
            db.run(tx -> Requests.open(tx, DIRECTORY, "c3", ALICE, new MakeContacts(MAID_B, MAID_C), NOW));
            group(db, "g", ALICE, MAID_A, MAID_B);
            db.run(tx -> Groups.setResponder(tx, "g", ALICE, Responder.lead("maidA")));
            db.run(tx -> Requests.open(tx, DIRECTORY, "c4", ALICE, new MakeContacts(MAID_A, MAID_C), NOW));
            db.run(tx -> Chats.post(tx, "g", MAID_A, "last words", Addressing.NONE, null, NOW));

            db.run(tx -> Social.forgetCompanion(tx, "maidA", NOW));

            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "c1")));
            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "c2")));
            assertEquals(List.of("g"), db.read(r -> Chats.summaries(r, MAID_B)).stream().map(s -> s.chat().id()).toList());
            // 群里记一条她走了,领头的走了设置回默认,她说过的话留着
            Chat chat = db.read(r -> Chats.require(r, "g"));
            assertEquals(Responder.everyone(), chat.responder());
            List<Message> messages = db.read(r -> Messages.from(r, "g", 1, 100));
            Message.Event gone = (Message.Event) messages.get(messages.size() - 1);
            assertEquals(Message.Code.LEFT, gone.code());
            assertEquals(List.of(MAID_A), gone.parties());
            assertEquals("last words", ((Message.Said) messages.get(messages.size() - 2)).text());
            // 涉及她的申请作废,别人的申请还在
            assertEquals(List.of("c3"), db.read(r -> Requests.initiatedBy(r, ALICE)).stream().map(Requests.Request::id).toList());
        }
    }
}
