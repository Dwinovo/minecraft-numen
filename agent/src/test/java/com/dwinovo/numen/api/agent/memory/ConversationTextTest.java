package com.dwinovo.numen.api.agent.memory;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.dwinovo.numen.api.agent.llm.KeptPicture;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 摘要的原料里,工具结果带的图是一句"附了几张图",图本身不进去。 */
class ConversationTextTest {

    @Test
    void aPictureIsOneSentenceInTheMaterial() {
        String one = ToolOutcome.success("saw a tree", List.of(new KeptPicture(new PictureRef("a", "image/png"), "")));
        String two = ToolOutcome.success("saw two", List.of(new KeptPicture(new PictureRef("a", "image/png"), ""),
                new KeptPicture(new PictureRef("b", "image/png"), "")));
        assertEquals("[Tool result]: saw a tree\n(1 picture attached)\n\n[Tool result]: saw two\n(2 pictures attached)",
                ConversationText.of(List.of(new ConvoState.Msg.Tool("c1", one), new ConvoState.Msg.Tool("c2", two))));
    }

    @Test
    void aResultWithoutPicturesReadsAsBefore() {
        assertEquals("[Tool result]: saw a tree",
                ConversationText.of(List.of(new ConvoState.Msg.Tool("c1", ToolOutcome.success("saw a tree")))));
    }

    @Test
    void theOwnersPicturesAreOneSentenceTooAndAnImageOnlyMessageStillAppears() {
        ConvoState.Msg withText = new ConvoState.Msg.User("<query>看这个</query>", false, "player@ab12cd",
                List.of(new PictureRef("a", "image/png")));
        ConvoState.Msg onlyImage = new ConvoState.Msg.User("<query></query>", false, "player@ab12cd",
                List.of(new PictureRef("b", "image/png"), new PictureRef("c", "image/jpeg")));

        assertEquals("[User]: <query>看这个</query>\n(1 picture attached)\n\n"
                        + "[User]: <query></query>\n(2 pictures attached)",
                ConversationText.of(List.of(withText, onlyImage)));
    }
}
