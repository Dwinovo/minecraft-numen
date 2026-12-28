package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HistoryProjectionTest {
    private static final String HEAD = "ok · 8 calls · 12 s\nstderr:\n";
    private static final String LONG = HEAD + "dug stone\n".repeat(230)
            + "\nreturned: {\"put\":8}\nstdout:\n";

    private static List<Msg> rows(int count) {
        List<Msg> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            rows.add(new Msg.Tool("id-" + i, ToolOutcome.success(LONG)));
        }
        return rows;
    }

    @Test
    void advancesInBatchesAndKeepsTheReturnValueAndStoredHistory() {
        var first = rows(11);
        assertSame(first, HistoryProjection.apply(first));
        var original = rows(15);
        var wire = HistoryProjection.apply(original);
        assertEquals(rows(15), original);
        for (int i = 0; i < 4; i++) {
            var result = (Msg.Tool) wire.get(i);
            assertEquals("id-" + i, result.toolCallId());
            String text = ToolOutcome.modelText(result.content());
            assertEquals(600, text.length());
            assertTrue(text.startsWith(HEAD));
            assertTrue(text.contains("shortened"));
            assertTrue(text.endsWith("returned: {\"put\":8}"));
        }
        for (int i = 4; i < 15; i++) assertSame(original.get(i), wire.get(i));
        assertEquals(wire, HistoryProjection.apply(original));
    }

    @Test
    void keepsFailuresDocumentationPicturesAndOtherToolOutput() {
        var rows = rows(12);
        rows.set(0, new Msg.Tool("0", ToolOutcome.failure(LONG)));
        rows.set(1, new Msg.Tool("1", ToolOutcome.success(HEAD + "<functions expanded=\"1\">" + LONG)));
        rows.set(2, new Msg.Tool("2", ToolOutcome.success(LONG,
                List.of(new KeptPicture(new PictureRef("p", "image/png"), "")))));
        rows.set(3, new Msg.Tool("3", ToolOutcome.success("other tool " + LONG)));
        assertSame(rows, HistoryProjection.apply(rows));
    }

    @Test
    void keepsUnrecognizedFieldsAndUnwrappedText() {
        var rows = rows(12);
        String withData = ToolOutcome.success(LONG).replaceFirst("\\{", "{\"data\":42,");
        rows.set(0, new Msg.Tool("0", withData));
        rows.set(1, new Msg.Tool("1", LONG));
        rows.set(2, new Msg.Tool("2", ToolOutcome.success(HEAD + "<skill_content name=\"x\">" + LONG)));
        rows.set(3, new Msg.Tool("3", "ok · " + "{".repeat(700)));
        assertSame(rows, HistoryProjection.apply(rows));
    }

    @Test
    void projectionKeepsAllProtocolPairsAndLeavesSimilarLookingTextAlone() {
        List<Msg> messages = new ArrayList<>();
        messages.add(new Msg.User("Collect iron"));
        for (int i = 0; i < 12; i++) {
            String id = "r" + i;
            var call = new LlmToolCall(id, "Lua", "{}");
            messages.add(new Msg.Assistant(new AssistantTurn("", List.of(call), null)));
            String body = i == 0 ? "ok · inventory\n" + LONG : LONG;
            messages.add(new Msg.Tool(id, ToolOutcome.success(body)));
        }
        var paired = ProtocolView.forWire(messages);
        var wire = HistoryProjection.apply(paired);
        assertEquals(25, wire.size());
        for (int i = 0; i < 12; i++) {
            assertSame(paired.get(i * 2 + 1), wire.get(i * 2 + 1));
            var tool = (Msg.Tool) wire.get(i * 2 + 2);
            assertEquals("r" + i, tool.toolCallId());
            if (i == 0 || i >= 4) assertSame(paired.get(i * 2 + 2), tool);
            else assertTrue(ToolOutcome.modelText(tool.content()).contains("[Tool result shortened."));
        }
    }

    @Test
    void doesNotSplitASurrogatePairAtTheCut() {
        for (int offset = 0; offset <= 1; offset++) {
            var rows = rows(12);
            rows.set(0, new Msg.Tool("0", ToolOutcome.success(HEAD + " ".repeat(offset) + "🐈".repeat(600))));
            String text = ToolOutcome.modelText(((Msg.Tool) HistoryProjection.apply(rows).get(0)).content());
            assertTrue(text.contains("shortened"));
            assertFalse(text.codePoints().anyMatch(c -> c >= 0xD800 && c <= 0xDFFF));
        }
    }
}
