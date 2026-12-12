package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 人的那一组请求与推送(两个数据库引擎),经进程内的"网线"与真的座位表:Steve 有同伴 Hana 与 Momo,Alex 有 Cleo,Bob 谁也不认识。
 * 每个人一条连接,各自记下推来的通知;请求一律是线上的 JSON,做事的永远是连接自己的玩家。
 */
class PeopleSeatTest {

    private static final UUID STEVE = UUID.fromString("a0a0a0a0-0000-0000-0000-000000000001");
    private static final UUID ALEX = UUID.fromString("b1b1b1b1-0000-0000-0000-000000000002");
    private static final UUID BOB = UUID.fromString("e5e5e5e5-0000-0000-0000-000000000005");
    private static final UUID HANA = UUID.fromString("d3d3d3d3-0000-0000-0000-000000000003");
    private static final UUID MOMO = UUID.fromString("c4c4c4c4-0000-0000-0000-000000000004");
    private static final UUID CLEO = UUID.fromString("f6f6f6f6-0000-0000-0000-000000000006");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    /** 一条推来的通知。 */
    private record Pushed(String method, JsonObject params) {
    }

    /** 一个人的连接,与它收到的通知。 */
    private static final class Person {
        final UUID id;
        final SeatPipe pipe;
        final List<Pushed> pushed = new CopyOnWriteArrayList<>();

        Person(Seats seats, UUID id) {
            this.id = id;
            this.pipe = SeatPipe.connect(seats, id, Runnable::run, THREADS);
            for (String method : List.of(SeatMethods.CHATS_MESSAGE, SeatMethods.CHATS_CHANGED, SeatMethods.CHATS_READ,
                    SeatMethods.REQUESTS_CHANGED)) {
                pipe.client().listen(method, params -> pushed.add(new Pushed(method, params)));
            }
        }

        JsonObject ask(String method, JsonObject params) throws Exception {
            return pipe.client().ask(method, params).get(10, TimeUnit.SECONDS);
        }

        /** 被拒绝时的原因代码。 */
        String refusal(String method, JsonObject params) {
            ExecutionException failed = assertThrows(ExecutionException.class, () -> pipe.client().ask(method, params).get(10, TimeUnit.SECONDS));
            return SeatClient.refusal(failed).orElseThrow(() -> new AssertionError("not a refusal: " + failed));
        }

        List<JsonObject> pushed(String method) {
            return pushed.stream().filter(one -> one.method().equals(method)).map(Pushed::params).toList();
        }

        List<String> messageTexts() {
            return pushed(SeatMethods.CHATS_MESSAGE).stream().map(one -> text(one.getAsJsonObject("message"))).toList();
        }
    }

