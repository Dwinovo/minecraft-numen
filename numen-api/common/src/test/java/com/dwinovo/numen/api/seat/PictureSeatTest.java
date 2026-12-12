package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.db.Engine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 她拍的图存在服务端:只有坐着她座位的连接能存,存进她此刻在写的会话;她的主人能按编号取,别人的图和没有一样。 */
class PictureSeatTest {

    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STRANGER = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000c2");
    private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();

    private StubSeatWorld world;
    private Seats seats;
    private SeatClient client;

    private void wire(Engine engine) {
        world = new StubSeatWorld(engine).createdBy(HER, OWNER).createdBy(OTHER, OWNER);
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

    private static String failureOf(CompletableFuture<?> future) {
        ExecutionException failed = assertThrows(ExecutionException.class, () -> future.get(10, TimeUnit.SECONDS));
        return String.valueOf(failed.getCause().getMessage());
    }

    private static Picture jpeg(int size) {
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) {
            data[i] = (byte) (i * 31);
        }
        return new Picture("image/jpeg", data);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPictureStoredFromHerSeatComesBackByteForByte(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        Picture shot = jpeg(100_000);

        get(client.putPicture(HER, "p1", shot));

        Picture back = get(client.picture(HER, "p1"));
        assertEquals("image/jpeg", back.mediaType());
        assertArrayEquals(shot.data(), back.data());
        assertNull(get(client.picture(HER, "nope")), "an id that is not there is answered as none");
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aConnectionThatDoesNotSitAtHerSeatCannotStore(Engine engine) throws Exception {
        wire(engine);

        assertTrue(failureOf(client.putPicture(HER, "p1", jpeg(10))).contains("is not open"));
        assertNull(get(client.picture(HER, "p1")));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void onlyHerOwnerMayFetchAPicture(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        get(client.putPicture(HER, "p1", jpeg(10)));
        SeatClient stranger = SeatPipe.connect(seats, STRANGER, Runnable::run, THREADS).client();

        assertTrue(failureOf(stranger.picture(HER, "p1")).contains("not the owner"));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anotherCompanionsPictureIsAnsweredAsNone(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        get(client.open(OTHER));
        get(client.putPicture(HER, "p1", jpeg(10)));

        assertNull(get(client.picture(OTHER, "p1")), "the id exists, but not in her conversations");
        assertEquals(10, get(client.picture(HER, "p1")).data().length);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPictureOverTheLimitIsRefusedWithTheSizeAndTheLimit(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));

        get(client.putPicture(HER, "ok", jpeg(PictureGate.MAX_BYTES)));
        assertEquals(PictureGate.MAX_BYTES, get(client.picture(HER, "ok")).data().length, "exactly the limit is fine");
        String refused = failureOf(client.putPicture(HER, "big", jpeg(PictureGate.MAX_BYTES + 1)));
        assertTrue(refused.contains(String.valueOf(PictureGate.MAX_BYTES + 1)) && refused.contains(String.valueOf(PictureGate.MAX_BYTES)), refused);
        assertNull(get(client.picture(HER, "big")));
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void anIdThatIsAlreadyThereIsRefusedAndTheFirstPictureStays(Engine engine) throws Exception {
        wire(engine);
        get(client.open(HER));
        Picture first = jpeg(20);
        get(client.putPicture(HER, "p1", first));

        failureOf(client.putPicture(HER, "p1", jpeg(30)));
        assertArrayEquals(first.data(), get(client.picture(HER, "p1")).data());
    }
}
