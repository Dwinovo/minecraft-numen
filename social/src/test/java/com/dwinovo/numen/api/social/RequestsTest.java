package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.social.Action.BringCompanion;
import com.dwinovo.numen.api.social.Action.InviteToGroup;
import com.dwinovo.numen.api.social.Action.MakeContacts;
import com.dwinovo.numen.api.social.Consent.Side;
import com.dwinovo.numen.api.social.Requests.Request;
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

/** 申请的几道同意:每个动作各自的链,同一个主人再点一次,群的审批,重复与已成真的。 */
class RequestsTest {

    private static Optional<Request> open(TestDb db, String id, String initiator, Action action) throws Exception {
        return db.write(tx -> Requests.open(tx, DIRECTORY, id, initiator, action, NOW));
    }

    private static Optional<Request> accept(TestDb db, String id, String person) throws Exception {
        return db.write(tx -> Requests.accept(tx, DIRECTORY, id, person, NOW));
    }

    private static boolean isMember(TestDb db, String chat, Party party) throws Exception {
        return db.read(r -> Chats.isMember(r, chat, party));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void contactsBetweenTwoOfOneOwnersCompanionsStillNeedTheOwnerOnce(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            Request pending = open(db, "r1", ALICE, new MakeContacts(MAID_A, MAID_B)).orElseThrow();
            assertEquals(List.of(Side.of(MAID_B)), pending.remaining());
            assertEquals(Optional.empty(), db.read(r -> Chats.direct(r, MAID_A, MAID_B)));
            assertEquals(List.of(pending), db.read(r -> Requests.awaiting(r, DIRECTORY, ALICE)));

            assertEquals(Optional.empty(), accept(db, "r1", ALICE));
            assertEquals(Optional.of("r1"), db.read(r -> Chats.direct(r, MAID_B, MAID_A)));
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "r1")));
            assertEquals(List.of(), db.read(r -> Requests.awaiting(r, DIRECTORY, ALICE)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void contactsWithAPersonAreDecidedByThatPersonAndWithAnotherOwnersCompanionByItsOwner(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            assertEquals(List.of(Side.of(person(CAROL))), open(db, "r1", ALICE, new MakeContacts(MAID_A, person(CAROL))).orElseThrow().remaining());
            assertEquals(List.of(Side.of(MAID_C)), open(db, "r2", ALICE, new MakeContacts(MAID_B, MAID_C)).orElseThrow().remaining());

            assertRefused(Reason.NOT_A_DECIDER, () -> accept(db, "r1", ALICE));
            assertRefused(Reason.NOT_A_DECIDER, () -> accept(db, "r2", CAROL));
            accept(db, "r1", CAROL);
            accept(db, "r2", BOB);
            assertTrue(db.read(r -> Chats.direct(r, MAID_A, person(CAROL))).isPresent());
            assertTrue(db.read(r -> Chats.direct(r, MAID_C, MAID_B)).isPresent());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void contactsAreRefusedWhenNotAllowedOrAlreadyTrueOrAlreadyWaiting(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            // 只有同伴的主人能替她发起;两个人之间不能做联系人;不存在的同伴问不出主人
            assertRefused(Reason.NOT_COMPANION_OWNER, () -> open(db, "x", BOB, new MakeContacts(MAID_A, MAID_C)));
            assertRefused(Reason.INVALID_PAIR, () -> open(db, "x", ALICE, new MakeContacts(person(ALICE), person(BOB))));
            assertRefused(Reason.INVALID_PAIR, () -> open(db, "x", ALICE, new MakeContacts(MAID_A, MAID_A)));
            assertRefused(Reason.UNKNOWN_COMPANION, () -> open(db, "x", ALICE, new MakeContacts(MAID_A, Party.companion("ghost"))));

            open(db, "r1", ALICE, new MakeContacts(MAID_A, MAID_C));
            assertRefused(Reason.ALREADY_PENDING, () -> open(db, "r2", ALICE, new MakeContacts(MAID_A, MAID_C)));
            // 对面的主人反过来发起,是同一件事
            assertRefused(Reason.ALREADY_PENDING, () -> open(db, "r2", BOB, new MakeContacts(MAID_C, MAID_A)));
            assertRefused(Reason.ID_TAKEN, () -> open(db, "r1", ALICE, new MakeContacts(MAID_B, MAID_C)));

            accept(db, "r1", BOB);
            assertRefused(Reason.ALREADY_CONTACTS, () -> open(db, "r3", BOB, new MakeContacts(MAID_C, MAID_A)));
            assertRefused(Reason.ID_TAKEN, () -> open(db, "r1", ALICE, new MakeContacts(MAID_B, MAID_C)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void declineByTheDeciderAndCancelByTheInitiatorRemoveTheRequest(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            open(db, "r1", ALICE, new MakeContacts(MAID_A, MAID_C));
            assertRefused(Reason.NOT_A_DECIDER, () -> db.run(tx -> Requests.decline(tx, DIRECTORY, "r1", ALICE)));
            assertRefused(Reason.NOT_INITIATOR, () -> db.run(tx -> Requests.cancel(tx, "r1", BOB)));
            db.run(tx -> Requests.decline(tx, DIRECTORY, "r1", BOB));
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "r1")));

            open(db, "r2", ALICE, new MakeContacts(MAID_A, MAID_C));
            db.run(tx -> Requests.cancel(tx, "r2", ALICE));
            assertEquals(List.of(), db.read(r -> Requests.initiatedBy(r, ALICE)));
            assertRefused(Reason.UNKNOWN_REQUEST, () -> accept(db, "r2", BOB));
            assertEquals(Optional.empty(), db.read(r -> Chats.direct(r, MAID_A, MAID_C)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void invitingAPersonNeedsTheInviteeAndWithApprovalTheOwnerUnlessTheOwnerInvites(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            // 不要审批:被拉的人点头就进
            assertEquals(List.of(Side.of(person(CAROL))), open(db, "i1", BOB, new InviteToGroup("g", CAROL)).orElseThrow().remaining());
            accept(db, "i1", CAROL);
            assertTrue(isMember(db, "g", person(CAROL)));

            assertRefused(Reason.NOT_A_MEMBER, () -> open(db, "x", "dave", new InviteToGroup("g", "erin")));
            assertRefused(Reason.ALREADY_A_MEMBER, () -> open(db, "x", BOB, new InviteToGroup("g", CAROL)));

            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            // 开了审批,群主自己拉:群主这一边算他点过了,只剩被拉的人
            assertEquals(List.of(Side.of(person("dave"))), open(db, "i2", ALICE, new InviteToGroup("g", "dave")).orElseThrow().remaining());
            // 别人拉:被拉的人与群主都要点头,各点各的,点完才进
            assertEquals(List.of(Side.of(person("erin")), Side.group("g")),
                    open(db, "i3", BOB, new InviteToGroup("g", "erin")).orElseThrow().remaining());
            assertEquals(List.of(Side.group("g")), accept(db, "i3", "erin").orElseThrow().remaining());
            assertFalse(isMember(db, "g", person("erin")));
            assertRefused(Reason.NOT_A_DECIDER, () -> accept(db, "i3", BOB));
            accept(db, "i3", ALICE);
            assertTrue(isMember(db, "g", person("erin")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theGroupSideFollowsTheOwnerAtTheTimeNotAtOpening(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            open(db, "i1", BOB, new InviteToGroup("g", CAROL));
            accept(db, "i1", CAROL);
            assertEquals(1, db.read(r -> Requests.awaiting(r, DIRECTORY, ALICE)).size());

            db.run(tx -> Groups.transfer(tx, "g", ALICE, BOB, NOW));
            assertEquals(List.of(), db.read(r -> Requests.awaiting(r, DIRECTORY, ALICE)));
            assertRefused(Reason.NOT_A_DECIDER, () -> accept(db, "i1", ALICE));
            accept(db, "i1", BOB);
            assertTrue(isMember(db, "g", person(CAROL)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void bringingACompanionIsImmediateWithoutApprovalAndNeedsTheGroupOwnerWithIt(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            assertEquals(Optional.empty(), open(db, "b1", ALICE, new BringCompanion("g", "maidA")));
            assertTrue(isMember(db, "g", MAID_A));

            // 只有她的主人能带,而且他自己得在群里
            assertRefused(Reason.NOT_COMPANION_OWNER, () -> open(db, "x", ALICE, new BringCompanion("g", "maidC")));
            assertRefused(Reason.ALREADY_A_MEMBER, () -> open(db, "x", ALICE, new BringCompanion("g", "maidA")));
            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW));
            assertRefused(Reason.OWNER_NOT_A_MEMBER, () -> open(db, "x", BOB, new BringCompanion("g", "maidC")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void bringingWithApprovalStillAsksTheGroupOwnerEvenWhenItIsTheSamePerson(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            // 主人就是群主:替同伴点过了,群这一边他再点一次
            assertEquals(List.of(Side.group("g")), open(db, "b1", ALICE, new BringCompanion("g", "maidA")).orElseThrow().remaining());
            assertFalse(isMember(db, "g", MAID_A));
            accept(db, "b1", ALICE);
            assertTrue(isMember(db, "g", MAID_A));

            // 主人不是群主:同样只剩群这一边,由群主点
            open(db, "b2", BOB, new BringCompanion("g", "maidC"));
            assertRefused(Reason.NOT_A_DECIDER, () -> accept(db, "b2", BOB));
            accept(db, "b2", ALICE);
            assertTrue(isMember(db, "g", MAID_C));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRequestThatCannotBeAppliedAnyMoreRollsTheAcceptanceBackAndStaysDeclinable(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            open(db, "i1", ALICE, new InviteToGroup("g", CAROL));
            // 被拉的人在这期间已经另外进了群
            db.run(tx -> Groups.admit(tx, DIRECTORY, "g", person(CAROL), NOW));
            assertRefused(Reason.ALREADY_A_MEMBER, () -> accept(db, "i1", CAROL));
            assertEquals(1, db.read(r -> Requests.get(r, "i1")).orElseThrow().remaining().size());
            db.run(tx -> Requests.decline(tx, DIRECTORY, "i1", CAROL));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void requestsOfAGroupDieWithItAndAnInitiatorsDieWhenTheyLeave(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            open(db, "i1", BOB, new InviteToGroup("g", CAROL));
            open(db, "i2", ALICE, new InviteToGroup("g", "dave"));
            db.run(tx -> Groups.leave(tx, DIRECTORY, "g", BOB, NOW));
            assertEquals(List.of("i2"), db.read(r -> Requests.awaiting(r, DIRECTORY, "dave")).stream().map(Request::id).toList());
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "i1")));

            db.run(tx -> Groups.dissolve(tx, "g", ALICE));
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "i2")));
            assertEquals(0L, (long) db.read(r -> r.queryOne("SELECT COUNT(*) AS n FROM social_request_consents", x -> x.getLong("n"))).orElseThrow());
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void turningApprovalOffAppliesARequestThatOnlyLackedTheGroupSide(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            open(db, "i1", BOB, new InviteToGroup("g", CAROL));
            accept(db, "i1", CAROL);
            open(db, "b1", ALICE, new BringCompanion("g", "maidA"));
            // 第三条:被拉的人还没点头,关审批也不该成
            open(db, "i2", BOB, new InviteToGroup("g", "dave"));

            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, false, NOW));
            assertTrue(isMember(db, "g", person(CAROL)));
            assertTrue(isMember(db, "g", MAID_A));
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "i1")));
            assertEquals(Optional.empty(), db.read(r -> Requests.get(r, "b1")));
            assertEquals(List.of(Side.of(person("dave"))), db.read(r -> Requests.get(r, "i2")).orElseThrow().remaining());
            assertFalse(isMember(db, "g", person("dave")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void turningApprovalOnAfterAnInviteWasOpenedMakesTheOwnersAcceptanceNecessary(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            assertEquals(List.of(Side.of(person(CAROL))), open(db, "i1", BOB, new InviteToGroup("g", CAROL)).orElseThrow().remaining());
            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            assertEquals(List.of(Side.of(person(CAROL)), Side.group("g")), db.read(r -> Requests.get(r, "i1")).orElseThrow().remaining());
            accept(db, "i1", CAROL);
            assertFalse(isMember(db, "g", person(CAROL)));
            accept(db, "i1", ALICE);
            assertTrue(isMember(db, "g", person(CAROL)));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aConsentTheOldOwnerGaveStaysGivenAfterATransfer(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, Social.SCHEMA)) {
            group(db, "g", ALICE, person(BOB));
            db.run(tx -> Groups.setApproval(tx, DIRECTORY, "g", ALICE, true, NOW));
            open(db, "i1", BOB, new InviteToGroup("g", CAROL));
            accept(db, "i1", ALICE);
            db.run(tx -> Groups.transfer(tx, "g", ALICE, BOB, NOW));
            assertEquals(List.of(Side.of(person(CAROL))), db.read(r -> Requests.get(r, "i1")).orElseThrow().remaining());
            accept(db, "i1", CAROL);
            assertTrue(isMember(db, "g", person(CAROL)));
        }
    }
}
