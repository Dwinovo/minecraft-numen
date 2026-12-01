package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.social.Messages;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Reason;
import com.dwinovo.numen.api.social.Refusal;
import com.dwinovo.numen.api.social.Social;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联系人这一扇门(两个数据库引擎):她读到的聊天块长什么样、谁叫得醒、读与发怎么动已读、被拒绝时说什么。
 * Steve 是她的主人,Alex 是别人,Hana 是她,Momo 是 Alex 的同伴;她们的短码是 UUID 的前六位。
 */
class ContactsTest {

    private static final UUID STEVE = UUID.fromString("a0a0a0a0-0000-0000-0000-000000000001");
    private static final UUID ALEX = UUID.fromString("b1b1b1b1-0000-0000-0000-000000000002");
    private static final UUID HANA = UUID.fromString("d3d3d3d3-0000-0000-0000-000000000003");
    private static final UUID MOMO = UUID.fromString("c4c4c4c4-0000-0000-0000-000000000004");

    private static final Party SHE = Party.companion(HANA.toString());
    private static final Party HER_FRIEND = Party.companion(MOMO.toString());
    private static final Party ALEX_P = Party.person(ALEX.toString());
    private static final Party STEVE_P = Party.person(STEVE.toString());

    private static final Roster ROSTER = new Roster(Map.of(HANA, STEVE, MOMO, ALEX),
            Map.of(STEVE, "Steve", ALEX, "Alex", HANA, "Hana", MOMO, "Momo"));

    private static final String FOOTER = "Only SendMessage reaches this chat; what you say directly is seen by your owner alone.";

    /** 一次发送叫醒了谁、指着哪条。 */
    private record Pointed(UUID companion, MessageRef message) {
    }

    private Database database;
    private final List<Pointed> pointed = new ArrayList<>();
    private final Mail mail = (tx, companion, message) -> pointed.add(new Pointed(companion, message));
    private final List<Notice> notices = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Notice.Sink sink = notices::add;

    @AfterEach
    void close() throws Exception {
        database.close().get(10, TimeUnit.SECONDS);
    }

