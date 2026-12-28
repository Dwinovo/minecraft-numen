package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.agent.tool.ContactTools;
import com.dwinovo.numen.api.agent.tool.NumenTool;
import com.dwinovo.numen.api.agent.tool.ToolBook;
import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.LibraryHub;
import com.dwinovo.numen.api.library.Switches;
import com.dwinovo.numen.api.mind.LoopHost;
import com.dwinovo.numen.api.mind.Mind;
import com.dwinovo.numen.api.mind.Slot;
import com.dwinovo.numen.api.mind.TurnOrigin;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.store.Io;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 她的大脑({@link LoopHost})与联系人:联系人的消息叫醒她时,她读到的是服务端展开的那一块聊天记录;她调三个工具,结果是服务端写好的英文,
 * 原样回给模型;注入时她有几段聊天没读写成一行;大脑消化叫醒她的条目时,界面读到的"这一轮是什么叫醒的"换成那条消息。
 * Hana 是被测的大脑,Momo 是她的联系人(只有座位,没有大脑),都是 Steve 的同伴。
 */
class ContactBrainTest {

    private static final UUID STEVE = UUID.fromString("a0a0a0a0-0000-0000-0000-000000000001");
    private static final UUID HANA = UUID.fromString("d3d3d3d3-0000-0000-0000-000000000003");
    private static final UUID MOMO = UUID.fromString("c4c4c4c4-0000-0000-0000-000000000004");
    private static final java.util.concurrent.Executor THREADS = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor();

    /** 按事先排好的回复答的"模型":记下每次收到的请求。 */
    private static final class Scripted implements Mind {
        final Deque<ModelOutcome> replies = new ArrayDeque<>();
        final List<ModelRequest> asked = new ArrayList<>();

        Scripted say(String text) {
            replies.add(new ModelOutcome.Answered(new AssistantTurn(text, List.of(), null), Usage.ZERO, false));
            return this;
        }

        Scripted call(String id, String tool, String args) {
            replies.add(new ModelOutcome.Answered(new AssistantTurn("", List.of(new LlmToolCall(id, tool, args)), null), Usage.ZERO, false));
            return this;
        }

        @Override
        public Cause unavailable(EntryId provider) {
            return null;
        }

        @Override
        public LlmEndpoint endpoint(EntryId provider) {
            return LlmEndpoint.unresolved("");
        }

        @Override
        public void ask(EntryId provider, UUID companion, ModelRequest request, CancelToken cancel,
                        Consumer<ModelPort.Delta> onDelta, Consumer<ModelOutcome> onDone) {
            asked.add(request);
            onDone.accept(replies.poll());
        }
    }

    private static final ToolBook CONTACT_TOOLS = new ToolBook() {
        private final List<NumenTool> tools = List.of(new ContactTools.ListContacts(), new ContactTools.ReadMessages(),
                new ContactTools.SendMessage());

        @Override
        public List<NumenTool> all() {
            return tools;
        }

        @Override
        public NumenTool resolve(String name) {
            return tools.stream().filter(tool -> tool.name().equals(name)).findFirst().orElse(null);
        }
    };

    @TempDir
    Path dir;

    private final java.util.Queue<Runnable> clientMain = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private StubSeatWorld world;
    private Seats seats;
    private SeatPipe pipe;
    private Scripted model;
    private LoopHost host;
    private String chat;

    @BeforeEach
    void seat() throws Exception {
        world = new StubSeatWorld().createdBy(HANA, STEVE).createdBy(MOMO, STEVE);
        world.know(STEVE, "Steve");
        world.names.put(HANA, "Hana");
        world.names.put(MOMO, "Momo");
        seats = new Seats(world, THREADS);
        pipe = SeatPipe.connect(seats, STEVE, clientMain::add, THREADS);
        model = new Scripted();
        Io io = NumenIo.inline("test");
        Home home = new Home(dir.resolve("her"), io);
        Home library = new Home(dir.resolve("library"), io);
        LibraryHub hub = LibraryHub.local(library, Switches.inMemory(), List.of(), Set.of());
        host = new LoopHost(new LoopHost.Parts(HANA, STEVE, home, clientMain::add, pipe.client(), model, CONTACT_TOOLS,
                () -> false, () -> EventQueue.DEFAULT_LEVEL, bound -> "a test persona", hub::library, id -> "Steve", "test"));
        host.bind(Slot.PERSONA, new EntryId("my", "test"));
        var request = Contacts.request(world.database(), world.roster(java.util.Map.of()), seats.notices(), STEVE.toString(),
                new Action.MakeContacts(Party.companion(HANA.toString()), Party.companion(MOMO.toString()))).get(5, TimeUnit.SECONDS)
                .orElseThrow();
        Contacts.accept(world.database(), world.roster(java.util.Map.of()), seats.notices(), request.id(), STEVE.toString()).get(5, TimeUnit.SECONDS);
        chat = world.read(reads -> Chats.summaries(reads, Party.companion(HANA.toString())).getFirst().chat().id());
        seats.bodyEntered(HANA);
        host.attach(pipe.client().open(HANA).get(5, TimeUnit.SECONDS),
                Catalog.fromJson(pipe.client().catalog(HANA).get(5, TimeUnit.SECONDS)));
        pipe.client().open(MOMO).get(5, TimeUnit.SECONDS);
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private void until(String what, java.util.function.BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!done.getAsBoolean() && System.nanoTime() < deadline) {
            for (Runnable task; (task = clientMain.poll()) != null; ) {
                task.run();
            }
            host.tick();
            Thread.sleep(5);
        }
        assertTrue(done.getAsBoolean(), what);
    }

