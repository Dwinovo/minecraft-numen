package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Reply;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.social.Messages;
import com.dwinovo.numen.api.social.Party;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联系人经座位:发一条消息是一个事务(消息加每只被叫醒的同伴队列里的指针),指针在交给大脑的两处展开成她读到的聊天记录,
 * 大脑消化指针时她的已读在同一个事务里往前走,服务端据此记着她这一轮是被哪条消息叫醒的。客户端与服务端经进程内的管道说话。
 * Steve 是主人,Hana 与 Momo 是他的两只同伴,Alex 是另一个人。
 */
class ContactSeatTest {

    private static final UUID STEVE = UUID.fromString("a0a0a0a0-0000-0000-0000-000000000001");
    private static final UUID ALEX = UUID.fromString("b1b1b1b1-0000-0000-0000-000000000002");
    private static final UUID HANA = UUID.fromString("d3d3d3d3-0000-0000-0000-000000000003");
    private static final UUID MOMO = UUID.fromString("c4c4c4c4-0000-0000-0000-000000000004");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatPipe steve;
    private SeatPipe alex;
    private final List<SeatEvent> arrivedAtMomo = new CopyOnWriteArrayList<>();
    private final List<Integer> unreadAtMomo = new CopyOnWriteArrayList<>();
    private final List<String> working = new CopyOnWriteArrayList<>();

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HANA, STEVE).createdBy(MOMO, STEVE);
        world.names.put(STEVE, "Steve");
        world.names.put(ALEX, "Alex");
        world.names.put(HANA, "Hana");
        world.names.put(MOMO, "Momo");
        seats = new Seats(world, THREADS);
        steve = SeatPipe.connect(seats, STEVE, Runnable::run, THREADS);
        alex = SeatPipe.connect(seats, ALEX, Runnable::run, THREADS);
        steve.client().onEvent(event -> {
            if (event.companion().equals(MOMO)) {
                arrivedAtMomo.add(event);
            }
        });
        steve.client().onUnread((companion, count) -> {
            if (companion.equals(MOMO)) {
                unreadAtMomo.add(count);
            }
        });
        alex.client().onWorking((companion, chat, on) -> working.add(companion + " " + chat + " " + on));
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + 10_000_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("it did not happen in ten seconds");
            }
            Thread.sleep(2);
        }
    }

    private Roster roster() {
        return world.roster(java.util.Set.of());
    }

    private String directChat() throws Exception {
        var request = get(Contacts.request(world.database(), roster(), seats.notices(), STEVE.toString(),
                new Action.MakeContacts(Party.companion(HANA.toString()), Party.companion(MOMO.toString())))).orElseThrow();
        get(Contacts.accept(world.database(), roster(), seats.notices(), request.id(), STEVE.toString()));
        return world.read(reads -> Chats.summaries(reads, Party.companion(HANA.toString())).getFirst().chat().id());
    }

    /** Steve 的群,Alex、Hana、Momo 在里面。 */
    private String group() throws Exception {
        String chat = get(Contacts.createGroup(world.database(), roster(), seats.notices(), STEVE.toString(), "Mining crew"));
        var invite = get(Contacts.request(world.database(), roster(), seats.notices(), STEVE.toString(),
                new Action.InviteToGroup(chat, ALEX.toString()))).orElseThrow();
        get(Contacts.accept(world.database(), roster(), seats.notices(), invite.id(), ALEX.toString()));
        get(Contacts.request(world.database(), roster(), seats.notices(), STEVE.toString(), new Action.BringCompanion(chat, HANA.toString())));
        get(Contacts.request(world.database(), roster(), seats.notices(), STEVE.toString(), new Action.BringCompanion(chat, MOMO.toString())));
        return chat;
    }

    private static List<JsonObject> row(String said) {
        return new Rows.Writer("t").write(new ConvoState.Msg.User("<query>" + said + "</query>"), Rows.Stamp.NONE);
    }

    private long readSeq(UUID companion, String chat) {
        return world.read(reads -> Chats.members(reads, chat).stream()
                .filter(member -> member.party().equals(Party.companion(companion.toString()))).map(Member::readSeq).findFirst().orElseThrow());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aSentMessageAndThePointerForTheOneItWakesAreStoredTogetherAndTheTextIsNotCopiedIntoTheQueue(Engine engine) throws Exception {
        wire(engine);
        String chat = directChat();
        get(steve.client().open(HANA));
        get(steve.client().open(MOMO));

        Reply sent = get(steve.client().sendMessage(HANA, "player@c4c4c4", "found <iron>", false));

        assertEquals("Sent to player@c4c4c4 (Momo). Waking player@c4c4c4 (Momo).", sent.text());
        assertFalse(sent.refused());
        List<SeatEvent> queued = world.read(reads -> HerQueue.snapshot(reads, MOMO));
        assertEquals(1, queued.size());
        assertEquals(EventTypes.MESSAGE, queued.getFirst().type());
        assertEquals("", queued.getFirst().text(), "the queue holds a pointer, not the words");
        assertEquals(new MessageRef(chat, 1), queued.getFirst().message().ref());
        assertTrue(queued.getFirst().entry().urgent(), "the sender marks a message that wakes her urgent");
        assertEquals(List.of("found <iron>"), world.read(reads -> Messages.from(reads, chat, 1, 5).stream()
                .map(message -> ((Message.Said) message).text()).toList()));
        await(() -> arrivedAtMomo.size() == 1);
        assertEquals("<chat id=\"player@d3d3d3\" name=\"Hana\">\n[player@d3d3d3 (Hana), a companion] found &lt;iron&gt;\n</chat>\n"
                + "Only SendMessage reaches this chat; what you say directly is seen by your owner alone.",
                arrivedAtMomo.getFirst().text());
        assertEquals("Hana", arrivedAtMomo.getFirst().message().author());
        assertEquals("Hana", arrivedAtMomo.getFirst().message().chatName());
        assertEquals(List.of(0), unreadAtMomo, "the chat that has a pointer waiting is not counted as one with unread messages");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void ifTheTransactionFailsAfterThePointerWasStoredNeitherTheMessageNorThePointerIsLeft(Engine engine) throws Exception {
        wire(engine);
        String chat = directChat();
        get(steve.client().open(MOMO));
        Roster roster = roster();
        com.dwinovo.numen.api.contact.Mail pointThenFail = (tx, woken, message) -> {
            seats.storeIn(tx, woken, List.of(SeatEvent.ofMessage(woken, 0,
                    new EventQueue.Entry(EventTypes.MESSAGE, "", 1L, true), message, 1, 1)), roster);
            throw new IllegalStateException("the second step failed");
        };

        CompletableFuture<String> sent = Contacts.send(world.database(), roster, seats.notices(), Party.companion(HANA.toString()), null,
                "player@c4c4c4", "never delivered", false, pointThenFail);

        org.junit.jupiter.api.Assertions.assertThrows(java.util.concurrent.ExecutionException.class, () -> sent.get(10, TimeUnit.SECONDS));
        assertEquals(List.of(), world.read(reads -> HerQueue.snapshot(reads, MOMO)), "no pointer");
        assertEquals(List.of(), world.read(reads -> Messages.from(reads, chat, 1, 10)), "no message");
        assertEquals(List.of(), arrivedAtMomo, "and nothing was sent to her seat");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theSeatSnapshotUnfoldsEachPointerFromWhereTheOneBeforeItLeftOff(Engine engine) throws Exception {
        wire(engine);
        directChat();
        get(steve.client().open(HANA));
        get(steve.client().open(MOMO));
        get(steve.client().sendMessage(HANA, "player@c4c4c4", "first", false));
        get(steve.client().sendMessage(HANA, "player@c4c4c4", "second", false));

        Opened opened = get(steve.client().open(MOMO));

        assertEquals(2, opened.queue().size());
        assertTrue(opened.queue().get(0).text().contains("first") && opened.queue().get(0).text().contains("second") == false);
        assertFalse(opened.queue().get(1).text().contains("first"), "the second block starts after the first");
        assertTrue(opened.queue().get(1).text().contains("second"));
        assertEquals(0, opened.unreadContacts());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void consumingAPointerMovesHerReadPositionInTheSameStepAndOtherEntriesLeaveItAlone(Engine engine) throws Exception {
        wire(engine);
        String chat = directChat();
        Opened opened = get(steve.client().open(MOMO));
        get(steve.client().open(HANA));
        get(steve.client().sendMessage(HANA, "player@c4c4c4", "one", false));
        get(steve.client().sendMessage(HANA, "player@c4c4c4", "two", false));
        assertEquals(0, readSeq(MOMO, chat));

        steve.client().appendRows(MOMO, opened.conversation().conversation(), row("seen one"), List.of(1L));
        get(steve.client().open(MOMO));   // 排在前面的写之后
        assertEquals(1, readSeq(MOMO, chat), "the first pointer was consumed with its row");

        steve.client().consume(MOMO, List.of(2L));
        get(steve.client().open(MOMO));
        assertEquals(2, readSeq(MOMO, chat), "an entry that leaves without a row counts as read too");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theUnreadCountOfAnEventCountsTheChatsWithUnreadWordsAndNotTheOnesWithAPointerWaiting(Engine engine) throws Exception {
        wire(engine);
        directChat();
        String group = group();
        get(steve.client().open(HANA));
        get(steve.client().open(MOMO));
        // Hana 在群里说话,没点名:Momo 在群里有未读,但没有被叫醒
        get(steve.client().sendMessage(HANA, Roster.groupId(group), "anyone?", false));
        // Hana 直接给 Momo 发:Momo 被叫醒,那一段有指针等着
        get(steve.client().sendMessage(HANA, "player@c4c4c4", "ping", false));

        await(() -> arrivedAtMomo.size() == 1);
        assertEquals(List.of(1), unreadAtMomo);
        assertEquals(1, get(steve.client().open(MOMO)).unreadContacts());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void whatStartedHerTurnIsTheFirstEntryTheWriteConsumedThatWakesHerAndTheGroupIsToldWhileItLasts(Engine engine) throws Exception {
        wire(engine);
        String group = group();
        Opened opened = get(steve.client().open(MOMO));
        get(steve.client().open(HANA));
        get(steve.client().sendMessage(HANA, Roster.groupId(group), "@Momo dig here", false));
        await(() -> arrivedAtMomo.size() == 1);

        steve.client().appendRows(MOMO, opened.conversation().conversation(), row("woke"), List.of(1L));
        await(() -> working.size() == 1);
        assertEquals(List.of(MOMO + " " + group + " true"), working);

        // 她在这一轮里回话:接力数是那条同伴的话加一
        get(steve.client().sendMessage(MOMO, Roster.groupId(group), "on it", false));
        assertEquals(List.of(0, 1), world.read(reads -> Messages.from(reads, group, 1, 20).stream()
                .filter(Message.Said.class::isInstance).map(message -> ((Message.Said) message).relay()).toList()));

        steve.client().runEnded(MOMO, 1, "DONE", "");
        await(() -> working.size() == 2);
        assertEquals(MOMO + " " + group + " false", working.get(1));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anOwnersWordsAsTheFirstWakingEntryMeanTheTurnHasNoMessageBehindIt(Engine engine) throws Exception {
        wire(engine);
        String group = group();
        Opened opened = get(steve.client().open(MOMO));
        get(steve.client().open(HANA));
        get(steve.client().sendMessage(HANA, Roster.groupId(group), "@Momo dig here", false));
        await(() -> arrivedAtMomo.size() == 1);
        steve.client().appendRows(MOMO, opened.conversation().conversation(), row("woke"), List.of(1L));
        await(() -> working.size() == 1);

        get(steve.client().pushQueue(MOMO, List.of(new EventQueue.Entry(EventTypes.QUERY, "<query>stop</query>", 9L, false))));
        await(() -> arrivedAtMomo.size() == 2);
        steve.client().appendRows(MOMO, opened.conversation().conversation(), row("owner"), List.of(2L));

        await(() -> working.size() == 2);
        assertEquals(MOMO + " " + group + " false", working.get(1));
        get(steve.client().sendMessage(MOMO, Roster.groupId(group), "ok", false));
        assertEquals(List.of(0, 0), world.read(reads -> Messages.from(reads, group, 1, 20).stream()
                .filter(Message.Said.class::isInstance).map(message -> ((Message.Said) message).relay()).toList()));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aRefusalComesBackAsAnEnglishAnswerAndAStrangersIdIsNotAContact(Engine engine) throws Exception {
        wire(engine);
        directChat();
        get(steve.client().open(HANA));

        Reply refused = get(steve.client().sendMessage(HANA, "player@ffffff", "hi", false));
        Reply listed = get(steve.client().listContacts(HANA));
        Reply read = get(steve.client().readMessages(HANA, "player@c4c4c4", null, 10));

        assertTrue(refused.refused());
        assertEquals("\"player@ffffff\" is not one of your contacts. ListContacts shows them.", refused.text());
        assertEquals("player@c4c4c4: companion \"Momo\", 0 unread", listed.text());
        assertEquals("No unread messages in player@c4c4c4.", read.text());
    }
}
