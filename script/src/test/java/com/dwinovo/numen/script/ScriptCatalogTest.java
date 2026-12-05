package com.dwinovo.numen.script;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link ScriptCatalog#mark}:几种之一里按值的种类与类的必有字段挑出它是哪一种,按那一种标。 */
class ScriptCatalogTest {

    private static final ScriptType.Class NEEDS_X = new ScriptType.Class("Needs", null, null,
            List.of(new ScriptType.Field("x", ScriptType.NUMBER, false, null)), null, "mod.needs");
    private static final ScriptType.Class ANY_MAP = new ScriptType.Class("Plain", null, null,
            List.of(new ScriptType.Field("y", ScriptType.NUMBER, true, null)), null, "mod.plain");
    private static final ScriptType.Class ROWS = new ScriptType.Class("Rows", null, null, List.of(),
            ScriptType.STRING, "mod.rows");

    private final ScriptCatalog catalog = new ScriptCatalog(Map.of(), ScriptCatalog.ModuleSource.NONE,
            Map.of("Needs", NEEDS_X, "Plain", ANY_MAP, "Rows", ROWS));

    /** 标上的是哪个类:包成它的类名。 */
    private Object mark(Object value, ScriptType type) {
        return catalog.mark(value, type, (c, v) -> c.name());
    }

    @Test
    void aTableWithoutTheRequiredFieldsIsTheOtherClass() {
        ScriptType either = ScriptType.union(new ScriptType.Named("Needs"), new ScriptType.Named("Plain"));
        assertEquals("Needs", mark(Map.of("x", 1), either));
        assertEquals("Plain", mark(Map.of("z", 1), either), "no x: not a Needs");
    }

    @Test
    void aListFitsAListClassAndATableFitsATableClass() {
        ScriptType either = ScriptType.union(new ScriptType.Named("Needs"), new ScriptType.Named("Rows"));
        assertEquals("Rows", mark(List.of("a"), either));
        assertEquals("Needs", mark(Map.of("x", 1), either));
    }

    @Test
    void theLanguagesOwnTypesFitTheirOwnValues() {
        ScriptType either = ScriptType.union(ScriptType.STRING, new ScriptType.Named("Needs"));
        assertEquals("text", mark("text", either), "a string is not a class: left as it is");
        assertEquals("Needs", mark(Map.of("x", 1), either));
        assertEquals(5L, mark(5L, ScriptType.union(ScriptType.BOOLEAN, ScriptType.NUMBER)));
    }

    @Test
    void aTypeTheLanguageHasNoKindOfFitsAnything() {
        ScriptType either = ScriptType.union(new ScriptType.Simple("any"), new ScriptType.Named("Needs"));
        assertEquals("kept", mark("kept", either), "the first option says nothing about kind, so it takes the value");
    }
}
