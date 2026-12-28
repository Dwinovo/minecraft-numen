package com.dwinovo.numen.api.agent.request;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.memory.MemoryShelf;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryPreambleTest {
    private final NoteBook book = new NoteBook(new MemoryShelf(), () -> 3);
    private final MemoryPreamble view = new MemoryPreamble(book);

    private void fill(int count) {
        for (int i = 0; i < count; i++) {
            book.write("gate-" + i, "Station " + i, "world", "private body");
        }
    }

    @Test
    void bodyOnlyEditsDoNotResendTheIndex() {
        assertEquals("", view.next());
        fill(1);
        assertEquals(book.formatXml(), view.next());
        book.write("gate-0", "Station 0", "world", "new body");
        assertEquals("", view.next());
        assertEquals("", view.next());
    }

    @Test
    void oneInjectionCanAddReplaceAndRemoveWithoutRepeatingOtherEntries() {
        fill(8);
        assertEquals(book.formatXml(), view.next());
        book.write("gate-0", "Supplies delivered", "lesson", "private body");
        book.write("gate-8", "New station", "world", "private body");
        book.forget("gate-5");
        assertEquals("""
                <memory count="8/50" delta="true" removed="gate-5">
                gate-0 | D3 lesson | Supplies delivered
                gate-8 | D3 world | New station
                </memory>""", view.next());
        assertEquals("", view.next());
        book.forget("gate-8");
        assertEquals("<memory count=\"7/50\" delta=\"true\" removed=\"gate-8\">\n</memory>", view.next());
    }

    @Test
    void boundariesRestoreTheFullIndexEvenWithAnUnchangedRevision() {
        fill(8);
        view.next();
        book.write("gate-1", "Updated station", "world", "private body");
        assertTrue(view.next().contains("delta=\"true\""));
        for (var kind : LoopEvent.Boundary.values()) {
            view.on(new LoopEvent.TranscriptBoundary(kind));
            assertEquals(book.formatXml(), view.next());
            assertEquals("", view.next());
        }
    }

    @Test
    void manyRemovalsUseTheShorterFullIndexAndClearingIsExplicit() {
        fill(20);
        view.next();
        for (int i = 0; i < 19; i++) book.forget("gate-" + i);
        assertEquals(book.formatXml(), view.next());
        book.clear();
        assertEquals("<memory count=\"0/50\">\n</memory>", view.next());
        assertEquals("", view.next());
        assertEquals("", book.formatXml());
    }
}
