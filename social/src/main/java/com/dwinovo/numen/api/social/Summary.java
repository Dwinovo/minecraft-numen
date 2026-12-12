package com.dwinovo.numen.api.social;

import java.util.List;

/**
 * 一方的聊天列表里的一项。
 *
 * @param members 全体成员,先进的在前
 * @param unread  这一方的未读数,见 {@link Chats#unread}
 */
public record Summary(Chat chat, List<Member> members, long unread) {

    public Summary {
        members = List.copyOf(members);
    }
}
