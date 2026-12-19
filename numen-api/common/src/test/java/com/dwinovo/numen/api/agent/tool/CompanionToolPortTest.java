package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.loop.ToolPort;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.script.ScriptCall;
import com.dwinovo.numen.api.program.ProgramHost;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同伴的工具口:跑 Lua 的那个工具的调用整段交给 {@link ProgramHost};回执交给等它的那次调用,放在后台的、等的时候被抢先的、
 * 切断的没人等,作为一条事件交给收件的人。
 */
class CompanionToolPortTest {

    private static final UUID HER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @BeforeAll
    static void tools() {
        if (ToolRegistry.resolve("Lua") == null) {
            ToolRegistry.register(new ScriptTool());
        }
        if (ToolRegistry.resolve(AskUserQuestionTool.NAME) == null) {
            ToolRegistry.register(new AskUserQuestionTool());
        }
    }

    /**
     * 记下工具口对程序宿主做的每件事;受理与结局按编号记着,{@link #accept}、{@link #end} 扮宿主交回。程序的编号是工具口随机取的:
     * 记录与交回里按派出的先后叫 P1、P2……,{@link #id} 换回真的编号。
     */
    private static final class Host implements ProgramHost {
        final List<String> did = new ArrayList<>();
        final List<String> ids = new ArrayList<>();
        final Map<String, Runnable> accepted = new HashMap<>();
        final Map<String, Consumer<Program.Outcome>> ended = new HashMap<>();

        @Override
        public void run(UUID companion, String programId, String code, String description, Runnable accepted,
                        Consumer<Program.Outcome> ended) {
            ids.add(programId);
            did.add("run " + name(programId) + " " + code + " | " + description);
            this.accepted.put(programId, accepted);
            this.ended.put(programId, ended);
        }

        @Override
        public void cutOff(UUID companion, String programId, boolean stopBody) {
            did.add("cutOff " + name(programId) + " " + stopBody);
        }

        @Override
        public void stopBody(UUID companion) {
            did.add("stopBody");
        }

        @Override
        public void lost() {
            did.add("lost");
        }

        String name(String programId) {
            return "P" + (ids.indexOf(programId) + 1);
        }

        String id(String name) {
            return ids.get(Integer.parseInt(name.substring(1)) - 1);
        }

        void accept(String name) {
            accepted.get(id(name)).run();
        }

        void end(String name, Program.Outcome outcome) {
            ended.remove(id(name)).accept(outcome);
        }
    }

