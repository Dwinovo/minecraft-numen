package com.dwinovo.numen.api.agent.conversation;

import com.dwinovo.numen.api.agent.llm.ConvoState;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.UUID;

/**
 * 她的记录翻页时的一条:面板和外脑都从服务端按页读她的记录({@code History}),一页里的每一条长这样。纯 JVM。
 */
public final class Transcript {

    /**
     * 记录里的一条:什么时候、谁的记录、消息本身,以及这一条在她记录里的行编号({@code id})。翻页的游标按行编号走;
     * {@code rows} 是这一条的原始行,换到别处时消息从它读出来。
     */
    public record Entry(long ts, UUID companion, ConvoState.Msg msg, String id, List<JsonObject> rows) {}

    private Transcript() {}
}
