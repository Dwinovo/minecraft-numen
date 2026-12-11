package com.dwinovo.numen.api.scene;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 场景的答复:装得进一条座位消息的就是场景,装不下的是说明多大的拒绝;两种答复在 JSON 里来回不变。 */
class SceneReplyTest {

    @Test
    void aSceneThatFitsInOneMessageIsDelivered() {
        String exactly = "x".repeat(SceneReply.MAX_CHARS);

        assertEquals(new SceneReply.Delivered(exactly), SceneReply.fitting(exactly));
    }

    @Test
    void aSceneThatDoesNotFitIsRefusedWithItsSizeAndTheLimit() {
        SceneReply.Refused refused = assertInstanceOf(SceneReply.Refused.class, SceneReply.fitting("x".repeat(SceneReply.MAX_CHARS + 1)));

        assertTrue(refused.why().contains(String.valueOf(SceneReply.MAX_CHARS + 1))
                && refused.why().contains(String.valueOf(SceneReply.MAX_CHARS)) && refused.why().contains("smaller range"), refused.why());
    }

    @Test
    void bothAnswersSurviveTheirJson() {
        for (SceneReply reply : new SceneReply[] {new SceneReply.Delivered("abc=="), new SceneReply.Refused("no cow@3f9a1c nearby")}) {
            assertEquals(reply, SceneReply.fromJson(reply.toJson()));
        }
    }
}
