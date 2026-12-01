package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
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
import com.dwinovo.numen.api.task.Schedule;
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
 * 她的日程在服务端:主人电脑上旧的日程文件在服务端还没有她的日程时交一次,交完文件改名,之后删光了日程旧文件不会再翻回来;
 * 面板上的那份镜像只由服务端的答复换掉。
 */
class ScheduleHandoverTest {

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

    private List<Schedule> onServer() {
        return world.timers().schedules(HER);
    }

    /** 服务端说这条连接不再坐她的座位:大脑放掉、再坐上去,读到的是服务端此刻的全部。 */
    private LoopHost sitAgain(LoopHost old) throws InterruptedException {
        pipe.client().newConversation(HER, world.conversation(HER), List.of());   // 会话 id 已经有了:事务失败
        until("a new brain sits", () -> brains.get(HER) != old && seated(brains.get(HER)));
        return brains.get(HER);
    }

    @Test
    void theOldFileIsHandedOverOnceAndDeletingEverythingIsNotUndoneByIt() throws Exception {
        Path file = dir.resolve("her").resolve("schedules.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "{\"v\":1,\"schedules\":[{\"id\":\"1a2b3c4d\",\"text\":\"看看炉子\",\"every\":2000,\"next\":9000},"
                + "{\"id\":\"5e6f7a8b\",\"text\":\"喂鸡\",\"every\":24000,\"next\":30000}]}", StandardCharsets.UTF_8);

        brains.sit(Set.of(HER));
        until("she is seated", () -> seated(brains.get(HER)));
        LoopHost first = brains.get(HER);
        until("the old schedules are on the server, mirrored, and the file is renamed",
                () -> onServer().size() == 2 && first.schedules().size() == 2 && !Files.exists(file));
        assertTrue(Files.exists(dir.resolve("her").resolve("schedules.handed-over.json")), "nothing was deleted");
        assertEquals(List.of(new Schedule("1a2b3c4d", "看看炉子", 2000, 9000), new Schedule("5e6f7a8b", "喂鸡", 24000, 30000)),
                first.schedules(), "the ids and the due times came across");

        for (Schedule s : List.copyOf(first.schedules())) {
            java.util.concurrent.CompletableFuture<Boolean> deleted = first.deleteSchedule(s.id());
            until("the answer to the delete came back", deleted::isDone);
            assertTrue(deleted.get());
        }
        until("the mirror followed the answers", () -> first.schedules().isEmpty());
        assertEquals(List.of(), onServer());

        LoopHost second = sitAgain(first);
        assertEquals(List.of(), onServer(), "the old file did not come back");
        assertTrue(second.schedules().isEmpty());
    }

    @Test
    void theMirrorIsReplacedOnlyByTheServersAnswers() throws Exception {
        brains.sit(Set.of(HER));
        until("she is seated", () -> seated(brains.get(HER)));
        LoopHost first = brains.get(HER);

        java.util.concurrent.CompletableFuture<SeatClient.SchedulePut> refused = first.putSchedule(null, " ", 3000);
        until("the refusal came back", refused::isDone);
        assertEquals("a schedule needs words to say", refused.get().refused());
        assertEquals(List.of(), first.schedules(), "a refusal changes nothing");

        java.util.concurrent.CompletableFuture<SeatClient.SchedulePut> put = first.putSchedule(null, "巡逻", 3000);
        until("the stored one came back and is mirrored", () -> put.isDone() && first.schedules().size() == 1);
        assertEquals(onServer(), first.schedules());

        LoopHost second = sitAgain(first);
        assertEquals(onServer(), second.schedules(), "the next brain reads them from seat/open");
    }
}
