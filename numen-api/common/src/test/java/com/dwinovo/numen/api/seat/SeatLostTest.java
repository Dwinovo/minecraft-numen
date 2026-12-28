package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.Usage;
import com.dwinovo.numen.api.agent.tool.NumenTool;
import com.dwinovo.numen.api.agent.tool.ScriptTool;
import com.dwinovo.numen.api.agent.tool.ToolBook;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.LibraryHub;
import com.dwinovo.numen.api.library.Switches;
import com.dwinovo.numen.api.mind.ClientBrains;
import com.dwinovo.numen.api.mind.LoopHost;
import com.dwinovo.numen.api.mind.Mind;
import com.dwinovo.numen.api.store.Io;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 服务端说这条连接不再坐她的座位了({@code seat/lost}):客户端像断线重连她这一只一样重新坐上去,读到的就是服务端的现状。 */
class SeatLostTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    /** 每次都答一句固定的话的"模型"。 */
    private static final class Echo implements Mind {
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
            onDone.accept(new ModelOutcome.Answered(new AssistantTurn("好的", List.of(), null), Usage.ZERO, false));
        }
    }

    private static final ToolBook SCRIPT_ONLY = new ToolBook() {
        private final NumenTool script = new ScriptTool();

        @Override
        public List<NumenTool> all() {
            return List.of(script);
        }

        @Override
        public NumenTool resolve(String name) {
            return script.name().equals(name) ? script : null;
        }
    };

    @TempDir
    Path dir;

    private final Queue<Runnable> clientMain = new ConcurrentLinkedQueue<>();
    private final List<LoopHost> made = new ArrayList<>();
    private StubSeatWorld world;
    private Seats seats;
    private SeatPipe pipe;
    private ClientBrains brains;

    @BeforeEach
    void wire() {
        world = new StubSeatWorld().createdBy(HER, OWNER);
        seats = new Seats(world, THREADS);
        pipe = SeatPipe.connect(seats, OWNER, clientMain::add, THREADS);
        Io io = NumenIo.inline("test");
        LibraryHub hub = LibraryHub.local(new Home(dir.resolve("library"), io), Switches.inMemory(), List.of(), Set.of());
        brains = new ClientBrains(pipe.client(), clientMain::add, companion -> {
            LoopHost host = new LoopHost(new LoopHost.Parts(companion, OWNER, new Home(dir.resolve("her"), io), clientMain::add,
                    pipe.client(), new Echo(), SCRIPT_ONLY, () -> false, () -> EventQueue.DEFAULT_LEVEL, bound -> "a persona",
                    hub::library, id -> "主人", "test"));
            made.add(host);
            return host;
        });
        seats.bodyEntered(HER);
    }

    @AfterEach
    void unplug() {
        brains.leave();
        seats.clear();
        world.close();
    }

    /** 大脑一刻一刻地走,座位上来的回调在它的线程上做,直到条件成立。 */
    private void until(String what, BooleanSupplier done) throws InterruptedException {
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (!done.getAsBoolean() && System.nanoTime() < deadline) {
            for (Runnable task; (task = clientMain.poll()) != null; ) {
                task.run();
            }
            brains.tick();
            Thread.sleep(5);
        }
        assertTrue(done.getAsBoolean(), what);
    }

    private boolean seated(LoopHost host) {
        return host != null && host.catalog() != Catalog.EMPTY;
    }

    @Test
    void aWriteTheServerCouldNotKeepTakesTheSeatAndTheBrainSitsAgainOnTheServersRecord() throws Exception {
        brains.sit(Set.of(HER));
        until("she is seated", () -> seated(brains.get(HER)));
        LoopHost first = brains.get(HER);
        first.submitPrompt("你好");
        until("the first turn is on the server", () -> world.rows(HER).size() >= 2);

        pipe.client().newConversation(HER, world.conversation(HER), List.of());   // 这个会话 id 已经有了:数据库留不下

        until("a new brain sits at her seat", () -> brains.get(HER) != first && seated(brains.get(HER)));
        LoopHost second = brains.get(HER);
        assertNotSame(first, second);
        assertEquals(Rows.replay(world.rows(HER), null).context().size(), second.state().messages(),
                "the brain's transcript is what the server holds");
        assertEquals(2, second.state().messages());
        second.submitPrompt("还在吗");
        until("the second brain writes to the same record", () -> world.rows(HER).size() >= 4);
    }
}
