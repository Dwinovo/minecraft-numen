package com.dwinovo.numen.api.agent.tool;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 跑程序的工具的参数:程序与它做什么的那一句都要写,多写别的、写空、写成别的类型当场驳回并说清哪里不对。 */
class ScriptToolTest {

    private static String rejected(String arguments) {
        return assertThrows(IllegalArgumentException.class, () -> ScriptTool.parse(arguments)).getMessage();
    }

    @Test
    void takesTheProgramAndWhatItDoes() {
        ScriptTool.Program program = ScriptTool.parse(ScriptTool.args("return 1", "Return one").toString());
        assertEquals(new ScriptTool.Program("return 1", "Return one", false), program);
    }

    @Test
    void runInBackgroundIsOptionalAndDefaultsToWaiting() {
        assertEquals(new ScriptTool.Program("return 1", "Return one", true),
                ScriptTool.parse(ScriptTool.backgroundArgs("return 1", "Return one").toString()));
        assertEquals(new ScriptTool.Program("return 1", "Return one", false), ScriptTool.parse(
                "{\"code\":\"return 1\",\"description\":\"Return one\",\"run_in_background\":false}"));
        assertTrue(rejected("{\"code\":\"return 1\",\"description\":\"Return one\",\"run_in_background\":\"yes\"}")
                .contains("'run_in_background' must be true or false"));
    }

    @Test
    void theDescriptionTellsWhenToUseTheBackgroundAndWhatComesBack() {
        String description = new ScriptTool().description();
        assertTrue(description.contains("run_in_background") && description.contains("program_ended")
                && description.contains("One program at a time"), description);
        assertFalse(description.contains("stop button stops it between calls"), description);
    }

    @Test
    void theCodeAndTheDescriptionAreRequiredInTheSchemaAndTheBackgroundOptional() {
        JsonObject schema = JsonParser.parseString(
                new com.google.gson.Gson().toJson(new ScriptTool().parameterSchema())).getAsJsonObject();
        assertEquals("[\"code\",\"description\"]", schema.getAsJsonArray("required").toString());
        assertEquals("[\"code\",\"description\",\"run_in_background\"]", schema.getAsJsonObject("properties").keySet()
                .stream().map(k -> "\"" + k + "\"").collect(java.util.stream.Collectors.joining(",", "[", "]")));
    }

    @Test
    void aMissingDescriptionIsRejected() {
        assertTrue(rejected("{\"code\":\"return 1\"}").contains("'description' is missing"));
    }

    @Test
    void aBlankDescriptionIsRejected() {
        assertTrue(rejected("{\"code\":\"return 1\",\"description\":\"  \"}").contains("'description' is missing"));
    }

    @Test
    void aMissingOrBlankProgramIsRejected() {
        assertTrue(rejected("{\"description\":\"Return one\"}").contains("'code' is missing"));
        assertTrue(rejected("{\"code\":\" \",\"description\":\"Return one\"}").contains("'code' is missing"));
    }

    @Test
    void aNonStringArgumentIsRejected() {
        assertTrue(rejected("{\"code\":\"return 1\",\"description\":7}").contains("'description' is missing"));
        assertTrue(rejected("{\"code\":[\"return 1\"],\"description\":\"Return one\"}").contains("'code' is missing"));
    }

    @Test
    void anUnknownArgumentIsRejectedByName() {
        String why = rejected("{\"code\":\"return 1\",\"description\":\"Return one\",\"timeout\":5}");
        assertTrue(why.contains("unknown argument 'timeout'") && why.contains("code, description, run_in_background"), why);
    }

    @Test
    void argumentsThatAreNotJsonAreRejected() {
        assertTrue(rejected("return 1").startsWith("invalid arguments JSON"));
    }
}
