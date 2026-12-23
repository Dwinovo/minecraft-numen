package com.dwinovo.numen.api.client.stt;

/**
 * STT(语音转文字)后端抽象:开一个会话,喂 PCM,出文本。一个统一接口同时罩住
 * 批量(录完整段上传,{@link BatchStt})与流式(边说边传 WebSocket,{@link StreamingSession})——采集层与接线层
 * 不关心底下是哪种范式。有哪几种接法、怎么加一种新的,见 {@link SttBackends}。
 */
public interface SttBackend {

    /** 开一次转写会话,结果经 {@code listener} 回调。 */
    SttSession open(SttListener listener);

    /** 面向日志的一句话描述(不含 apiKey)。 */
    String describe();
}
