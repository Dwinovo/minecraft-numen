package com.dwinovo.numen.api.client.voice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 端点在 /v1 下面的服务怎么补全地址:合成与识别同一条规则。 */
class VoiceHttpTest {

    private static String url(String base) {
        return VoiceHttp.v1Url(base, "https://api.example.com", "/audio/transcriptions");
    }

    @Test
    void siteRootV1AndFullAddressAllLandOnTheEndpoint() {
        String full = "https://api.example.com/v1/audio/transcriptions";
        assertEquals(full, url(null));
        assertEquals(full, url("  "));
        assertEquals(full, url("api.example.com"));
        assertEquals(full, url("https://api.example.com/"));
        assertEquals(full, url("https://api.example.com/v1"));
        assertEquals(full, url(full));
    }

    @Test
    void anAddressOnThisMachineWithoutASchemeIsPlainHttp() {
        assertEquals("http://127.0.0.1:8080/v1/audio/transcriptions", url("127.0.0.1:8080"));
        assertEquals("http://localhost:8080/v1/audio/transcriptions", url("localhost:8080/v1/"));
    }
}
