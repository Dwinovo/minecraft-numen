package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.client.agent.ContactData.Line;
import com.dwinovo.numen.api.client.agent.ContactData.Said;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.seat.SeatMethods;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 客户端这一份聊天状态:对着一个假的服务端(记下发出的请求、由用例答复与推送)。整份换、消息按序接在后面、已读与"在忙"照推送、没有乐观更新、
 * 请求合并成一次、断线之后晚到的什么都不理。
 */
class ClientContactsTest {

    private static final UUID ME = UUID.fromString("a0a0a0a0-0000-0000-0000-000000000001");
    private static final UUID FRIEND = UUID.fromString("b1b1b1b1-0000-0000-0000-000000000002");
    private static final UUID HER = UUID.fromString("d3d3d3d3-0000-0000-0000-000000000003");

    /** 发出去、还没答复的请求。 */
    private final List<RpcMessage.Request> sent = new CopyOnWriteArrayList<>();
    private final List<RpcMessage.Request> answered = new ArrayList<>();
    private SeatClient client;
    private ClientContacts contacts;
    private final AtomicInteger changes = new AtomicInteger();

    @BeforeEach
    void connect() {
        client = new SeatClient(Runnable::run, Runnable::run, message -> {
            if (message instanceof RpcMessage.Request request) {
                sent.add(request);
            }
        });
        contacts = new ClientContacts(ME, client, Runnable::run);
        contacts.onChange(changes::incrementAndGet);
    }

    // ---- 假服务端 ----

    private List<RpcMessage.Request> waiting(String method) {
        return sent.stream().filter(request -> request.method().equals(method) && !answered.contains(request)).toList();
    }

    /** 答复最早一个还没答复的这种请求,返回那个请求。 */
    private RpcMessage.Request answer(String method, JsonObject result) {
        RpcMessage.Request request = waiting(method).get(0);
        answered.add(request);
        client.receive(RpcMessage.Response.ok(request.id(), result));
        return request;
    }

    private RpcMessage.Request refuse(String method, String reason) {
        RpcMessage.Request request = waiting(method).get(0);
        answered.add(request);
        client.receive(RpcMessage.Response.failed(request.id(), new RpcError(-32004, reason)));
        return request;
    }

    private void push(String method, JsonObject params) {
        client.receive(new RpcMessage.Notification(method, params));
    }

