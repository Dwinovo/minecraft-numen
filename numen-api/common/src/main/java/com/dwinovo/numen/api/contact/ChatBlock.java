package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.api.sdk.EntityLabel;
import com.dwinovo.numen.api.social.Chat;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.Party;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 一段聊天里的几句话,写给她读的样子({@code <chat>} 块):叫醒她时随条目交给她的、她用 {@code ReadMessages} 翻到的,是同一种写法,只在这里写。
 * 每句话说明是谁说的、对她而言是什么人({@code your owner}、{@code a person}、{@code a companion}):来历由服务端写,不由说话的人写。
 * 身份只有一种({@link Roster#shown}),属性值与话都按事件标记里已有的转义({@link NumenEvents#escape})转义。
 *
 * <p>读者永远是一只同伴;她的主人从名册问。
 */
public final class ChatBlock {

    /** 叫醒她时最多带几句。 */
    public static final int WAKE_LINES = 24;

    /** 每一块的最后一行:她直接说出口的话不在这段聊天里。 */
    public static final String FOOTER = "Only SendMessage reaches this chat; what you say directly is seen by your owner alone.";

    private ChatBlock() {
    }

    /**
     * 渲染一块。
     *
     * @param members  聊天的全体成员(群才画在标题里)
     * @param lines    要画的消息,升序
     * @param numbered 每行前面带消息编号({@code #12}):翻页要用
     * @param before   块里第一行的一句说明(没画出的更早的未读);没有是 {@code null}
     * @param after    最后一条消息之后的一句说明(后面还有没读的);没有是 {@code null}
     */
    public static String render(Roster roster, Party viewer, Chat chat, List<Member> members, List<Message> lines,
                                boolean numbered, String before, String after) {
        StringBuilder out = new StringBuilder("<chat id=\"").append(NumenEvents.escape(id(chat, members, viewer)))
                .append("\" name=\"").append(NumenEvents.escape(name(roster, chat, members, viewer))).append('"');
        if (chat.shape() == Chat.Shape.GROUP) {
            out.append(" members=\"").append(NumenEvents.escape(members.stream()
                    .map(member -> member(roster, viewer, member.party())).collect(Collectors.joining(", ")))).append('"');
        }
        out.append(">\n");
        if (before != null) {
            out.append(before).append('\n');
        }
        for (Message line : lines) {
            if (numbered) {
                out.append('#').append(line.seq()).append(' ');
            }
            out.append(line(roster, viewer, line)).append('\n');
        }
        if (after != null) {
            out.append(after).append('\n');
        }
        return out.append("</chat>\n").append(FOOTER).toString();
    }

    /** 这段聊天在她看来的身份:群是 {@code group@短码},两方的是对面那一方的身份。 */
    public static String id(Chat chat, List<Member> members, Party viewer) {
        return chat.shape() == Chat.Shape.GROUP ? Roster.groupId(chat.id()) : Roster.id(other(members, viewer));
    }

    /** 这段聊天在她看来的名字:群的名字,两方的是对面那一方的名字(不知道是空串)。 */
    public static String name(Roster roster, Chat chat, List<Member> members, Party viewer) {
        return chat.shape() == Chat.Shape.GROUP ? chat.name() : roster.name(other(members, viewer));
    }

    /** 两方的聊天里,不是她的那一方。 */
    public static Party other(List<Member> members, Party viewer) {
        return members.stream().map(Member::party).filter(party -> !party.equals(viewer)).findFirst().orElseThrow();
    }

    /** 一个成员在标题里与联系人列表里的样子:她自己是 {@code you};主人与同伴带上他们是什么,普通的人只有身份。 */
    public static String member(Roster roster, Party viewer, Party party) {
        if (party.equals(viewer)) {
            return "you";
        }
        String role = party.isCompanion() ? "a companion" : roster.ownerOf(viewer.id()).equals(party.id()) ? "your owner" : null;
        if (role == null) {
            return roster.shown(party);
        }
        String name = roster.name(party);
        return EntityLabel.shown(UUID.fromString(party.id()), name.isEmpty() ? role : name + ", " + role);
    }

    /** 说话的人对她而言是什么。 */
    private static String role(Roster roster, Party viewer, Party speaker) {
        return speaker.isCompanion() ? "a companion" : roster.ownerOf(viewer.id()).equals(speaker.id()) ? "your owner" : "a person";
    }

    private static String line(Roster roster, Party viewer, Message message) {
        return switch (message) {
            case Message.Said said -> (said.author().equals(viewer) ? "[you]"
                    : "[" + NumenEvents.escape(roster.shown(said.author())) + ", " + role(roster, viewer, said.author()) + "]")
                    + ' ' + NumenEvents.escape(said.text());
            case Message.Event event -> {
                List<String> who = new ArrayList<>();
                for (Party party : event.parties()) {
                    String name = roster.name(party);
                    who.add(party.equals(viewer) ? "you" : NumenEvents.escape(name.isEmpty() ? Roster.id(party) : name));
                }
                yield "(" + String.join(", ", who) + ' ' + switch (event.code()) {
                    case JOINED -> "joined";
                    case LEFT -> "left";
                    case REMOVED -> "was removed from the group";
                    case OWNER_CHANGED -> "is now the owner of the group";
                } + ')';
            }
        };
    }
}
