package com.dwinovo.numen.api.agent.conversation;

import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * 面板里"跟她的私聊"的把手:id 就是她的 UUID 的文本,成员只有她。面板的选中、置顶、分组、草稿、已读都认这个 id;
 * 说话、停止、翻记录都落到她身上。纯 JVM,不碰 Minecraft。
 */
public record Conversation(String id, List<UUID> members) {

    public Conversation {
        members = List.copyOf(members);
    }

    /** 跟这一只的私聊。 */
    public static Conversation with(UUID companion) {
        return new Conversation(companion.toString(), List.of(companion));
    }

    /** 界面上叫什么:她的名字;查不到是空串。 */
    public String displayName(Function<UUID, String> nameOf) {
        String name = nameOf.apply(members.getFirst());
        return name == null ? "" : name;
    }
}
