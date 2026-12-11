package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import com.dwinovo.numen.api.records.MemoryBook.Header;
import com.dwinovo.numen.api.records.MemoryBook.Memory;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryBookTest {

    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private static Memory memory(String name, String content) {
        return new Memory(name, "hook of " + name, "user", 7, content);
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void putReplacesByNameAndGetReturnsTheWholeMemory(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, MemoryBook.SCHEMA)) {
            db.run(tx -> MemoryBook.put(tx, ALICE, memory("farm", "wheat"), 100));
            assertEquals(Optional.of(memory("farm", "wheat")), db.read(r -> MemoryBook.get(r, ALICE, "farm")));
            db.run(tx -> MemoryBook.put(tx, ALICE, new Memory("farm", "new hook", "project", 9, "carrots\nand \"more\""), 200));
            assertEquals(Optional.of(new Memory("farm", "new hook", "project", 9, "carrots\nand \"more\"")),
                    db.read(r -> MemoryBook.get(r, ALICE, "farm")));
            assertEquals(1, (int) db.read(r -> MemoryBook.count(r, ALICE)));
            assertEquals(List.of(new Header("farm", "new hook", "project", 9, 200)), db.read(r -> MemoryBook.index(r, ALICE)));
            assertEquals(Optional.empty(), db.read(r -> MemoryBook.get(r, ALICE, "missing")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void indexIsOrderedByNameAndPerCompanion(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, MemoryBook.SCHEMA)) {
            db.run(tx -> {
                MemoryBook.put(tx, ALICE, memory("zeta", "z"), 1);
                MemoryBook.put(tx, ALICE, memory("alpha", "a"), 2);
                MemoryBook.put(tx, ALICE, memory("mid", "m"), 3);
                MemoryBook.put(tx, BOB, memory("bob-only", "b"), 4);
            });
            assertEquals(List.of("alpha", "mid", "zeta"),
                    db.read(r -> MemoryBook.index(r, ALICE)).stream().map(Header::name).toList());
            assertEquals(Optional.empty(), db.read(r -> MemoryBook.get(r, BOB, "alpha")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void removeReportsWhetherItExistedAndForgetLeavesOthers(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, MemoryBook.SCHEMA)) {
            db.run(tx -> {
                MemoryBook.put(tx, ALICE, memory("a", "1"), 1);
                MemoryBook.put(tx, ALICE, memory("b", "2"), 1);
                MemoryBook.put(tx, BOB, memory("a", "3"), 1);
            });
            assertTrue((boolean) db.write(tx -> MemoryBook.remove(tx, ALICE, "a")));
            assertFalse((boolean) db.write(tx -> MemoryBook.remove(tx, ALICE, "a")));
            assertEquals(1, (int) db.read(r -> MemoryBook.count(r, ALICE)));

            db.reopen();
            db.run(tx -> MemoryBook.forget(tx, ALICE));
            assertEquals(0, (int) db.read(r -> MemoryBook.count(r, ALICE)));
            assertEquals(Optional.of(memory("a", "3")), db.read(r -> MemoryBook.get(r, BOB, "a")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void allReturnsEveryBodyOfOneCompanionOrderedByName(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, MemoryBook.SCHEMA)) {
            db.run(tx -> {
                MemoryBook.put(tx, ALICE, memory("zeta", "z\nbody"), 1);
                MemoryBook.put(tx, ALICE, memory("alpha", "a"), 2);
                MemoryBook.put(tx, BOB, memory("bob-only", "b"), 3);
            });

            assertEquals(List.of(memory("alpha", "a"), memory("zeta", "z\nbody")), db.read(r -> MemoryBook.all(r, ALICE)));
            assertEquals(List.of(), db.read(r -> MemoryBook.all(r, "nobody")));
        }
    }
}
