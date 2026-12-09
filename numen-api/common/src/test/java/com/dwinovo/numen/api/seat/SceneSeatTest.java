package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 要一份场景:请求在座位上被读成一份 {@link SceneRequest} 交给世界,世界的答复原样回来;写得不对的当场被拒,世界不被问。 */
class SceneSeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatClient client;

    @BeforeEach
    void wire() {
        world = new StubSeatWorld().createdBy(HER, OWNER);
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

    @Test
    void theThreeItemsReachTheWorldAsOneRequestAndItsAnswerComesBack() throws Exception {
        get(client.open(HER));
        world.sceneReply = new SceneReply.Delivered("the-encoded-scene");

        SceneReply reply = get(client.scene(HER, "cow@3f9a1c", "above", 20));

        assertEquals(new SceneReply.Delivered("the-encoded-scene"), reply);
        assertEquals(1, world.sceneRequests.size());
        SceneRequest request = world.sceneRequests.get(0);
        assertEquals(Optional.of(new SceneRequest.Target.Entity("cow@3f9a1c")), request.target());
        assertEquals(SceneRequest.View.ABOVE, request.view());
        assertEquals(20, request.range());
    }

    @Test
    void leavingEveryItemOutAsksForTheDefaults() throws Exception {
        get(client.open(HER));
        world.sceneReply = new SceneReply.Delivered("s");

        get(client.scene(HER, null, null, null));

        SceneRequest request = world.sceneRequests.get(0);
        assertEquals(Optional.empty(), request.target());
        assertEquals(SceneRequest.DEFAULT_VIEW, request.view());
        assertEquals(SceneRequest.DEFAULT_RANGE, request.range());
    }

    @Test
    void aRefusalFromTheWorldComesBackAsARefusal() throws Exception {
        get(client.open(HER));
        world.sceneReply = new SceneReply.Refused("no cow@3f9a1c nearby");

        assertEquals(new SceneReply.Refused("no cow@3f9a1c nearby"), get(client.scene(HER, "cow@3f9a1c", null, null)));
    }

    @Test
    void aRequestThatIsNotWrittenRightIsRefusedWithoutAskingTheWorld() throws Exception {
        get(client.open(HER));

        SceneReply badView = get(client.scene(HER, null, "sideways", null));
        SceneReply badRange = get(client.scene(HER, null, null, 99));
        SceneReply badTarget = get(client.scene(HER, "the cow", null, null));

        assertTrue(assertInstanceOf(SceneReply.Refused.class, badView).why().contains("unknown view 'sideways'"));
        assertTrue(assertInstanceOf(SceneReply.Refused.class, badRange).why().contains("range 99 is out of bounds"));
        assertTrue(assertInstanceOf(SceneReply.Refused.class, badTarget).why().contains("neither an entity id"));
        assertTrue(world.sceneRequests.isEmpty(), "the world was asked about a request that could not be read");
    }

    @Test
    void aConnectionThatDoesNotSitAtHerSeatCannotAsk() {
        ExecutionException failed = assertThrows(ExecutionException.class,
                () -> client.scene(HER, null, null, null).get(10, TimeUnit.SECONDS));

        assertTrue(String.valueOf(failed.getCause().getMessage()).contains("is not open"));
        assertTrue(world.sceneRequests.isEmpty());
    }
}
