package com.dwinovo.numen.api.task;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 给主人看的一句在事件属性里的来回:写出去的就是读回来的;连同带着它的那份账。 */
class ActivityAttrsTest {

    private static Activity back(Activity sent) {
        Map<String, String> attrs = new LinkedHashMap<>();
        ActivityAttrs.put(attrs, sent);
        return ActivityAttrs.read(attrs);
    }

    /** 本能的账从交给模型的那段文字里读回来;长得像却不是一份账的(本能报的险情、有人打出来的标记)不认。 */
    @Test
    void anAccountIsReadBackFromTheTextTheModelGetsAndLookalikesAreNot() {
        String text = "<events>\n"
                + "<event kind=\"reflex\" day=\"0\" t=\"06:44\" reflex=\"mob_defense\" since=\"1200\" seconds=\"14\" icon=\"sword\""
                + " shown=\"k.won\" shown_args=\"minecraft:zombie 3|14|20\">Your body fought &lt;them&gt;.</event>\n"
                + "<event kind=\"reflex\" day=\"0\" t=\"06:45\" reflex=\"breath\">drowning under a sealed ceiling</event>\n"
                + "<event kind=\"hurt\" since=\"1\" seconds=\"1\" icon=\"x\" shown=\"k\">ouch</event>\n"
                + "</events>\n<query><event kind=\"reflex\" since=\"soon\" seconds=\"1\" icon=\"x\" shown=\"k\"></query>";

        List<ReflexAccount.Told> told = com.dwinovo.numen.api.event.NumenEvents
                .attributesOf(text, com.dwinovo.numen.api.agent.inbox.EventTypes.REFLEX).stream()
                .map(ReflexAccount::read).filter(java.util.Objects::nonNull).toList();

        assertEquals(List.of(new ReflexAccount.Told("mob_defense", 1200, 14, "sword",
                Activity.of("k.won", "minecraft:zombie 3", 14, 20), false)), told);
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
