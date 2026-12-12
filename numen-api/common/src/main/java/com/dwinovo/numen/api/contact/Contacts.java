package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.conversation.Mentions;
import com.dwinovo.numen.api.db.Database;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.records.PeopleBook;
import com.dwinovo.numen.api.social.Action;
import com.dwinovo.numen.api.social.Addressing;
import com.dwinovo.numen.api.social.Chat;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Consent;
import com.dwinovo.numen.api.social.Directory;
import com.dwinovo.numen.api.social.Groups;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.social.Messages;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Reason;
import com.dwinovo.numen.api.social.Refusal;
import com.dwinovo.numen.api.social.Responder;
import com.dwinovo.numen.api.social.Requests;
import com.dwinovo.numen.api.social.Social;
import com.dwinovo.numen.api.social.Summary;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * 进 {@code social} 的唯一一扇门:她的工具、人的客户端的请求(聊天、群、申请)、测试都从这里进。每个操作说明谁在做({@code actor}),在数据库的车道上跑一个事务
 * ({@link Database#write} / {@link Database#read}),返回 future;{@link Refusal} 随事务回滚,以失败收场、原因链里带着它的原因代码
 * ({@link Refusals#in})。名册是服务端主线程上的数据,车道上不碰:每个入口接一份快照({@link Roster})。
 *
 * <p>改聊天、申请、已读或往里发话的入口都收一个 {@link Notice.Sink}:事务提交之后,把"谁看得到的什么变了"交给它(回滚了就不交),怎么送到人手里是座位那一层的事。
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
    public static CompletableFuture<String> read(Database database, Roster roster, Notice.Sink notices, Party actor, String contact,
                                                 Long before, int limit) {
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
            long last = lines.get(lines.size() - 1).seq();
            markRead(tx, notices, chat.id(), actor, last);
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
    public static CompletableFuture<String> send(Database database, Roster roster, Notice.Sink notices, Party actor, MessageRef origin,
                                                 String to, String text, boolean everyone, Mail mail) {
        CompletableFuture<String> sent = database.write(tx -> {
            Summary target = resolve(Chats.summaries(tx, actor), actor, to);
            Chat chat = target.chat();
            requireGroupForEveryone(chat, everyone);
            Addressing addressing = chat.shape() == Chat.Shape.GROUP ? addressing(roster, actor, target.members(), text, everyone)
                    : Addressing.NONE;
            Chats.Posted posted = post(tx, notices, mail, chat, actor, text, addressing, stillThere(tx, actor, origin) ? origin : null);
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
    public static CompletableFuture<Optional<Requests.Request>> request(Database database, Roster roster, Notice.Sink notices,
                                                                        String initiator, Action action) {
        return database.write(tx -> {
            String id = newId();
            return changing(tx, roster, notices, touched(id, action), () -> Requests.open(tx, roster, id, initiator, action, now()));
        });
    }

    /** 这个人对一条申请点头。 */
    public static CompletableFuture<Optional<Requests.Request>> accept(Database database, Roster roster, Notice.Sink notices,
                                                                       String request, String person) {
        return database.write(tx -> changing(tx, roster, notices,
                Requests.get(tx, request).map(found -> touched(request, found.action())).orElse(List.of(request)),
                () -> Requests.accept(tx, roster, request, person, now())));
    }

    /** 这个人拒绝一条申请。 */
    public static CompletableFuture<Void> decline(Database database, Roster roster, Notice.Sink notices, String request, String person) {
        return database.write(tx -> changing(tx, roster, notices, List.of(), () -> {
            Requests.decline(tx, roster, request, person);
            return null;
        }));
    }

    /** 发起人撤回自己的申请。 */
    public static CompletableFuture<Void> cancel(Database database, Roster roster, Notice.Sink notices, String request, String person) {
        return database.write(tx -> changing(tx, roster, notices, List.of(), () -> {
            Requests.cancel(tx, request, person);
            return null;
        }));
    }

    /** 一个人建一个群,返回群的编号。 */
    public static CompletableFuture<String> createGroup(Database database, Roster roster, Notice.Sink notices, String owner, String name) {
        return database.write(tx -> {
            String id = newId();
            return changing(tx, roster, notices, List.of(id), () -> {
                Groups.create(tx, id, name, owner, now());
                return id;
            });
        });
    }

    /** 一个人退群,他的同伴跟着走。 */
    public static CompletableFuture<Void> leave(Database database, Roster roster, Notice.Sink notices, String chat, String person) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            Groups.leave(tx, roster, chat, person, now());
            return null;
        }));
    }

    /** 群主移出一方,或同伴的主人把她带出群。 */
    public static CompletableFuture<Void> remove(Database database, Roster roster, Notice.Sink notices, String chat, String by, Party target) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            Groups.remove(tx, roster, chat, by, target, now());
            return null;
        }));
    }

    /** 群主把群主之位交给群里另一个人。 */
    public static CompletableFuture<Void> transfer(Database database, Roster roster, Notice.Sink notices, String chat, String by, String to) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            Groups.transfer(tx, chat, by, to, now());
            return null;
        }));
    }

    /** 群主改群的设置;给了哪几项改哪几项,一个事务里。 */
    public static CompletableFuture<Void> settings(Database database, Roster roster, Notice.Sink notices, String chat, String by,
                                                   String name, Responder responder, Boolean approval) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            if (name != null) {
                Groups.rename(tx, chat, by, name);
            }
            if (responder != null) {
                Groups.setResponder(tx, chat, by, responder);
            }
            if (approval != null) {
                Groups.setApproval(tx, roster, chat, by, approval, now());
            }
            return null;
        }));
    }

    /** 群主解散群。 */
    public static CompletableFuture<Void> dissolve(Database database, Roster roster, Notice.Sink notices, String chat, String by) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            Groups.dissolve(tx, chat, by);
            return null;
        }));
    }

    /** 撤掉一个联系人(两方的聊天),规则同 {@link Chats#removeContact}。 */
    public static CompletableFuture<Void> removeContact(Database database, Roster roster, Notice.Sink notices, String chat, String person) {
        return database.write(tx -> changing(tx, roster, notices, List.of(chat), () -> {
            Chats.removeContact(tx, roster, chat, person);
            return null;
        }));
    }

    // ---------------------------------------------------------------- 人的几个入口(人的客户端经座位来)

    /**
     * 人的聊天列表里的一项。
     *
     * @param unread  他自己的未读数;他不是成员是 0
     * @param member  他是不是成员
     * @param through 此刻是成员的他的同伴(编号),他靠她们看得到这段聊天
     */
    public record Listed(Chat chat, List<Member> members, long unread, boolean member, List<String> through) {
        public Listed {
            members = List.copyOf(members);
            through = List.copyOf(through);
        }
    }

    /** 一页消息,升序;{@code more} 是更早的还有。 */
    public record Page(List<Message> messages, boolean more) {
        public Page {
            messages = List.copyOf(messages);
        }
    }

    /**
     * 一个人的申请:等他点头的,与他发起的。
     *
     * @param groups 这些申请涉及的群的名字(群编号 → 群名):被邀请的人还不在群里,列表上看不到它
     */
    public record Pending(List<Requests.Request> awaiting, List<Requests.Request> started, Map<String, String> groups) {

        public Pending {
            groups = Map.copyOf(groups);
        }
    }

    /** 这个人看得到的每一段聊天:他是成员的,与他的同伴是成员的;按聊天编号排。 */
    public static CompletableFuture<List<Listed>> chatsOf(Database database, Roster roster, String person) {
        return database.read(reads -> {
            Map<String, Summary> found = new TreeMap<>();
            Map<String, List<String>> through = new HashMap<>();
            Set<String> mine = new HashSet<>();
            Chats.summaries(reads, Party.person(person)).forEach(summary -> {
                found.put(summary.chat().id(), summary);
                mine.add(summary.chat().id());
            });
            roster.owners().entrySet().stream().filter(entry -> entry.getValue().toString().equals(person))
                    .map(entry -> entry.getKey().toString()).sorted().forEach(companion -> {
                        for (Summary summary : Chats.summaries(reads, Party.companion(companion))) {
                            found.putIfAbsent(summary.chat().id(), summary);
                            through.computeIfAbsent(summary.chat().id(), id -> new ArrayList<>()).add(companion);
                        }
                    });
            return found.values().stream().map(summary -> new Listed(summary.chat(), summary.members(),
                    mine.contains(summary.chat().id()) ? summary.unread() : 0, mine.contains(summary.chat().id()),
                    through.getOrDefault(summary.chat().id(), List.of()))).toList();
        });
    }

    /** 翻一页:{@code before} 之前紧挨着的(不带是最新的),最多 {@code limit} 条;只有看得到这段聊天的人能翻。 */
    public static CompletableFuture<Page> page(Database database, Roster roster, String person, String chat, Long before, int limit) {
        return database.read(reads -> {
            Chats.require(reads, chat);
            requireCanSee(reads, roster, person, chat);
            int size = Math.max(1, Math.min(limit, MAX_READ));
            List<Message> got = Messages.before(reads, chat, before == null ? Long.MAX_VALUE : before, size + 1);
            boolean more = got.size() > size;
            return new Page(more ? got.subList(1, got.size()) : got, more);
        });
    }

    /**
     * 一个人在聊天里说一句。点名与"所有人"是客户端给的数据,服务端不从正文里认;说话的得是成员。消息与被叫醒的同伴队列里的指针在一个事务里。
     *
     * @return 这条消息的编号
     */
    public static CompletableFuture<Long> say(Database database, Notice.Sink notices, Mail mail, String person, String chat,
                                              String text, boolean everyone, List<Party> mentions) {
        return database.write(tx -> {
            Chat found = Chats.require(tx, chat);
            requireGroupForEveryone(found, everyone);
            return post(tx, notices, mail, found, Party.person(person), text, new Addressing(everyone, mentions), null).message().seq();
        });
    }

    /** 一个人把自己的已读标到 {@code seq}(只往前);返回现在读到哪。 */
    public static CompletableFuture<Long> readUpTo(Database database, Notice.Sink notices, String person, String chat, long seq) {
        return database.write(tx -> markRead(tx, notices, chat, Party.person(person), seq));
    }

    /** 这个人的申请。 */
    public static CompletableFuture<Pending> requestsOf(Database database, Roster roster, String person) {
        return database.read(reads -> {
            List<Requests.Request> awaiting = Requests.awaiting(reads, roster, person);
            List<Requests.Request> started = Requests.initiatedBy(reads, person);
            Map<String, String> groups = new HashMap<>();
            for (List<Requests.Request> some : List.of(awaiting, started)) {
                for (Requests.Request request : some) {
                    String chat = request.action().chat();
                    if (chat != null && !groups.containsKey(chat)) {
                        Chats.find(reads, chat).ifPresent(found -> groups.put(chat, found.name()));
                    }
                }
            }
            return new Pending(awaiting, started, groups);
        });
    }

    // ---------------------------------------------------------------- 一个事务里的几件共用的事

    /**
     * 把一方的已读标到 {@code seq}(只往前,不能超过最后一条);真的往前走了才告诉看得到这段聊天的人。她读消息、队列条目被她的大脑消化、
     * 人在面板上看到哪,都经这一处。
     *
     * @return 现在读到哪
     */
    public static long markRead(Tx tx, Notice.Sink notices, String chat, Party party, long seq) {
        Optional<Member> me = Chats.members(tx, chat).stream().filter(member -> member.party().equals(party)).findFirst();
        long read = Chats.markRead(tx, chat, party, seq);
        if (read > me.orElseThrow().readSeq()) {
            announce(tx, notices, new Notice.ReadMoved(chat, party, read, parties(Chats.members(tx, chat))));
        }
        return read;
    }

    /** 往聊天里发一条话,并给每只被叫醒的同伴的队列放指针、告诉看得到这段聊天的人:消息发出去只有这一处。 */
    private static Chats.Posted post(Tx tx, Notice.Sink notices, Mail mail, Chat chat, Party author, String text, Addressing addressing,
                                     MessageRef origin) {
        Chats.Posted posted = Chats.post(tx, chat.id(), author, text, addressing, origin, now());
        MessageRef sent = new MessageRef(chat.id(), posted.message().seq());
        for (Party woken : posted.wake()) {
            mail.point(tx, UUID.fromString(woken.id()), sent);
        }
        announce(tx, notices, new Notice.Posted(chat.id(), posted.message(), parties(Chats.members(tx, chat.id()))));
        return posted;
    }

    /** 事务提交之后把通知交出去;回滚就不交。 */
    private static void announce(Tx tx, Notice.Sink notices, Notice notice) {
        tx.afterCommit(() -> notices.accept(notice));
    }

    private static void requireGroupForEveryone(Chat chat, boolean everyone) {
        if (everyone && chat.shape() != Chat.Shape.GROUP) {
            throw new Refusal(Reason.NOT_A_GROUP, "chat '" + chat.id() + "' is not a group");
        }
    }

    private static void requireCanSee(Reads reads, Roster roster, String person, String chat) {
        if (!Chats.canSee(reads, roster, person, chat)) {
            throw new Refusal(Reason.NOT_A_MEMBER, "person '" + person + "' is not a party of chat '" + chat + "' nor owns one");
        }
    }

    private static Set<Party> parties(List<Member> members) {
        return members.stream().map(Member::party).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    /** 这件事会动到哪几段聊天:申请要新建的聊天用申请的编号,涉及群的是那个群。 */
    private static List<String> touched(String request, Action action) {
        return action.chat() == null ? List.of(request) : List.of(request, action.chat());
    }

    /** 一段聊天某一刻的样子:成员、设置、最后一条的编号;还没有或已经没有这段聊天,{@code chat} 是 null。 */
    private record State(Chat chat, Set<Party> members, long last) {

        static State of(Reads reads, String id) {
            Optional<Chat> found = Chats.find(reads, id);
            return found.map(chat -> new State(new Chat(chat.id(), chat.shape(), chat.name(), chat.owner(), chat.responder(),
                    chat.approval(), 0), parties(Chats.members(reads, id)), chat.lastSeq())).orElse(new State(null, Set.of(), 0));
        }

        /** 成员与设置没变(新的消息不算)。 */
        boolean sameAs(State other) {
            return Objects.equals(chat, other.chat) && members.equals(other.members);
        }
    }

    /** 一条在等的申请,连着现在牵涉的人:发起人与每一边的决定者。 */
    private record Waiting(Requests.Request request, Set<Party> people) {
    }

    private static Map<String, Waiting> waiting(Reads reads, Directory directory) {
        Map<String, Waiting> all = new LinkedHashMap<>();
        for (Requests.Request request : Requests.all(reads)) {
            Set<Party> people = new LinkedHashSet<>(List.of(Party.person(request.initiator())));
            request.remaining().forEach(side -> people.add(Party.person(Consent.decider(reads, directory, side))));
            all.put(request.id(), new Waiting(request, people));
        }
        return all;
    }

    /**
     * 这些成员的聊天谁看得到({@link Chats#viewers}),写成人。操作之后名册上可能已经没有其中的某只同伴(遣散她),所以在操作的事务里、
     * 用操作开始时的名册快照就换好,不留到事后。
     */
    private static Set<Party> viewing(Set<Party> members, Directory directory) {
        return Chats.viewers(members, directory).stream().map(Party::person).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * 一只同伴不存在了(遣散):她的联系人聊天没有了、她在的群里记"走了"({@link Social#forgetCompanion}),涉及她的申请作废;
     * 看得到这些聊天的人照常被告知。{@code directory} 须是遣散之前的名册快照:她的主人要从里面查得到。
     */
    public static void forgetCompanion(Tx tx, Directory directory, Notice.Sink notices, String companion) {
        List<String> chats = Chats.summaries(tx, Party.companion(companion)).stream().map(summary -> summary.chat().id()).toList();
        changing(tx, directory, notices, chats, () -> {
            Social.forgetCompanion(tx, companion, now());
            return null;
        });
    }

    /**
     * 跑一个会改聊天或申请的操作,事务提交之后告诉该知道的人:变了的聊天(成员、设置、创建、删除)告诉变之前与变之后看得到它的人,
     * 之后多出来的消息(成员变动的事件)告诉现在看得到它的人,变了的申请告诉发起人与每一边的决定者(变之前与变之后的)。什么都没变就什么都不说。
     * 变没变是比操作前后的样子得出来的,不由各个操作各说各的。
     *
     * @param chats 这个操作可能动到的聊天
     */
    private static <T> T changing(Tx tx, Directory directory, Notice.Sink notices, Collection<String> chats, Supplier<T> operation) {
        Map<String, State> was = new LinkedHashMap<>();
        chats.forEach(chat -> was.put(chat, State.of(tx, chat)));
        Map<String, Waiting> waitedFor = waiting(tx, directory);
        T result = operation.get();
        for (Map.Entry<String, State> entry : was.entrySet()) {
            String chat = entry.getKey();
            State before = entry.getValue();
            State after = State.of(tx, chat);
            if (!before.sameAs(after)) {
                Set<Party> concerned = new LinkedHashSet<>(before.members());
                concerned.addAll(after.members());
                announce(tx, notices, new Notice.ChatChanged(chat, viewing(concerned, directory)));
            }
            if (after.chat() != null && after.last() > before.last()) {
                for (Message message : Messages.from(tx, chat, before.last() + 1, (int) (after.last() - before.last()))) {
                    announce(tx, notices, new Notice.Posted(chat, message, viewing(after.members(), directory)));
                }
            }
        }
        Map<String, Waiting> waitingNow = waiting(tx, directory);
        Set<Party> concerned = new LinkedHashSet<>();
        Set<String> ids = new LinkedHashSet<>(waitedFor.keySet());
        ids.addAll(waitingNow.keySet());
        for (String id : ids) {
            Waiting before = waitedFor.get(id);
            Waiting after = waitingNow.get(id);
            if (before == null || after == null || !before.request().equals(after.request())) {
                if (before != null) {
                    concerned.addAll(before.people());
                }
                if (after != null) {
                    concerned.addAll(after.people());
                }
            }
        }
        if (!concerned.isEmpty()) {
            announce(tx, notices, new Notice.RequestsChanged(concerned));
        }
        return result;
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

    /** 这段聊天里的人(不含同伴):渲染这段聊天要他们的名字。 */
    public static java.util.Set<UUID> peopleIn(Reads reads, String chat) {
        return Chats.members(reads, chat).stream().map(Member::party).filter(party -> !party.isCompanion())
                .map(party -> UUID.fromString(party.id())).collect(Collectors.toSet());
    }

    /** 这些人的名字,从"见过的人"那本账读;没见过的不在表里。人的名字只有这一个出处。 */
    public static Map<UUID, String> namesOf(Reads reads, Collection<UUID> people) {
        Map<UUID, String> names = new HashMap<>();
        PeopleBook.names(reads, people.stream().map(UUID::toString).toList())
                .forEach((person, name) -> names.put(UUID.fromString(person), name));
        return names;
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
        return hits.get(0);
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
