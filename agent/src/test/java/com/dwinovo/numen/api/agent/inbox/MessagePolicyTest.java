package com.dwinovo.numen.api.agent.inbox;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MessagePolicyTest {
    @Test void onlyExplicitControlsStopWork() {
        assertEquals(MessagePolicy.Mode.PAUSE, MessagePolicy.parse("停下任务！").mode());
        assertEquals(MessagePolicy.Mode.RESUME, MessagePolicy.parse("/resume").mode());
        assertEquals(MessagePolicy.Mode.CANCEL, MessagePolicy.parse("取消当前任务").mode());
        for (String text : new String[]{"不要停止挖矿", "他说‘停止’是什么意思？", "暂停是不是会丢进度", "你停下以后再说"}) {
            assertEquals(MessagePolicy.Mode.QUEUE, MessagePolicy.parse(text).mode(), text);
        }
    }
    @Test void onlyAnExplicitPriorityCommandPromotesNaturalLanguage() {
        var queued = MessagePolicy.parse("/queue 你在干什么？");
        assertEquals(MessagePolicy.Mode.QUEUE, queued.mode());
        assertEquals("你在干什么？", queued.text());
        for (String text : new String[]{"你在干什么？", "你先过来，我给你装备", "你要去干什么？我给你装备，你先过来。",
                "先别挖，这句话只是台词", "先别打这个词是什么意思"}) {
            assertEquals(MessagePolicy.Mode.QUEUE, MessagePolicy.parse(text).mode(), text);
            assertEquals(text, MessagePolicy.parse(text).text(), "语义原样交给模型");
        }
        assertEquals(MessagePolicy.Mode.NOW, MessagePolicy.parse("/now 改去东边").mode());
    }
}
