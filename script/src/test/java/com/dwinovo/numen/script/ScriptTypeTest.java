package com.dwinovo.numen.script;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.dwinovo.numen.script.ScriptType.Kind;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 一个类型的值可能是哪几种基本值:说一次,{@code ScriptCatalog} 对值的判断与模块入口的核对都用它。 */
class ScriptTypeTest {

    private static final ScriptType.Class POS = new ScriptType.Class("Pos", null, null,
            List.of(new ScriptType.Field("x", ScriptType.NUMBER, false, null)));
    private static final ScriptType.Class CELLS = ScriptType.Class.listOf("Cells", null, new ScriptType.Named("Pos"));
    private static final Map<String, ScriptType.Class> CLASSES = Map.of("Pos", POS, "Cells", CELLS);

    private static Optional<Set<Kind>> kinds(ScriptType type) {
        return ScriptType.kinds(type, CLASSES::get);
    }

    private static Optional<Set<Kind>> of(Kind... kinds) {
        return Optional.of(EnumSet.copyOf(List.of(kinds)));
    }

    @Test
    void theLanguagesOwnTypesAreOneKindEach() {
        assertEquals(of(Kind.NUMBER), kinds(ScriptType.INTEGER));
        assertEquals(of(Kind.NUMBER), kinds(ScriptType.NUMBER));
        assertEquals(of(Kind.STRING), kinds(ScriptType.STRING));
        assertEquals(of(Kind.BOOLEAN), kinds(ScriptType.BOOLEAN));
        assertEquals(of(Kind.NIL), kinds(ScriptType.NOTHING));
        assertEquals(of(Kind.LIST, Kind.TABLE), kinds(new ScriptType.Simple("table")), "any table, a list included");
    }

    @Test
    void aNameTheLanguageDoesNotHaveHasNoKind() {
        assertTrue(kinds(new ScriptType.Simple("any")).isEmpty());
    }

    @Test
    void aClassOfItemsIsAListAndAnyOtherClassIsATable() {
        assertEquals(of(Kind.LIST), kinds(new ScriptType.Named("Cells")));
        assertEquals(of(Kind.TABLE), kinds(new ScriptType.Named("Pos")));
        assertEquals(of(Kind.TABLE), kinds(new ScriptType.Named("Unknown")), "a class nobody declared is a table");
    }

    @Test
    void containersAndChoicesHaveTheirOwnKind() {
        assertEquals(of(Kind.LIST), kinds(ScriptType.listOf(ScriptType.STRING)));
        assertEquals(of(Kind.TABLE), kinds(ScriptType.mapOf(ScriptType.STRING)));
        assertEquals(of(Kind.TABLE), kinds(ScriptType.table(ScriptType.field("a", ScriptType.STRING, null))));
        assertEquals(of(Kind.STRING), kinds(ScriptType.choice(List.of("a", "b"))));
    }

    @Test
    void aUnionIsTheKindsOfItsOptionsAndSaysNothingWhenAnOptionDoes() {
        assertEquals(of(Kind.STRING, Kind.LIST, Kind.TABLE, Kind.NIL), kinds(ScriptType.union(ScriptType.STRING,
                new ScriptType.Named("Cells"), new ScriptType.Named("Pos"), ScriptType.NOTHING)));
        assertTrue(kinds(ScriptType.union(ScriptType.STRING, new ScriptType.Simple("any"))).isEmpty());
    }
}
