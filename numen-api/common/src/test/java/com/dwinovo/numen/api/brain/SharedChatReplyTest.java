package com.dwinovo.numen.api.brain;
import com.dwinovo.numen.api.agent.provider.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SharedChatReplyTest {
    private AssistantTurn turn(String text) { return new AssistantTurn(text,List.of(),null); }
    @Test void semanticsComeFromModelOutputRatherThanWordsInTheQuestion() {
        assertEquals("", SharedChatReply.parse(turn("{\"reply\":\"挖矿很有意思\",\"action\":null}")).action());
        assertEquals("give equipment",SharedChatReply.parse(turn("{\"reply\":\"先等主人批准\",\"action\":\"give equipment\"}")).action());
    }
    @ParameterizedTest @ValueSource(strings={"", "   ", "plain answer", "{}", "{\"reply\":\"\",\"action\":null}","{\"reply\":\"ok\"}","[]"})
    void malformedRepliesNeverBecomeActions(String text) { assertThrows(RuntimeException.class,()->SharedChatReply.parse(turn(text))); }
    @Test void unsolicitedToolCallsAreRejectedEvenWithValidJson() {
        var t=new AssistantTurn("{\"reply\":\"ok\",\"action\":null}",List.of(new LlmToolCall("id","lua","{}")),null);
        assertThrows(RuntimeException.class,()->SharedChatReply.parse(t));
    }
}