    private StubSeatWorld world;
    private Seats seats;
    private Person steve;
    private Person alex;
    private Person bob;

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HANA, STEVE).createdBy(MOMO, STEVE).createdBy(CLEO, ALEX);
        world.know(STEVE, "Steve");
        world.know(ALEX, "Alex");
        world.know(BOB, "Bob");
        world.names.put(HANA, "Hana");
        world.names.put(MOMO, "Momo");
        world.names.put(CLEO, "Cleo");
        seats = new Seats(world, THREADS);
        steve = new Person(seats, STEVE);
        alex = new Person(seats, ALEX);
        bob = new Person(seats, BOB);
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    /** 此刻之前提交的改动的通知都送到了:通知要先读一次名字再回主线程,与车道上排在后面的读同一个次序。 */
    private void settle() {
        world.read(reads -> 0);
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

    private static JsonObject party(String kind, UUID id) {
        return json("kind", kind, "id", id);
    }

    private static JsonObject person(UUID id) {
        return party("person", id);
    }

    private static JsonObject companion(UUID id) {
        return party("companion", id);
    }

    private static JsonArray array(JsonObject... items) {
        JsonArray array = new JsonArray();
        for (JsonObject item : items) {
            array.add(item);
        }
        return array;
    }

    private static String text(JsonObject message) {
        return message.has("said") ? message.getAsJsonObject("said").get("text").getAsString()
                : "(" + message.getAsJsonObject("event").get("code").getAsString() + ")";
    }

    private static List<String> ids(JsonArray chats) {
        List<String> out = new ArrayList<>();
        chats.forEach(chat -> out.add(chat.getAsJsonObject().get("id").getAsString()));
        return out;
    }

    private static List<String> memberIds(JsonObject chat) {
        List<String> out = new ArrayList<>();
        chat.getAsJsonArray("members").forEach(member -> out.add(member.getAsJsonObject().get("id").getAsString()));
        return out;
    }

    private JsonObject listed(Person who, String chat) throws Exception {
        for (var one : who.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats")) {
            if (one.getAsJsonObject().get("id").getAsString().equals(chat)) {
                return one.getAsJsonObject();
            }
        }
        throw new AssertionError(who.id + " does not list " + chat);
    }

    /** Steve 的 Hana 与 Alex 结成联系人:Steve 发起并替 Hana 点头,Alex 点头;返回聊天的编号。 */
    private String hanaAndAlex() throws Exception {
        JsonObject opened = steve.ask(SeatMethods.REQUESTS_CONTACT, json("companion", HANA, "other", person(ALEX)));
        assertTrue(opened.has("request"), "Alex still has to agree");
        alex.ask(SeatMethods.REQUESTS_ACCEPT, json("id", opened.getAsJsonObject("request").get("id").getAsString()));
        for (var one : alex.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats")) {
            if (one.getAsJsonObject().get("shape").getAsString().equals("direct")) {
                return one.getAsJsonObject().get("id").getAsString();
            }
        }
        throw new AssertionError("no contact chat was made");
    }

    /** Steve 建的群,Alex 进来;Hana 与 Momo 是 Steve 带进来的、Cleo 是 Alex 带进来的。 */
    private String group() throws Exception {
        String chat = steve.ask(SeatMethods.GROUPS_CREATE, json("name", "Mining crew")).get("chat").getAsString();
        String invite = steve.ask(SeatMethods.GROUPS_INVITE, json("chat", chat, "person", ALEX)).getAsJsonObject("request").get("id").getAsString();
        alex.ask(SeatMethods.REQUESTS_ACCEPT, json("id", invite));
        steve.ask(SeatMethods.GROUPS_BRING, json("chat", chat, "companion", HANA));
        steve.ask(SeatMethods.GROUPS_BRING, json("chat", chat, "companion", MOMO));
        alex.ask(SeatMethods.GROUPS_BRING, json("chat", chat, "companion", CLEO));
        return chat;
    }

    private static List<JsonObject> row(String said) {
        return new Rows.Writer("t").write(new ConvoState.Msg.User("<query>" + said + "</query>"));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aContactIsRequestedAcceptedListedByBothSentToAndTheCompanionsReadReachesTheOtherSide(Engine engine) throws Exception {
        wire(engine);
        UUID conversation = steve.pipe.client().open(HANA).get(10, TimeUnit.SECONDS).conversation().conversation();

        String chat = hanaAndAlex();

        // 两边都列得出这段聊天:Alex 是成员,Steve 靠 Hana 看得到
        JsonObject seenByAlex = listed(alex, chat);
        JsonObject seenBySteve = listed(steve, chat);
        assertTrue(seenByAlex.get("member").getAsBoolean());
        assertEquals(List.of(), seenByAlex.getAsJsonArray("through").asList());
        assertFalse(seenBySteve.get("member").getAsBoolean());
        assertEquals(List.of(HANA.toString()), seenBySteve.getAsJsonArray("through").asList().stream().map(e -> e.getAsString()).toList());
        assertEquals("direct", seenBySteve.get("shape").getAsString());
        assertEquals(List.of(HANA.toString(), ALEX.toString()).stream().sorted().toList(), memberIds(seenBySteve).stream().sorted().toList());
        assertEquals(0, seenBySteve.get("unread").getAsLong());
        assertEquals(List.of(), bob.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList(), "Bob sees nothing of it");

        // Alex 说一句:Hana 的队列里有指针,Steve 的座位收到展开了的事件
        List<SeatEvent> arrived = new CopyOnWriteArrayList<>();
        steve.pipe.client().onEvent(arrived::add);
        long seq = alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "found iron")).get("seq").getAsLong();
        assertEquals(1, seq);
        assertEquals(1, world.read(reads -> HerQueue.snapshot(reads, HANA)).size());
        await(() -> arrived.size() == 1);
        assertTrue(arrived.get(0).text().contains("found iron"));

        // 双方(成员 Alex、Hana 的主人 Steve)都收到这条消息,Bob 没有
        await(() -> alex.messageTexts().size() == 1 && steve.messageTexts().size() == 1);
        assertEquals(List.of("found iron"), steve.messageTexts());
        assertEquals(List.of(), bob.pushed(SeatMethods.CHATS_MESSAGE));

        // 她的大脑消化了这条指针:她的已读往前走,两边都收到 chats/read
        steve.pipe.client().appendRows(HANA, conversation, row("woke"), List.of(1L));
        await(() -> !alex.pushed(SeatMethods.CHATS_READ).isEmpty() && !steve.pushed(SeatMethods.CHATS_READ).isEmpty());
        JsonObject moved = alex.pushed(SeatMethods.CHATS_READ).get(0);
        assertEquals(chat, moved.get("chat").getAsString());
        assertEquals(HANA.toString(), moved.getAsJsonObject("party").get("id").getAsString());
        assertEquals("companion", moved.getAsJsonObject("party").get("kind").getAsString());
        assertEquals("Hana", moved.getAsJsonObject("party").get("name").getAsString());
        assertEquals(1, moved.get("seq").getAsLong());
        assertEquals(List.of(), bob.pushed(SeatMethods.CHATS_READ));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aNonMemberCannotPageSendOrReadAndHerOwnerCanPageButNotSendUnlessAMember(Engine engine) throws Exception {
        wire(engine);
        String chat = hanaAndAlex();
        alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "one"));

        // Bob 谁也不是
        assertEquals("NOT_A_MEMBER", bob.refusal(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 10)));
        assertEquals("NOT_A_MEMBER", bob.refusal(SeatMethods.CHATS_SEND, json("chat", chat, "text", "hi")));
        assertEquals("NOT_A_MEMBER", bob.refusal(SeatMethods.CHATS_READ, json("chat", chat, "seq", 1)));
        assertEquals("NOT_A_MEMBER", bob.refusal(SeatMethods.CHATS_REMOVE, json("chat", chat)));
        assertEquals("UNKNOWN_CHAT", bob.refusal(SeatMethods.CHATS_PAGE, json("chat", "nope", "limit", 10)));

        // Steve 靠 Hana 能翻,但自己不是成员:不能说,也不能替自己标已读
        JsonObject page = steve.ask(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 10));
        assertEquals(1, page.getAsJsonArray("messages").size());
        assertEquals("one", text(page.getAsJsonArray("messages").get(0).getAsJsonObject()));
        assertFalse(page.get("more").getAsBoolean());
        assertEquals("NOT_A_MEMBER", steve.refusal(SeatMethods.CHATS_SEND, json("chat", chat, "text", "me too")));
        assertEquals("NOT_A_MEMBER", steve.refusal(SeatMethods.CHATS_READ, json("chat", chat, "seq", 1)));

        // 做事的永远是连接自己的玩家:参数里写别人的名字没用
        long seq = alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "two", "author", person(STEVE), "person", STEVE))
                .get("seq").getAsLong();
        JsonObject said = steve.ask(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 10)).getAsJsonArray("messages")
                .get((int) seq - 1).getAsJsonObject().getAsJsonObject("said");
        assertEquals(ALEX.toString(), said.getAsJsonObject("author").get("id").getAsString());
        assertEquals("Alex", said.getAsJsonObject("author").get("name").getAsString());

        // 已读只往前,不能超过最后一条
        assertEquals(2, alex.ask(SeatMethods.CHATS_READ, json("chat", chat, "seq", 2)).get("read").getAsLong());
        assertEquals(2, alex.ask(SeatMethods.CHATS_READ, json("chat", chat, "seq", 1)).get("read").getAsLong());
        assertEquals("BEYOND_LAST_MESSAGE", alex.refusal(SeatMethods.CHATS_READ, json("chat", chat, "seq", 9)));
        // "所有人"只在群里
        assertEquals("NOT_A_GROUP", alex.refusal(SeatMethods.CHATS_SEND, json("chat", chat, "text", "x", "everyone", true)));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void pagesRunBackwardsFromTheNewestWithMoreSaidWhenThereAreEarlierOnes(Engine engine) throws Exception {
        wire(engine);
        String chat = hanaAndAlex();
        for (int i = 1; i <= 5; i++) {
            alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "m" + i));
        }

        JsonObject newest = alex.ask(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 2));
        JsonObject older = alex.ask(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 2, "before", 4));
        JsonObject oldest = alex.ask(SeatMethods.CHATS_PAGE, json("chat", chat, "limit", 5, "before", 3));

        assertEquals(List.of("m4", "m5"), newest.getAsJsonArray("messages").asList().stream().map(m -> text(m.getAsJsonObject())).toList());
        assertTrue(newest.get("more").getAsBoolean());
        assertEquals(List.of("m2", "m3"), older.getAsJsonArray("messages").asList().stream().map(m -> text(m.getAsJsonObject())).toList());
        assertTrue(older.get("more").getAsBoolean());
        assertEquals(List.of("m1", "m2"), oldest.getAsJsonArray("messages").asList().stream().map(m -> text(m.getAsJsonObject())).toList());
        assertFalse(oldest.get("more").getAsBoolean());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void everyPushReachesExactlyTheConnectionsThatCanSeeTheChat(Engine engine) throws Exception {
        wire(engine);
        String chat = group();
        settle();
        steve.pushed.clear();
        alex.pushed.clear();
        bob.pushed.clear();

        // 人在群里说:Steve(成员)、Alex(成员)收到;Bob 不在群里
        alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "from alex", "everyone", true));
        // 她从自己的 SendMessage 那条路发:同样推给看得到的人,每人一份
        steve.pipe.client().open(HANA).get(10, TimeUnit.SECONDS);
        steve.pipe.client().sendMessage(HANA, Roster.groupId(chat), "from hana", false).get(10, TimeUnit.SECONDS);

        await(() -> steve.messageTexts().size() == 2 && alex.messageTexts().size() == 2);
        assertEquals(List.of("from alex", "from hana"), steve.messageTexts());
        assertEquals(List.of("from alex", "from hana"), alex.messageTexts());
        assertEquals(List.of(), bob.pushed);
        JsonObject sent = alex.pushed(SeatMethods.CHATS_MESSAGE).get(0);
        assertEquals(chat, sent.get("chat").getAsString());
        assertTrue(sent.getAsJsonObject("message").getAsJsonObject("said").get("everyone").getAsBoolean());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theGroupLifecycleRunsOverTheWireWithItsPushes(Engine engine) throws Exception {
        wire(engine);
        String chat = steve.ask(SeatMethods.GROUPS_CREATE, json("name", "Crew")).get("chat").getAsString();
        await(() -> !steve.pushed(SeatMethods.CHATS_CHANGED).isEmpty());
        JsonObject created = listed(steve, chat);
        assertEquals("group", created.get("shape").getAsString());
        assertEquals("Crew", created.get("name").getAsString());
        assertEquals(STEVE.toString(), created.getAsJsonObject("owner").get("id").getAsString());
        assertEquals("everyone", created.getAsJsonObject("responder").get("mode").getAsString());
        assertFalse(created.get("approval").getAsBoolean());

        // 不要审批:被拉的人点头就进;Alex 在等的申请里,Steve 是发起的
        JsonObject invite = steve.ask(SeatMethods.GROUPS_INVITE, json("chat", chat, "person", ALEX)).getAsJsonObject("request");
        assertEquals("invite", invite.getAsJsonObject("action").get("code").getAsString());
        assertEquals(chat, invite.getAsJsonObject("action").get("chat").getAsString());
        assertEquals("Steve", invite.getAsJsonObject("initiator").get("name").getAsString());
        assertEquals(1, invite.getAsJsonArray("remaining").size());
        assertEquals(1, alex.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("awaiting").size());
        assertEquals(1, steve.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("started").size());
        await(() -> !alex.pushed(SeatMethods.REQUESTS_CHANGED).isEmpty() && !steve.pushed(SeatMethods.REQUESTS_CHANGED).isEmpty());
        assertEquals(List.of(), bob.pushed(SeatMethods.REQUESTS_CHANGED));
        alex.pushed.clear();
        alex.ask(SeatMethods.REQUESTS_ACCEPT, json("id", invite.get("id").getAsString()));
        await(() -> !alex.pushed(SeatMethods.CHATS_CHANGED).isEmpty() && !alex.messageTexts().isEmpty());
        assertEquals(List.of(STEVE.toString(), ALEX.toString()), memberIds(listed(alex, chat)).stream().sorted().toList());
        assertEquals(List.of("(joined)"), alex.messageTexts());

        // 带同伴进群:主人替她点头,不要审批就当场进
        assertFalse(steve.ask(SeatMethods.GROUPS_BRING, json("chat", chat, "companion", HANA)).has("request"));
        assertTrue(memberIds(listed(alex, chat)).contains(HANA.toString()));

        // 审批打开之后:拉 Bob 要 Bob 与群主都点头
        steve.ask(SeatMethods.GROUPS_SETTINGS, json("chat", chat, "approval", true, "name", "Crew 2",
                "responder", json("mode", "lead", "lead", HANA)));
        JsonObject changed = listed(steve, chat);
        assertTrue(changed.get("approval").getAsBoolean());
        assertEquals("Crew 2", changed.get("name").getAsString());
        assertEquals("lead", changed.getAsJsonObject("responder").get("mode").getAsString());
        assertEquals(HANA.toString(), changed.getAsJsonObject("responder").get("lead").getAsString());
        assertEquals("NOT_A_MEMBER", bob.refusal(SeatMethods.GROUPS_INVITE, json("chat", chat, "person", BOB)));
        JsonObject bobInvite = alex.ask(SeatMethods.GROUPS_INVITE, json("chat", chat, "person", BOB)).getAsJsonObject("request");
        assertEquals(2, bobInvite.getAsJsonArray("remaining").size());
        bob.ask(SeatMethods.REQUESTS_ACCEPT, json("id", bobInvite.get("id").getAsString()));
        assertFalse(memberIds(listed(steve, chat)).contains(BOB.toString()), "the owner has not agreed yet");
        assertEquals(1, steve.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("awaiting").size());
        assertFalse(steve.ask(SeatMethods.REQUESTS_ACCEPT, json("id", bobInvite.get("id").getAsString())).has("request"));
        assertTrue(memberIds(listed(steve, chat)).contains(BOB.toString()));

        // 只有群主能改设置、解散、移出
        assertEquals("NOT_OWNER", bob.refusal(SeatMethods.GROUPS_SETTINGS, json("chat", chat, "name", "mine")));
        assertEquals("NOT_OWNER", bob.refusal(SeatMethods.GROUPS_DISSOLVE, json("chat", chat)));
        assertEquals("NOT_OWNER", bob.refusal(SeatMethods.GROUPS_REMOVE, json("chat", chat, "target", person(ALEX))));
        steve.ask(SeatMethods.GROUPS_REMOVE, json("chat", chat, "target", person(BOB)));
        assertFalse(memberIds(listed(steve, chat)).contains(BOB.toString()));
        assertEquals(List.of(), bob.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList());

        // 群主退群:群主之位交给最早进群的人(Alex),她的同伴跟着主人走
        steve.ask(SeatMethods.GROUPS_LEAVE, json("chat", chat));
        JsonObject afterLeaving = listed(alex, chat);
        assertEquals(ALEX.toString(), afterLeaving.getAsJsonObject("owner").get("id").getAsString());
        assertEquals(List.of(ALEX.toString()), memberIds(afterLeaving));
        assertEquals(List.of(), steve.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList());

        // 转让给自己拒绝;解散之后聊天没有了,变之前看得到它的人都收到了 chats/changed
        assertEquals("INVALID_TARGET", alex.refusal(SeatMethods.GROUPS_TRANSFER, json("chat", chat, "to", ALEX)));
        steve.pushed.clear();
        alex.pushed.clear();
        alex.ask(SeatMethods.GROUPS_DISSOLVE, json("chat", chat));
        await(() -> !alex.pushed(SeatMethods.CHATS_CHANGED).isEmpty());
        assertEquals(List.of(), alex.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList());
        assertEquals(List.of(), steve.pushed(SeatMethods.CHATS_CHANGED), "Steve had already left, so it was not his chat any more");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aDeclinedOrCancelledRequestIsGoneAndTheRightPeopleAreToldTheListChanged(Engine engine) throws Exception {
        wire(engine);
        JsonObject first = steve.ask(SeatMethods.REQUESTS_CONTACT, json("companion", HANA, "other", person(ALEX))).getAsJsonObject("request");
        alex.ask(SeatMethods.REQUESTS_DECLINE, json("id", first.get("id").getAsString()));
        assertEquals(0, alex.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("awaiting").size());
        assertEquals(0, steve.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("started").size());

        JsonObject second = steve.ask(SeatMethods.REQUESTS_CONTACT, json("companion", HANA, "other", person(ALEX))).getAsJsonObject("request");
        assertEquals("NOT_INITIATOR", alex.refusal(SeatMethods.REQUESTS_CANCEL, json("id", second.get("id").getAsString())));
        assertEquals("NOT_A_DECIDER", bob.refusal(SeatMethods.REQUESTS_ACCEPT, json("id", second.get("id").getAsString())));
        assertEquals("NOT_COMPANION_OWNER", bob.refusal(SeatMethods.REQUESTS_CONTACT, json("companion", HANA, "other", person(ALEX))));
        bob.pushed.clear();
        steve.ask(SeatMethods.REQUESTS_CANCEL, json("id", second.get("id").getAsString()));
        await(() -> alex.pushed(SeatMethods.REQUESTS_CHANGED).size() == 4 && steve.pushed(SeatMethods.REQUESTS_CHANGED).size() == 4);
        assertEquals(List.of(), bob.pushed);
        assertEquals(0, steve.ask(SeatMethods.REQUESTS_LIST, json()).getAsJsonArray("started").size());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aContactBetweenTwoCompanionsOfDifferentOwnersNeedsTheOtherOwnerAndEitherOwnerCanRemoveIt(Engine engine) throws Exception {
        wire(engine);
        JsonObject request = steve.ask(SeatMethods.REQUESTS_CONTACT, json("companion", HANA, "other", companion(CLEO))).getAsJsonObject("request");
        assertEquals("companion", request.getAsJsonArray("remaining").get(0).getAsJsonObject().get("type").getAsString());
        assertEquals("Cleo", request.getAsJsonArray("remaining").get(0).getAsJsonObject().get("name").getAsString());
        assertEquals("Cleo", request.getAsJsonObject("action").getAsJsonObject("object").get("name").getAsString());
        alex.ask(SeatMethods.REQUESTS_ACCEPT, json("id", request.get("id").getAsString()));
        String chat = steve.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").get(0).getAsJsonObject().get("id").getAsString();
        assertEquals(chat, alex.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").get(0).getAsJsonObject().get("id").getAsString());

        alex.pushed.clear();
        steve.ask(SeatMethods.CHATS_REMOVE, json("chat", chat));

        await(() -> !alex.pushed(SeatMethods.CHATS_CHANGED).isEmpty());
        assertEquals(List.of(), alex.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aNameFindsThePeopleTheServerKnowsAndTheCompanionsCalledThatWithTheirOwner(Engine engine) throws Exception {
        wire(engine);

        List<String> alexes = steve.ask(SeatMethods.PEOPLE_FIND, json("name", "alex")).getAsJsonArray("people").asList().stream()
                .map(p -> p.getAsJsonObject().get("id").getAsString()).toList();
        JsonObject found = steve.ask(SeatMethods.PEOPLE_FIND, json("name", "Alex")).getAsJsonArray("people").get(0).getAsJsonObject();

        assertEquals(List.of(ALEX.toString()), alexes);
        assertEquals("person", found.get("kind").getAsString());
        assertEquals("Alex", found.get("name").getAsString());
        assertEquals(List.of(), steve.ask(SeatMethods.PEOPLE_FIND, json("name", "nobody")).getAsJsonArray("people").asList());

        // 同伴也按名字认得出来:是同伴、是谁的(加联系人时客户端拿名字来问这是哪一方)
        List<JsonElement> hanas = steve.ask(SeatMethods.PEOPLE_FIND, json("name", "hana")).getAsJsonArray("people").asList();
        assertEquals(1, hanas.size());
        JsonObject hana = hanas.get(0).getAsJsonObject();
        assertEquals("companion", hana.get("kind").getAsString());
        assertEquals("Hana", hana.get("name").getAsString());
        assertEquals(STEVE.toString(), hana.getAsJsonObject("owner").get("id").getAsString());
        assertEquals("Steve", hana.getAsJsonObject("owner").get("name").getAsString());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void peopleAreFoundOnlineOrOfflineByTheNameInTheBookAndAnOfflineMemberIsShownWithIt(Engine engine) throws Exception {
        wire(engine);
        UUID dora = UUID.fromString("a7a7a7a7-0000-0000-0000-000000000007");
        world.know(dora, "Dora");
        Person doraOnline = new Person(seats, dora);
        String chat = steve.ask(SeatMethods.GROUPS_CREATE, json("name", "Crew")).get("chat").getAsString();
        String invite = steve.ask(SeatMethods.GROUPS_INVITE, json("chat", chat, "person", dora)).getAsJsonObject("request").get("id").getAsString();
        doraOnline.ask(SeatMethods.REQUESTS_ACCEPT, json("id", invite));
        doraOnline.pipe.disconnect();   // 离线了

        for (String typed : List.of("Dora", "dora", "DORA")) {
            JsonObject found = steve.ask(SeatMethods.PEOPLE_FIND, json("name", typed)).getAsJsonArray("people").get(0).getAsJsonObject();
            assertEquals(dora.toString(), found.get("id").getAsString());
            assertEquals("Dora", found.get("name").getAsString());
        }
        assertEquals(1, steve.ask(SeatMethods.PEOPLE_FIND, json("name", "alex")).getAsJsonArray("people").size(), "online ones too");
        JsonObject member = listed(steve, chat).getAsJsonArray("members").asList().stream().map(e -> e.getAsJsonObject())
                .filter(m -> m.get("id").getAsString().equals(dora.toString())).findFirst().orElseThrow();
        assertEquals("Dora", member.get("name").getAsString(), "the name comes from the book, not from her being online");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void everyMemberEntryCarriesHerReadPositionAndItFollowsReading(Engine engine) throws Exception {
        wire(engine);
        String chat = hanaAndAlex();
        alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "x"));
        alex.ask(SeatMethods.CHATS_READ, json("chat", chat, "seq", 1));

        List<JsonObject> members = listed(steve, chat).getAsJsonArray("members").asList().stream().map(e -> e.getAsJsonObject()).toList();

        assertEquals(1L, members.stream().filter(m -> m.get("id").getAsString().equals(ALEX.toString())).findFirst().orElseThrow().get("read").getAsLong());
        assertEquals(0L, members.stream().filter(m -> m.get("id").getAsString().equals(HANA.toString())).findFirst().orElseThrow().get("read").getAsLong());
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aGroupNameThatBreaksTheRuleIsRefusedWithItsReasonNotAnInternalError(Engine engine) throws Exception {
        wire(engine);

        assertEquals("INVALID_NAME", steve.refusal(SeatMethods.GROUPS_CREATE, json("name", "   ")));
        assertEquals("INVALID_NAME", steve.refusal(SeatMethods.GROUPS_CREATE, json("name", "x".repeat(65))));
        String chat = steve.ask(SeatMethods.GROUPS_CREATE, json("name", " Crew ")).get("chat").getAsString();
        assertEquals("Crew", listed(steve, chat).get("name").getAsString());
        assertEquals("INVALID_NAME", steve.refusal(SeatMethods.GROUPS_SETTINGS, json("chat", chat, "name", "")));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aDismissedCompanionIsAnnouncedToThosewhoSawHerChatsInTheDismissalTransaction(Engine engine) throws Exception {
        wire(engine);
        String chat = group();
        String direct = hanaAndAlex();
        settle();
        steve.pushed.clear();
        alex.pushed.clear();
        bob.pushed.clear();
        var before = world.roster(java.util.Map.of());

        world.database().write(tx -> {
            com.dwinovo.numen.api.database.Forgetting.companion(tx, before, seats.notices(), HANA);
            return null;
        }).get(10, TimeUnit.SECONDS);

        // 通知是提交之后一条一条推的:两段聊天变了的那两条和群里"她走了"的那一条都到了才往下看
        await(() -> steve.pushed(SeatMethods.CHATS_CHANGED).size() == 2 && alex.pushed(SeatMethods.CHATS_CHANGED).size() == 2
                && steve.messageTexts().contains("(left)") && alex.messageTexts().contains("(left)"));
        assertEquals(List.of(chat, direct).stream().sorted().toList(), steve.pushed(SeatMethods.CHATS_CHANGED).stream()
                .map(p -> p.get("chat").getAsString()).sorted().toList());
        assertEquals(List.of(), bob.pushed);
        assertTrue(steve.messageTexts().contains("(left)"), "the group's left event reached her owner and the others");
        assertTrue(alex.messageTexts().contains("(left)"));
        assertEquals(List.of(chat), steve.ask(SeatMethods.CHATS_LIST, json()).getAsJsonArray("chats").asList().stream()
                .map(c -> c.getAsJsonObject().get("id").getAsString()).toList(), "her contact chat is gone");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void badParametersAreInvalidParamsNotRefusals(Engine engine) throws Exception {
        wire(engine);

        ExecutionException missing = assertThrows(ExecutionException.class,
                () -> steve.pipe.client().ask(SeatMethods.CHATS_PAGE, json("chat", "x")).get(10, TimeUnit.SECONDS));
        ExecutionException badParty = assertThrows(ExecutionException.class,
                () -> steve.pipe.client().ask(SeatMethods.GROUPS_REMOVE, json("chat", "x", "target", json("kind", "robot", "id", ALEX)))
                        .get(10, TimeUnit.SECONDS));

        assertEquals(-32602, ((RpcException) missing.getCause()).error().code());
        assertEquals(-32602, ((RpcException) badParty.getCause()).error().code());
        assertEquals(java.util.Optional.empty(), SeatClient.refusal(missing));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void theListCountsEachPersonsOwnUnreadAndNamesTheCompanionsTheySeeTheChatThrough(Engine engine) throws Exception {
        wire(engine);
        String chat = group();
        alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "hello"));
        steve.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "hi"));

        JsonObject forSteve = listed(steve, chat);
        JsonObject forAlex = listed(alex, chat);

        assertEquals(1, forSteve.get("unread").getAsLong(), "only what the other said");
        assertEquals(1, forAlex.get("unread").getAsLong());
        assertEquals(7, forSteve.get("last_seq").getAsLong(), "five joins and two words");
        assertEquals(List.of(MOMO.toString(), HANA.toString()), forSteve.getAsJsonArray("through").asList().stream()
                .map(one -> one.getAsString()).toList());
        assertEquals(List.of(CLEO.toString()), forAlex.getAsJsonArray("through").asList().stream().map(one -> one.getAsString()).toList());
        assertEquals(5, memberIds(forSteve).size());
    }

    /** 同伴是成员,所以她的主人不是成员时也看得到这段聊天,只是没有他自己的未读。 */
    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPersonWhoIsNotAMemberSeesTheChatWithZeroUnreadThroughHerCompanion(Engine engine) throws Exception {
        wire(engine);
        String chat = hanaAndAlex();
        alex.ask(SeatMethods.CHATS_SEND, json("chat", chat, "text", "x"));

        JsonObject viaHana = listed(steve, chat);

        assertFalse(viaHana.get("member").getAsBoolean());
        assertEquals(0, viaHana.get("unread").getAsLong());
        assertEquals(1, viaHana.get("last_seq").getAsLong());
        long hanaUnread = world.read(reads -> Chats.members(reads, chat).stream()
                .filter(member -> member.party().equals(Party.companion(HANA.toString()))).map(Member::readSeq).findFirst().orElseThrow());
        assertEquals(0, hanaUnread);
    }
}
