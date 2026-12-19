package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.program.ProgramHost;
import com.dwinovo.numen.api.seat.ProgramResult;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.seat.SeatState;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * 大脑把她的程序交给座位去跑({@link ProgramHost} 的这一头):一整段程序经 {@code program/run} 送到服务端的身体旁边,服务端受理(或不受理)
 * 就答复,结局另经 {@code program/ended} 通知到;切断、叫停身体各是座位上的一个请求。结局里带着那一刻她的样子,交给 {@code states}。
 *
 * <p>线程:交回受理与结局都在 {@code main} 上(座位的答复与通知在网络线程上到,这里切回大脑的线程)。答复与通知上线的先后不保,
 * 这里按"先受理、后结局"的顺序交出。
 */
final class SeatPrograms implements ProgramHost {

    /** 一段送出去、结局还没交回的程序。 */
    private static final class Route {
        final Runnable accepted;
        final Consumer<Program.Outcome> ended;
        /** 受理已经交出去了。 */
        boolean acceptedGiven;
        /** 结局比受理的答复先到:等受理交出去之后再交。 */
        ProgramResult early;

        Route(Runnable accepted, Consumer<Program.Outcome> ended) {
            this.accepted = accepted;
            this.ended = ended;
        }
    }

    private final SeatClient seat;
    private final UUID companion;
    private final Executor main;
    private final LongSupplier generation;
    private final Consumer<SeatState> states;
    /** 结局还没交回的程序,按编号;只在 {@code main} 上读写。 */
    private final Map<String, Route> routes = new HashMap<>();

    SeatPrograms(SeatClient seat, UUID companion, Executor main, LongSupplier generation,
                 Consumer<SeatState> states) {
        this.seat = seat;
        this.companion = companion;
        this.main = main;
        this.generation = generation;
        this.states = states;
    }

    @Override
    public void run(UUID who, String programId, String code, String description, Runnable accepted,
                    Consumer<Program.Outcome> ended) {
        routes.put(programId, new Route(accepted, ended));
        seat.run(companion, generation.getAsLong(), programId, code, description)
                .whenComplete((refused, failed) -> main.execute(() -> answered(programId, refused, failed)));
    }

    private void answered(String programId, Optional<ProgramResult> refused, Throwable failed) {
        Route route = routes.get(programId);
        if (route == null) {   // 连接断了、她被遣散了:不等了
            return;
        }
        if (failed != null) {
            routes.remove(programId);
            Throwable cause = failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
            Constants.LOG.warn("[numen-seat] program {} of {} did not run: {}", programId, companion, cause.toString());
            route.ended.accept(Program.Outcome.refused("the program did not run: " + cause.getMessage()));
        } else if (refused.isPresent()) {
            routes.remove(programId);
            states.accept(refused.get().state());
            route.ended.accept(refused.get().outcome());
        } else {
            route.acceptedGiven = true;
            route.accepted.run();
            if (route.early != null) {
                finish(programId, route, route.early);
            }
        }
    }

    /** 服务端通知一段受理了的程序结束了。 */
    void ended(ProgramResult result) {
        String programId = result.program();
        Route route = routes.get(programId);
        if (route == null) {   // 不等了的就没有收件人
            return;
        }
        if (route.acceptedGiven) {
            finish(programId, route, result);
        } else {
            route.early = result;
        }
    }

    private void finish(String programId, Route route, ProgramResult result) {
        routes.remove(programId);
        states.accept(result.state());
        route.ended.accept(result.outcome());
    }

    @Override
    public void cutOff(UUID who, String programId, boolean stopBody) {
        seat.cut(companion, programId, stopBody).whenComplete((done, failed) -> logged("cut", failed));
    }

    @Override
    public void stopBody(UUID who) {
        seat.stopBody(companion).whenComplete((state, failed) -> main.execute(() -> {
            if (failed == null) {
                states.accept(state);
            }
            logged("body stop", failed);
        }));
    }

    @Override
    public void lost() {
        routes.clear();
    }

    private void logged(String what, Throwable failed) {
        if (failed != null) {
            Constants.LOG.warn("[numen-seat] {} for {} was not delivered: {}", what, companion, failed.toString());
        }
    }
}
