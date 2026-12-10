package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.LlmEndpoint;
import com.dwinovo.numen.api.agent.llm.KeptPicture;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.Cause;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.loop.ModelPort;
import com.dwinovo.numen.api.agent.loop.ModelRequest;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.provider.Picture;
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
import com.google.gson.JsonObject;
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
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 打开会话时,还在上下文里的工具结果引用的图从服务端取回来、放进大脑手边的图,取齐了才算坐稳;服务端没有的那一张不阻塞打开。
 */
class PictureRestoreTest {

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

    private static List<JsonObject> turnWithPictures(List<PictureRef> refs) {
        Rows.Writer writer = new Rows.Writer("t");
        List<JsonObject> rows = new ArrayList<>();
        rows.addAll(writer.write(new ConvoState.Msg.User("<query>look</query>")));
        rows.addAll(writer.write(new ConvoState.Msg.Assistant(new AssistantTurn("",
                List.of(new LlmToolCall("c1", "Camera", "{}")), null))));
        rows.addAll(writer.write(new ConvoState.Msg.Tool("c1", ToolOutcome.success("shot",
                refs.stream().map(ref -> new KeptPicture(ref, "")).toList()))));
        return rows;
    }

    @Test
    void thePicturesStillInTheContextAreFetchedBeforeSheIsSeatedAndAMissingOneDoesNotBlockIt() throws Exception {
        SeatClient client = pipe.client();
        UUID session = client.open(HER).get(5, TimeUnit.SECONDS).conversation().conversation();
        Picture kept = new Picture("image/jpeg", new byte[] {1, 2, 3, (byte) 250});
        client.putPicture(HER, "kept", kept).get(5, TimeUnit.SECONDS);
        client.appendRows(HER, session, turnWithPictures(List.of(
                new PictureRef("kept", "image/jpeg"), new PictureRef("lost", "image/jpeg"))), List.of());

        brains.sit(Set.of(HER));
        until("she is seated", () -> brains.get(HER) != null && brains.get(HER).catalog() != Catalog.EMPTY);

        LoopHost host = brains.get(HER);
        assertArrayEquals(kept.data(), host.pictures().get("kept").data(), "it was in the cache by the time she was seated");
        assertNull(host.pictures().get("lost"), "the server does not have it, so it is not in the cache");
    }

    @Test
    void thePicturesAttachedToTheOwnersWordsAreFetchedBeforeSheIsSeated() throws Exception {
        SeatClient client = pipe.client();
        UUID session = client.open(HER).get(5, TimeUnit.SECONDS).conversation().conversation();
        Picture kept = new Picture("image/jpeg", new byte[] {9, 8, 7});
        client.putPicture(HER, "owner-kept", kept).get(5, TimeUnit.SECONDS);
        Rows.Writer writer = new Rows.Writer("t");
        List<JsonObject> rows = new ArrayList<>();
        rows.addAll(writer.write(new ConvoState.Msg.User("<query>look</query>", false, "player@ab12cd",
                List.of(new PictureRef("owner-kept", "image/jpeg"), new PictureRef("owner-lost", "image/jpeg")))));
        client.appendRows(HER, session, rows, List.of());

        brains.sit(Set.of(HER));
        until("she is seated", () -> brains.get(HER) != null && brains.get(HER).catalog() != Catalog.EMPTY);

        LoopHost host = brains.get(HER);
        assertArrayEquals(kept.data(), host.pictures().get("owner-kept").data());
        assertNull(host.pictures().get("owner-lost"), "the server does not have it, so it is not in the cache");
    }
}
