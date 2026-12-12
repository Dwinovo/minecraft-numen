package com.dwinovo.numen.api.agent.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 更新快照的工具裁出来的文本:只留用到的字段、一个厂家一行、读得回来。 */
class ModelsDevSlimTest {

    @Test
    void slimKeepsOnlyUsedFieldsAndReadsBackTheSame() {
        String slim = ModelsDevSlim.slim(ModelsDevTest.SAMPLE);
        assertFalse(slim.contains("description"));
        assertFalse(slim.contains("OPENAI_API_KEY"));
        assertFalse(slim.contains("\"input\":272000"), "limit.input 不用");
        assertFalse(slim.contains("shape"));
        assertEquals(ModelsDev.parse(ModelsDevTest.SAMPLE), ModelsDev.parse(slim));
        assertEquals(8, slim.lines().filter(l -> l.startsWith("\"")).count(), "一个厂家一行");
    }

    @Test
    void slimKeepsTheStatusSoDeprecatedModelsAreDroppedWhenRead() {
        String slim = ModelsDevSlim.slim(ModelsDevTest.SAMPLE);
        assertTrue(slim.contains("deprecated"));
        assertNull(ModelsDev.parse(slim).get("deepseek").model("deepseek-old"));
    }
}
