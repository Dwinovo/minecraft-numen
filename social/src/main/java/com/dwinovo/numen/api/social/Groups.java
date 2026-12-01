package com.dwinovo.numen.api.social;

import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;

import java.util.List;
import java.util.Optional;

/**
 * 群:建、进、出、群主、设置、解散。每一次成员变动都在群的消息里记一条事件。
 *
 * <p>两条贯穿的规则:同伴只在她的主人也在群里时才在群里(主人走,她跟着走);群主始终是群里的一个人,
 * 群里一个人也不剩,群就连同一切一起没有了。进群没有"许不许"的判断——那是 {@link Requests} 里同意的事,
 * 这里的 {@link #admit} 只守不变量。
 */
public final class Groups {

    /** 群名最多几个字符(去掉两头空白之后,按码点数)。 */
    public static final int NAME_MAX = 64;

    private Groups() {
    }

    /** 群名的规矩只有这一处:去掉两头的空白,不能是空的,不能超过 {@link #NAME_MAX} 个字符;返回存下的样子。 */
    private static String validName(String name) {
        String stripped = name.strip();
        if (stripped.isEmpty() || stripped.codePointCount(0, stripped.length()) > NAME_MAX) {
            throw new Refusal(Reason.INVALID_NAME, "a group name is 1 to " + NAME_MAX + " characters once trimmed");
        }
        return stripped;
    }

    /** 建群:建的人是群主和第一个成员;默认全体回、不要审批。 */
    public static void create(Tx tx, String id, String name, String owner, long now) {
        Chats.insert(tx, id, Chat.Shape.GROUP, validName(name), owner, Responder.everyone(), false);
        join(tx, id, Party.person(owner), now);
    }

    /**
     * 让一方进群(本包用:申请通过之后的落地)。同伴进群,她的主人得先在群里。
     *
     * @throws Refusal 不是群、已经在群里、同伴的主人不在群里
     */
    static void admit(Tx tx, Directory directory, String chat, Party party, long now) {
        requireGroup(tx, chat);
        if (Chats.isMember(tx, chat, party)) {
            throw new Refusal(Reason.ALREADY_A_MEMBER, party.kind() + " '" + party.id() + "' is already in chat '" + chat + "'");
        }
        if (party.isCompanion() && !Chats.isMember(tx, chat, Party.person(directory.ownerOf(party.id())))) {
            throw new Refusal(Reason.OWNER_NOT_A_MEMBER, "the owner of companion '" + party.id() + "' is not in chat '" + chat + "'");
        }
        join(tx, chat, party, now);
    }

    /**
     * 一个人退群,他的同伴跟着走。他是群主就交给剩下的人里最早进群的;没有人剩下,群就没了。
     *
     * @throws Refusal 不是群、他不在群里
     */
    public static void leave(Tx tx, Directory directory, String chat, String person, long now) {
        Chat group = requireGroup(tx, chat);
        requireMember(tx, chat, Party.person(person));
        exitPerson(tx, directory, group, person, Message.Code.LEFT, now);
    }

    /**
     * 把一方移出群。群主可以移出任何别人;同伴的主人可以把她带出群。移出的人,他的同伴一起走。
     * 要自己退,用 {@link #leave}。
     *
     * @throws Refusal 不是群、对象不在群里、对象是自己、{@code by} 既不是群主也不是她的主人
     */
    public static void remove(Tx tx, Directory directory, String chat, String by, Party target, long now) {
        Chat group = requireGroup(tx, chat);
        requireMember(tx, chat, target);
        if (target.equals(Party.person(by))) {
            throw new Refusal(Reason.INVALID_TARGET, "'" + by + "' cannot remove themself; leaving is a different operation");
        }
        boolean herOwner = target.isCompanion() && directory.ownerOf(target.id()).equals(by);
        if (!herOwner && !by.equals(group.owner())) {
            throw new Refusal(Reason.NOT_OWNER, "'" + by + "' is neither the owner of chat '" + chat + "' nor the owner of " + target.id());
        }
        // 她的主人带她出去算她自己走;群主请出去的才是被移出
        Message.Code code = herOwner ? Message.Code.LEFT : Message.Code.REMOVED;
        if (target.isCompanion()) {
            drop(tx, chat, target, code, now);
        } else {
            exitPerson(tx, directory, group, target.id(), code, now);
        }
    }

    /** 一只同伴不再存在时,把她从群里拿掉(本包用,{@link Social#forgetCompanion})。 */
    static void dropCompanion(Tx tx, String chat, Party companion, long now) {
        drop(tx, chat, companion, Message.Code.LEFT, now);
    }

    /**
     * 群主把群主之位交给群里的另一个人。
     *
     * @throws Refusal 不是群、不是群主、对象是自己或不是群里的一个人
     */
    public static void transfer(Tx tx, String chat, String by, String to, long now) {
        Chat group = requireOwner(tx, chat, by);
        if (to.equals(by)) {
            throw new Refusal(Reason.INVALID_TARGET, "'" + by + "' already owns chat '" + chat + "'");
        }
        requireMember(tx, chat, Party.person(to));
        setOwner(tx, group.id(), to, now);
    }

