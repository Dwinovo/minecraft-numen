package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.conversation.Mentions;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Addressing;
import com.dwinovo.numen.api.social.Chat;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Groups;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.social.Messages;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Reason;
import com.dwinovo.numen.api.social.Refusal;
import com.dwinovo.numen.api.social.Requests;
import com.dwinovo.numen.api.social.Summary;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * 进 {@code social} 的唯一一扇门:她的工具、之后人的申请、测试都从这里进。每个操作说明谁在做({@code actor}),在数据库的车道上跑一个事务
 * ({@link Database#write} / {@link Database#read}),返回 future;{@link Refusal} 随事务回滚,以失败收场、原因链里带着它的原因代码
 * ({@link Refusals#in})。名册是服务端主线程上的数据,车道上不碰:每个入口接一份快照({@link Roster})。
 *
 * <p>聊天与申请的编号在这里生成,一律是 UUID 的文本({@link #newId}):群的身份 {@code group@短码} 就是编号的短码({@link Roster#groupId})。
 * 她写给模型的话(结果与拒绝)是英文,服务端写好,大脑与工具原样转交。
 */
public final class Contacts {

    /** 一次翻页最多读几条。 */
    public static final int MAX_READ = 50;
    /** 翻页不说条数时读几条。 */
    public static final int DEFAULT_READ = 24;

    private Contacts() {
    }

    /** 聊天与申请的新编号:UUID 的文本,编号只在这里生成。 */
    public static String newId() {
        return UUID.randomUUID().toString();
    }

    // ---------------------------------------------------------------- 她的三个工具

    /** 她的联系人,每个一行:身份、是什么、名字、群的成员、未读数;一个也没有就是一句话。 */
    public static CompletableFuture<String> list(Database database, Roster roster, Party actor) {
        return database.read(reads -> {
            List<Summary> mine = Chats.summaries(reads, actor);
            if (mine.isEmpty()) {
                return "You have no contacts yet. Only your owner adds contacts and puts you in groups.";
            }
            return String.join("\n", mine.stream().map(summary -> listed(roster, actor, summary)).toList());
        });
    }

    /**
     * 读一个联系人的消息:不带 {@code before} 是从她读到的地方往后,带了是那条之前紧挨着的;最多 {@code limit} 条。读到的最后一条以内都算她读过了,
     * 和读在同一个事务里。
     *
     * @param before 往回翻到这个编号之前;不往回翻是 null
     */
    public static CompletableFuture<String> read(Database database, Roster roster, Party actor, String contact, Long before, int limit) {
        return database.write(tx -> {
            Summary target = resolve(Chats.summaries(tx, actor), actor, contact);
            Chat chat = target.chat();
            String id = ChatBlock.id(chat, target.members(), actor);
            long readSeq = target.members().stream().filter(member -> member.party().equals(actor)).findFirst().orElseThrow().readSeq();
            List<Message> lines = before == null ? Messages.from(tx, chat.id(), readSeq + 1, limit)
                    : Messages.before(tx, chat.id(), before, limit);
            if (lines.isEmpty()) {
                return before == null ? "No unread messages in " + id + "." : "No messages before #" + before + " in " + id + ".";
            }
            long last = lines.getLast().seq();
            Chats.markRead(tx, chat.id(), actor, last);
            long more = before == null ? chat.lastSeq() - last : 0;
            return ChatBlock.render(roster, actor, chat, target.members(), lines, true, null,
                    more > 0 ? "(" + more + (more == 1 ? " more message follows" : " more messages follow")
                            + "; call ReadMessages again to read on.)" : null);
        });
    }

    /**
     * 她发一条消息。群里话里的 {@code @名字} 对上哪个成员的名字({@link Mentions},和旁人一个认法)就点了谁;{@code everyone} 点全体。
     * 消息、与每只被叫醒的同伴队列里的指针({@code mail})在同一个事务里。接力数的来历是她这一轮被叫醒的那条消息({@code origin}),
     * 那条消息或她在那段聊天里的位置已经没有了(聊天删了、她被请出了群)就不再是来历。
     *
     * @param origin 她这一轮是被哪条消息叫醒的;不是被消息叫醒的是 null
     * @return 一句话:发去了哪里、叫醒了谁
     */
    public static CompletableFuture<String> send(Database database, Roster roster, Party actor, MessageRef origin, String to,
                                                 String text, boolean everyone, Mail mail) {
        CompletableFuture<String> sent = database.write(tx -> {
            Summary target = resolve(Chats.summaries(tx, actor), actor, to);
            Chat chat = target.chat();
            if (everyone && chat.shape() != Chat.Shape.GROUP) {
                throw new Refusal(Reason.NOT_A_GROUP, "chat '" + chat.id() + "' is not a group");
            }
            Addressing addressing = chat.shape() == Chat.Shape.GROUP ? addressing(roster, actor, target.members(), text, everyone)
                    : Addressing.NONE;
            Chats.Posted posted = Chats.post(tx, chat.id(), actor, text, addressing, stillThere(tx, actor, origin) ? origin : null,
                    System.currentTimeMillis());
            MessageRef sentRef = new MessageRef(chat.id(), posted.message().seq());
            for (Party woken : posted.wake()) {
                mail.point(tx, UUID.fromString(woken.id()), sentRef);
            }
            return confirmation(roster, actor, target, posted.wake(), everyone || !addressing.mentions().isEmpty());
        });
        sent.whenComplete((done, failed) -> {
            if (failed != null && Refusals.in(failed).map(refusal -> refusal.reason() == Reason.RELAY_LIMIT_REACHED).orElse(false)) {
                Constants.LOG.warn("[numen-contacts] {} tried to send to {} after a long exchange between companions without a person; refused",
                        actor.id(), to);
            }
        });
        return sent;
    }

    // ---------------------------------------------------------------- 关系的建立(进 social 的另几条路,同一扇门)

    /** 发起一件事(加联系人、拉人进群、带同伴进群);一个不剩当场落地,否则返回等着的申请。编号在这里生成。 */
    public static CompletableFuture<Optional<Requests.Request>> request(Database database, Roster roster, String initiator, Action action) {
        return database.write(tx -> Requests.open(tx, roster, newId(), initiator, action, System.currentTimeMillis()));
    }

    /** 这个人对一条申请点头。 */
    public static CompletableFuture<Optional<Requests.Request>> accept(Database database, Roster roster, String request, String person) {
        return database.write(tx -> Requests.accept(tx, roster, request, person, System.currentTimeMillis()));
    }

    /** 一个人建一个群,返回群的编号。 */
    public static CompletableFuture<String> createGroup(Database database, String owner, String name) {
        return database.write(tx -> {
            String id = newId();
            Groups.create(tx, id, name, owner, System.currentTimeMillis());
            return id;
        });
    }

    // ---------------------------------------------------------------- 队列那一头要用的读

    /** 叫醒她那条消息展开之后的样子。 */
    public record Unfolded(String text, String chatName, String author) {
    }

    /**
     * 一条指针展开成她读到的那一块:{@code floor} 之后到 {@code pointer} 为止的话,最多 {@link ChatBlock#WAKE_LINES} 句,多了只给最新的、
     * 第一行说明前面还有多少没画出来与怎么翻。起点取两者里大的:{@code floor}(队列里同一段聊天上一条指针的编号)与她读到的地方,
     * 所以她用 {@code ReadMessages} 已经读过的话不再给一遍。
     * 聊天没有了、她不在里面了,给一句说明——条目不能是空的。
     *
     * @param floor 同一段聊天上一条指针的编号;没有是 null
     */
    public static Unfolded unfold(Reads reads, Roster roster, Party viewer, MessageRef pointer, Long floor) {
        Optional<Chat> found = Chats.find(reads, pointer.chat());
        List<Member> members = found.isPresent() ? Chats.members(reads, pointer.chat()) : List.of();
        Optional<Member> me = members.stream().filter(member -> member.party().equals(viewer)).findFirst();
        if (me.isEmpty()) {
            return new Unfolded("(a message arrived, but that chat no longer exists or you are no longer in it)", "", "");
        }
        Chat chat = found.get();
        long from = floor == null ? me.get().readSeq() : Math.max(floor, me.get().readSeq());
        long unseen = Math.max(0, pointer.seq() - from);
        long first = Math.max(from, pointer.seq() - ChatBlock.WAKE_LINES);
        List<Message> lines = unseen == 0 ? List.of() : Messages.from(reads, chat.id(), first + 1, (int) (pointer.seq() - first));
        long hidden = unseen - lines.size();
        String before = hidden == 0 ? null : "(" + hidden + (hidden == 1 ? " earlier unread message is" : " earlier unread messages are")
                + " not shown; ReadMessages with before=" + (first + 1) + " shows them.)";
        String author = lines.stream().filter(line -> line.seq() == pointer.seq()).findFirst()
                .filter(Message.Said.class::isInstance).map(line -> roster.name(((Message.Said) line).author())).orElse("");
        return new Unfolded(ChatBlock.render(roster, viewer, chat, members, lines, false, before, null),
                ChatBlock.name(roster, chat, members, viewer), author);
    }

    /** 她的聊天里的人(不含同伴)的编号:渲染要他们的名字。 */
    public static java.util.Set<UUID> people(Reads reads, Party viewer) {
        return Chats.summaries(reads, viewer).stream().flatMap(summary -> summary.members().stream()).map(Member::party)
                .filter(party -> !party.isCompanion()).map(party -> UUID.fromString(party.id()))
                .collect(java.util.stream.Collectors.toSet());
    }

    /** 有未读的聊天有几个,{@code waiting} 里的不算(队列里已经等着一条指针,那一段马上就读到)。 */
    public static int unreadChats(Reads reads, Party viewer, Collection<String> waiting) {
        return (int) Chats.summaries(reads, viewer).stream()
                .filter(summary -> summary.unread() > 0 && !waiting.contains(summary.chat().id())).count();
    }

    // ---------------------------------------------------------------- 内部

    private static String listed(Roster roster, Party actor, Summary summary) {
        Chat chat = summary.chat();
        String name = ChatBlock.name(roster, chat, summary.members(), actor);
        String kind = chat.shape() == Chat.Shape.GROUP ? "group" : ChatBlock.other(summary.members(), actor).isCompanion() ? "companion" : "person";
        StringBuilder line = new StringBuilder(ChatBlock.id(chat, summary.members(), actor)).append(": ").append(kind);
        if (!name.isEmpty()) {
            line.append(" \"").append(name).append('"');
        }
        if (chat.shape() == Chat.Shape.GROUP) {
            line.append(", members ").append(String.join(", ", summary.members().stream()
                    .map(member -> ChatBlock.member(roster, actor, member.party())).toList()));
        }
        return line.append(", ").append(summary.unread()).append(" unread").toString();
    }

    /** 她写的那个 id 对上她的哪个联系人;一个也对不上、或对上好几个都拒绝。 */
    private static Summary resolve(List<Summary> mine, Party actor, String typed) {
        String id = typed == null ? "" : typed.strip().toLowerCase(Locale.ROOT);
        List<Summary> hits = mine.stream().filter(summary -> ChatBlock.id(summary.chat(), summary.members(), actor).equals(id)).toList();
        if (hits.isEmpty()) {
            throw new Refusal(Reason.UNKNOWN_CHAT, "'" + typed + "' is none of the contacts of " + actor.id());
        }
        if (hits.size() > 1) {
            throw new Refusal(Reason.INVALID_TARGET, "'" + typed + "' matches " + hits.size() + " contacts of " + actor.id());
        }
        return hits.getFirst();
    }

    private static Addressing addressing(Roster roster, Party actor, List<Member> members, String text, boolean everyone) {
        List<Party> others = members.stream().map(Member::party).filter(party -> !party.equals(actor)).toList();
        List<UUID> hit = Mentions.mentioned(text, others.stream().filter(party -> !roster.name(party).isEmpty())
                .map(party -> new Mentions.Member(UUID.fromString(party.id()), roster.name(party))).toList());
        return new Addressing(everyone, others.stream().filter(party -> hit.contains(UUID.fromString(party.id()))).toList());
    }

    /** 叫醒她的那条消息还在、她也还在那段聊天里。 */
    private static boolean stillThere(Reads reads, Party actor, MessageRef origin) {
        return origin != null && Chats.isMember(reads, origin.chat(), actor)
                && Messages.from(reads, origin.chat(), origin.seq(), 1).stream()
                .anyMatch(message -> message.seq() == origin.seq() && message instanceof Message.Said);
    }

    private static String confirmation(Roster roster, Party actor, Summary target, List<Party> woken, boolean addressed) {
        Chat chat = target.chat();
        String where = chat.shape() == Chat.Shape.GROUP
                ? ChatBlock.id(chat, target.members(), actor) + " \"" + chat.name() + "\""
                : roster.shown(ChatBlock.other(target.members(), actor));
        if (!woken.isEmpty()) {
            return "Sent to " + where + ". Waking " + String.join(", ", woken.stream().map(roster::shown).toList()) + ".";
        }
        return chat.shape() == Chat.Shape.GROUP && !addressed
                ? "Sent to " + where + ". No companion was woken: write @Name in a group to address a companion."
                : "Sent to " + where + ".";
    }
}
