package com.dwinovo.numen.plugins.minecraft.partner;

import com.dwinovo.numen.api.Questions;
import com.dwinovo.numen.plugins.minecraft.NumenApiFixture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuickQuestionsTest {
    @Test
    void exactReadOnlyMessages() {
        assertEquals("minecraft:iron_ingot", QuickQuestions.topic(" 我还有多少铁锭？  "));
        assertEquals("minecraft:torch", QuickQuestions.topic("你包里有几根火把"));
        assertEquals("minecraft:diamond", QuickQuestions.topic("我还有多少颗钻石？"));
        assertEquals("minecraft:diamond", QuickQuestions.topic("钻石有几个"));
        assertEquals("minecraft:iron_ingot", QuickQuestions.topic("查一下我背包里还有多少个铁锭"));
        assertEquals("minecraft:arrow", QuickQuestions.topic("你还剩几支箭"));
        assertEquals("minecraft:diamond", QuickQuestions.topic("钻石还剩多少"));
        assertEquals("minecraft:oak_log", QuickQuestions.topic("查一下橡木原木的数量"));
        assertEquals("minecraft:torch", QuickQuestions.topic("How many torches do I have?"));
        assertEquals("space", QuickQuestions.topic("背包还有几个空位"));
        assertEquals("where", QuickQuestions.topic("我在哪儿？"));
    }

    @Test
    void neverInterceptsRequestsToActOrMixedSentences() {
        assertNull(QuickQuestions.match(null));
        for (String text : List.of("查一下铁锭", "查一下铁锭和铁轨", "挖32个钻石", "给我一些铁锭", "我有多少铜粉", "你在哪，跟我来",
                "我有多少铁锭和煤", "我有多少组钻石", "你有多少个钻石就给我多少个", "家在哪", "你在哪\n", "你在哪？然后挖矿", "你在哪" + "？".repeat(65))) {
            assertNull(QuickQuestions.match(text), text);
        }
    }

    @Test
    @Tag("mc")
    void registeredVanillaQueryMatchesWithoutAConnection() {
        NumenApiFixture.install();
        var vanilla = Questions.LOCAL_QUERY.answerers().values().stream()
                .filter(matcher -> matcher.apply("你在哪") != null).toList();
        assertEquals(1, vanilla.size());
        assertNull(vanilla.get(0).apply("帮我挖矿"));
    }
}
