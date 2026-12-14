package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JsonPathsTest {

    private static JsonElement json(String text) {
        return JsonParser.parseString(text);
    }

    @Test
    void dottedPathAndArrayIndex() {
        JsonElement root = json("{\"data\":{\"list\":[{\"amount\":\"1,234.50\"}]}}");
        assertEquals(1234.50, JsonPaths.number(root, "data.list[0].amount"));
        assertEquals(1234.50, JsonPaths.number(root, "data.list[0].amount|data.other"));
        assertNull(JsonPaths.number(root, "data.list[1].amount"));
    }

    @Test
    void rootArrayAndTextAndBool() {
        JsonElement root = json("[{\"x\":2}]");
        assertEquals(2.0, JsonPaths.number(root, "[0].x"));
        assertEquals("2", JsonPaths.text(root, "[0].x"));
        assertEquals(Boolean.FALSE, JsonPaths.bool(json("{\"success\":\"false\"}"), "success"));
        assertEquals(Boolean.TRUE, JsonPaths.bool(json("{\"success\":true}"), "success"));
        assertNull(JsonPaths.bool(json("{\"success\":\"nope\"}"), "success"));
    }

    @Test
    void alternativesSkipMissingOrUnreadableValues() {
        JsonElement root = json("{\"a\":\"not a number\",\"b\":{\"c\":\"3.5\"}}");
        assertEquals(3.5, JsonPaths.number(root, "missing|a|b.c"));
        assertEquals("not a number", JsonPaths.text(root, "missing|a|b.c"));
    }
}
