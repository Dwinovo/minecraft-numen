package com.dwinovo.numen.api.social;

import java.util.List;

/**
 * 谁醒:一条话发出来,该叫醒哪些同伴。纯函数,不碰库;永远不含发话的那一方。
 *
 * <ul>
 *   <li>两方的聊天:对面那一方,是同伴才叫。
 *   <li>群里:说给所有人 → 全体同伴;否则有人被点名 → 被点名的同伴(须是成员);
 *       都没有 → 只有发话的是人时才看群的设置(全体 / 领头的 / 无),同伴不点名的话谁也叫不醒——
 *       同伴只有点名才够得着另一只同伴。
 * </ul>
 */
public final class Wake {

    private Wake() {
    }

    /**
     * @param members 全体成员(含发话的),结果按这个顺序
     * @return 要叫醒的同伴
     */
    public static List<Party> of(Chat chat, List<Party> members, Party author, Addressing addressing) {
        return reached(chat, members, author, addressing).stream()
                .filter(Party::isCompanion)
                .filter(party -> !party.equals(author))
                .toList();
    }

    /** 这条话够得着的成员(还没筛同伴、没去掉发话的)。 */
    private static List<Party> reached(Chat chat, List<Party> members, Party author, Addressing addressing) {
        if (chat.shape() == Chat.Shape.DIRECT || addressing.everyone()) {
            return members;
        }
        if (!addressing.mentions().isEmpty()) {
            return members.stream().filter(addressing.mentions()::contains).toList();
        }
        if (author.isCompanion()) {
            return List.of();
        }
        Responder responder = chat.responder();
        return switch (responder.mode()) {
            case EVERYONE -> members;
            case LEAD -> members.stream().filter(Party.companion(responder.lead())::equals).toList();
            case MENTIONS -> List.of();
        };
    }
}
