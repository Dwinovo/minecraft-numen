package com.dwinovo.numen.api.agent.llm;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 取走的输入和它们写成的行一起交出去:一次交、行与编号同在;一行也没写,编号单独交。 */
class RowJournalTest {

    private record Call(String what, int rows, List<Long> consumed) {}

    private final List<Call> calls = new ArrayList<>();
    private final ConvoState convo = new ConvoState(new RowJournal(new Rows.Writer("t"), m -> Rows.Stamp.NONE,
            new RowJournal.Sink() {
                @Override
                public void rows(List<JsonObject> rows, List<Long> consumed) {
                    calls.add(new Call("rows", rows.size(), consumed));
                }

                @Override
                public void newConversation(List<Long> consumed) {
                    calls.add(new Call("new", 0, consumed));
                }

                @Override
                public void consumed(List<Long> seqs) {
                    calls.add(new Call("consumed", 0, seqs));
                }
            }));

    @Test
    void everythingWrittenWhileConsumingGoesOutOnceWithTheEntries() {
        convo.consuming(List.of(3L, 4L), () -> {
            convo.addUser("<query>一</query>", "player@a");
            convo.addUser("<query>二</query>", "player@b");
        });

        assertEquals(List.of(new Call("rows", 2, List.of(3L, 4L))), calls);
    }

    @Test
    void nothingWrittenStillLetsTheEntriesLeave() {
        convo.consuming(List.of(5L), () -> { });

        assertEquals(List.of(new Call("consumed", 0, List.of(5L))), calls);
    }

    @Test
    void aWriteOutsideConsumingCarriesNoEntries() {
        convo.addUser("<query>喂</query>");
        convo.consumed(List.of(8L));

        assertEquals(List.of(new Call("rows", 1, List.of()), new Call("consumed", 0, List.of(8L))), calls);
    }

    @Test
    void clearingWhileConsumingStartsTheNewConversationWithTheEntries() {
        convo.consuming(List.of(1L, 2L), convo::clear);

        assertEquals(List.of(new Call("new", 0, List.of(1L, 2L))), calls, "delivered once, not again at the end");
    }

    @Test
    void rowsHeldBeforeAClearGoToTheOldConversationFirst() {
        convo.consuming(List.of(1L), () -> {
            convo.addUser("<query>旧</query>");
            convo.clear();
        });

        assertEquals(List.of(new Call("rows", 1, List.of(1L)), new Call("new", 0, List.of())), calls);
    }
}
