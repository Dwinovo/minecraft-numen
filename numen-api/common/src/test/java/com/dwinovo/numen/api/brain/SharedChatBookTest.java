package com.dwinovo.numen.api.brain;

import com.dwinovo.numen.api.store.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static com.dwinovo.numen.api.brain.SharedChatBook.State.*;

class SharedChatBookTest {
    @TempDir Path home;
    private SharedChatBook book() { return new SharedChatBook(new JsonDoc(home.resolve("shared.json"), JsonDoc.Format.of(1),
            Io.direct(e -> { throw new AssertionError(e); }))); }
    private SharedChatBook.Row add(SharedChatBook b, UUID guest) {
        return b.add(guest, "Guest", "Hello", UUID.randomUUID().toString(), false, b.rows().size());
    }
    @Test void retriesAreIdempotentButCollidingIdentitiesAreRejected() {
        var b=book(); var guest=UUID.randomUUID(); var r=add(b,guest);
        assertEquals(r,b.add(guest,"Guest",r.question(),r.id(),false,99));
        assertEquals(1,b.rows().size());
        assertThrows(IllegalArgumentException.class,()->b.add(UUID.randomUUID(),"thief",r.question(),r.id(),false,99));
        assertThrows(IllegalArgumentException.class,()->b.add(guest,"Guest","different",r.id(),false,99));
    }
    @Test void restartRestoresApprovalsButNeverReplaysAnExecutingAction() {
        var b=book(); var guest=UUID.randomUUID(); var a=add(b,guest); var c=add(b,guest); var d=add(b,guest);
        b.change(a.id(),CHATTING,"","",""); b.change(c.id(),AWAITING_OWNER,"approval needed","mine","");
        b.change(d.id(),EXECUTING,"approved","chop","");
        var loaded=book();
        assertEquals(QUEUED,loaded.get(a.id()).state());
        assertEquals(AWAITING_OWNER,loaded.get(c.id()).state());
        assertEquals(FAILED,loaded.get(d.id()).state());
        assertEquals("interrupted_restart",loaded.get(d.id()).detail());
    }
    @Test void decisionIsAcceptedExactlyOnceAndOnlyForAnAwaitingProposal() {
        var b=book(); var r=add(b,UUID.randomUUID());
        assertFalse(b.decide(r.id(),true));
        b.change(r.id(),AWAITING_OWNER,"ask owner","mine","");
        assertTrue(b.decide(r.id(),true)); assertFalse(b.decide(r.id(),true)); assertFalse(b.decide(r.id(),false));
        assertEquals(APPROVED,b.get(r.id()).state());
    }
    @Test void guestsSeeOnlyTheirOwnMessagesAndOwnerSeesBoth() {
        var b=book(); var a=UUID.randomUUID(); var c=UUID.randomUUID(); add(b,a);add(b,c);
        var view=b.view(a,false,"").getAsJsonArray("rows");
        assertEquals(1,view.size()); assertEquals(a.toString(),view.get(0).getAsJsonObject().get("guest").getAsString());
        assertEquals(2,b.view(a,true,"").getAsJsonArray("rows").size());
    }
    @Test void queueAdmissionHasPerGuestAndGlobalBounds() {
        var b=book(); var a=UUID.randomUUID();
        for(int i=0;i<8;i++)add(b,a);
        assertThrows(IllegalArgumentException.class,()->add(b,a));
        for(int i=0;i<56;i++)add(b,UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->add(b,UUID.randomUUID()));
        assertEquals(64,b.rows().size());
    }
    @Test void completedRecordsArePagedAndBoundedWithoutDroppingPendingRequests() {
        var b=book(); var a=UUID.randomUUID(); var pending=add(b,a);
        for(int i=0;i<520;i++){var r=add(b,a);b.change(r.id(),ANSWERED,"reply","","");}
        assertNotNull(b.get(pending.id())); assertEquals(512,b.rows().size());
        var latest=b.view(a,false,""); assertTrue(latest.get("hasMore").getAsBoolean());
        assertEquals(9,latest.get("discarded").getAsInt());
        assertEquals(65,latest.getAsJsonArray("rows").size(), "最新64条之外还必须同步旧的未决请求");
        String before=latest.get("olderCursor").getAsString();
        assertNotEquals(pending.id(),before,"旧待批卡片不能冒充历史翻页游标");
        var older=b.view(a,false,before);
        assertEquals(64,older.getAsJsonArray("rows").size());
        assertNotEquals(before,older.getAsJsonArray("rows").get(63).getAsJsonObject().get("id").getAsString());
    }
    @Test void revocationCancelsEveryPendingStateButDoesNotPretendToStopTheBody() {
        var b=book(); var a=UUID.randomUUID();
        for(var state:List.of(QUEUED,CHATTING,AWAITING_OWNER,APPROVED,EXECUTING)) {
            var r=add(b,a);b.change(r.id(),state,"reply","act","");
        }
        b.cancelPending();
        assertEquals(4,b.rows().stream().filter(r->r.state()==CANCELLED).count());
        assertEquals(1,b.rows().stream().filter(r->r.state()==EXECUTING).count());
    }
    @Test void sameStateQueuePositionRemainsVisibleWithoutExposingOtherGuestText() {
        var b=book();add(b,UUID.randomUUID());var g=UUID.randomUUID();var r=add(b,g);
        var view=b.view(g,false,"").getAsJsonArray("rows");
        assertEquals(1,view.get(0).getAsJsonObject().get("ahead").getAsInt());
        assertEquals(r.id(),view.get(0).getAsJsonObject().get("id").getAsString());
    }
}
