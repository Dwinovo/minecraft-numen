package com.dwinovo.numen.api.task;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 给主人看的一句在事件属性里的来回:写出去的就是读回来的。 */
class ActivityAttrsTest {

    private static Activity back(Activity sent) {
        Map<String, String> attrs = new LinkedHashMap<>();
        ActivityAttrs.put(attrs, sent);
        return ActivityAttrs.read(attrs);
    }

    @Test
    void anActivityWithoutWordsWritesOnlyItsKey() {
        Map<String, String> attrs = new LinkedHashMap<>();
        ActivityAttrs.put(attrs, Activity.of("numen_minecraft.activity.fighting"));

        assertEquals(Map.of("shown", "numen_minecraft.activity.fighting"), attrs);
        assertEquals(Activity.of("numen_minecraft.activity.fighting"), ActivityAttrs.read(attrs));
    }

    @Test
    void wordsAreJoinedByABarAndComeBackOneByOne() {
        Map<String, String> attrs = new LinkedHashMap<>();
        ActivityAttrs.put(attrs, Activity.of("k", "minecraft:zombie 3, minecraft:skeleton 1", 12, 20));

        assertEquals("minecraft:zombie 3, minecraft:skeleton 1|12|20", attrs.get("shown_args"));
        assertEquals(List.of("minecraft:zombie 3, minecraft:skeleton 1", "12", "20"), ActivityAttrs.read(attrs).args());
    }

    @Test
    void aBarOrABackslashInsideAWordSurvives() {
        Activity sent = Activity.of("k", "a|b", "c\\d", "", "e\\");

        assertEquals(sent, back(sent));
    }

    @Test
    void anEmptyWordIsNotTheSameAsNoWords() {
        assertEquals(List.of(""), back(Activity.of("k", "")).args());
        assertEquals(List.of(), back(Activity.of("k")).args());
    }

    @Test
    void attributesWithoutAShownKeyReadAsNothing() {
        assertNull(ActivityAttrs.read(Map.of("reflex", "mlg")));
    }
}