    private void open(Engine engine, Path dir) throws Exception {
        database = Database.open(engine.backend(dir), List.of(Social.SCHEMA), Executors.newVirtualThreadPerTaskExecutor())
                .get(10, TimeUnit.SECONDS);
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    /** 失败的原因链里的拒绝。 */
    private static Refusal refusal(CompletableFuture<?> future) {
        ExecutionException failed = assertThrows(ExecutionException.class, () -> future.get(10, TimeUnit.SECONDS));
        return Refusals.in(failed).orElseThrow(() -> new AssertionError("not a refusal: " + failed));
    }

    /** Steve 建的群:Alex、Hana、Momo 依次进来。 */
    private String group() throws Exception {
        String chat = get(Contacts.createGroup(database, ROSTER, sink, STEVE.toString(), "Mining crew"));
        var invite = get(Contacts.request(database, ROSTER, sink, STEVE.toString(), new Action.InviteToGroup(chat, ALEX.toString()))).orElseThrow();
        get(Contacts.accept(database, ROSTER, sink, invite.id(), ALEX.toString()));
        get(Contacts.request(database, ROSTER, sink, STEVE.toString(), new Action.BringCompanion(chat, HANA.toString())));
        get(Contacts.request(database, ROSTER, sink, ALEX.toString(), new Action.BringCompanion(chat, MOMO.toString())));
        return chat;
    }

    /** Hana 与 Momo 结成联系人:Steve 发起,Alex 替 Momo 点头。 */
    private void contacts() throws Exception {
        var request = get(Contacts.request(database, ROSTER, sink, STEVE.toString(), new Action.MakeContacts(SHE, HER_FRIEND))).orElseThrow();
        get(Contacts.accept(database, ROSTER, sink, request.id(), ALEX.toString()));
    }

    private String say(Party who, String to, String text) throws Exception {
        return get(Contacts.send(database, ROSTER, sink, who, null, to, text, false, mail));
    }

    private long lastSeq(String chat) throws Exception {
        return get(database.read(reads -> Chats.find(reads, chat).orElseThrow().lastSeq()));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aGroupBlockNamesWhoSaidEachLineAndWhatTheyAreToHerAndEscapesWhatPeopleWrote(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        String id = Roster.groupId(chat);
        say(STEVE_P, id, "Welcome");
        say(ALEX_P, id, "@Hana mine <b>coal</b> & iron");
        say(HER_FRIEND, id, "I join");

        Contacts.Unfolded unfolded = get(database.read(reads ->
                Contacts.unfold(reads, ROSTER, SHE, new MessageRef(chat, lastSeq(reads, chat)), null)));

        assertEquals("<chat id=\"" + id + "\" name=\"Mining crew\" members=\"player@a0a0a0 (Steve, your owner), "
                + "player@b1b1b1 (Alex), you, player@c4c4c4 (Momo, a companion)\">\n"
                + "(Momo joined)\n"
                + "[player@a0a0a0 (Steve), your owner] Welcome\n"
                + "[player@b1b1b1 (Alex), a person] @Hana mine &lt;b&gt;coal&lt;/b&gt; &amp; iron\n"
                + "[player@c4c4c4 (Momo), a companion] I join\n"
                + "</chat>\n" + FOOTER, unfolded.text());
        assertEquals("Mining crew", unfolded.chatName());
        assertEquals("Momo", unfolded.author());
        // 面板读回来的:哪段聊天、最后那句是谁说的什么(原样,不带转义)、它前面还有几句别人的话
        assertEquals(List.of(new ChatBlock.Heard(id, "Mining crew", "Momo", "I join", 2)), ChatBlock.heard(unfolded.text()));
        assertEquals("@Hana mine <b>coal</b> & iron", ChatBlock.heard(unfolded.text().replace(
                "[player@c4c4c4 (Momo), a companion] I join\n", "")).getFirst().text());
    }

    private static long lastSeq(com.dwinovo.numen.api.db.Reads reads, String chat) {
        return Chats.find(reads, chat).orElseThrow().lastSeq();
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aDirectBlockUsesTheOtherPartysIdentityAsItsIdAndHasNoMembers(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        say(HER_FRIEND, "player@d3d3d3", "Found <diamonds>");

        String chat = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().chat().id()));
        Contacts.Unfolded unfolded = get(database.read(reads ->
                Contacts.unfold(reads, ROSTER, SHE, new MessageRef(chat, lastSeq(reads, chat)), null)));

        assertEquals("<chat id=\"player@c4c4c4\" name=\"Momo\">\n"
                + "[player@c4c4c4 (Momo), a companion] Found &lt;diamonds&gt;\n"
                + "</chat>\n" + FOOTER, unfolded.text());
        assertEquals(List.of(new ChatBlock.Heard("player@c4c4c4", "Momo", "Momo", "Found <diamonds>", 0)),
                ChatBlock.heard(unfolded.text()));
        assertEquals(List.of(), ChatBlock.heard("<query>hello</query>"));
        // 给面板算"主人自己说了什么"时,这一块连同它后面那句固定的话整个不算
        assertEquals("<query>hello</query>", ChatBlock.without("<query>hello</query>" + unfolded.text()));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theRangeStartsAtTheFloorTheCallerGivesOrAtHerReadPositionAndKeepsOnlyTheNewestLines(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        String id = Roster.groupId(chat);
        for (int i = 1; i <= 30; i++) {
            say(ALEX_P, id, "line " + i);
        }
        long last = get(database.read(reads -> lastSeq(reads, chat)));
        MessageRef pointer = new MessageRef(chat, last);

        String fromReadPosition = get(database.read(reads -> Contacts.unfold(reads, ROSTER, SHE, pointer, null))).text();
        String fromFloor = get(database.read(reads -> Contacts.unfold(reads, ROSTER, SHE, pointer, last - 3))).text();

        // 她读到的地方是进群那条事件(3),之后 31 条:四条事件之后是 30 句话,只有最新的 24 句
        List<String> lines = fromReadPosition.lines().toList();
        assertEquals("(7 earlier unread messages are not shown; ReadMessages with before=" + (last - 23) + " shows them.)", lines.get(1));
        assertEquals("[player@b1b1b1 (Alex), a person] line 7", lines.get(2));
        assertEquals("[player@b1b1b1 (Alex), a person] line 30", lines.get(lines.size() - 3));
        assertEquals(24, lines.stream().filter(line -> line.startsWith("[player@")).count());
        assertEquals(List.of("[player@b1b1b1 (Alex), a person] line 28", "[player@b1b1b1 (Alex), a person] line 29",
                        "[player@b1b1b1 (Alex), a person] line 30"),
                fromFloor.lines().filter(line -> line.startsWith("[player@")).toList());
        assertFalse(fromFloor.contains("not shown"));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void linesSheAlreadyReadWithReadMessagesAreNotShownAgainByALaterPointer(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        for (int i = 1; i <= 4; i++) {
            say(HER_FRIEND, "player@d3d3d3", "word " + i);
        }
        get(Contacts.read(database, ROSTER, sink, SHE, "player@c4c4c4", null, 3));   // 读到第 3 条
        String chat = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().chat().id()));

        // 前一条指针指着第 1 条:起点取它与她读到的地方里大的,所以只剩第 4 条
        String text = get(database.read(reads -> Contacts.unfold(reads, ROSTER, SHE, new MessageRef(chat, 4), 1L))).text();

        assertEquals(List.of("[player@c4c4c4 (Momo), a companion] word 4"), text.lines().filter(line -> line.startsWith("[player@")).toList());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void readingReturnsWhatSheHasNotReadMarksItReadAndPagesBackwardsWithNumbers(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        for (int i = 1; i <= 5; i++) {
            say(HER_FRIEND, "player@d3d3d3", "word " + i);
        }

        String first = get(Contacts.read(database, ROSTER, sink, SHE, "player@c4c4c4", null, 3));
        String second = get(Contacts.read(database, ROSTER, sink, SHE, "player@c4c4c4", null, 3));
        String nothing = get(Contacts.read(database, ROSTER, sink, SHE, "player@c4c4c4", null, 3));
        String earlier = get(Contacts.read(database, ROSTER, sink, SHE, "player@c4c4c4", 3L, 2));

        assertEquals("<chat id=\"player@c4c4c4\" name=\"Momo\">\n"
                + "#1 [player@c4c4c4 (Momo), a companion] word 1\n"
                + "#2 [player@c4c4c4 (Momo), a companion] word 2\n"
                + "#3 [player@c4c4c4 (Momo), a companion] word 3\n"
                + "(2 more messages follow; call ReadMessages again to read on.)\n"
                + "</chat>\n" + FOOTER, first);
        assertTrue(second.contains("#4 [") && second.contains("#5 [") && !second.contains("more message"), second);
        assertEquals("No unread messages in player@c4c4c4.", nothing);
        assertTrue(earlier.contains("#1 [") && earlier.contains("#2 [") && !earlier.contains("#3"), earlier);
        long unread = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().unread()));
        assertEquals(0, unread);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void sendingPointsEveryCompanionItWakesAndOnlyThoseAndSaysSo(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        String id = Roster.groupId(chat);

        String quiet = get(Contacts.send(database, ROSTER, sink, SHE, null, id, "anyone there?", false, mail));
        String addressed = get(Contacts.send(database, ROSTER, sink, SHE, null, id, "@momo come here", false, mail));
        String everyone = get(Contacts.send(database, ROSTER, sink, SHE, null, id, "all hands", true, mail));

        assertEquals("Sent to " + id + " \"Mining crew\". No companion was woken: write @Name in a group to address a companion.", quiet);
        assertEquals("Sent to " + id + " \"Mining crew\". Waking player@c4c4c4 (Momo).", addressed);
        assertEquals(addressed, everyone, "everyone wakes the one companion who is not her");
        assertEquals(List.of(MOMO, MOMO), pointed.stream().map(Pointed::companion).toList());
        assertEquals(pointed.get(0).message().seq() + 1, pointed.get(1).message().seq());
        assertEquals(chat, pointed.get(1).message().chat());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aTypedIdThatIsNotHerContactIsRefusedWithWhatToDoNext(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();

        Refusal unknown = refusal(Contacts.send(database, ROSTER, sink, SHE, null, "player@ffffff", "hi", false, mail));
        Refusal everyone = refusal(Contacts.send(database, ROSTER, sink, SHE, null, "player@c4c4c4", "hi", true, mail));

        assertEquals(Reason.UNKNOWN_CHAT, unknown.reason());
        assertEquals("\"player@ffffff\" is not one of your contacts. ListContacts shows them.", Refusals.say(unknown, "player@ffffff"));
        assertEquals(Reason.NOT_A_GROUP, everyone.reason());
        assertTrue(pointed.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aMessageAndItsPointersAreOneTransactionSoAFailedPointerLeavesNoMessage(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        Mail failing = (tx, companion, message) -> {
            throw new IllegalStateException("the queue is full");
        };

        assertThrows(ExecutionException.class,
                () -> get(Contacts.send(database, ROSTER, sink, SHE, null, "player@c4c4c4", "never stored", false, failing)));

        String chat = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().chat().id()));
        assertEquals(0, lastSeqOf(chat));
    }

    private long lastSeqOf(String chat) throws Exception {
        return get(database.read(reads -> Messages.from(reads, chat, 1, 10).size()));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anExchangeBetweenCompanionsStopsAtTheRelayLimitAndAPersonStartsItOverAtZero(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        MessageRef origin = null;
        Party speaker = SHE;
        String[] to = {"player@c4c4c4", "player@d3d3d3"};
        int sent = 0;
        while (true) {
            CompletableFuture<String> turn = Contacts.send(database, ROSTER, sink, speaker, origin, to[sent % 2], "ping " + sent, false, mail);
            if (sent == com.dwinovo.numen.api.social.Relay.LIMIT) {
                Refusal stopped = refusal(turn);
                assertEquals(Reason.RELAY_LIMIT_REACHED, stopped.reason());
                assertEquals("This exchange has gone several messages between companions without a person. "
                        + "It stops here: tell your owner what is going on.", Refusals.say(stopped, to[sent % 2]));
                break;
            }
            get(turn);
            Pointed woke = pointed.getLast();
            origin = woke.message();
            speaker = Party.companion(woke.companion().toString());
            sent++;
        }

        String chat = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().chat().id()));
        List<Integer> relays = get(database.read(reads -> Messages.from(reads, chat, 1, 20).stream()
                .map(message -> ((Message.Said) message).relay()).toList()));
        assertEquals(List.of(0, 1, 2, 3, 4, 5), relays, "every message of the exchange carries one more than the one that woke her");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theUnreadChatCountLeavesOutTheChatsWithAPointerWaiting(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        String direct = get(database.read(reads -> Chats.summaries(reads, SHE).getFirst().chat().id()));
        String group = group();
        say(HER_FRIEND, "player@d3d3d3", "to her directly");
        say(ALEX_P, Roster.groupId(group), "to the group");

        int all = get(database.read(reads -> Contacts.unreadChats(reads, SHE, List.of())));
        int waiting = get(database.read(reads -> Contacts.unreadChats(reads, SHE, List.of(direct))));

        assertEquals(2, all);
        assertEquals(1, waiting);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theListLinesSayWhatEachContactIsAndHowManyAreUnread(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        assertEquals("You have no contacts yet. Only your owner adds contacts and puts you in groups.",
                get(Contacts.list(database, ROSTER, SHE)));
        contacts();
        String group = group();
        say(HER_FRIEND, "player@d3d3d3", "hey");

        List<String> lines = get(Contacts.list(database, ROSTER, SHE)).lines().toList();

        assertEquals(2, lines.size());
        assertTrue(lines.contains("player@c4c4c4: companion \"Momo\", 1 unread"), lines.toString());
        assertTrue(lines.contains(Roster.groupId(group) + ": group \"Mining crew\", members player@a0a0a0 (Steve, your owner), "
                + "player@b1b1b1 (Alex), you, player@c4c4c4 (Momo, a companion), 0 unread"), lines.toString());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPointerWhoseChatIsGoneIsStillAnEntryWithWordsInIt(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);

        Contacts.Unfolded gone = get(database.read(reads -> Contacts.unfold(reads, ROSTER, SHE, new MessageRef(UUID.randomUUID().toString(), 3), null)));

        assertEquals("(a message arrived, but that chat no longer exists or you are no longer in it)", gone.text());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRefusedOperationAnnouncesNothingAndAPendingInviteOnlyChangesTheRequests(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        notices.clear();

        refusal(Contacts.dissolve(database, ROSTER, sink, chat, ALEX.toString()));
        assertEquals(List.of(), notices, "a refusal rolls back, and what rolled back is not announced");

        var invite = get(Contacts.request(database, ROSTER, sink, STEVE.toString(), new Action.InviteToGroup(chat, UUID.randomUUID().toString())));
        assertTrue(invite.isPresent());
        assertEquals(1, notices.size());
        assertTrue(notices.getFirst() instanceof Notice.RequestsChanged);
        assertEquals(java.util.Set.of(STEVE_P, Party.person(invite.get().action().subject().id())), notices.getFirst().concerned());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void leavingAGroupAnnouncesTheChangeToBeforeAndAfterAndTheEventToTheOnesLeft(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        notices.clear();

        get(Contacts.leave(database, ROSTER, sink, chat, ALEX.toString()));

        Notice.ChatChanged changed = (Notice.ChatChanged) notices.get(0);
        assertEquals(chat, changed.chat());
        assertEquals(java.util.Set.of(ALEX_P, STEVE_P), changed.concerned(), "those who could see it: Alex and Steve (Momo and Hana are theirs)");
        List<Notice.Posted> posted = notices.stream().skip(1).map(Notice.Posted.class::cast).toList();
        assertEquals(List.of(Message.Code.LEFT, Message.Code.LEFT), posted.stream()
                .map(notice -> ((Message.Event) notice.message()).code()).toList(), "Momo goes with Alex");
        assertFalse(posted.getFirst().concerned().contains(ALEX_P), "he does not hear that he is gone");
        assertTrue(posted.getFirst().concerned().contains(STEVE_P));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void postingAnnouncesTheMessageToItsMembersAndReadingAnnouncesOnlyWhenThePositionMoves(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        contacts();
        String id = "player@c4c4c4";
        notices.clear();

        say(SHE, id, "one");
        say(SHE, id, "two");
        Notice.Posted posted = (Notice.Posted) notices.get(0);
        assertEquals(java.util.Set.of(SHE, HER_FRIEND), posted.concerned());
        assertEquals(1, posted.message().seq());

        notices.clear();
        get(Contacts.read(database, ROSTER, sink, HER_FRIEND, "player@d3d3d3", null, 5));
        get(Contacts.read(database, ROSTER, sink, HER_FRIEND, "player@d3d3d3", null, 5));

        assertEquals(1, notices.size(), "the second read moved nothing");
        Notice.ReadMoved moved = (Notice.ReadMoved) notices.getFirst();
        assertEquals(HER_FRIEND, moved.party());
        assertEquals(2, moved.seq());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPersonSeesTheirOwnChatsAndTheOnesTheirCompanionsAreIn(Engine engine, @TempDir Path dir) throws Exception {
        open(engine, dir);
        String chat = group();
        contacts();

        List<Contacts.Listed> steve = get(Contacts.chatsOf(database, ROSTER, STEVE.toString()));
        List<Contacts.Listed> alex = get(Contacts.chatsOf(database, ROSTER, ALEX.toString()));

        assertEquals(2, steve.size());
        assertTrue(steve.stream().allMatch(listed -> listed.through().contains(HANA.toString()) || listed.member()));
        Contacts.Listed direct = steve.stream().filter(listed -> !listed.member()).findFirst().orElseThrow();
        assertEquals(List.of(HANA.toString()), direct.through());
        assertEquals(0, direct.unread());
        assertTrue(alex.stream().anyMatch(listed -> listed.chat().id().equals(chat) && listed.member()));
    }
}