    public static void rename(Tx tx, String chat, String by, String name) {
        requireOwner(tx, chat, by);
        tx.update("UPDATE social_chats SET name = ? WHERE id = ?", validName(name), chat);
    }

    /**
     * 改"不点名时谁回"。领头的必须是群里的一只同伴。
     *
     * @throws Refusal 不是群主、领头的不是群里的同伴
     */
    public static void setResponder(Tx tx, String chat, String by, Responder responder) {
        requireOwner(tx, chat, by);
        if (responder.mode() == Responder.Mode.LEAD && !Chats.isMember(tx, chat, Party.companion(responder.lead()))) {
            throw new Refusal(Reason.LEAD_NOT_A_COMPANION_MEMBER, "'" + responder.lead() + "' is not a companion in chat '" + chat + "'");
        }
        tx.update("UPDATE social_chats SET responder = ?, lead_id = ? WHERE id = ?",
                responder.mode().name(), responder.lead(), chat);
    }

    /** 改入群要不要审批;关掉时,已经只差群这一边的申请当场成立(见 {@link Requests#settle})。 */
    public static void setApproval(Tx tx, Directory directory, String chat, String by, boolean approval, long now) {
        requireOwner(tx, chat, by);
        tx.update("UPDATE social_chats SET approval = ? WHERE id = ?", approval, chat);
        if (!approval) {
            Requests.settle(tx, directory, chat, now);
        }
    }

    /** 解散:群主把群连同消息、成员与有关的申请一起删掉。 */
    public static void dissolve(Tx tx, String chat, String by) {
        requireOwner(tx, chat, by);
        disband(tx, chat);
    }

    // ---------------------------------------------------------------- 内部

    /** 记"进来"事件再加成员行:进来时的编号就是事件的编号,各成员互不相同,先后顺序由它定。 */
    private static void join(Tx tx, String chat, Party party, long now) {
        Messages.appendEvent(tx, chat, Message.Code.JOINED, List.of(party), now);
        Chats.insertMember(tx, chat, party, now);
    }

    /** 拿掉一个成员行并记事件;领头的走了,设置回到默认(全体回),存下来,不在读的时候算。 */
    private static void drop(Tx tx, String chat, Party party, Message.Code code, long now) {
        Messages.appendEvent(tx, chat, code, List.of(party), now);
        Chats.deleteMember(tx, chat, party);
        tx.update("UPDATE social_chats SET responder = ?, lead_id = NULL WHERE id = ? AND lead_id = ?",
                Responder.Mode.EVERYONE.name(), chat, party.id());
    }

    /**
     * 一个人出群:他的同伴先走(任何时刻同伴都有主人在群里),再是他;他发起的、与这个群有关的申请随他作废;
     * 然后群里没人了就解散,他是群主就交给最早进群的人。
     */
    private static void exitPerson(Tx tx, Directory directory, Chat group, String person, Message.Code code, long now) {
        for (Member member : Chats.members(tx, group.id())) {
            if (member.party().isCompanion() && directory.ownerOf(member.party().id()).equals(person)) {
                drop(tx, group.id(), member.party(), code, now);
            }
        }
        drop(tx, group.id(), Party.person(person), code, now);
        Requests.dropInitiatedBy(tx, group.id(), person);
        Optional<Member> heir = Chats.members(tx, group.id()).stream()
                .filter(member -> !member.party().isCompanion())
                .findFirst();
        if (heir.isEmpty()) {
            disband(tx, group.id());
        } else if (person.equals(group.owner())) {
            setOwner(tx, group.id(), heir.get().party().id(), now);
        }
    }

    private static void setOwner(Tx tx, String chat, String owner, long now) {
        tx.update("UPDATE social_chats SET owner_id = ? WHERE id = ?", owner, chat);
        Messages.appendEvent(tx, chat, Message.Code.OWNER_CHANGED, List.of(Party.person(owner)), now);
    }

    private static void disband(Tx tx, String chat) {
        Requests.dropForChat(tx, chat);
        Chats.delete(tx, chat);
    }

    static Chat requireGroup(Reads reads, String chat) {
        Chat found = Chats.require(reads, chat);
        if (found.shape() != Chat.Shape.GROUP) {
            throw new Refusal(Reason.NOT_A_GROUP, "chat '" + chat + "' is not a group");
        }
        return found;
    }

    private static Chat requireOwner(Reads reads, String chat, String person) {
        Chat group = requireGroup(reads, chat);
        if (!person.equals(group.owner())) {
            throw new Refusal(Reason.NOT_OWNER, "'" + person + "' does not own chat '" + chat + "'");
        }
        return group;
    }

    private static void requireMember(Reads reads, String chat, Party party) {
        if (!Chats.isMember(reads, chat, party)) {
            throw Chats.notAMember(chat, party);
        }
    }
}
