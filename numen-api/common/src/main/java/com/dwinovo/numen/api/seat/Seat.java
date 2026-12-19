package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.PictureGate;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.PictureRefs;
import com.dwinovo.numen.api.agent.llm.Rows;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Mail;
import com.dwinovo.numen.api.contact.Refusals;
import com.dwinovo.numen.api.contact.Reply;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.social.Chats;
import com.dwinovo.numen.api.social.Member;
import com.dwinovo.numen.api.social.MessageRef;
import com.dwinovo.numen.api.social.Party;
import com.dwinovo.numen.api.social.Refusal;
import com.dwinovo.numen.api.agent.loop.Program;
import com.dwinovo.numen.api.script.Modules;
import com.dwinovo.numen.api.task.Schedule;
import com.dwinovo.numen.api.event.NumenEvents;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;

/**
 * 一只同伴的座位:服务端这头记着的、连接来来去去之间不变的东西。座位此刻坐在哪条连接上、经座位跑着的程序、
 * 最后一次告诉客户端的目录版本。它活到服务器关或她被遣散;客户端断线只是座位上没人({@link #detach}),事件照样存进她的队列
 * ({@link HerQueue}),重连时随快照一起交回。
 *
 * <h2>断线与程序</h2>
 * 经座位起的程序受理时答复客户端,结局另发 {@code program/ended}。连接断开时(或结局到的时候发不出去了),经它起的程序当场切断,
 * 程序的结局留着:等结局到了,作为一条 {@code program_ended} 事件存进她的队列({@link SeatEvent#outcome}),客户端重连时随快照补上,
 * 而不是丢掉。身体的去留照 body 0008,座位不管。
 *
 * <p>线程:状态由 {@code this} 守着;和世界打交道的部分在服务端主线程上({@link SeatWorld#main})。
 */
final class Seat {

    /** 一段经座位起的程序,等它的结局。 */
    private static final class Run {
        final String program;
        final String description;
        final SeatConnection by;
        /** 服务端的决定:空是受理了,有值是没受理的回执(结局就是它,不再有 {@code program/ended})。 */
        final CompletableFuture<Optional<ProgramResult>> answer = new CompletableFuture<>();
        /** 受理了:此后它的结局经 {@code program/ended} 交给 {@link #by}。 */
        boolean accepted;
        /** 起它的连接断了:结局不再发给那条连接,存进她的队列。 */
        boolean detached;

        Run(String program, String description, SeatConnection by) {
            this.program = program;
            this.description = description;
            this.by = by;
        }
    }

    private final Seats seats;
    final UUID companion;
    /** 她的创建者:只有他的连接坐得上。 */
    final UUID owner;
    private final Map<String, Run> running = new HashMap<>();
    /** 在路上的图:存下了、指着它的行或队列条目还没落库的编号;整理删图时它们不算用不着。 */
    private final Set<String> arriving = ConcurrentHashMap.newKeySet();
    private SeatConnection attached;
    /** 最后一次告诉客户端的目录版本。 */
    private String told = "";
    /** 她这一轮是被哪条消息叫醒的;不是被消息叫醒的(或这一轮收了)是 null。只在内存里,由 {@code this} 守着。 */
    private Origin origin;

    /**
     * 她这一轮的来历是一条联系人的消息:哪条,和已经告诉了"她在为这段聊天忙"的人(那时连着的成员)。收的时候同样告诉这些人,
     * 不因为期间有人加入或连上而改口。
     */
    private record Origin(MessageRef message, Set<UUID> told) {}

    Seat(Seats seats, UUID companion, UUID owner) {
        this.seats = seats;
        this.companion = companion;
        this.owner = owner;
    }

    // ---- 坐上与离开 ----

    /** 坐在这个座位上的连接;没人坐是 null。 */
    synchronized SeatConnection connection() {
        return attached;
    }

    /**
     * 连接坐上座位:一个事务里读出她此刻的全部状态(对话记录要重放的行、队列里的全部条目——指针已展开成她读到的聊天记录——、记忆的索引、
     * 有几段聊天有没读的话;没有会话先起一个),座位在同一条车道上交到这条连接手里,
     * 所以快照之后存下的事件都会发给它,快照里的不会再发。原来坐着别的连接的,它先下座(它起的程序切断)。
     */
    CompletableFuture<Opened> attach(SeatConnection connection) throws Exception {
        String version = version();
        Roster roster = rosterOfHerPeople();
        return seats.world().database().write(tx -> {
            ConversationOpened record = HerRecord.open(tx, companion, System.currentTimeMillis());
            List<SeatEvent> queue = HerQueue.snapshot(tx, companion);
            List<NoteBook.Header> memory = HerMemory.index(tx, companion);
            List<SeatEvent> unfolded = Expansion.unfold(tx, roster, companion, queue);
            int unread = Expansion.unreadChats(tx, companion, queue);
            tx.afterCommit(() -> take(connection, version));
            return new Opened(seats.generation(companion), version, record, unfolded, memory,
                    seats.world().timers().schedules(companion), unread);
        });
    }

