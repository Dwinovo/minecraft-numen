package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.seat.ProgramResult;
import com.dwinovo.numen.api.seat.SeatClient;
import com.dwinovo.numen.api.seat.SeatMethods;
import com.dwinovo.numen.api.seat.SeatState;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 大脑这一头的座位程序宿主:受理与结局按"先受理、后结局"交出,不论网线上答复与通知谁先到;连接断了丢掉没交回的。 */
@Tag("mc")
class SeatProgramsTest {

    private static final UUID HER = UUID.fromString("00000000-0000-0000-0000-0000000000c1");

    private final List<RpcMessage.Request> sent = new ArrayList<>();
    private final List<String> heard = new ArrayList<>();
    private final SeatClient seat = new SeatClient(Runnable::run, Runnable::run,
            message -> sent.add((RpcMessage.Request) message));
    private final SeatPrograms programs = new SeatPrograms(seat, HER, Runnable::run, () -> 1, state -> { });

    private static Program.Outcome outcome(String message) {
        return new Program.Outcome("{\"success\":true,\"message\":\"" + message + "\"}",
                new com.dwinovo.numen.script.ScriptCall.Ending(com.dwinovo.numen.script.ScriptCall.Status.OK, null),
                List.of());
    }

    private void run(String id) {
        programs.run(HER, id, "return 1", "Return one", () -> heard.add("accepted " + id),
                ended -> heard.add("ended " + id + " " + ended.message()));
    }

    private void answerAccepted() {
        RpcMessage.Request request = sent.get(sent.size() - 1);
        assertEquals(SeatMethods.PROGRAM_RUN, request.method());
        JsonObject answer = new JsonObject();
        answer.addProperty("accepted", true);
        seat.receive(RpcMessage.Response.ok(request.id(), answer));
    }

    private static ProgramResult result(String id, String message) {
        return new ProgramResult(id, outcome(message), 1, new SeatState("", null, 0, 0));
    }

    @Test
    void theRequestCarriesTheDescription() {
        run("p1");
        assertEquals("Return one", sent.get(0).params().get("description").getAsString());
    }

    @Test
    void acceptanceComesFirstAndTheEndWhenItArrives() {
        run("p1");
        answerAccepted();
        assertEquals(List.of("accepted p1"), heard);
        programs.ended(result("p1", "done"));
        assertEquals(List.of("accepted p1", "ended p1 done"), heard);
    }

    @Test
    void anEndThatArrivesBeforeTheAnswerWaitsForTheAcceptanceToBeGivenFirst() {
        run("p1");
        programs.ended(result("p1", "done"));
        assertTrue(heard.isEmpty());
        answerAccepted();
        assertEquals(List.of("accepted p1", "ended p1 done"), heard);
    }

    @Test
    void aRefusalIsGivenOnceAsTheEndWithoutAnAcceptance() {
        run("p1");
        RpcMessage.Request request = sent.get(0);
        JsonObject refused = result("p1", "no room").toJson();
        refused.addProperty("accepted", false);
        seat.receive(RpcMessage.Response.ok(request.id(), refused));
        assertEquals(List.of("ended p1 no room"), heard);
        programs.ended(result("p1", "again"));
        assertEquals(1, heard.size(), "nothing is waiting for p1 any more");
    }

    @Test
    void whenTheConnectionIsLostWhatWasNotHandedBackIsDroppedWithoutBeingCalled() {
        run("p1");
        answerAccepted();
        programs.lost();
        programs.ended(result("p1", "late"));
        assertEquals(List.of("accepted p1"), heard);
    }
}