    private final Host host = new Host();
    private final QuestionDesk desk = new QuestionDesk();
    private final List<String> late = new ArrayList<>();
    private final CompanionToolPort port = new CompanionToolPort(HER, () -> new com.dwinovo.numen.api.agent.tool.ToolAnchor() {
        @Override
        public UUID entityUuid() {
            return HER;
        }

        @Override
        public com.dwinovo.numen.api.agent.memory.NoteBook notes() {
            throw new UnsupportedOperationException();
        }

        @Override
        public com.dwinovo.numen.api.agent.skill.SkillRegistry skills() {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<String> searchApi(String query, int maxResults) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> listContacts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> readMessages(String contact, Long before, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> sendMessage(String to, String message, boolean everyone) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.scene.SceneReply> scene(
                com.dwinovo.numen.api.scene.SceneRequest request) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.agent.llm.KeptPicture> keepPicture(
                com.dwinovo.numen.api.agent.provider.Picture picture) {
            throw new UnsupportedOperationException();
        }

        @Override
        public QuestionDesk questions() {
            return desk;
        }

        @Override
        public boolean channelVisit() {
            return false;
        }
    }, host, new ToolBook() {
        @Override
        public List<NumenTool> all() {
            return ToolRegistry.all();
        }

        @Override
        public NumenTool resolve(String name) {
            return ToolRegistry.resolve(name);
        }
    }, (program, description, outcome) -> late.add(host.name(program) + " | " + description + " | " + outcome.receipt()));
    private final List<String> finished = new ArrayList<>();
    private final ToolPort.Sink sink = new ToolPort.Sink() {
        @Override
        public void started(LlmToolCall call) {
        }

        @Override
        public void finished(LlmToolCall call, String resultJson) {
            finished.add(call.id() + " " + resultJson);
        }

        @Override
        public void settled() {
        }
    };

    private static LlmToolCall program(String id) {
        return new LlmToolCall(id, "Lua", ScriptTool.args("plugin.work.dig({x = 1, y = 2, z = 3})", "Dig one block").toString());
    }

    private static LlmToolCall background(String id) {
        return new LlmToolCall(id, "Lua", ScriptTool.backgroundArgs("plugin.work.dig({x = 1, y = 2, z = 3})",
                "Dig one block").toString());
    }

    private static Program.Outcome ended(String receipt) {
        return new Program.Outcome(receipt, new ScriptCall.Ending(ScriptCall.Status.OK, null), List.of());
    }

    private static Program.Outcome stopped(String receipt) {
        return new Program.Outcome(receipt, new ScriptCall.Ending(ScriptCall.Status.STOPPED, null), List.of());
    }

    private static com.dwinovo.numen.api.agent.inbox.EventQueue.Entry ownerSpeaks() {
        return new com.dwinovo.numen.api.agent.inbox.EventQueue.Entry(com.dwinovo.numen.api.agent.inbox.EventTypes.QUERY,
                "<query>hi</query>", 0, false);
    }

    @Test
    void aProgramIsHandedOverWholeAndItsReceiptIsTheCallsResult() {
        port.run(List.of(program("c1")), sink);
        assertEquals(List.of("run P1 plugin.work.dig({x = 1, y = 2, z = 3}) | Dig one block"), host.did);
        assertTrue(host.id("P1").matches("p[0-9a-f]{6}"), "the program has an id of its own: " + host.id("P1"));
        assertEquals(1, port.programsRunning());

        host.accept("P1");
        assertTrue(finished.isEmpty(), "waiting for the program, not for its acceptance");
        host.end("P1", ended("{\"success\":true,\"message\":\"done\"}"));
        assertEquals(List.of("c1 {\"success\":true,\"message\":\"done\"}"), finished);
        assertTrue(late.isEmpty());
        assertEquals(0, port.programsRunning());
    }

    @Test
    void aProgramRunInTheBackgroundSettlesTheCallWhenAcceptedAndItsReceiptComesLaterAsAnEvent() {
        port.run(List.of(background("c1"), program("c2")), sink);
        assertTrue(finished.isEmpty(), "the call waits for the server to accept");

        host.accept("P1");
        assertEquals(1, finished.size());
        assertTrue(ToolOutcome.modelText(finished.get(0).substring(3)).contains("Program " + host.id("P1")
                + " is running in the background")
                && finished.get(0).contains("program_ended"), finished.get(0));
        assertEquals(2, port.programsRunning(), "c1 still runs with no call waiting for it, and c2 is in flight");
        assertTrue(host.did.get(host.did.size() - 1).startsWith("run P2"), "the next call of the batch goes on");

        host.end("P1", ended("{\"success\":true,\"message\":\"dug\"}"));
        assertEquals(List.of("P1 | Dig one block | {\"success\":true,\"message\":\"dug\"}"), late);
        assertEquals(1, finished.size(), "the receipt is not a second result of the call");
    }

    @Test
    void aBackgroundProgramTheServerRefusedSettlesTheCallWithTheRefusalAndNothingComesLater() {
        port.run(List.of(background("c1")), sink);
        host.end("P1", Program.Outcome.refused("the server is running as many programs as it allows"));

        assertEquals(1, finished.size());
        assertTrue(finished.get(0).contains("as many programs as it allows"), finished.get(0));
        assertTrue(late.isEmpty());
        assertEquals(0, port.programsRunning());
    }

    @Test
    void anUrgentInputMovesTheProgramTheCallWaitsForToTheBackgroundAndTheRestOfTheBatchIsNotRun() {
        port.run(List.of(program("c1"), program("c2")), sink);
        host.accept("P1");

        port.arrived(ownerSpeaks(), true);

        assertEquals(2, finished.size());
        assertTrue(finished.get(0).startsWith("c1 ") && finished.get(0).contains("your owner spoke; program " + host.id("P1")
                + " moved to the background and keeps running; its receipt arrives as a program_ended event."),
                finished.get(0));
        assertTrue(finished.get(1).startsWith("c2 ") && finished.get(1).contains("Not run"), finished.get(1));
        assertEquals(1, port.programsRunning(), "the program still runs");
        assertEquals(List.of("run P1 plugin.work.dig({x = 1, y = 2, z = 3}) | Dig one block"), host.did,
                "the server was told nothing: the program just goes on");

        host.end("P1", ended("{\"success\":true,\"message\":\"finished by itself\"}"));
        assertEquals(1, late.size());
        assertTrue(late.get(0).startsWith("P1 | Dig one block | "), late.get(0));
        assertEquals(2, finished.size(), "the receipt goes to her as an event, not as the old call's result");
    }

    @Test
    void aNonUrgentInputDoesNotMoveTheProgram() {
        port.run(List.of(program("c1")), sink);
        port.arrived(ownerSpeaks(), false);
        assertTrue(finished.isEmpty());
    }

    @Test
    void theStopButtonCutsEveryProgramItLaunchedInTheBackgroundOrNotAndTheirReceiptsComeAsEvents() {
        port.run(List.of(background("c1"), program("c2")), sink);
        host.accept("P1");   // P1 (call c1) is in the background, P2 (call c2) is in flight

        assertEquals(List.of("c2"), port.cancel(true));
        assertEquals(List.of("run P1 plugin.work.dig({x = 1, y = 2, z = 3}) | Dig one block",
                "run P2 plugin.work.dig({x = 1, y = 2, z = 3}) | Dig one block", "cutOff P1 true", "cutOff P2 true",
                "stopBody"), host.did);
        assertEquals(1, finished.size(), "only c1's acceptance was settled before; the batch is void now");

        host.end("P2", stopped("{\"success\":false,\"message\":\"cut off\"}"));
        host.end("P1", stopped("{\"success\":false,\"message\":\"cut off too\"}"));
        assertEquals(2, late.size());
        assertEquals(1, finished.size(), "the void batch gets nothing");
        assertEquals(0, port.programsRunning());
    }

    @Test
    void aCutOffThatIsNotTheStopButtonDoesNotStopTheBody() {
        port.run(List.of(program("c1")), sink);
        port.cancel(false);
        assertTrue(host.did.stream().noneMatch(did -> did.equals("stopBody")), host.did.toString());
        assertTrue(host.did.contains("cutOff P1 false"));
    }

    @Test
    void whenTheConnectionIsLostTheServerOwnsTheReceiptsAndNothingIsEmitted() {
        port.run(List.of(background("c1")), sink);
        host.accept("P1");
        port.run(List.of(program("c2")), sink);

        port.connectionLost();

        assertTrue(host.did.contains("lost"));
        assertEquals(0, port.programsRunning());
        assertTrue(late.isEmpty(), "the server stores the event itself");
        assertEquals(2, finished.size(), "the call that was waiting is settled with a failure");
        assertTrue(ToolOutcome.failed(finished.get(1).substring(3)) && finished.get(1).contains("connection to the server was lost"),
                finished.get(1));
    }

    private static LlmToolCall question(String id) {
        return new LlmToolCall(id, AskUserQuestionTool.NAME, "{\"questions\":[{\"question\":\"Which?\",\"header\":\"h\","
                + "\"options\":[{\"label\":\"a\",\"description\":\"\"},{\"label\":\"b\",\"description\":\"\"}]}]}");
    }

    @Test
    void aQuestionStaysPendingUntilTheOwnerAnswersAndThenItsAnswerIsTheCallsResult() {
        port.run(List.of(question("q1")), sink);
        assertNotNull(desk.pending());
        assertTrue(finished.isEmpty(), "the call waits for the owner");

        desk.pending().pick(1);
        assertEquals(1, finished.size());
        assertTrue(finished.get(0).startsWith("q1 "), finished.get(0));
        assertTrue(ToolOutcome.modelText(finished.get(0).substring(3)).contains("\"Which?\"=\"b\""), finished.get(0));
        assertNull(desk.pending());
    }

    @Test
    void theStopButtonEndsAPendingQuestionLikeAnyOtherCallAndTheLateAnswerGoesNowhere() {
        port.run(List.of(question("q1")), sink);
        Asking asking = desk.pending();

        assertEquals(List.of("q1"), port.cancel(true));
        assertNull(desk.pending(), "the panel is taken down");
        asking.pick(0);
        assertTrue(finished.isEmpty(), "the batch is void: no result is handed to the model");
        assertEquals(List.of("stopBody"), host.did);
    }

    @Test
    void anUrgentInputSettlesAPendingQuestionWithWhatInterruptedIt() {
        port.run(List.of(question("q1"), question("q2")), sink);
        assertEquals(List.of(), finished);

        port.arrived(new com.dwinovo.numen.api.agent.inbox.EventQueue.Entry(
                com.dwinovo.numen.api.agent.inbox.EventTypes.OWNER_HURT, "<event>x</event>", 0, true), true);

        assertEquals(2, finished.size(), "the question is settled and the rest of the batch is not run");
        assertTrue(finished.get(0).contains("Stopped before your owner answered (an urgent owner_hurt event arrived)"),
                finished.get(0));
        assertTrue(finished.get(1).contains("Not run"), finished.get(1));
        assertNull(desk.pending());
    }

    @Test
    void aLeavingCompanionCutsAPendingQuestionOffThroughTheSamePath() {
        port.run(List.of(question("q1")), sink);
        port.cancel(false);
        assertNull(desk.pending());
        assertTrue(host.did.stream().noneMatch(did -> did.equals("stopBody")));
    }
}
