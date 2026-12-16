package com.dwinovo.numen.api.network;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.payload.FragmentPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 客户端往服务端发包的那一条队列:所有上行的包按交来的先后经同一条线程发出,所以顺序不变。分片先过令牌桶({@link TokenBucket}):
 * 预算不够就在这条线程上等,不丢、不乱序,服务端按同一组数拦上行({@link UplinkBudget})也就不会拦到正当的上传。
 * 交包的一方(主线程或任何线程)只往队列里放,不等。
 *
 * <p>桶只有服务端的一半大:包在网络上一时堆积、同一刻到达时,也不会越过服务端的线。
 */
public final class UplinkLane {

    private final TokenBucket bucket;
    private final Consumer<CustomPacketPayload> send;
    private final ExecutorService thread = Executors.newSingleThreadExecutor(task -> {
        Thread t = new Thread(task, "numen-uplink");
        t.setDaemon(true);
        return t;
    });
    /** 连接换了就加一:换之前交来的、还没发完的包作废。 */
    private final AtomicLong epoch = new AtomicLong();

    public UplinkLane(TokenBucket bucket, Consumer<CustomPacketPayload> send) {
        this.bucket = bucket;
        this.send = send;
    }

    /** 这条消息的包排进队列,按先后发出。 */
    public void submit(List<CustomPacketPayload> packets) {
        long mine = epoch.get();
        thread.execute(() -> sendAll(packets, mine));
    }

    /** 连接断了:排着的包作废,桶回满。 */
    public void reset() {
        epoch.incrementAndGet();
        bucket.refillFully();
    }

    private void sendAll(List<CustomPacketPayload> packets, long mine) {
        try {
            for (CustomPacketPayload packet : packets) {
                if (epoch.get() != mine) {
                    return;
                }
                if (packet instanceof FragmentPayload fragment) {
                    TimeUnit.NANOSECONDS.sleep(bucket.reserve(fragment.chunk().length));
                    if (epoch.get() != mine) {
                        return;
                    }
                }
                send.accept(packet);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException failed) {
            // 一条消息中途发不出去,剩下的片没有用了;后面的消息照常发
            Constants.LOG.error("[numen-net] a message could not be sent to the server and is dropped", failed);
        }
    }
}
