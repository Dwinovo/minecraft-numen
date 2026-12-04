package com.dwinovo.numen.api.client.voice;

import com.dwinovo.numen.api.NumenIo;
import com.dwinovo.numen.api.client.data.ClientPrefs;
import com.dwinovo.numen.api.home.Homes;
import com.dwinovo.numen.api.store.JsonDoc;
import com.dwinovo.numen.api.voice.VoiceProfile;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 来客的朗读只用本机配置,不接收主人的语音凭据。由语音工具写入 local_voice.json。 */
public final class SharedSpeech {
    private static final Map<UUID, VoicePipeline> PIPES = new HashMap<>();
    private static SpokenVoice voice;
    private static boolean loaded;
    private SharedSpeech() {}

    public static SpokenVoice localVoice() {
        if (!loaded) {
            loaded = true;
            JsonDoc doc = new JsonDoc(Homes.clientDir().resolve("local_voice.json"), JsonDoc.Format.of(1), NumenIo.inline("shared-speech"));
            JsonObject config = doc.read().orElse(null);
            if (config != null && config.has("enabled") && config.get("enabled").getAsBoolean())
                voice = new SpokenVoice(VoiceProfile.fromJson(config), "");
        }
        return voice;
    }

    public static void say(UUID companion, String text) {
        SpokenVoice voice = localVoice();
        if (voice != null && ClientPrefs.voiceEnabled())
            PIPES.computeIfAbsent(companion, VoicePipeline::new).sayAppend(voice, text);
    }

    public static void tick() { PIPES.values().forEach(VoicePipeline::tick); }
    public static void clear() {
        PIPES.values().forEach(VoicePipeline::interrupt);
        PIPES.clear();
        voice = null;
        loaded = false;
    }
}
