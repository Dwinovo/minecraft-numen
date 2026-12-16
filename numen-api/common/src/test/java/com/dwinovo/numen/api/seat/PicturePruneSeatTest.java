package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.db.Engine;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 图离开上下文就从服务端删:整理边界写进记录、开新会话时,她上下文与队列都不再引用的图删掉,别的留着。 */
class PicturePruneSeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatClient client;

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HER, OWNER);
        seats = new Seats(world, THREADS);
        client = SeatPipe.connect(seats, OWNER, Runnable::run, THREADS).client();
    }

    @AfterEach
    void unplug() {
        seats.clear();
        world.close();
    }

    private static <T> T get(CompletableFuture<T> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private void store(String... ids) throws Exception {
        for (String id : ids) {
            get(client.putPicture(HER, id, new Picture("image/jpeg", new byte[] {1, 2, 3})));
        }
    }

    private static ConvoState.Msg withPicture(String id) {
        return new ConvoState.Msg.User("<query>look</query>", false, null, List.of(new PictureRef(id, "image/jpeg")));
    }

    /** 写与读同在一条车道上:再坐一次座位,等前面的写都落了。 */
    private void settle() throws Exception {
        get(client.open(HER));
    }


    @ParameterizedTest
    @EnumSource(Engine.class)
    void aCompactionDeletesWhatNothingReferencesAnymoreAndKeepsTheRest(Engine engine) throws Exception {
        wire(engine);
        UUID session = get(client.open(HER)).conversation().conversation();
        store("before", "kept", "after", "queued", "orphan");
        get(client.pushQueue(HER, List.of(EventQueue.said("see", 1L, "owner", null, 1L, List.of(new PictureRef("queued", "image/jpeg"))))));
        Rows.Writer writer = new Rows.Writer("t");

        List<JsonObject> early = new java.util.ArrayList<>(writer.write(withPicture("before")));
        early.addAll(writer.write(withPicture("kept")));
        client.appendRows(HER, session, early, List.of());
        settle();
        assertNotNull(get(client.picture(HER, "orphan")), "an ordinary append deletes nothing");

        List<JsonObject> compaction = new java.util.ArrayList<>(writer.compact("[summary]", 1, new JsonObject()));
        compaction.addAll(writer.write(withPicture("after")));
        client.appendRows(HER, session, compaction, List.of());
        settle();

        assertNull(get(client.picture(HER, "before")), "referenced only before the boundary");
        assertNull(get(client.picture(HER, "orphan")), "never referenced");
        for (String survivor : List.of("kept", "after", "queued")) {
            assertNotNull(get(client.picture(HER, survivor)), survivor);
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aNewConversationDeletesTheOldOnesPicturesExceptThoseStillQueued(Engine engine) throws Exception {
        wire(engine);
        UUID session = get(client.open(HER)).conversation().conversation();
        store("old", "queued");
        Rows.Writer writer = new Rows.Writer("t");
        client.appendRows(HER, session, writer.write(withPicture("old")), List.of());
        get(client.pushQueue(HER, List.of(EventQueue.said("see", 1L, "owner", null, 1L, List.of(new PictureRef("queued", "image/jpeg"))))));
        settle();

        client.newConversation(HER, UUID.randomUUID(), List.of());
        settle();

        assertNull(get(client.picture(HER, "old")));
        assertNotNull(get(client.picture(HER, "queued")));
    }
}
