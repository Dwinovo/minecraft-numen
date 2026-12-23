package com.dwinovo.numen.api.client.stt;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.stream.Stream;

/**
 * 整段上传的识别服务:录音时只攒着,松开麦克风才发一次请求,结果只有定稿。一家只写自己的协议——请求长什么样、
 * 从回应里怎么取转写;攒音频、发送、取消、报错都在 {@link BatchSession} 一处。
 */
interface BatchStt extends SttBackend {

    /** 界面与报错里说的服务名(商标,不翻译)。 */
    String service();

    /**
     * 把录好的整段音频做成一次请求(超时由会话定)。
     *
     * @param pcm 裸 PCM,格式见 {@link SttAudio#FORMAT}
     */
    HttpRequest.Builder request(byte[] pcm) throws IOException;

    /**
     * 从成功的回应里取转写。读不懂一律抛 {@link com.dwinovo.numen.api.client.voice.VoiceError},不拿别的内容冒充转写。
     *
     * @param lines 回应正文,到一行给一行;事件流读到定稿就可以返回,不必等对方关流
     */
    String transcript(Stream<String> lines);

    @Override
    default SttSession open(SttListener listener) {
        return new BatchSession(this, listener);
    }
}
