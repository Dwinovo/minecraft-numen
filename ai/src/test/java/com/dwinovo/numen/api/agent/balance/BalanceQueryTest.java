package com.dwinovo.numen.api.agent.balance;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class BalanceQueryTest {

    private HttpServer server;
    private String base;
    private final AtomicReference<String> authorization = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void deepseekReadsTheWalletsAndSendsTheKey() throws Exception {
        BalanceResult result = query(BalancePresets.byId("deepseek").spec());

        assertEquals(BalanceResult.OK, result.state());
        assertEquals("Bearer sk-test", authorization.get());
        assertEquals(1, result.rows().size(), "空的美元钱包不显示");
        BalanceRow row = result.rows().get(0);
        assertEquals(12.34, row.remaining());
        assertEquals("CNY", row.unit());
        assertEquals("¥12.34", row.display());
    }

    @Test
    void openRouterRemainingIsTotalMinusUsage() throws Exception {
        BalanceResult result = query(BalancePresets.byId("openrouter").spec());
        assertEquals(BalanceResult.OK, result.state());
        assertEquals(6.5, result.rows().get(0).remaining());
        assertEquals(10.0, result.rows().get(0).total());
        assertEquals(3.5, result.rows().get(0).used());
    }

    @Test
    void novitaScalesTheAmount() throws Exception {
        BalanceResult result = query(BalancePresets.byId("novita").spec());
        assertEquals(BalanceResult.OK, result.state());
        assertEquals(12.34, result.rows().get(0).remaining());
    }

    @Test
    void xiaomiReadsEachWalletAndSubtractsFrozen() throws Exception {
        BalanceResult result = query(BalancePresets.byId("xiaomi").spec());
        assertEquals(BalanceResult.OK, result.state());
        assertEquals(2, result.rows().size());
        assertEquals(10.0, result.rows().get(0).remaining());
        assertEquals("CNY", result.rows().get(0).unit());
        assertEquals(5.0, result.rows().get(1).remaining());
        assertEquals("USD", result.rows().get(1).unit());
    }

    @Test
    void authFailureKeepsTheProviderMessage() throws Exception {
        JsonObject json = JsonParser.parseString("""
                {"enabled":true,"url":"{{baseUrl}}/auth","remaining":"balance"}
                """).getAsJsonObject();
        BalanceSpec spec = BalanceSpec.fromJson(json, BalanceSpec.EMPTY);
        BalanceResult result = query(spec);
        assertEquals(BalanceResult.AUTH, result.state());
        assertEquals("bad key", result.error());
    }

    @Test
    void successFalseIsAnError() throws Exception {
        JsonObject json = JsonParser.parseString("""
                {"enabled":true,"url":"{{baseUrl}}/refused","success":"success","message":"msg","remaining":"balance"}
                """).getAsJsonObject();
        BalanceSpec spec = BalanceSpec.fromJson(json, BalanceSpec.EMPTY);
        BalanceResult result = query(spec);
        assertEquals(BalanceResult.FAILED, result.state());
        assertEquals("no balance here", result.error());
    }

    @Test
    void missingKeyAndMissingUrlAreHonestStates() throws Exception {
        BalanceResult noKey = BalanceQuery.query(BalancePresets.byId("deepseek").spec(), " ", base, "",
                "deepseek", "m").get(5, TimeUnit.SECONDS);
        assertEquals(BalanceResult.NEED_KEY, noKey.state());
        BalanceResult noUrl = BalanceQuery.query(BalancePresets.byId("deepseek").spec(), "sk", "", "",
                "deepseek", "m").get(5, TimeUnit.SECONDS);
        assertEquals(BalanceResult.NEED_URL, noUrl.state());
    }

    @Test
    void missingAmountIsAFailure() throws Exception {
        JsonObject json = JsonParser.parseString("""
                {"enabled":true,"url":"{{baseUrl}}/empty","remaining":"balance"}
                """).getAsJsonObject();
        BalanceResult result = query(BalanceSpec.fromJson(json, BalanceSpec.EMPTY));
        assertEquals(BalanceResult.FAILED, result.state());
        assertNotNull(result.error());
    }

    @Test
    void rowsWithoutAnAmountAreCountedAsSkipped() throws Exception {
        JsonObject json = JsonParser.parseString("""
                {"enabled":true,"url":"{{baseUrl}}/partial","rows":"balance_infos",
                 "remaining":"total_balance","unit_path":"currency"}
                """).getAsJsonObject();
        BalanceResult result = query(BalanceSpec.fromJson(json, BalanceSpec.EMPTY));
        assertEquals(BalanceResult.OK, result.state());
        assertEquals(1, result.rows().size());
        assertEquals(1, result.skipped());
        BalanceResult back = BalanceResult.fromJson(result.toJson());
        assertEquals(1, back.skipped());
    }

    private BalanceResult query(BalanceSpec spec) throws Exception {
        return BalanceQuery.query(spec, "sk-test", base, "", "test", "m")
                .get(5, TimeUnit.SECONDS);
    }

    private void handle(HttpExchange exchange) throws IOException {
        authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
        String path = exchange.getRequestURI().getPath();
        int status = 200;
        String body = switch (path) {
            case "/user/balance" -> """
                    {"is_available":true,"balance_infos":[
                      {"currency":"CNY","total_balance":"12.34","granted_balance":"0","topped_up_balance":"12.34"},
                      {"currency":"USD","total_balance":"0.00","granted_balance":"0","topped_up_balance":"0"}]}
                    """;
            case "/api/v1/credits" -> """
                    {"data":{"total_credits":10,"total_usage":3.5}}
                    """;
            case "/v3/user/balance" -> """
                    {"availableBalance":123400,"cashBalance":123400}
                    """;
            case "/v1/platform/balance" -> """
                    {"balance_infos":[
                      {"currency":"CNY","total_available":"10","frozen_balance":"0"},
                      {"currency":"USD","total_available":"7","frozen_balance":"2"}]}
                    """;
            case "/auth" -> {
                status = 401;
                yield """
                        {"error":{"message":"bad key"}}
                        """;
            }
            case "/refused" -> """
                    {"success":false,"msg":"no balance here"}
                    """;
            case "/partial" -> """
                    {"balance_infos":[
                      {"currency":"CNY","total_balance":"10"},
                      {"currency":"USD"}]}
                    """;
            default -> """
                    {"unexpected":true}
                    """;
        };
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
