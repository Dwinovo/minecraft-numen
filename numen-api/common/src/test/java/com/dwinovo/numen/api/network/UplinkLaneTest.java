package com.dwinovo.numen.api.network;

import com.dwinovo.numen.api.network.payload.FragmentPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 客户端的上行队列:包按交来的先后发出,分片预算不够就等、不丢,连接断了排着的作废。 */
class UplinkLaneTest {

    private static FragmentPayload fragment(int index, int bytes) {
        return new FragmentPayload(FragmentPayload.TO_SERVER_ID, 1, index, 3, Optional.empty(), new byte[bytes]);
    }

    private static List<Integer> indexes(List<CustomPacketPayload> sent) {
        return sent.stream().map(p -> ((FragmentPayload) p).index()).toList();
    }

    @Test
    void fragmentsOverTheBucketWaitAndAllArriveInOrder() throws Exception {
        List<CustomPacketPayload> sent = new CopyOnWriteArrayList<>();
        CountDownLatch all = new CountDownLatch(3);
        // 桶只装得下一片,每秒回 1000 字节:三片之间各隔约 0.1 秒
        UplinkLane lane = new UplinkLane(new TokenBucket(100, 1000, System::nanoTime), packet -> {
            sent.add(packet);
            all.countDown();
        });
        long start = System.nanoTime();

        lane.submit(List.of(fragment(0, 100), fragment(1, 100), fragment(2, 100)));

        assertTrue(all.await(10, TimeUnit.SECONDS));
        assertEquals(List.of(0, 1, 2), indexes(sent));
        assertTrue(System.nanoTime() - start >= 150_000_000L, "the second and third had to wait for the bucket");
    }

    @Test
    void whatWasWaitingWhenTheConnectionDroppedIsNotSent() throws Exception {
        List<CustomPacketPayload> sent = new CopyOnWriteArrayList<>();
        CountDownLatch first = new CountDownLatch(1);
        CountDownLatch next = new CountDownLatch(1);
        UplinkLane lane = new UplinkLane(new TokenBucket(100, 100, System::nanoTime), packet -> {
            sent.add(packet);
            first.countDown();
            if (packet instanceof FragmentPayload f && f.message() == 2) {
                next.countDown();
            }
        });

        lane.submit(List.of(fragment(0, 100), fragment(1, 100)));
        assertTrue(first.await(10, TimeUnit.SECONDS));
        lane.reset();
        lane.submit(List.of(new FragmentPayload(FragmentPayload.TO_SERVER_ID, 2, 0, 1, Optional.empty(), new byte[10])));

        assertTrue(next.await(10, TimeUnit.SECONDS));
        assertEquals(List.of(0, 0), indexes(sent), "the second fragment of the old connection never went out");
    }
}