    private static JsonObject json(Object... pairs) {
        JsonObject o = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) {
            String name = (String) pairs[i];
            var selected = pairs[i + 1];
            if (selected instanceof JsonObject value) {
                o.add(name, value);
            } else if (selected instanceof JsonArray value) {
                o.add(name, value);
            } else if (selected instanceof Boolean value) {
                o.addProperty(name, value);
            } else if (selected instanceof Number value) {
                o.addProperty(name, value);
            } else {
                o.addProperty(name, pairs[i + 1].toString());
            }
        }
        return o;
    }

    private static JsonArray array(JsonObject... items) {
        JsonArray array = new JsonArray();
        for (JsonObject item : items) {
            array.add(item);
        }
        return array;
    }

    private static JsonObject party(String kind, UUID id, String name) {
        return json("kind", kind, "id", id, "name", name);
    }

    private static JsonObject member(String kind, UUID id, String name, long read) {
        JsonObject o = party(kind, id, name);
        o.addProperty("read", read);
        return o;
    }

    private static JsonObject groupChat(String id, String name, long lastSeq, long unread) {
        return json("id", id, "shape", "group", "name", name, "owner", party("person", ME, "Me"),
                "responder", json("mode", "everyone"), "approval", false,
                "members", array(member("person", ME, "Me", 1), member("companion", HER, "Her", 2)),
                "last_seq", lastSeq, "unread", unread, "member", true, "through", array());
    }

    private static JsonObject chats(JsonObject... chats) {
        return json("chats", array(chats));
    }

    private static JsonObject said(long seq, UUID author, String text) {
        return json("seq", seq, "ts", seq * 10, "said", json("author", party("person", author, "n"), "text", text,
                "everyone", false, "mentions", array()));
    }

    private static JsonObject event(long seq, String code) {
        return json("seq", seq, "ts", seq * 10, "event", json("code", code, "parties", array(party("person", FRIEND, "Friend"))));
    }

    private static JsonObject page(boolean more, JsonObject... messages) {
        return json("messages", array(messages), "more", more);
    }

    private static JsonObject nothing() {
        return json("awaiting", array(), "started", array());
    }

    private void started() {
        contacts.start();
        answer(SeatMethods.CHATS_LIST, chats(groupChat("g1", "Crew", 3, 2)));
        answer(SeatMethods.REQUESTS_LIST, nothing());
    }

    private static List<Long> seqs(List<Line> lines) {
        return lines.stream().map(Line::seq).toList();
    }

    // ---- 用例 ----

    @Test
    void startAsksForTheChatsAndTheRequestsAndNothingIsKnownUntilTheyAnswer() {
        contacts.start();

        assertFalse(contacts.chatsLoaded());
        assertFalse(contacts.requestsLoaded());
        assertEquals(1, waiting(SeatMethods.CHATS_LIST).size());
        assertEquals(1, waiting(SeatMethods.REQUESTS_LIST).size());

        answer(SeatMethods.CHATS_LIST, chats(groupChat("g1", "Crew", 3, 2)));
        answer(SeatMethods.REQUESTS_LIST, nothing());

        assertTrue(contacts.chatsLoaded());
        assertTrue(contacts.requestsLoaded());
        ContactData.Chat chat = contacts.chat("g1").orElseThrow();
        assertTrue(chat.group());
        assertEquals("Crew", chat.name());
        assertEquals(2, chat.unread());
        assertEquals(3, chat.lastSeq());
        assertEquals("Me", chat.owner().name());
        assertEquals(List.of(Party.person(ME.toString()), Party.companion(HER.toString())),
                chat.members().stream().map(ContactData.Who::party).toList());
        assertEquals(2, changes.get(), "each answer told the listeners");
    }

    @Test
    void chatsChangedReplacesTheWholeListAndDropsWhatBelongedToAChatThatIsGone() {
        started();
        contacts.loadPage("g1", 10);
        answer(SeatMethods.CHATS_PAGE, page(false, said(1, ME, "hi")));
        assertEquals(1, contacts.lines("g1").size());

        push(SeatMethods.CHATS_CHANGED, json("chat", "g1"));
        assertEquals(1, waiting(SeatMethods.CHATS_LIST).size(), "it asked again");
        assertEquals("Crew", contacts.chat("g1").orElseThrow().name(), "and until the answer the old list stands");
        answer(SeatMethods.CHATS_LIST, chats(groupChat("g2", "New", 0, 0)));

        assertEquals(List.of("g2"), contacts.chats().stream().map(ContactData.Chat::id).toList());
        assertEquals(Optional.empty(), contacts.chat("g1"));
        assertEquals(List.of(), contacts.lines("g1"));
        assertTrue(contacts.hasOlder("g1"), "nothing is known of it any more");
    }

    @Test
    void messagesAreAppendedInOrderToTheChatsWhosePageIsLoadedAndNotToOthers() {
        started();
        contacts.loadPage("g1", 10);
        answer(SeatMethods.CHATS_PAGE, page(true, said(2, ME, "two"), said(3, FRIEND, "three")));

        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(4, FRIEND, "four")));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", event(5, "left")));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(4, FRIEND, "four again")));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "elsewhere", "message", said(1, FRIEND, "x")));

        assertEquals(List.of(2L, 3L, 4L, 5L), seqs(contacts.lines("g1")));
        assertEquals("four again", ((Said) contacts.lines("g1").get(2)).text(), "a seq already held is replaced, not shown twice");
        assertEquals("left", ((ContactData.Event) contacts.lines("g1").get(3)).code());
        assertEquals(List.of(), contacts.lines("elsewhere"));
        assertTrue(contacts.hasOlder("g1"));
    }

    @Test
    void aPageFromTheNewestThenOlderOnesMergeBeforeTheEarliestHeldAndSayWhenThereIsNoMore() {
        started();

        CompletableFuture<Void> first = contacts.loadPage("g1", 2);
        RpcMessage.Request newest = answer(SeatMethods.CHATS_PAGE, page(true, said(4, FRIEND, "four"), said(5, FRIEND, "five")));
        assertTrue(first.isDone());
        assertFalse(newest.params().has("before"), "the first page is the newest");
        assertTrue(contacts.pageLoaded("g1"));

        contacts.loadPage("g1", 2);
        RpcMessage.Request older = answer(SeatMethods.CHATS_PAGE, page(false, said(2, ME, "two"), said(3, ME, "three")));

        assertEquals(4, older.params().get("before").getAsLong());
        assertEquals(List.of(2L, 3L, 4L, 5L), seqs(contacts.lines("g1")));
        assertFalse(contacts.hasOlder("g1"));
    }

    @Test
    void aPageAskedWhileOneIsOnItsWayIsTheSameRequestAndAMessageThatBeatsItIsKept() {
        started();

        CompletableFuture<Void> one = contacts.loadPage("g1", 5);
        CompletableFuture<Void> two = contacts.loadPage("g1", 5);
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(3, FRIEND, "early bird")));
        answer(SeatMethods.CHATS_PAGE, page(false, said(1, ME, "one"), said(2, ME, "two")));

        assertEquals(1, sent.stream().filter(request -> request.method().equals(SeatMethods.CHATS_PAGE)).count());
        assertTrue(one == two);
        assertEquals(List.of(1L, 2L, 3L), seqs(contacts.lines("g1")));
    }

    @Test
    void aRefusedPageLeavesNothingBehindAndTheFailureCarriesTheReasonCode() {
        started();

        CompletableFuture<Void> loading = contacts.loadPage("g1", 5);
        refuse(SeatMethods.CHATS_PAGE, "NOT_A_MEMBER");

        CompletionException failed = assertThrows(CompletionException.class, loading::join);
        assertEquals(Optional.of("NOT_A_MEMBER"), ClientContacts.refusal(failed));
        assertFalse(contacts.pageLoaded("g1"));
        assertTrue(contacts.hasOlder("g1"));
    }

    @Test
    void readPositionsFollowThePushesAndOnlyForwardAndMineAlsoRelistsForTheUnreadCount() {
        started();

        push(SeatMethods.CHATS_READ, json("chat", "g1", "party", party("companion", HER, "Her"), "seq", 3));
        push(SeatMethods.CHATS_READ, json("chat", "g1", "party", party("companion", HER, "Her"), "seq", 2));

        assertEquals(OptionalLong.of(3), contacts.readPosition("g1", Party.companion(HER.toString())));
        assertEquals(OptionalLong.empty(), contacts.readPosition("g1", Party.person(FRIEND.toString())));
        assertEquals(List.of(), waiting(SeatMethods.CHATS_LIST), "somebody else's read does not change my list");

        push(SeatMethods.CHATS_READ, json("chat", "g1", "party", party("person", ME, "Me"), "seq", 3));

        assertEquals(1, waiting(SeatMethods.CHATS_LIST).size());
        assertEquals(OptionalLong.of(3), contacts.readPosition("g1", Party.person(ME.toString())));
    }

    @Test
    void readPositionsStartFromTheListAndAListThatArrivesLateNeverTakesThemBack() {
        started();

        assertEquals(OptionalLong.of(1), contacts.readPosition("g1", Party.person(ME.toString())));
        assertEquals(OptionalLong.of(2), contacts.readPosition("g1", Party.companion(HER.toString())));

        push(SeatMethods.CHATS_READ, json("chat", "g1", "party", party("companion", HER, "Her"), "seq", 3));
        push(SeatMethods.CHATS_CHANGED, json("chat", "g1"));
        answer(SeatMethods.CHATS_LIST, chats(groupChat("g1", "Crew", 3, 2)));   // 列表里她还只读到 2

        assertEquals(OptionalLong.of(3), contacts.readPosition("g1", Party.companion(HER.toString())));
        assertEquals(2, contacts.chat("g1").orElseThrow().reads().get(Party.companion(HER.toString())), "the list itself says what it said");
    }

    @Test
    void aMessageRelistsToo_soTheUnreadCountIsTheServersAndManyAtOnceAreOneMoreRequest() {
        started();

        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(4, FRIEND, "a")));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(5, FRIEND, "b")));
        push(SeatMethods.CHATS_CHANGED, json("chat", "g1"));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(6, FRIEND, "c")));
        assertEquals(1, waiting(SeatMethods.CHATS_LIST).size(), "one is on its way");

        answer(SeatMethods.CHATS_LIST, chats(groupChat("g1", "Crew", 4, 3)));
        assertEquals(1, waiting(SeatMethods.CHATS_LIST).size(), "everything that came meanwhile is one more");
        answer(SeatMethods.CHATS_LIST, chats(groupChat("g1", "Crew", 6, 5)));

        assertEquals(List.of(), waiting(SeatMethods.CHATS_LIST));
        assertEquals(5, contacts.chat("g1").orElseThrow().unread());
    }

    @Test
    void requestsAreReplacedWhenTheServerSaysTheyChanged() {
        started();
        JsonObject request = json("id", "r1", "action", json("code", "invite", "chat", "g1", "subject", party("person", FRIEND, "Friend")),
                "initiator", party("person", ME, "Me"), "remaining", array(json("type", "person", "id", FRIEND, "name", "Friend")),
                "created_at", 5);

        push(SeatMethods.REQUESTS_CHANGED, new JsonObject());
        answer(SeatMethods.REQUESTS_LIST, json("awaiting", array(), "started", array(request)));

        assertEquals(1, contacts.started().size());
        ContactData.Request got = contacts.started().get(0);
        assertEquals("r1", got.id());
        assertEquals("invite", got.code());
        assertEquals("g1", got.chat());
        assertEquals("Friend", got.subject().name());
        assertEquals(null, got.object());
        assertEquals("Me", got.initiator().name());
        assertEquals("person", got.remaining().get(0).type());
        assertEquals(List.of(), contacts.awaiting());

        push(SeatMethods.REQUESTS_CHANGED, new JsonObject());
        answer(SeatMethods.REQUESTS_LIST, nothing());

        assertEquals(List.of(), contacts.started());
    }

    @Test
    void workingCompanionsAreTrackedPerChatAndClearedWhenTheChatIsGone() {
        started();

        push(SeatMethods.CHATS_WORKING, json("companion", HER, "chat", "g1", "working", true));
        assertEquals(Set.of(HER), contacts.working("g1"));
        push(SeatMethods.CHATS_WORKING, json("companion", HER, "chat", "g1", "working", false));
        assertEquals(Set.of(), contacts.working("g1"));

        push(SeatMethods.CHATS_WORKING, json("companion", HER, "chat", "g1", "working", true));
        push(SeatMethods.CHATS_CHANGED, json("chat", "g1"));
        answer(SeatMethods.CHATS_LIST, chats());
        assertEquals(Set.of(), contacts.working("g1"));
    }

    @Test
    void nothingChangesUntilTheServerAnswersAndASentMessageIsOnlyShownWhenItIsPushed() {
        started();
        contacts.loadPage("g1", 10);
        answer(SeatMethods.CHATS_PAGE, page(false, said(1, FRIEND, "hello")));
        int before = changes.get();

        CompletableFuture<Long> sending = contacts.send("g1", "hi there", false, List.of(Party.companion(HER.toString())));
        RpcMessage.Request asked = waiting(SeatMethods.CHATS_SEND).get(0);

        assertEquals("hi there", asked.params().get("text").getAsString());
        assertEquals("companion", asked.params().getAsJsonArray("mentions").get(0).getAsJsonObject().get("kind").getAsString());
        assertEquals(HER.toString(), asked.params().getAsJsonArray("mentions").get(0).getAsJsonObject().get("id").getAsString());
        assertFalse(sending.isDone());
        assertEquals(List.of(1L), seqs(contacts.lines("g1")));
        assertEquals(before, changes.get());

        answer(SeatMethods.CHATS_SEND, json("seq", 2));
        assertEquals(2L, sending.join());
        assertEquals(List.of(1L), seqs(contacts.lines("g1")), "the answer is not the message: the push is");
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(2, ME, "hi there")));
        assertEquals(List.of(1L, 2L), seqs(contacts.lines("g1")));
    }

    @Test
    void everyRequestGoesOutWithTheParamsTheProtocolSays() {
        started();

        contacts.markRead("g1", 3);
        contacts.removeContact("g1");
        contacts.contact(HER, Party.person(FRIEND.toString()));
        contacts.accept("r1");
        contacts.decline("r2");
        contacts.cancel("r3");
        contacts.createGroup("New");
        contacts.invite("g1", FRIEND);
        contacts.bring("g1", HER);
        contacts.leave("g1");
        contacts.removeFromGroup("g1", Party.companion(HER.toString()));
        contacts.transfer("g1", FRIEND);
        contacts.settings("g1", "Renamed", new ContactData.Responder("lead", HER.toString()), true);
        contacts.dissolve("g1");
        contacts.find("friend");

        List<String> methods = sent.stream().map(RpcMessage.Request::method).skip(2).toList();
        assertEquals(List.of(SeatMethods.CHATS_READ, SeatMethods.CHATS_REMOVE, SeatMethods.REQUESTS_CONTACT, SeatMethods.REQUESTS_ACCEPT,
                SeatMethods.REQUESTS_DECLINE, SeatMethods.REQUESTS_CANCEL, SeatMethods.GROUPS_CREATE, SeatMethods.GROUPS_INVITE,
                SeatMethods.GROUPS_BRING, SeatMethods.GROUPS_LEAVE, SeatMethods.GROUPS_REMOVE, SeatMethods.GROUPS_TRANSFER,
                SeatMethods.GROUPS_SETTINGS, SeatMethods.GROUPS_DISSOLVE, SeatMethods.PEOPLE_FIND), methods);
        JsonObject settings = waiting(SeatMethods.GROUPS_SETTINGS).get(0).params();
        assertEquals("Renamed", settings.get("name").getAsString());
        assertEquals("lead", settings.getAsJsonObject("responder").get("mode").getAsString());
        assertEquals(HER.toString(), settings.getAsJsonObject("responder").get("lead").getAsString());
        assertTrue(settings.get("approval").getAsBoolean());
        JsonObject contact = waiting(SeatMethods.REQUESTS_CONTACT).get(0).params();
        assertEquals(HER.toString(), contact.get("companion").getAsString());
        assertEquals("person", contact.getAsJsonObject("other").get("kind").getAsString());
    }

    @Test
    void aRequestThatIsStillWaitingOnOthersAnswersWithTheRequestAndOneDoneAtOnceWithNone() {
        started();
        JsonObject request = json("id", "r9", "action", json("code", "contacts", "subject", party("companion", HER, "Her"),
                "object", party("person", FRIEND, "Friend")), "initiator", party("person", ME, "Me"),
                "remaining", array(json("type", "person", "id", FRIEND, "name", "Friend")), "created_at", 1);

        CompletableFuture<Optional<ContactData.Request>> waitingOne = contacts.contact(HER, Party.person(FRIEND.toString()));
        answer(SeatMethods.REQUESTS_CONTACT, json("request", request));
        CompletableFuture<Optional<ContactData.Request>> doneAtOnce = contacts.invite("g1", FRIEND);
        answer(SeatMethods.GROUPS_INVITE, new JsonObject());

        assertEquals("r9", waitingOne.join().orElseThrow().id());
        assertEquals("Friend", waitingOne.join().orElseThrow().object().name());
        assertEquals(Optional.empty(), doneAtOnce.join());
    }

    @Test
    void foundPeopleComeBackWithTheirNames() {
        started();

        CompletableFuture<List<ContactData.Who>> found = contacts.find("friend");
        answer(SeatMethods.PEOPLE_FIND, json("people", array(party("person", FRIEND, "Friend"))));

        assertEquals("Friend", found.join().get(0).name());
        assertEquals(FRIEND, found.join().get(0).id());
    }

    @Test
    void afterTheConnectionIsClosedNothingElseChangesAndTheListenersAreGone() {
        started();
        contacts.loadPage("g1", 10);
        int before = changes.get();

        contacts.close();
        answer(SeatMethods.CHATS_PAGE, page(false, said(1, ME, "late")));
        push(SeatMethods.CHATS_MESSAGE, json("chat", "g1", "message", said(2, ME, "later")));
        push(SeatMethods.CHATS_CHANGED, json("chat", "g1"));

        assertFalse(contacts.chatsLoaded());
        assertEquals(List.of(), contacts.chats());
        assertEquals(List.of(), contacts.lines("g1"));
        assertEquals(before, changes.get());
        assertEquals(List.of(), waiting(SeatMethods.CHATS_LIST));
    }
}
