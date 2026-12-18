package com.dwinovo.numen.api.agent.llm;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 自定义思考值只允许普通 token:去首尾空白,挡住空白、控制字符、结构字符与超长输入。 */
class CustomThinkingTest {

    @Test
    void validTokensSurviveAndAreTrimmed() {
        assertEquals("high", CustomThinking.normalize("  high  "));
        assertEquals("xhigh", CustomThinking.normalize("\txhigh\n"));
        assertTrue(CustomThinking.valid("low"));
        assertTrue(CustomThinking.valid("max"));
        assertTrue(CustomThinking.valid("low-medium_1:2.3"));
        assertTrue(CustomThinking.valid("a".repeat(64)));
    }

    @Test
    void blankAndInvalidValuesNormalizeToOff() {
        assertEquals("", CustomThinking.normalize(null));
        assertEquals("", CustomThinking.normalize("   "));
        assertFalse(CustomThinking.valid(""));
        assertFalse(CustomThinking.valid("   "));
        assertEquals("", CustomThinking.normalize("two words"));
        assertEquals("", CustomThinking.normalize("a\nb"));
        assertEquals("", CustomThinking.normalize("{\"a\":1}"));
        assertEquals("", CustomThinking.normalize("a\"b"));
        assertEquals("", CustomThinking.normalize("a\\b"));
        assertEquals("", CustomThinking.normalize("§cRED"));
        assertEquals("", CustomThinking.normalize("-leading"));
        assertEquals("", CustomThinking.normalize("a".repeat(65)));
        assertEquals("", CustomThinking.normalize("中文"));
    }
}
