package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.network.payload.LibraryPayload;
import com.dwinovo.numen.api.network.payload.LibraryRequestPayload;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientCompanionsPreloadTest {

    private final List<LibraryRequestPayload> sent = new ArrayList<>();
    private final LibraryTables tables = new LibraryTables(sent::add, kind -> {});

    @Test
    void preloadAsksForEachLocalTableOnce() {
        ClientCompanions.preloadLibraries(tables);

        List<LibraryRequestPayload> expected = List.of(LibraryDesk.PERSONA, LibraryDesk.PROVIDER, LibraryDesk.PREFS,
                        LibraryDesk.SKILL, LibraryDesk.VOICE, LibraryDesk.NOTES, LibraryDesk.SCHEDULES, LibraryDesk.MCP_CLIENT)
                .stream().map(kind -> new LibraryRequestPayload(kind, "list", "{}")).toList();
        assertEquals(expected, sent);
    }

    @Test
    void preloadAsksForVoicesAgainAfterDisconnect() {
        String voices = """
                [{"id":"my:alloy","name":"Alloy","enabled":true,"backend":"openai","voice":"alloy"}]
                """;
        LibraryPayload reply = new LibraryPayload(LibraryDesk.VOICE, voices, "");
        ClientCompanions.preloadLibraries(tables);
        tables.onPayload(reply);
        assertEquals(JsonParser.parseString(voices), tables.entries(LibraryDesk.VOICE));

        tables.clear();
        sent.clear();
        assertTrue(tables.entries(LibraryDesk.VOICE).isEmpty());

        ClientCompanions.preloadLibraries(tables);
        assertEquals(List.of(new LibraryRequestPayload(LibraryDesk.VOICE, "list", "{}")),
                sent.stream().filter(request -> LibraryDesk.VOICE.equals(request.kind())).toList());

        tables.onPayload(reply);
        assertEquals(JsonParser.parseString(voices), tables.entries(LibraryDesk.VOICE));
    }
}
