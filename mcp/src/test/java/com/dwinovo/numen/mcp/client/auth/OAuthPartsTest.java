package com.dwinovo.numen.mcp.client.auth;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** OAuth 自写的纯逻辑:PKCE、表单编码、授权网址拼接、令牌响应的取舍。 */
class OAuthPartsTest {

    @Test
    void s256ChallengeMatchesTheRfc7636AppendixBVector() {
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
                Pkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"));
    }

    @Test
    void randomValuesAreFortyThreeBase64UrlCharacters() {
        String value = Pkce.randomValue();

        assertEquals(43, value.length());
        assertTrue(value.matches("[A-Za-z0-9_-]+"), value);
    }

    @Test
    void formEncodingRoundTripsSpacesPlusAmpersandEqualsAndChinese() {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("scope", "read write");
        params.put("a&b", "1+1=2");
        params.put("名字", "同伴 & 朋友");

        String encoded = FormCodec.encode(params);

        assertEquals("scope=read+write&a%26b=1%2B1%3D2&%E5%90%8D%E5%AD%97=%E5%90%8C%E4%BC%B4+%26+%E6%9C%8B%E5%8F%8B", encoded);
        assertEquals(params, FormCodec.decode(encoded));
    }

    @Test
    void anAuthorizationEndpointWithItsOwnQueryKeepsIt() {
        assertEquals("https://as.example/authorize?tenant=a%20b&state=x",
                FormCodec.appendQuery("https://as.example/authorize?tenant=a%20b", Map.of("state", "x")));
        assertEquals("https://as.example/authorize?state=x",
                FormCodec.appendQuery("https://as.example/authorize", Map.of("state", "x")));
    }

    @Test
    void aTokenResponseKeepsWhatItCarriesAndTakesBearerInAnyCase() throws Exception {
        TokenResponse parsed = TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"bearer\"}"));

        assertEquals(new TokenResponse("a", null, 0), parsed);
        assertEquals(new TokenResponse("a", "r", 60),
                TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"refresh_token\":\"r\","
                        + "\"expires_in\":60}")));
    }

    @Test
    void expiresInTakesIntegersDecimalsAndNumericStrings() throws Exception {
        assertEquals(3600, TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"expires_in\":3600.0}")).expiresIn());
        assertEquals(3600, TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"expires_in\":\"3600\"}")).expiresIn());
        assertThrows(OAuthException.class,
                () -> TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"Bearer\",\"expires_in\":\"soon\"}")));
    }

    @Test
    void aTokenResponseWithoutAnAccessTokenOrWithAnotherTypeIsRefused() {
        assertThrows(OAuthException.class, () -> TokenResponse.parse(json("{\"token_type\":\"Bearer\"}")));
        assertThrows(OAuthException.class,
                () -> TokenResponse.parse(json("{\"access_token\":\"a\",\"token_type\":\"mac\"}")));
        assertThrows(OAuthException.class, () -> TokenResponse.parse(json("{\"access_token\":\"a\"}")));
    }

    @Test
    void aTokenEndpointErrorObjectCarriesItsCodeAndDescription() throws Exception {
        com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/token", ex -> {
            byte[] body = "{\"error\":\"invalid_grant\",\"error_description\":\"code expired\"}"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(400, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        try {
            OAuthException refused = assertThrows(OAuthException.class, () -> TokenResponse.request(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/token", Map.of("grant_type", "refresh_token"),
                    "client", null));

            assertEquals("invalid_grant", refused.error());
            assertEquals("token endpoint refused: invalid_grant: code expired", refused.getMessage());
        } finally {
            server.stop(0);
        }
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }
}
