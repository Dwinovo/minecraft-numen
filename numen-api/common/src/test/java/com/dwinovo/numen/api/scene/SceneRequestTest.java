package com.dwinovo.numen.api.scene;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 说话人写下的三项怎么读成一份请求:每一项可以没有,没有就是默认;写得不对的说明哪一项、要什么样子。 */
class SceneRequestTest {

    @Test
    void everyItemMayBeLeftOut() {
        SceneRequest request = SceneRequest.parse(null, null, null);

        assertEquals(Optional.empty(), request.target());
        assertEquals(SceneRequest.View.BEHIND, request.view());
        assertEquals(12, request.range());
        assertEquals(request, SceneRequest.parse("  ", "", null), "blank is as good as left out");
    }

    @Test
    void whatIsWrittenBackReadsAsTheSameRequest() {
        for (SceneRequest request : new SceneRequest[] {
                SceneRequest.parse(null, null, null),
                SceneRequest.parse("cow@3f9a1c", "above", 20),
                SceneRequest.parse("12 64 -30", "eyes", SceneRequest.MIN_RANGE),
                SceneRequest.parse("-1 0 7", "behind", SceneRequest.MAX_RANGE)}) {
            String target = request.target().map(SceneRequest.Target::wire).orElse(null);

            assertEquals(request, SceneRequest.parse(target, request.view().wire(), request.range()));
        }
    }

    @Test
    void aTargetIsAnEntityIdOrThreeCoordinates() {
        assertEquals(Optional.of(new SceneRequest.Target.Entity("cow@3f9a1c")), SceneRequest.parse("cow@3f9a1c", null, null).target());
        assertEquals(Optional.of(new SceneRequest.Target.Entity("player@ab12cd")), SceneRequest.parse(" player@ab12cd ", null, null).target());
        assertEquals(Optional.of(new SceneRequest.Target.Cell(12, 64, -30)), SceneRequest.parse("12 64 -30", null, null).target());
        assertEquals(Optional.of(new SceneRequest.Target.Cell(-1, 0, 7)), SceneRequest.parse("-1   0\t7", null, null).target());
    }

    @Test
    void aTargetThatIsNeitherIsRefusedWithBothWaysToWriteIt() {
        for (String bad : new String[] {"the cow", "cow@3f9a1", "12 64", "12 64 -30 5", "1.5 64 2", "99999999999 0 0"}) {
            String why = assertThrows(IllegalArgumentException.class, () -> SceneRequest.parse(bad, null, null)).getMessage();
            assertTrue(why.contains("target '" + bad + "'") && why.contains("cow@3f9a1c") && why.contains("\"x y z\""), why);
        }
    }

    @Test
    void aViewIsOneOfTheThreeByName() {
        for (SceneRequest.View view : SceneRequest.View.values()) {
            assertEquals(view, SceneRequest.parse(null, view.wire(), null).view());
        }
        assertEquals(SceneRequest.View.EYES, SceneRequest.parse(null, " Eyes ", null).view());

        String why = assertThrows(IllegalArgumentException.class, () -> SceneRequest.parse(null, "sideways", null)).getMessage();
        assertTrue(why.contains("unknown view 'sideways'") && why.contains("behind, above, eyes"), why);
    }

    @Test
    void aRangeStaysWithinItsBounds() {
        assertEquals(SceneRequest.MIN_RANGE, SceneRequest.parse(null, null, SceneRequest.MIN_RANGE).range());
        assertEquals(SceneRequest.MAX_RANGE, SceneRequest.parse(null, null, SceneRequest.MAX_RANGE).range());
        for (int bad : new int[] {SceneRequest.MIN_RANGE - 1, SceneRequest.MAX_RANGE + 1, 0, -5}) {
            String why = assertThrows(IllegalArgumentException.class, () -> SceneRequest.parse(null, null, bad)).getMessage();
            assertTrue(why.contains("range " + bad + " is out of bounds") && why.contains("4 to 32"), why);
        }
    }
}