    private void take(SeatConnection connection, String version) {
        SeatConnection previous = connection();
        if (previous != null && previous != connection) {
            evict(previous, SeatErrors.DISPLACED);
        }
        synchronized (this) {
            attached = connection;
            told = version;
        }
        seats.occupancyChanged(companion);
    }

    /**
     * 这条连接被请下座位:它不再坐这只同伴的座位,经它起的程序切断,并告诉它({@link SeatMethods#SEAT_LOST})好让它重新坐上。
     * 被别的连接顶替与它的追加没能落库都走这一条;要坐上座位的那条连接自己不会被告知。
     */
    void evict(SeatConnection connection, String reason) {
        connection.release(companion);
        detach(connection);
        connection.lost(companion, reason);
    }

    /**
     * 这条连接离开座位(断线、被别的连接顶替):经它起、还在跑的程序当场切断,结局留着。不是坐着的那条连接不理。
     */
    void detach(SeatConnection connection) {
        List<Run> cut = new ArrayList<>();
        synchronized (this) {
            if (attached != connection) {
                return;
            }
            attached = null;
            arriving.clear();   // 存了还没被指着的图,随上传它们的连接一起不算在路上了
            seats.occupancyChanged(companion);
            for (Run run : running.values()) {
                if (run.by == connection && !run.detached) {
                    run.detached = true;
                    cut.add(run);
                }
            }
        }
        for (Run run : cut) {
            run.answer.cancel(true);   // 等答复的那个处理线程不必再等:答复没有去处了
            seats.world().main().execute(() -> seats.world().programs().cutOff(companion, run.program, false));
        }
        turnBegan(null, Set.of());   // 大脑走了,这一轮不会再有 run/ended
    }

    // ---- 事件 ----

    /** 存进她队列的事件已经提交了:坐着的连接马上收到(连同她此刻有几段聊天有没读的话),挤掉了条目的话先告诉它。 */
    synchronized void sent(HerQueue.Pushed pushed, int unreadContacts) {
        if (attached == null) {
            return;
        }
        if (!pushed.evicted().isEmpty()) {
            attached.dropped(companion, pushed.evicted());
        }
        pushed.stored().forEach(event -> attached.send(event, unreadContacts));
    }

    // ---- 对话记录 ----

    /**
     * 这条连接追加了几行:写进她当前的会话,落库之后推给订阅的人。只有坐着座位的连接能写,而且只写她此刻在写的那一份;别的丢弃并记一行,
     * 免得写到一份别人在写的记录里。行和它们消化掉的队列条目({@code consumed})在一个事务里进、一起不进。追加的事务失败了,原因记下,
     * 这条连接被请下座位:它以为写下的行不在记录里、取走的条目不在队列里,重新坐上座位读到的才是服务端的现状。
     */
    void append(SeatConnection by, UUID target, List<JsonObject> rows, List<Long> consumed) {
        if (!holds(by, "wrote rows of")) {
            return;
        }
        database().write(tx -> {
            boolean written = HerRecord.append(tx, companion, target, rows);
            if (written) {
                consumeIn(tx, consumed);
                tx.afterCommit(() -> picturesOf(rows).forEach(arriving::remove));   // 落库之后,行自己就留得住它们的图了
                if (rows.stream().anyMatch(row -> Rows.MARK_BOUNDARY.equals(Rows.markOf(row)))) {
                    prunePictures(tx);
                }
                tx.afterCommit(() -> seats.rowsAppended(companion, target, rows));
            }
            return written;
        }).whenComplete((written, failed) -> {
            if (failed != null) {
                lose(by, "append rows to the conversation " + target, failed);
            } else if (!written) {
                Constants.LOG.warn("[numen-seat] dropped {} row(s) from {} for the conversation {} of {}: it is not the one she is writing",
                        rows.size(), by.player, target, companion);
            }
        });
    }

