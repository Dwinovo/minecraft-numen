package com.dwinovo.numen.api.entity;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 谁盯上了她:新盯上的报一次,盯着期间不再报,放弃又盯上的抖动按她挨打同一把窗口去抖;急件用一把全局窗口,交手时都不急。
 */
class TargetingWatchTest {

    private final TargetingWatch<String> watch = new TargetingWatch<>();

    private static TargetingWatch.Report<String> urgent(String key) {
        return new TargetingWatch.Report<>(key, true);
    }

    private static TargetingWatch.Report<String> quiet(String key) {
        return new TargetingWatch.Report<>(key, false);
    }

    @Test
    void aNewHunterIsReportedOnceAndNotWhileItKeepsHunting() {
        assertEquals(List.of(), watch.poll(List.of(), 0, false));
        assertEquals(List.of(urgent("zombie")), watch.poll(List.of("zombie"), 1, false));
        assertEquals(List.of(), watch.poll(List.of("zombie"), 2, false));
        assertEquals(List.of(), watch.poll(List.of("zombie"), 500, false), "盯多久都不再报");
    }

    @Test
    void eachHunterIsItsOwnReportButOnlyTheFirstInAWindowIsUrgent() {
        assertEquals(List.of(urgent("zombie")), watch.poll(List.of("zombie"), 1, false));
        assertEquals(List.of(quiet("skeleton")), watch.poll(List.of("zombie", "skeleton"), 2, false),
                "同一窗口里第二只照常送达,只是不再打断她");
        assertEquals(List.of(urgent("spider")),
                watch.poll(List.of("zombie", "skeleton", "spider"), CompanionHurtWatch.QUIET_TICKS + 2, false),
                "窗口过后新盯上的又是急件");
    }

    @Test
    void whileFightingNewHuntersAreDeliveredButNotUrgent() {
        assertEquals(List.of(quiet("zombie")), watch.poll(List.of("zombie"), 1, true));
        assertEquals(List.of(quiet("skeleton")), watch.poll(List.of("zombie", "skeleton"), 2, true));
        assertEquals(List.of(urgent("creeper")), watch.poll(List.of("zombie", "skeleton", "creeper"), 3, false),
                "交手时不占用急件窗口:一停手,下一只新盯上的照常是急件");
    }

    @Test
    void droppingAndRetargetingInsideTheQuietWindowIsNotReportedAgain() {
        assertEquals(List.of(urgent("zombie")), watch.poll(List.of("zombie"), 0, false));
        assertEquals(List.of(), watch.poll(List.of(), 10, false));
        assertEquals(List.of(), watch.poll(List.of("zombie"), 20, false), "抖动:窗口里又盯上");
        assertEquals(List.of(), watch.poll(List.of("zombie"), 300, false), "窗口过后它若还盯着,也不补发");
    }

    @Test
    void retargetingAfterTheQuietWindowIsReportedAgain() {
        assertEquals(List.of(urgent("zombie")), watch.poll(List.of("zombie"), 0, false));
        assertEquals(List.of(), watch.poll(List.of(), 10, false));
        assertEquals(List.of(urgent("zombie")), watch.poll(List.of("zombie"), CompanionHurtWatch.QUIET_TICKS + 1, false));
    }
}