    private long readSeq() {
        return world.read(reads -> Chats.members(reads, chat).stream()
                .filter(member -> member.party().equals(Party.companion(HANA.toString()))).map(Member::readSeq).findFirst().orElseThrow());
    }

    /** 这次请求里模型读到的全部消息。 */
    private static String everythingIn(ModelRequest request) {
        return request.messages().stream().map(Object::toString).collect(java.util.stream.Collectors.joining("\n"));
    }

    private static String toolResultIn(ModelRequest request) {
        return request.messages().stream().filter(message -> message instanceof ConvoState.Msg.Tool)
                .map(message -> ToolOutcome.modelText(((ConvoState.Msg.Tool) message).content())).findFirst().orElse("");
    }

    @Test
    void aMessageWakesHerWithTheChatBlockTheServerUnfoldedAndTheTurnIsRememberedAsThatMessage() throws Exception {
        model.say("noted");

        pipe.client().sendMessage(MOMO, "player@d3d3d3", "found <iron>", false).get(5, TimeUnit.SECONDS);
        until("she was asked", () -> !model.asked.isEmpty());

        String told = everythingIn(model.asked.getFirst());
        assertTrue(told.contains("<chat id=\"player@c4c4c4\" name=\"Momo\">"), told);
        assertTrue(told.contains("[player@c4c4c4 (Momo), a companion] found &lt;iron&gt;"), told);
        until("the entry was consumed with her row", () -> readSeq() == 1);
        assertEquals(TurnOrigin.message("Momo", "Momo"), host.state().origin());
    }

    @Test
    void herToolsReturnWhatTheServerWroteAndSendingWakesTheContact() throws Exception {
        model.call("c1", "ListContacts", "{}").call("c2", "SendMessage", "{\"to\":\"player@c4c4c4\",\"message\":\"on my way\"}")
                .call("c3", "SendMessage", "{\"to\":\"player@ffffff\",\"message\":\"x\"}").say("done");

        host.submitPrompt("tell Momo");
        until("all four turns happened", () -> model.asked.size() == 4);

        assertEquals("player@c4c4c4: companion \"Momo\", 0 unread", toolResultIn(model.asked.get(1)));
        List<String> results = model.asked.get(3).messages().stream().filter(message -> message instanceof ConvoState.Msg.Tool)
                .map(message -> ((ConvoState.Msg.Tool) message).content()).toList();
        assertEquals("Sent to player@c4c4c4 (Momo). Waking player@c4c4c4 (Momo).", ToolOutcome.modelText(results.get(1)));
        assertTrue(ToolOutcome.failed(results.get(2)), "a refusal is a failed call");
        assertEquals("\"player@ffffff\" is not one of your contacts. ListContacts shows them.", ToolOutcome.modelText(results.get(2)));
        List<SeatEvent> queued = world.read(reads -> HerQueue.snapshot(reads, MOMO));
        assertEquals(1, queued.size());
        assertEquals(EventTypes.MESSAGE, queued.getFirst().type());
    }

    @Test
    void sheIsToldHowManyChatsHaveUnreadMessagesWhenSomethingElseWakesHer() throws Exception {
        model.say("ok");
        // Momo 说了一句,Hana 的大脑没有消化它(这里直接读库,不让她被叫醒):她那一段有没读的话,但没有指针等着
        world.database().write(tx -> {
            com.dwinovo.numen.api.social.Chats.post(tx, chat, Party.companion(MOMO.toString()), "psst",
                    com.dwinovo.numen.api.social.Addressing.NONE, null, 1L);
            return null;
        }).get(5, TimeUnit.SECONDS);

        seats.publish(HANA, new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event kind=\"task_finished\">done</event>", 5L, true));
        until("she was asked", () -> !model.asked.isEmpty());

        String told = everythingIn(model.asked.getFirst());
        assertTrue(told.contains("1 contact has unread messages; ListContacts shows which."), told);
    }

    @Test
    void afterReadingTheOnlyUnreadChatTheNextInjectionHasNoUnreadNote() throws Exception {
        model.call("r1", "ReadMessages", "{\"contact\":\"player@c4c4c4\"}").say("read it").say("ok");
        world.database().write(tx -> {
            com.dwinovo.numen.api.social.Chats.post(tx, chat, Party.companion(MOMO.toString()), "psst",
                    com.dwinovo.numen.api.social.Addressing.NONE, null, 1L);
            return null;
        }).get(5, TimeUnit.SECONDS);

        seats.publish(HANA, new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event kind=\"task_finished\">first</event>", 5L, true));
        until("she read the chat and answered", () -> model.asked.size() == 2 && readSeq() == 1);
        seats.publish(HANA, new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event kind=\"task_finished\">second</event>", 6L, true));
        until("she was asked again", () -> model.asked.size() == 3);

        String first = everythingIn(model.asked.get(0));
        assertTrue(first.contains("1 contact has unread messages; ListContacts shows which."), first);
        String last = model.asked.get(2).messages().stream().map(Object::toString).filter(text -> text.contains(">second<"))
                .findFirst().orElseThrow();
        assertFalse(last.contains("unread messages"), last);
    }

    @Test
    void noNoteWhenNothingIsUnreadAndAWorldEventIsTheOriginOfTheTurn() throws Exception {
        model.say("ok");

        seats.publish(HANA, new EventQueue.Entry(EventTypes.TASK_FINISHED, "<event kind=\"task_finished\">done</event>", 5L, true));
        until("she was asked", () -> !model.asked.isEmpty());

        assertFalse(everythingIn(model.asked.getFirst()).contains("unread messages"));
        until("her turn was consumed", () -> host.state().origin() != null);
        assertEquals(TurnOrigin.world(), host.state().origin(), "a world event is what started this turn");
    }
}
