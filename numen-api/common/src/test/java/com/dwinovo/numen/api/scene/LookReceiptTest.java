package com.dwinovo.numen.api.scene;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 工具交回的几行字:前两行一定有,后五行没有内容就不写;谁在画面里带着代号,玩家带名字,她自己写 you。 */
class LookReceiptTest {

    private static Shot shot(String cutAway, List<Shot.Seen> inFrame, List<Shot.Seen> hidden, List<String> entities,
                             List<String> blockEntities, int leftOut, boolean partlyUnloaded) {
        return new Shot(new byte[0], "north-east and down", 25, 25, 25, cutAway, inFrame, List.of(), hidden, entities,
                blockEntities, leftOut, partlyUnloaded);
    }

    @Test
    void entitiesTooCrowdedToMarkGetALineOfTheirOwn() {
        Shot shot = new Shot(new byte[0], "north", 65, 40, 65, "", List.of(new Shot.Seen("player@1a2b3c", "", true)),
                List.of(new Shot.Seen("cow@aaaaaa", "", false), new Shot.Seen("cow@bbbbbb", "", false)), List.of(), List.of(),
                List.of(), 0, false);

        String text = LookReceipt.of(new SceneRequest(Optional.empty(), SceneRequest.View.BEHIND, 32), shot);

        assertTrue(text.contains("In frame: you (player@1a2b3c)."), text);
        assertTrue(text.contains("In frame without a label (too crowded to mark): cow@aaaaaa, cow@bbbbbb. "
                + "A smaller range, or one of them as target, shows them apart."), text);
    }

    @Test
    void everyLineWhenThereIsSomethingToSayOnEach() {
        Shot shot = shot("everything from y=66 up, because the centre is under cover",
                List.of(new Shot.Seen("player@ab12cd", "Her", true), new Shot.Seen("cow@3f9a1c", "", false),
                        new Shot.Seen("player@77aa01", "Steve", false)),
                List.of(new Shot.Seen("zombie@112233", "", false)),
                List.of("create:contraption", "create:contraption"), List.of("modid:thing"), 3, true);

        assertEquals("""
                Picture: above view of cow@3f9a1c, camera looking north-east and down.
                Shown: 25x25x25 blocks around the centre.
                Cut away: everything from y=66 up, because the centre is under cover.
                In frame: you (player@ab12cd), cow@3f9a1c, player@77aa01 Steve.
                Hidden behind blocks: zombie@112233.
                Not drawn: 2 entities could not be drawn (create:contraption, create:contraption); 1 block entity could not be drawn (modid:thing); 3 more entities were left out (too many); part of this area is not loaded.""",
                LookReceipt.of(new SceneRequest(Optional.of(new SceneRequest.Target.Entity("cow@3f9a1c")),
                        SceneRequest.View.ABOVE, 12), shot));
    }

    @Test
    void onlyTheFirstTwoLinesWhenThereIsNothingElse() {
        assertEquals("""
                Picture: eyes view of you, camera looking north-east and down.
                Shown: 25x25x25 blocks around the centre.""",
                LookReceipt.of(new SceneRequest(Optional.empty(), SceneRequest.View.EYES, 12),
                        shot("", List.of(), List.of(), List.of(), List.of(), 0, false)));
    }

    @Test
    void aCellIsWrittenTheWayTheProgramsWriteOne() {
        String first = LookReceipt.of(new SceneRequest(Optional.of(new SceneRequest.Target.Cell(12, 64, -30)),
                SceneRequest.View.ABOVE, 12), shot("", List.of(), List.of(), List.of(), List.of(), 0, false)).lines().findFirst().orElseThrow();

        assertEquals("Picture: above view of {x = 12, y = 64, z = -30}, camera looking north-east and down.", first);
    }

    @Test
    void theNotDrawnLineCountsEachKindAndNamesTheOnesThatFailed() {
        String receipt = LookReceipt.of(new SceneRequest(Optional.empty(), SceneRequest.View.BEHIND, 12),
                shot("", List.of(), List.of(), List.of("minecraft:player"), List.of(), 1, false));

        assertEquals("Not drawn: 1 entity could not be drawn (minecraft:player); 1 more entity was left out (too many).",
                receipt.lines().reduce((first, last) -> last).orElseThrow());
        String blockEntities = LookReceipt.of(new SceneRequest(Optional.empty(), SceneRequest.View.BEHIND, 12),
                shot("", List.of(), List.of(), List.of(), List.of("a:b", "c:d"), 0, false));
        assertEquals("Not drawn: 2 block entities could not be drawn (a:b, c:d).", blockEntities.lines().reduce((first, last) -> last).orElseThrow());
    }

    @Test
    void anUnloadedPartAloneIsAlsoNotDrawn() {
        String receipt = LookReceipt.of(new SceneRequest(Optional.empty(), SceneRequest.View.BEHIND, 12),
                shot("", List.of(), List.of(), List.of(), List.of(), 0, true));

        assertEquals("Not drawn: part of this area is not loaded.", receipt.lines().reduce((first, last) -> last).orElseThrow());
    }
}
