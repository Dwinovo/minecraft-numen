package com.dwinovo.numen.api.records;

import com.dwinovo.numen.api.db.Engine;
import com.dwinovo.numen.api.db.TestDb;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PeopleBookTest {

    @ParameterizedTest
    @EnumSource(Engine.class)
    void aPersonIsFoundByTheirNameInAnyLetterCaseAndOnlyByTheirLatestName(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PeopleBook.SCHEMA)) {
            db.run(tx -> {
                PeopleBook.put(tx, "u1", "Steve", 1);
                PeopleBook.put(tx, "u2", "Alex", 2);
            });

            assertEquals(List.of(new PeopleBook.Person("u1", "Steve")), db.read(r -> PeopleBook.find(r, "sTEVE")));
            assertEquals(List.of(), db.read(r -> PeopleBook.find(r, "Nobody")));

            db.run(tx -> PeopleBook.put(tx, "u1", "Herobrine", 3));
            assertEquals(List.of(), db.read(r -> PeopleBook.find(r, "steve")));
            assertEquals(List.of(new PeopleBook.Person("u1", "Herobrine")), db.read(r -> PeopleBook.find(r, "HEROBRINE")));
        }
    }

    @ParameterizedTest
    @EnumSource(Engine.class)
    void namesAreFetchedForASetOfIdsAndTheUnseenAreLeftOut(Engine engine, @TempDir Path dir) throws Exception {
        try (TestDb db = new TestDb(engine, dir, PeopleBook.SCHEMA)) {
            db.run(tx -> {
                PeopleBook.put(tx, "u1", "Steve", 1);
                PeopleBook.put(tx, "u2", "Alex", 2);
            });

            assertEquals(Map.of("u1", "Steve", "u2", "Alex"), db.read(r -> PeopleBook.names(r, Set.of("u1", "u2", "u3"))));
            assertEquals(Map.of(), db.read(r -> PeopleBook.names(r, Set.of())));
        }
    }
}
