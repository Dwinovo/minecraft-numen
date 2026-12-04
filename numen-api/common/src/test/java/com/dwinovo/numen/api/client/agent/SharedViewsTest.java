package com.dwinovo.numen.api.client.agent;
import com.google.gson.*;
import com.dwinovo.numen.api.brain.SharedChatBook;
import com.dwinovo.numen.api.store.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SharedViewsTest {
    @TempDir Path dir;
    @AfterEach void clear(){SharedViews.clear();}
    private JsonObject view(SharedChatBook b, UUID guest, String before) {
        var v=b.view(guest,false,before);v.addProperty("available",true);return v;
    }
    @Test void liveUpdatesAndOlderPagesMergeByRequestIdWithoutDuplication() {
        var id=UUID.randomUUID();var guest=UUID.randomUUID();
        var b=new SharedChatBook(new JsonDoc(dir.resolve("book.json"),JsonDoc.Format.of(1),Io.direct(e->{throw new AssertionError(e);} )));
        for(int i=0;i<100;i++){
            String n=UUID.randomUUID().toString();b.add(guest,"G","q",n,false,i);
            b.change(n,SharedChatBook.State.ANSWERED,"a","","");
        }
        var latest=view(b,guest,"");SharedViews.replace(id,latest);
        assertEquals(64,SharedViews.get(id).getAsJsonArray("rows").size());
        SharedViews.replace(id,view(b,guest,latest.get("olderCursor").getAsString()));
        SharedViews.replace(id,latest);
        assertEquals(100,SharedViews.get(id).getAsJsonArray("rows").size());
        assertFalse(SharedViews.get(id).get("hasMore").getAsBoolean());
        var denied=new JsonObject();denied.addProperty("available",false);SharedViews.replace(id,denied);
        assertNull(SharedViews.get(id));
    }
    @Test void disconnectClearsSharedHistory(){SharedViews.clear();assertNull(SharedViews.get(UUID.randomUUID()));}
    @Test void aLongClientSessionCannotAccumulateUnboundedHistory() {
        var companion=UUID.randomUUID();
        for(int i=0;i<600;i++) {
            var view=new JsonObject();view.addProperty("available",true);view.addProperty("olderPage",false);
            view.addProperty("hasMore",false);view.addProperty("olderCursor","r"+i);
            var row=new JsonObject();row.addProperty("id","r"+i);row.addProperty("state","ANSWERED");row.addProperty("created",i);
            var rows=new JsonArray();rows.add(row);view.add("rows",rows);SharedViews.replace(companion,view);
        }
        var all=SharedViews.get(companion).getAsJsonArray("rows");
        assertEquals(512,all.size());assertEquals("r88",all.get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("r599",all.get(511).getAsJsonObject().get("id").getAsString());
    }
}
