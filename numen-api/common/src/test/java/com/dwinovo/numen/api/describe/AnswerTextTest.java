package com.dwinovo.numen.api.describe;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 回答写成一行短话:id 后面紧跟着字段的 JSON(给她看的值只有这一种写法),按给的先后,整个写出不折叠;没人说话就只有 id。
 */
class AnswerTextTest {

    /** 按写的先后的一张表。 */
    private static Map<String, Object> fields(Object... pairs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], pairs[i + 1]);
        }
        return out;
    }

    @Test
    void noFieldsIsJustTheId() {
        assertEquals("minecraft:dirt", AnswerText.of("minecraft:dirt", Map.of()));
    }

    @Test
    void fieldsFollowTheIdAsJsonInTheOrderGiven() {
        assertEquals("minecraft:iron_sword{\"custom_name\":\"Excalibur\",\"level\":5,\"lit\":true,\"ratio\":0.5}",
                AnswerText.of("minecraft:iron_sword",
                        fields("custom_name", "Excalibur", "level", 5L, "lit", true, "ratio", 0.5)));
    }

    @Test
    void aQuoteOrALineBreakInAStringIsEscaped() {
        assertEquals("stick{\"custom_name\":\"say \\\"hi\\\"\\nbye\"}",
                AnswerText.of("stick", fields("custom_name", "say \"hi\"\nbye")));
    }

    @Test
    void nothingIsFolded() {
        assertEquals("x{\"a\":[1,2,3,4,5],\"b\":{\"p\":1,\"q\":2,\"r\":3,\"s\":4},\"lines\":[{\"pattern\":\"minecraft:creeper\"}]}",
                AnswerText.of("x", fields(
                        "a", List.of(1L, 2L, 3L, 4L, 5L),
                        "b", fields("p", 1L, "q", 2L, "r", 3L, "s", 4L),
                        "lines", List.of(fields("pattern", "minecraft:creeper")))));
    }
}
