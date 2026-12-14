package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.balance.BalanceResult;
import com.dwinovo.numen.api.agent.llm.ConnectionProfile;
import com.dwinovo.numen.api.agent.llm.ModelCatalog;
import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.keys.Keychain;
import com.dwinovo.numen.api.keys.Keys;
import com.dwinovo.numen.api.library.LibraryHub;
import com.dwinovo.numen.api.store.Io;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProviderBalanceTest {

    @TempDir
    Path dir;

    private HttpServer server;
    private String base;
    private ProviderLibrary providers;
    private ModelCatalog catalog;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/balance", exchange -> {
            byte[] body = "{\"balance\":42.5}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();

        Io io = Io.direct(e -> {
            throw e;
        });
        LibraryHub hub = LibraryHub.local(new Home(dir.resolve("client"), io),
                com.dwinovo.numen.api.library.Switches.inMemory(), java.util.List.of(), Set.of());
        Keychain keys = new Keychain(new Home(dir.resolve("client").resolve("keys"), io));
        providers = new ProviderLibrary(hub.library(ProviderLibrary.KIND), new Keys(keys), new ModelCatalog(() -> ""));
        catalog = new ModelCatalog(() -> "");
        keys.put("custom", "sk-test");
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void listQueryUsesTheProfilesBalanceConfigAndKey() throws Exception {
        JsonObject balance = JsonParser.parseString(
                "{\"enabled\":true,\"url\":\"{{baseUrl}}/balance\",\"remaining\":\"balance\"}").getAsJsonObject();
        ProviderLibrary.Entry entry = providers.create("test", profile(balance));

        JsonArray rows = ProviderBalance.queryAll(providers, catalog, ids(entry.id()))
                .get(5, TimeUnit.SECONDS);

        assertEquals(1, rows.size());
        JsonObject row = rows.get(0).getAsJsonObject();
        assertEquals(entry.id(), row.get("id").getAsString());
        BalanceResult result = BalanceResult.fromJson(row);
        assertEquals(BalanceResult.OK, result.state());
        assertEquals(42.5, result.rows().get(0).remaining());
    }

    @Test
    void aDisabledProfileIsNotQueried() throws Exception {
        JsonObject balance = JsonParser.parseString(
                "{\"enabled\":false,\"url\":\"{{baseUrl}}/balance\",\"remaining\":\"balance\"}").getAsJsonObject();
        ProviderLibrary.Entry entry = providers.create("test", profile(balance));

        JsonArray rows = ProviderBalance.queryAll(providers, catalog, ids(entry.id()))
                .get(5, TimeUnit.SECONDS);

        assertEquals(BalanceResult.OFF, BalanceResult.fromJson(rows.get(0).getAsJsonObject()).state());
    }

    private ConnectionProfile profile(JsonObject balance) {
        return new ConnectionProfile("custom", "chat", "m", null, base, null, null, 0, null, 0, null, 0, 0, balance);
    }

    private static JsonObject ids(String id) {
        JsonObject body = new JsonObject();
        JsonArray ids = new JsonArray();
        ids.add(id);
        body.add("ids", ids);
        return body;
    }
}
