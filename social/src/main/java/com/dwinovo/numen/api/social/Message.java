package com.dwinovo.numen.api.social;

import java.util.List;

/** 聊天里按编号排的一条:谁说的话,或成员变动的事件。两种共用一个编号序列。 */
public sealed interface Message {

    String chat();

    long seq();

    long ts();

    /**
     * 一方说的话。
     *
     * @param relay 接力数,见 {@link Relay}
     */
    record Said(String chat, long seq, long ts, Party author, String text, Addressing addressing, int relay) implements Message {
    }

    /** 成员变动:只有代码与涉及的各方,显示的文字是别人的事。 */
    record Event(String chat, long seq, long ts, Code code, List<Party> parties) implements Message {

        public Event {
            parties = List.copyOf(parties);
        }
    }

    /** 事件的代码;涉及的各方:进、退、被移出的那一方,或新的群主。 */
    enum Code {
        JOINED,
        /** 自己(或她的主人替她)走的,包括同伴随主人走。 */
        LEFT,
        /** 被群主移出。 */
        REMOVED,
        OWNER_CHANGED
    }
}
