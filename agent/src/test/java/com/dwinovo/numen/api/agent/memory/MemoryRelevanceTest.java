package com.dwinovo.numen.api.agent.memory;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MemoryRelevanceTest {
    private record Row(String name, String description) {}
    private static List<Row> find(String query, List<Row> notes) {
        return MemoryRelevance.rank(query, notes, Row::name, Row::description);
    }

    @Test
    void localChinesePhrasesAndNamesAreRankedBeforeNewerPartialMatches() {
        var east = new Row("east-store", "东门箱里留有铁锭");
        var west = new Row("west", "西门箱里有木材");
        var unrelated = new Row("rail", "铁路");
        var notes = List.of(unrelated, west, east);
        assertEquals(List.of(east, west), find("把铁锭留在东门箱", notes));
        assertEquals(List.of(east), find("ＥＡＳＴ-ＳＴＯＲＥ", notes));
        assertTrue(find("铁", notes).isEmpty());
        assertTrue(find("where is wheat?", notes).isEmpty());
    }

    @Test
    void capsAndRetainsStableOrderOnTies() {
        var notes = java.util.stream.IntStream.range(0, 50).mapToObj(i -> new Row("n" + i, "oak wood")).toList();
        assertEquals(notes.subList(0, 4), find("WOOD", notes));
        assertTrue(find("!".repeat(600) + "wood", notes).isEmpty());
    }
}
