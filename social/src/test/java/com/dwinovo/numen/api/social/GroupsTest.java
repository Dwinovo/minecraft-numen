package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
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

/** 群的不变量:同伴只在主人在的群里、群主交接的顺序、群没人就没了、领头的走了设置回默认、各种权限。 */
class GroupsTest {

    private static List<Party> members(TestDb db, String chat) throws Exception {
        return db.read(r -> Chats.members(r, chat)).stream().map(Member::party).toList();
    }

    /** 群里的事件,按顺序,每条是"代码:各方的编号"。 */
    private static List<String> events(TestDb db, String chat) throws Exception {
        return db.read(r -> Messages.from(r, chat, 1, 100)).stream()
                .filter(Message.Event.class::isInstance).map(Message.Event.class::cast)
                .map(e -> e.code() + ":" + e.parties().stream().map(Party::id).toList())
                .toList();
    }

    private static String owner(TestDb db, String chat) throws Exception {
        return db.read(r -> Chats.require(r, chat)).owner();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void creatingMakesTheCreatorOwnerAndFirstMemberWithDefaults(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            db.run(tx -> Groups.create(tx, "g", "Team", ALICE, NOW));
            Chat chat = db.read(r -> Chats.require(r, "g"));
            assertEquals(new Chat("g", Chat.Shape.GROUP, "Team", ALICE, Responder.everyone(), false, 1), chat);
            assertEquals(List.of(person(ALICE)), members(db, "g"));
            assertEquals(List.of("JOINED:[alice]"), events(db, "g"));
            assertRefused(Reason.ID_TAKEN, () -> db.run(tx -> Groups.create(tx, "g", "again", BOB, NOW)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aGroupNameIsTrimmedNotBlankAndAtMostSixtyFourCharactersWhenCreatedAndWhenRenamed(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            String sixtyFour = "名".repeat(Groups.NAME_MAX);
            assertRefused(Reason.INVALID_NAME, () -> db.run(tx -> Groups.create(tx, "a", "", ALICE, NOW)));
            assertRefused(Reason.INVALID_NAME, () -> db.run(tx -> Groups.create(tx, "a", " 	 ", ALICE, NOW)));
            assertRefused(Reason.INVALID_NAME, () -> db.run(tx -> Groups.create(tx, "a", sixtyFour + "x", ALICE, NOW)));
            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "a")), "a refused name leaves no group");

            db.run(tx -> Groups.create(tx, "g", "  " + sixtyFour + "  ", ALICE, NOW));
            assertEquals(sixtyFour, db.read(r -> Chats.require(r, "g")).name(), "stored without the blanks around it");
            assertRefused(Reason.INVALID_NAME, () -> db.run(tx -> Groups.rename(tx, "g", ALICE, "   ")));
            assertRefused(Reason.INVALID_NAME, () -> db.run(tx -> Groups.rename(tx, "g", ALICE, sixtyFour + "x")));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.rename(tx, "g", BOB, "")));   // 先问是不是群主
            db.run(tx -> Groups.rename(tx, "g", ALICE, " Short "));
            assertEquals("Short", db.read(r -> Chats.require(r, "g")).name());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aCompanionOnlyEntersWhileHerOwnerIsInTheGroup(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", BOB);
            assertRefused(Reason.OWNER_NOT_A_MEMBER, () -> db.run(tx -> Groups.admit(tx, DIRECTORY, "g", MAID_A, NOW)));
            assertRefused(Reason.UNKNOWN_COMPANION, () -> db.run(tx -> Groups.admit(tx, DIRECTORY, "g", Party.companion("ghost"), NOW)));
            db.run(tx -> Groups.admit(tx, DIRECTORY, "g", MAID_C, NOW));
            assertRefused(Reason.ALREADY_A_MEMBER, () -> db.run(tx -> Groups.admit(tx, DIRECTORY, "g", MAID_C, NOW)));
            assertEquals(List.of(person(BOB), MAID_C), members(db, "g"));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void leavingTakesTheOwnersCompanionsAndHandsOwnershipToTheEarliestJoinerThenTheGroupDisappears(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            // 先进的是 bob,再是 carol;alice 的同伴 maidA 夹在中间,不是继承人
            group(db, "g", ALICE, person(BOB), MAID_A, person(CAROL));
            db.run(tx -> Chats.post(tx, "g", person(BOB), "hello", Addressing.NONE, null, NOW));

            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", ALICE, NOW));
            assertEquals(BOB, owner(db, "g"));
            assertEquals(List.of(person(BOB), person(CAROL)), members(db, "g"));
            assertEquals(List.of("JOINED:[alice]", "JOINED:[bob]", "JOINED:[maidA]", "JOINED:[carol]",
                    "LEFT:[maidA]", "LEFT:[alice]", "OWNER_CHANGED:[bob]"), events(db, "g"));

            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW));
            assertEquals(CAROL, owner(db, "g"));
            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", CAROL, NOW));
            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "g")));
            assertEquals(List.of(), db.read(r -> Messages.from(r, "g", 1, 100)));
            assertEquals(List.of(), members(db, "g"));
            assertRefused(Reason.UNKNOWN_CHAT, () -> db.run(tx -> Groups.leave(tx, DIRECTORY, "g", CAROL, NOW)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aNonOwnerLeavingKeepsTheOwnerAndAStrangerCannotLeave(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB), MAID_C);
            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW));
            assertEquals(ALICE, owner(db, "g"));
            assertEquals(List.of(person(ALICE)), members(db, "g"));
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theLeadLeavingResetsTheSettingToEveryoneAndIsStored(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, MAID_A, person(BOB), MAID_C);
            assertRefused(Reason.LEAD_NOT_A_COMPANION_MEMBER, () -> db.run(tx -> Groups.setResponder(tx, "g", ALICE, Responder.lead("maidB"))));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.setResponder(tx, "g", BOB, Responder.lead("maidC"))));
            db.run(tx -> Groups.setResponder(tx, "g", ALICE, Responder.lead("maidC")));
            assertEquals(Responder.lead("maidC"), db.read(r -> Chats.require(r, "g")).responder());

            // 别的同伴走,设置不动;领头的随主人退群走了,设置回到默认
            db.run(tx -> Groups.remove(tx, DIRECTORY, "g", ALICE, MAID_A, NOW));
            assertEquals(Responder.lead("maidC"), db.read(r -> Chats.require(r, "g")).responder());
            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW));
            assertEquals(Responder.everyone(), db.read(r -> Chats.require(r, "g")).responder());
            assertEquals(Optional.of(Responder.everyone()), db.read(r -> r.queryOne(
                    "SELECT responder, lead_id FROM social_chats WHERE id = ?",
                    x -> new Responder(Responder.Mode.valueOf(x.getString("responder")), x.getString("lead_id")), "g")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removalFollowsWhoMayDoIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", CAROL, person(ALICE), MAID_A, MAID_B, person(BOB), MAID_C);
            // 既不是群主也不是她的主人
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.remove(tx, DIRECTORY, "g", BOB, MAID_A, NOW)));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.remove(tx, DIRECTORY, "g", ALICE, person(BOB), NOW)));
            // 群主不能用"移出"对付自己;不在群里的无从移出
            assertRefused(Reason.INVALID_TARGET, () -> db.run(tx -> Groups.remove(tx, DIRECTORY, "g", CAROL, person(CAROL), NOW)));
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> Groups.remove(tx, DIRECTORY, "g", CAROL, person("dave"), NOW)));

            // 她的主人带她出群:算她自己走;群主请出去:被移出
            db.run(tx -> Groups.remove(tx, DIRECTORY, "g", ALICE, MAID_A, NOW));
            db.run(tx -> Groups.remove(tx, DIRECTORY, "g", CAROL, MAID_B, NOW));
            // 群主移出一个人,他的同伴一起走
            db.run(tx -> Groups.remove(tx, DIRECTORY, "g", CAROL, person(BOB), NOW));
            assertEquals(List.of(person(CAROL), person(ALICE)), members(db, "g"));
            assertEquals(List.of("LEFT:[maidA]", "REMOVED:[maidB]", "REMOVED:[maidC]", "REMOVED:[bob]"),
                    events(db, "g").subList(6, 10));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void transferAndSettingsBelongToTheOwner(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, MAID_A, person(BOB));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.rename(tx, "g", BOB, "mine")));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", BOB, true, NOW)));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.transfer(tx, "g", BOB, BOB, NOW)));
            assertRefused(Reason.INVALID_TARGET, () -> db.run(tx -> Groups.transfer(tx, "g", ALICE, ALICE, NOW)));
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> Groups.transfer(tx, "g", ALICE, CAROL, NOW)));
            // 同伴不是人,不能当群主
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> Groups.transfer(tx, "g", ALICE, "maidA", NOW)));

            db.run(tx -> {
                Groups.rename(tx, "g", ALICE, "Renamed");
                Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW);
                Groups.transfer(tx, "g", ALICE, BOB, NOW);
            });
            Chat chat = db.read(r -> Chats.require(r, "g"));
            assertEquals("Renamed", chat.name());
            assertEquals(BOB, chat.owner());
            assertEquals(true, chat.approval());
            assertEquals("OWNER_CHANGED:[bob]", events(db, "g").get(events(db, "g").size() - 1));
            assertRefused(Reason.NOT_OWNER, () -> db.run(tx -> Groups.dissolve(tx, "g", ALICE)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRefusalRollsTheWholeOperationBack(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            assertRefused(Reason.NOT_A_MEMBER, () -> db.run(tx -> {
                Groups.rename(tx, "g", ALICE, "half done");
                Groups.transfer(tx, "g", ALICE, CAROL, NOW);
            }));
            assertEquals("group g", db.read(r -> Chats.require(r, "g")).name());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void dissolvingDeletesTheGroupWithEverythingInIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            db.run(tx -> Chats.post(tx, "g", person(BOB), "bye", Addressing.mentioning(person(ALICE)), null, NOW));
            db.run(tx -> Groups.dissolve(tx, "g", ALICE));
            assertEquals(Optional.empty(), db.read(r -> Chats.find(r, "g")));
            assertEquals(List.of(), db.read(r -> Messages.from(r, "g", 1, 100)));
            assertEquals(List.of(), db.read(r -> Chats.summaries(r, person(BOB))));
            assertEquals(0L, (long) db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM social_message_parties", x -> x.getLong("n"))).orElseThrow());
        }
    }
}
