package com.dwinovo.numen.api.agent.llm;

import com.dwinovo.numen.api.agent.llm.ConvoState.Msg;
import com.dwinovo.numen.api.agent.provider.AssistantTurn;
import com.dwinovo.numen.api.agent.provider.LlmToolCall;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RepeatLedgerTest {
    private final List<Msg> rows = new ArrayList<>();
    private void add(String name, String args, String receipt) {
        String id="r"+rows.size();
        rows.add(new Msg.Assistant(new AssistantTurn("", List.of(new LlmToolCall(id,name,args)),null)));
        rows.add(new Msg.Tool(id,receipt));
    }

    private static String data(List<Msg> wire, int n) {
        return ToolOutcome.modelText(((Msg.Tool)wire.get(2*n+1)).content());
    }

    @Test void sixSuccessesUseOneAnchorAndKeepActualTimings() {
        String content = "\nreturned: " + "stock ".repeat(80);
        for (int i=0; i<6; i++) add("Lua","{}",ToolOutcome.success("ok · 1 call · "+i+" s"+content));
        var wire=WireHistory.foldRepeated(rows);
        assertTrue(data(wire,0).endsWith(content));
        for (int i=1; i<6; i++) {
            assertTrue(data(wire,i).startsWith("ok · 1 call · "+i+" s\n"));
            assertTrue(data(wire,i).contains("identical"));
            assertTrue(data(rows,i).endsWith(content));
            assertSame(rows.get(i*2),wire.get(i*2));
        }
        assertEquals(wire,WireHistory.foldRepeated(rows));
    }

    @Test void doNotFoldDifferentCountsPartialOutputsOrNewData() {
        String first="ok · 1 call · 0 s\nreturned: "+"x".repeat(400);
        add("Lua","{}",ToolOutcome.success(first));
        add("Lua","{}",ToolOutcome.success(first.replace("1 call","2 calls")));
        add("Lua","{}",ToolOutcome.success(first+"changed"));
        add("Lua","{}",ToolOutcome.failure(first+"changed"));
        add("Lua","{}",ToolOutcome.success(first+"\nstderr:\nmodified"));
        add("Lua","{}",ToolOutcome.success(first+"\nstderr:\nmodified"));
        assertSame(rows,WireHistory.foldRepeated(rows));
    }

    @Test
    void onlyConsecutiveIdenticalSuccessesWithMatchingArgumentsAreFolded() {
        String content = ToolOutcome.success("reference material ".repeat(50));
        add("reference", "{}", content);
        add("reference", "{}", content);
        add("reference", "{\"q\":2}", content);
        add("other", "{\"q\":2}", content);
        var wire = WireHistory.foldRepeated(rows);
        assertTrue(data(wire, 1).contains("identical"));
        assertEquals("r2", ((Msg.Tool) wire.get(3)).toolCallId());
        assertSame(rows.get(5), wire.get(5));
        assertSame(rows.get(7), wire.get(7));
        var fresh = rows.subList(2, 8);
        assertSame(fresh, WireHistory.foldRepeated(fresh));
    }

    @Test
    void picturesFailuresAndRawTextStayIntact() {
        String longText = "abc ".repeat(100);
        for (String value : List.of(longText, ToolOutcome.failure(longText), ToolOutcome.success(longText,
                List.of(new KeptPicture(new PictureRef("image", "image/png"), ""))))) {
            add("lookup", "{}", value);
            add("lookup", "{}", value);
        }
        assertSame(rows, WireHistory.foldRepeated(rows));
    }
}
