package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.memory.NoteBook;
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
import com.dwinovo.numen.api.records.MemoryBook;
import com.dwinovo.numen.api.store.Io;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 她的记忆在服务端:主人电脑上旧的札记文件在服务端还没有她的记忆时交一次,交完目录改名,之后清空了记忆旧文件不会再翻回来;
 * 她写下的记忆在库里,下一个坐上座位的大脑一开座位就有。
 */
class MemoryHandoverTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private static final class Idle implements Mind {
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
        brains = new ClientBrains(pipe.client(), clientMain::add, companion -> new LoopHost(new LoopHost.Parts(companion, OWNER,
                new Home(dir.resolve("her"), io), clientMain::add, pipe.client(), new Idle(), SCRIPT_ONLY, () -> false,
                () -> EventQueue.DEFAULT_LEVEL, bound -> "a persona", hub::library, id -> "主人", "test")));
        seats.bodyEntered(HER);
    }

    @AfterEach
    void unplug() {
        brains.leave();
        seats.clear();
        world.close();
    }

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

    private int onServer() {
        return world.read(reads -> MemoryBook.count(reads, HER.toString()));
    }

    /** 服务端说这条连接不再坐她的座位:大脑放掉、再坐上去,读到的是服务端此刻的全部。 */
    private LoopHost sitAgain(LoopHost old) throws InterruptedException {
        pipe.client().newConversation(HER, world.conversation(HER), List.of());   // 会话 id 已经有了:事务失败
        until("a new brain sits", () -> brains.get(HER) != old && seated(brains.get(HER)));
        return brains.get(HER);
    }

    @Test
    void theOldFilesAreHandedOverOnceAndAWipeIsNotUndoneByThem() throws Exception {
        Path memory = Files.createDirectories(dir.resolve("her").resolve("memory"));
        Files.writeString(memory.resolve("iron.md"), "---\nname: iron\ndescription: 铁在东边\ntype: world\nday: 2\n---\n\n山脚下\n",
                StandardCharsets.UTF_8);
        Files.writeString(memory.resolve("home.md"), "---\nname: home\ndescription: 家在山脚\ntype: owner\nday: 1\n---\n\n门朝东\n",
                StandardCharsets.UTF_8);

        brains.sit(Set.of(HER));
        until("she is seated", () -> seated(brains.get(HER)));
        LoopHost first = brains.get(HER);
        until("the old notes are on the server and the directory is renamed",
                () -> onServer() == 2 && !Files.exists(memory) && first.notes().index().size() == 2);
        assertTrue(Files.exists(dir.resolve("her").resolve("memory.handed-over").resolve("iron.md")), "nothing was deleted");
        assertEquals("山脚下", first.notes().read("iron").join().content(), "the body comes from the server");

        first.notes().clear();
        until("the wipe reached the server", () -> onServer() == 0);

        LoopHost second = sitAgain(first);
        assertEquals(0, onServer(), "the old files did not come back after the wipe");
        assertTrue(second.notes().index().isEmpty());
    }

    @Test
    void whatSheWritesIsInTheDatabaseForTheNextBrain() throws Exception {
        brains.sit(Set.of(HER));
        until("she is seated", () -> seated(brains.get(HER)));
        LoopHost first = brains.get(HER);

        first.notes().write("main-base", "主基地 -340,68,120", "world", "门朝东");
        until("it is in the database", () -> onServer() == 1);

        LoopHost second = sitAgain(first);
        assertEquals(List.of("main-base"), second.notes().index().stream().map(NoteBook.Header::name).toList());
        assertEquals("门朝东", second.notes().read("main-base").join().content());
        assertFalse(second.notes().formatXml().isEmpty());
    }
}
