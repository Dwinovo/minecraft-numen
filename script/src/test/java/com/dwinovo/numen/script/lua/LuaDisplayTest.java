package com.dwinovo.numen.script.lua;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 给模型读的值:一律紧凑的 JSON,整个写出,不折叠。 */
class LuaDisplayTest {

    private static List<Object> numbers(int n) {
        return IntStream.rangeClosed(1, n).<Object>mapToObj(Long::valueOf).toList();
    }

    @Test
    void aValueIsWrittenAsCompactJson() {
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("block", "minecraft:iron_ore");
        Map<String, Object> pos = new LinkedHashMap<>();
        pos.put("x", 1L);
        pos.put("y", 2L);
        pos.put("z", 3L);
        block.put("pos", pos);
        block.put("lit", false);
        block.put("hardness", 3.5);
        block.put("owner", null);
        assertEquals("[{\"block\":\"minecraft:iron_ore\",\"pos\":{\"x\":1,\"y\":2,\"z\":3},\"lit\":false,"
                + "\"hardness\":3.5,\"owner\":null},7]", LuaDisplay.of(List.of(block, 7L)));
    }

    @Test
    void numbersAreWrittenAsPrintWritesThem() {
        assertEquals("[64,-10537096.5,0.00001,2]", LuaDisplay.of(List.of(64.0, -10537096.5, 0.00001, 2L)));
    }

    @Test
    void notANumberAndInfinityAreWrittenAsStrings() {
        assertEquals("[\"nan\",\"inf\",\"-inf\"]",
                LuaDisplay.of(List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)));
    }

    @Test
    void anEmptyTableIsAnEmptyArray() {
        assertEquals("[]", LuaDisplay.of(Map.of()));
        assertEquals("[]", LuaDisplay.of(List.of()));
        assertEquals("{\"effects\":[]}", LuaDisplay.of(Map.of("effects", Map.of())));
    }

    @Test
    void aStringIsFullyEscaped() {
        assertEquals("\"a\\\"b\\\\c\\nd\\te\\u0001\"", LuaDisplay.of("a\"b\\c\nd\te\u0001"));
        assertEquals("{\"k\\\"\":\"v\"}", LuaDisplay.of(Map.of("k\"", "v")));
    }

    @Test
    void aBigValueIsWrittenWholeWithoutFolding() {
        String shown = LuaDisplay.of(numbers(950));
        assertTrue(shown.startsWith("[1,2,3,4,") && shown.endsWith(",949,950]") && shown.contains(",475,"), shown);

        Map<String, Object> inventory = new LinkedHashMap<>();
        for (int i = 1; i <= 30; i++) {
            inventory.put("item" + i, (long) i);
        }
        shown = LuaDisplay.of(inventory);
        assertTrue(shown.startsWith("{\"item1\":1,\"item2\":2,") && shown.endsWith(",\"item30\":30}")
                && shown.contains("\"item15\":15"), shown);

        List<Object> blocks = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            blocks.add(Map.of("x", (long) i));
        }
        assertTrue(LuaDisplay.of(blocks).contains("{\"x\":20}"));
    }

    @Test
    void deepNestingAndLongStringsAreWrittenWhole() {
        Object value = "a".repeat(1000);
        for (int i = 0; i < 9; i++) {
            value = Map.of("t", value);
        }
        assertEquals("{\"t\":".repeat(9) + "\"" + "a".repeat(1000) + "\"" + "}".repeat(9), LuaDisplay.of(value));
    }
}