    /** 这条连接说对话接着在一个新的会话里写(清空上下文):记进数据库,随它消化掉的条目一起离开队列,订阅的人据此换到新的一份。失败同 {@link #append}。 */
    void startConversation(SeatConnection by, UUID next, List<Long> consumed) {
        if (!holds(by, "started a conversation of")) {
            return;
        }
        database().write(tx -> {
            HerRecord.begin(tx, companion, next, System.currentTimeMillis());
            consumeIn(tx, consumed);
            prunePictures(tx);
            tx.afterCommit(() -> seats.rowsAppended(companion, next, List.of()));
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, "start the conversation " + next, failed);
            }
        });
    }

    /**
     * 她的上下文换了(整理边界写进了记录、或开了新会话):删掉她所有会话里用不着的图。用得着的是她当前会话重放出的上下文
     * 引用的(与取图回来是同一个算法 {@link PictureRefs#in}),加上队列里还没处理的条目带着的。
     */
    private void prunePictures(Tx tx) {
        Set<String> inUse = new HashSet<>(HerQueue.pictureIds(tx, companion));
        inUse.addAll(arriving);
        HerRecord.context(tx, companion).ifPresent(context -> inUse.addAll(picturesOf(context.opening().rows())));
        HerRecord.deletePicturesExcept(tx, companion, inUse);
    }

    /** 这些行(按重放的顺序)的上下文引用的图的编号:与取图回来是同一个算法。 */
    private static Set<String> picturesOf(List<JsonObject> rows) {
        return PictureRefs.in(Rows.replay(rows, null).context()).stream().map(PictureRef::id).collect(Collectors.toSet());
    }

    /** 这条连接说这几条队列条目没有伴随任何行就离开了队列(丢掉的旁听、她自己执行的整理命令)。失败同 {@link #append}。 */
    void consume(SeatConnection by, List<Long> consumed) {
        if (!holds(by, "consumed queue entries of")) {
            return;
        }
        database().write(tx -> {
            consumeIn(tx, consumed);
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, "remove the consumed entries from the queue", failed);
            }
        });
    }

    /**
     * 这条连接交来几条要存进她队列的话(主人说的、命令、目标续跑……):校验过、盖上此刻的时间,一个事务里存下。
     * 存下的事件和服务端自己发的一样发给坐着的连接。
     *
     * @return 存下的条目的编号,按交来的先后
     */
    CompletableFuture<List<Long>> push(SeatConnection by, List<EventQueue.Entry> entries) throws Exception {
        if (!holds(by, "pushed queue entries of")) {
            throw SeatErrors.noSeat(companion);
        }
        List<SeatEvent> events = seats.onMain(() -> entries.stream().map(entry -> SeatEvent.of(companion,
                seats.generation(companion), entry, seats.world().gameTime(), seats.world().dayTime())).toList());
        return seats.store(companion, events).thenApply(pushed -> {
            // 条目已经存进队列,队列自己就留得住它们的图了
            entries.forEach(entry -> entry.pictures().forEach(ref -> arriving.remove(ref.id())));
            return pushed.stream().flatMap(p -> p.stored().stream()).map(SeatEvent::seq).toList();
        });
    }

    /**
     * 这几条条目被大脑消化了,离开队列(三种写都经这一处)。同一个事务里:指着消息的,她在那段聊天里读到那一条为止(她不在那段聊天里了就没有可标的);
     * 离开的条目里按给的顺序第一条会叫醒她的({@link EventTypes.Delivery#wakes})决定她这一轮的来历——指针就是那条消息,别的事就是没有来历;
     * 离开的都叫不醒她,来历不变。
     */
    private void consumeIn(Tx tx, List<Long> consumed) {
        Party her = her();
        List<SeatEvent> gone = HerQueue.entries(tx, companion, consumed);
        for (SeatEvent event : gone) {
            if (event.message() != null && Chats.isMember(tx, event.message().chat(), her)) {
                Contacts.markRead(tx, seats.notices(), event.message().chat(), her, event.message().seq());
            }
        }
        Optional<SeatEvent> waking = gone.stream().filter(event -> EventTypes.get(event.type()).delivery().wakes()).findFirst();
        HerQueue.consume(tx, companion, consumed);
        if (waking.isPresent()) {
            MessageRef message = waking.get().message() == null ? null : waking.get().message().ref();
            Set<UUID> members = message == null ? Set.of() : Chats.members(tx, message.chat()).stream().map(Member::party)
                    .filter(party -> !party.isCompanion()).map(party -> UUID.fromString(party.id())).collect(Collectors.toSet());
            tx.afterCommit(() -> turnBegan(message, members));
        }
    }

    /** 她这一轮收了(大脑报了 {@code run/ended}):没有来历了,告诉被告知她在忙的人。 */
    void turnEnded() {
        turnBegan(null, Set.of());
    }

    /**
     * 她这一轮的来历换了。换到另一段聊天(或没有来历)时,告诉之前被告知的人她不在为那段聊天忙了,再告诉新那段聊天里此刻连着的成员她在忙;
     * 还在同一段聊天里只是换了一条消息,不重复告诉。
     *
     * @param members 新来历那段聊天里的人
     */
    private void turnBegan(MessageRef message, Set<UUID> members) {
        Origin before;
        Origin now;
        synchronized (this) {
            before = origin;
            boolean same = before != null && message != null && before.message().chat().equals(message.chat());
            now = message == null ? null : new Origin(message, same ? before.told()
                    : members.stream().filter(person -> seats.connected(person) != null).collect(Collectors.toSet()));
            origin = now;
            if (same) {
                return;
            }
        }
        if (before != null) {
            working(before, false);
        }
        if (now != null) {
            working(now, true);
        }
    }

    private void working(Origin of, boolean on) {
        for (UUID person : of.told()) {
            SeatConnection connection = seats.connected(person);
            if (connection != null) {
                connection.working(companion, of.message().chat(), on);
            }
        }
    }

    /** 她这一轮是被哪条消息叫醒的;不是被消息叫醒的是 null。 */
    private synchronized MessageRef origin() {
        return origin == null ? null : origin.message();
    }

    // ---- 联系人 ----

    /** 她的联系人(工具 {@code ListContacts}):答复是服务端写好的英文。 */
    CompletableFuture<Reply> listContacts(SeatConnection by) throws Exception {
        requireHold(by, "listed the contacts of");
        Roster roster = rosterOfHerPeople();
        return answer(Contacts.list(database(), roster, her()), "");
    }

    /** 读一个联系人的消息(工具 {@code ReadMessages}),读到的算她读过了。 */
    CompletableFuture<Reply> readMessages(SeatConnection by, String contact, Long before, int limit) throws Exception {
        requireHold(by, "read messages of");
        Roster roster = rosterOfHerPeople();
        return answer(Contacts.read(database(), roster, seats.notices(), her(), contact, before, limit), contact);
    }

    /**
     * 她发一条消息(工具 {@code SendMessage})。她这一轮的来历由服务端自己记着,不问客户端;被叫醒的同伴的队列里放的指针与消息在一个事务里。
     */
    CompletableFuture<Reply> sendMessage(SeatConnection by, String to, String text, boolean everyone) throws Exception {
        requireHold(by, "sent a message for");
        Roster roster = rosterOfHerPeople();
        Seats.Stamp stamp = seats.stamp(roster);
        return answer(Contacts.send(database(), stamp.roster(), seats.notices(), her(), origin(), to, text, everyone, seats.mail(stamp)), to);
    }

    /**
     * 名册快照:先在库的车道上问她的聊天里有哪些人,再在主线程上取他们的名字(名册是主线程上的数据,不在车道上碰)。
     */
    private Roster rosterOfHerPeople() throws Exception {
        java.util.Map<UUID, String> people = database().read(reads -> Contacts.namesOf(reads, Contacts.people(reads, her()))).get();
        return seats.onMain(() -> seats.world().roster(people));
    }

    private Party her() {
        return Party.companion(companion.toString());
    }

    private void requireHold(SeatConnection by, String what) throws Exception {
        if (!holds(by, what)) {
            throw SeatErrors.noSeat(companion);
        }
    }

    /**
     * 拒绝是一份答复(英文,告诉她接下来能做什么);别的失败(库坏了)照实失败。答复带上此刻她有几段聊天有没读的话(算法与事件那一份是同一个),
     * 排在这次操作之后读,所以读过的已经不算。
     */
    private CompletableFuture<Reply> answer(CompletableFuture<String> done, String typed) {
        return done.handle((text, failed) -> {
            if (failed == null) {
                return new Reply(text, false, 0);
            }
            Optional<Refusal> refusal = Refusals.in(failed);
            if (refusal.isEmpty()) {
                throw new CompletionException(failed);
            }
            return new Reply(Refusals.say(refusal.get(), typed), true, 0);
        }).thenCompose(reply -> database().read(reads -> new Reply(reply.text(), reply.refused(),
                Expansion.unreadChats(reads, companion, HerQueue.snapshot(reads, companion)))));
    }

    // ---- 图片 ----

    /**
     * 这条连接存一张图进她此刻在写的会话。
     *
     * @throws RpcException 没坐着座位;或太大
     * @return 存好了完成;编号已有、她没有当前会话是写库失败,future 以失败收场
     */
    CompletableFuture<Void> putPicture(SeatConnection by, String id, String media, byte[] data) throws Exception {
        requireHold(by, "stored a picture of");
        if (data.length > PictureGate.MAX_BYTES) {
            throw new RpcException(RpcError.INVALID_PARAMS, "picture " + id + " is " + data.length
                    + " bytes, over the limit of " + PictureGate.MAX_BYTES);
        }
        // 先记上再写库:写库期间别的写进来的整理也看得到它在路上;写失败了就划掉
        arriving.add(id);
        return database().<Void>write(tx -> {
            HerRecord.putPicture(tx, companion, id, media, data, System.currentTimeMillis());
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                arriving.remove(id);
            }
        });
    }

    // ---- 记忆 ----

    /** 这条连接放进一条记忆。失败同 {@link #append}:记下原因、这条连接被请下座位,重新坐上来读到的才是服务端的现状。 */
    void putMemory(SeatConnection by, NoteBook.Note note) {
        writeMemory(by, "put a memory", tx -> HerMemory.put(tx, companion, note, System.currentTimeMillis()));
    }

    void forgetMemory(SeatConnection by, String name) {
        writeMemory(by, "forget a memory", tx -> HerMemory.forget(tx, companion, name));
    }

    void clearMemory(SeatConnection by) {
        writeMemory(by, "clear her memories", tx -> HerMemory.clear(tx, companion));
    }

    private void writeMemory(SeatConnection by, String what, java.util.function.Consumer<com.dwinovo.numen.api.db.Tx> change) {
        if (!holds(by, "changed the memories of")) {
            return;
        }
        database().write(tx -> {
            change.accept(tx);
            return null;
        }).whenComplete((done, failed) -> {
            if (failed != null) {
                lose(by, what, failed);
            }
        });
    }

    /** 一条记忆的整条;没有这一条是 {@code null}。 */
    CompletableFuture<NoteBook.Note> getMemory(String name) {
        return database().read(reads -> HerMemory.get(reads, companion, name).orElse(null));
    }

    /** 她全部的记忆,带正文。 */
    CompletableFuture<List<NoteBook.Note>> allMemories() {
        return database().read(reads -> HerMemory.all(reads, companion));
    }

    /** 旧文件里的记忆交上来,她在服务端一条记忆也没有才收;答复收了几条。 */
    CompletableFuture<Integer> handoverMemories(SeatConnection by, List<NoteBook.Note> notes) {
        if (!holds(by, "handed over memories of")) {
            return CompletableFuture.failedFuture(SeatErrors.noSeat(companion));
        }
        return database().write(tx -> HerMemory.handover(tx, companion, notes, System.currentTimeMillis()));
    }

    // ---- 主人的日程 ----

    /**
     * 这条连接存一条日程(新增或改):校验与存放在 {@link com.dwinovo.numen.api.task.Timers},从此刻起算下次到点。
     *
     * @throws IllegalArgumentException 办不成,原因给主人看
     */
    Schedule putSchedule(SeatConnection by, String id, String words, long every) throws Exception {
        if (!holds(by, "put a schedule of")) {
            throw SeatErrors.noSeat(companion);
        }
        long now = seats.onMain(() -> seats.world().gameTime());
        return seats.world().timers().putSchedule(companion, id, words, every, now);
    }

    /** 这条连接删一条日程;有这一条才返回 true。 */
    boolean deleteSchedule(SeatConnection by, String id) throws Exception {
        if (!holds(by, "deleted a schedule of")) {
            throw SeatErrors.noSeat(companion);
        }
        return seats.world().timers().deleteSchedule(companion, id);
    }

    /** 旧文件里的日程交上来,服务端还没有主人给她定的日程才收;返回收了几条。 */
    int handoverSchedules(SeatConnection by, List<Schedule> old) throws Exception {
        if (!holds(by, "handed over schedules of")) {
            throw SeatErrors.noSeat(companion);
        }
        return seats.world().timers().handOver(companion, old);
    }

    /** 她此刻全部的日程。 */
    List<Schedule> schedules() {
        return seats.world().timers().schedules(companion);
    }

    /** 当前对话记录的原文,一行一条 JSON。 */
    CompletableFuture<String> readConversation() {
        return database().read(reads -> HerRecord.text(reads, companion));
    }

    private com.dwinovo.numen.api.db.Database database() {
        return seats.world().database();
    }

    private synchronized boolean holds(SeatConnection by, String what) {
        if (attached == by) {
            return true;
        }
        Constants.LOG.warn("[numen-seat] {} {} {} without holding her seat; dropped", by.player, what, companion);
        return false;
    }

    private void lose(SeatConnection by, String what, Throwable failed) {
        Constants.LOG.error("[numen-seat] cannot {} for {}; her seat is taken from {} so that it reads the record again",
                what, companion, by.player, failed);
        evict(by, SeatErrors.WRITE_FAILED);
    }

    // ---- 目录 ----

    /** 此刻的目录,并记下告诉过客户端的版本。 */
    JsonObject catalog() {
        JsonObject catalog = seats.world().catalog(companion);
        synchronized (this) {
            told = catalog.get("version").getAsString();
        }
        return catalog;
    }

    private String version() {
        return seats.world().catalog(companion).get("version").getAsString();
    }

    /** 注册表变了:目录版本和告诉过客户端的不同,就通知坐着的连接再取一次。 */
    void catalogMayHaveChanged() {
        String version = version();
        SeatConnection to;
        synchronized (this) {
            if (attached == null || version.equals(told)) {
                return;
            }
            told = version;
            to = attached;
        }
        to.catalogChanged(companion, version);
    }

    // ---- 程序 ----

    /**
     * 经座位跑一段程序,等服务端决定受理与否(不等结局)。代数在主线程上核对(身体进世界也在那里记账),对不上不起程序。
     *
     * @return 受理了是空;没受理是没能开跑的回执
     * @throws RpcException 这条连接没有坐着座位、程序编号已在跑、代数对不上
     */
    Optional<ProgramResult> run(SeatConnection by, String program, long believed, String code, String description)
            throws Exception {
        Run run = new Run(program, description, by);
        synchronized (this) {
            if (attached != by) {
                throw SeatErrors.noSeat(companion);
            }
            if (running.putIfAbsent(program, run) != null) {
                throw new RpcException(RpcError.INVALID_PARAMS, "a program named " + program
                        + " is already running on this seat");
            }
        }
        seats.world().main().execute(() -> start(run, believed, code));
        try {
            return run.answer.get();
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof Exception e) {
                throw e;
            }
            throw failed;
        }
    }

    private void start(Run run, long believed, String code) {
        long actual = seats.generation(companion);
        synchronized (this) {
            if (run.detached) {
                running.remove(run.program, run);
                return;
            }
            if (believed != actual) {
                running.remove(run.program, run);
                run.answer.completeExceptionally(SeatErrors.staleGeneration(believed, actual));
                return;
            }
        }
        seats.world().programs().run(companion, run.program, code, run.description, Modules.of(companion),
                () -> accepted(run), outcome -> finished(run, outcome));
    }

    private void accepted(Run run) {
        synchronized (this) {
            run.accepted = true;
        }
        run.answer.complete(Optional.empty());
    }

    /**
     * 程序结束了(或没受理)。没受理的回执就是对 {@code program/run} 的答复;受理了的,连接还在就经 {@code program/ended} 交给它,
     * 连接不在了(或此刻发不出去)就作为 {@code program_ended} 事件存进她的队列。
     */
    private void finished(Run run, Program.Outcome outcome) {
        SeatWorld world = seats.world();
        SeatState state = world.state(companion);
        long generation = seats.generation(companion);
        ProgramResult result = new ProgramResult(run.program, outcome, generation, state);
        synchronized (this) {
            running.remove(run.program, run);
            if (!run.accepted && !run.detached) {
                run.answer.complete(Optional.of(result));
                return;
            }
            if (!run.detached && run.by.programEnded(companion, result)) {
                return;
            }
            EventQueue.Entry entry = NumenEvents.programEnded(world.dayTime(), run.program, run.description, outcome,
                    System.currentTimeMillis());
            seats.store(companion, List.of(SeatEvent.ofOutcome(companion, generation, entry, outcome, state.gameTime(), state.dayTime())));
        }
    }

    /** 当场切断程序。 */
    void cut(String program, boolean stopBody) {
        seats.world().main().execute(() -> seats.world().programs().cutOff(companion, program, stopBody));
    }

    /** 叫停身体上在跑的活。 */
    SeatState stopBody() throws Exception {
        return seats.onMain(() -> {
            seats.world().programs().stopBody(companion);
            return seats.world().state(companion);
        });
    }
}
