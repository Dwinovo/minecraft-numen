package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.seat.Catalog;
import com.dwinovo.numen.api.seat.SeatClient;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * 这台电脑上跑着的大脑({@link LoopHost}):玩家创建的每只同伴一个,跟着他连上的那台服务器。连上服务器、名册到了,按名册里创建者是他的
 * 同伴各开一个座位、各建一个大脑;名册上没有了的(遣散)或断线,大脑收掉。哪一只的大脑在哪、谁来找它,只问这一处。
 *
 * <p>不碰客户端类:产品里由客户端那一头({@code ClientSeats})带着 MC 的连接、客户端主线程来调,单测与评测带着进程内的管道。
 *
 * <p>线程:{@link #sit}、{@link #leave}、{@link #tick} 在大脑的线程(客户端主线程)上;{@link #of} 任何线程。
 */
public final class ClientBrains {

    private final Map<UUID, LoopHost> hosts = new ConcurrentHashMap<>();
    private final SeatClient seat;
    private final Executor main;
    private final Function<UUID, LoopHost> create;
    private final Set<UUID> sitting = ConcurrentHashMap.newKeySet();
    private BiConsumer<UUID, LoopHost> changed = (companion, host) -> { };

    /**
     * @param seat   这条到服务器的座位连接
     * @param main   大脑的线程
     * @param create 给一只同伴建大脑(家、模型、工具……由产品接线)
     */
    public ClientBrains(SeatClient seat, Executor main, Function<UUID, LoopHost> create) {
        this.seat = seat;
        this.main = main;
        this.create = create;
        seat.onCatalogChanged((companion, version) -> main.execute(() -> refetch(companion)));
        seat.onSeatLost((companion, reason) -> main.execute(() -> lost(companion, reason)));
    }

    /**
     * 一只同伴的大脑建起来({@code host} 是它)或放掉了({@code host} 是 {@code null}):就在那一刻、大脑的线程上告诉 {@code changed}。
     * 跟着她大脑的东西(主人客户端上她的视图、气泡与语音)由这里建、由这里换,不等有人来找。
     */
    public void onBrainChanged(BiConsumer<UUID, LoopHost> changed) {
        this.changed = changed;
    }

    /** 这只同伴的大脑;这条连接上此刻没有挂着(座位还没坐上、没坐成,或刚被放掉)是 {@code null}。 */
    public LoopHost get(UUID companion) {
        return hosts.get(companion);
    }

    /** 这条连接上跑着的所有大脑。 */
    public Collection<LoopHost> all() {
        return hosts.values();
    }

    /**
     * 名册变了:{@code mine} 是这位玩家的那些同伴。还没坐的坐上(建大脑、开座位、取目录),已经不在名册上的放掉。
     */
    public void sit(Set<UUID> mine) {
        for (UUID gone : Set.copyOf(sitting)) {
            if (!mine.contains(gone)) {
                release(gone);
            }
        }
        for (UUID companion : mine) {
            if (sitting.add(companion)) {
                open(companion);
            }
        }
    }

    private void open(UUID companion) {
        LoopHost host = create.apply(companion);
        hosts.put(companion, host);
        changed.accept(companion, host);
        seat.open(companion)
                .thenCompose(opened -> seat.catalog(companion).thenApply(Catalog::fromJson)
                        .thenCompose(catalog -> host.restorePictures(opened)
                                .thenAccept(restored -> main.execute(() -> host.attach(opened, catalog)))))
                .whenComplete((done, failed) -> {
                    if (failed != null) {
                        main.execute(() -> {
                            Constants.LOG.warn("[numen-mind] could not sit at the seat of {}: {}", companion,
                                    failed.toString());
                            release(companion);
                        });
                    }
                });
    }

    /** 服务端说这条连接不再坐她的座位了:和断线重连她这一只一样,大脑放掉,再坐上去,接着服务端答的状态。 */
    private void lost(UUID companion, String reason) {
        if (!sitting.contains(companion)) {
            return;
        }
        Constants.LOG.info("[numen-mind] the server took the seat of {} ({}); sitting at it again", companion, reason);
        release(companion);
        if (sitting.add(companion)) {
            open(companion);
        }
    }

    private void refetch(UUID companion) {
        LoopHost host = hosts.get(companion);
        if (host == null) {
            return;
        }
        seat.catalog(companion).whenComplete((json, failed) -> main.execute(() -> {
            if (failed != null) {
                Constants.LOG.warn("[numen-mind] could not read the new catalog of {}: {}", companion, failed.toString());
            } else {
                host.catalogChanged(Catalog.fromJson(json));
            }
        }));
    }

    private void release(UUID companion) {
        sitting.remove(companion);
        LoopHost host = hosts.remove(companion);
        if (host != null) {
            host.dispose();
            host.detach();
            changed.accept(companion, null);
        }
    }

    /** 每个客户端刻一次:各只的大脑往前走一步。 */
    public void tick() {
        for (UUID companion : sitting) {
            LoopHost host = hosts.get(companion);
            if (host != null) {
                host.tick();
            }
        }
    }

    /** 断线:所有大脑收掉。重连时每只重新坐上去,读到的是服务端的全部状态。 */
    public void leave() {
        for (UUID companion : Set.copyOf(sitting)) {
            release(companion);
        }
        seat.close();
    }
}
