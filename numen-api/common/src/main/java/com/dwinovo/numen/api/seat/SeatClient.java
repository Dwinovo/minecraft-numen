package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.task.Schedule;
import com.dwinovo.numen.api.sdk.ClientContext;
import com.dwinovo.numen.api.sdk.Dispatcher;
import com.dwinovo.numen.mcp.rpc.RpcError;
import com.dwinovo.numen.mcp.rpc.RpcException;
import com.dwinovo.numen.mcp.rpc.RpcMessage;
import com.dwinovo.numen.mcp.rpc.RpcPeer;
import com.dwinovo.numen.script.ApiReply;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 座位的客户端一端:主人电脑上的大脑坐在这里。按座位上的方法({@link SeatMethods})向服务端要东西、发话,收服务端的通知(事件、目录变了),
 * 替服务端上跑着的程序执行它调的客户端函数({@code client/call})。一个 {@code SeatClient} 对应一条到服务器的连接,
 * 上面可以坐这位玩家创建的几只同伴。
 *
 * <p>不碰客户端类:产品里把它接在 MC 的连接上({@code ClientSeats}),单测与没有真客户端的进程里经进程内的管道({@link SeatPipe})
 * 接在服务端的座位上,两边是同一份代码。
 *
 * <p>线程:{@link #receive} 任何线程;通知的监听在收到它的线程上跑,不许阻塞;客户端函数在 {@code main} 上执行。
 */
public final class SeatClient {

    private final Executor main;
    private final RpcPeer peer;
    private final java.util.concurrent.atomic.AtomicInteger quick = new java.util.concurrent.atomic.AtomicInteger();
    private final RpcPeer.Outbound out;
    private final List<Consumer<SeatEvent>> onEvent = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<UUID, String>> onCatalogChanged = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<UUID, List<Long>>> onDropped = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<UUID, Integer>> onUnread = new CopyOnWriteArrayList<>();
    private final List<WorkingListener> onWorking = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<UUID, ProgramResult>> onProgramEnded = new CopyOnWriteArrayList<>();
    private final List<BiConsumer<UUID, String>> onSeatLost = new CopyOnWriteArrayList<>();
    private final List<RowsListener> onRows = new CopyOnWriteArrayList<>();
    /** 她的大脑里客户端函数能碰到的东西,每只同伴一份。 */
    private final Map<UUID, ClientContext> contexts = new ConcurrentHashMap<>();

    /**
     * @param main     客户端函数在哪里执行(客户端主线程)
     * @param handlers 服务端请求的处理在哪里跑,可以阻塞(等客户端主线程执行完)
     * @param out      把一条消息送到服务端
     */
    public SeatClient(Executor main, Executor handlers, RpcPeer.Outbound out) {
        this.main = main;
        this.out = out;
        this.peer = new RpcPeer(handlers);
        peer.onRequest(SeatMethods.CLIENT_CALL, this::clientCall);
        peer.onNotification(SeatMethods.EVENTS_NEW, this::eventArrived);
        peer.onNotification(SeatMethods.CATALOG_CHANGED, this::catalogChanged);
        peer.onNotification(SeatMethods.PROGRAM_ENDED, this::programEnded);
        peer.onNotification(SeatMethods.SEAT_LOST, this::seatLost);
        peer.onNotification(SeatMethods.EVENTS_DROPPED, this::eventsDropped);
        peer.onNotification(SeatMethods.CHATS_WORKING, this::chatWorking);
        peer.onNotification(SeatMethods.CONVERSATION_ROWS, this::rowsArrived);
    }

    /** 服务端发来一条消息。 */
    public void receive(RpcMessage message) {
        peer.receive(message, out);
    }

    /** 连接断了:在等答复的请求以失败收场。 */
    public void close() {
        peer.failPending(new java.io.IOException("the connection to the server closed"));
    }

    // ---- 监听 ----

    /** 听座位上的事件;返回的是不再听的那一下。 */
    public Runnable onEvent(Consumer<SeatEvent> listener) {
        onEvent.add(listener);
        return () -> onEvent.remove(listener);
    }

    /**
     * 听她有几段聊天有没读的话:同伴、个数。随每条 {@code events/new} 来,在那条事件交给 {@link #onEvent} 的监听之前先到,
     * 所以事件被取走注入时手里是它那一刻的数。
     */
    public Runnable onUnread(BiConsumer<UUID, Integer> listener) {
        onUnread.add(listener);
        return () -> onUnread.remove(listener);
    }

    /** 一只同伴这一轮为一段聊天里的消息在忙了({@code working})或不忙了。 */
    public interface WorkingListener {
        void working(UUID companion, String chat, boolean working);
    }

    /** 听她在为哪段聊天忙(服务端只告诉那段聊天里连着的成员)。 */
    public void onWorking(WorkingListener listener) {
        onWorking.add(listener);
    }

    /** 听队列里被挤掉的条目:同伴、被挤掉的编号;返回的是不再听的那一下。 */
    public Runnable onDropped(BiConsumer<UUID, List<Long>> listener) {
        onDropped.add(listener);
        return () -> onDropped.remove(listener);
    }

    /** 听一段受理了的程序结束了:同伴、结局;返回的是不再听的那一下。 */
    public Runnable onProgramEnded(BiConsumer<UUID, ProgramResult> listener) {
        onProgramEnded.add(listener);
        return () -> onProgramEnded.remove(listener);
    }

    /** 听座位丢了:同伴、原因({@link SeatMethods#SEAT_LOST})。 */
    public void onSeatLost(BiConsumer<UUID, String> listener) {
        onSeatLost.add(listener);
    }

    /** 她的大脑里客户端函数能碰到的东西,{@code client/call} 来了就交给函数。 */
    public void serveContext(UUID companion, ClientContext context) {
        contexts.put(companion, context);
    }

    /** 订阅了的对话记录里新落盘的行:哪只同伴、此刻的会话 id、行({@code rows} 空是换了新会话)。 */
    public interface RowsListener {
        void rows(UUID companion, UUID conversation, List<JsonObject> rows);
    }

    /** 听订阅了的对话记录({@link #watch})里落盘的行。 */
    public void onRows(RowsListener listener) {
        onRows.add(listener);
    }

    /** 听目录变了:同伴、新的目录版本。 */
    public void onCatalogChanged(BiConsumer<UUID, String> listener) {
        onCatalogChanged.add(listener);
    }

    // ---- 请求 ----

    /** 坐上她的座位:答复是她此刻的全部状态({@link Opened}),客户端以它为准。 */
    public CompletableFuture<Opened> open(UUID companion) {
        return call(SeatMethods.SEAT_OPEN, companion, new JsonObject()).thenApply(Opened::fromJson);
    }

    /** 她能做什么(目录)。 */
    public CompletableFuture<JsonObject> catalog(UUID companion) {
        return call(SeatMethods.CATALOG_GET, companion, new JsonObject());
    }

    /**
     * 跑一段程序,等服务端决定受理与否;结局之后经 {@link #onProgramEnded} 到。
     *
     * @param generation  脑子以为的她的身体的代数;对不上服务端拒
     * @param program     这段程序的编号,在这只同伴的座位上不重
     * @param description 这段程序做什么,她写的那一句
     * @return 受理了是空;没受理是没能开跑的回执(不会再有结局通知)
     */
    public CompletableFuture<Optional<ProgramResult>> run(UUID companion, long generation, String program, String code,
                                                          String description) {
        JsonObject extra = new JsonObject();
        extra.addProperty("generation", generation);
        extra.addProperty("program", program);
        extra.addProperty("code", code);
        extra.addProperty("description", description);
        return call(SeatMethods.PROGRAM_RUN, companion, extra).thenApply(o -> o.get("accepted").getAsBoolean()
                ? Optional.empty() : Optional.of(ProgramResult.fromJson(o)));
    }

    /** 查 API 的说明:{@code query} 与 {@code maxResults}(不是正数按默认)见 {@code ApiSearch};答复是写好的文字。 */
    public CompletableFuture<String> apiSearch(UUID companion, String query, int maxResults) {
        JsonObject extra = new JsonObject();
        extra.addProperty("query", query);
        extra.addProperty("max_results", maxResults);
        return call(SeatMethods.API_SEARCH, companion, extra).thenApply(o -> o.get("text").getAsString());
    }

    /** 当场切断程序;{@code stopBody} 同时叫停它派的身体活。 */
    public CompletableFuture<Void> cut(UUID companion, String program, boolean stopBody) {
        JsonObject extra = new JsonObject();
        extra.addProperty("program", program);
        extra.addProperty("stop_body", stopBody);
        return call(SeatMethods.PROGRAM_CUT, companion, extra).thenApply(o -> null);
    }

    /** 叫停身体上在跑的活;答复是停下之后她的样子。 */
    public CompletableFuture<SeatState> stopBody(UUID companion) {
        return call(SeatMethods.BODY_STOP, companion, new JsonObject()).thenApply(SeatState::fromJson);
    }

    /** 她此刻的样子。 */
    public CompletableFuture<Sitting> state(UUID companion) {
        return call(SeatMethods.STATE_GET, companion, new JsonObject()).thenApply(o -> new Sitting(
                o.get("generation").getAsLong(), SeatState.fromJson(o)));
    }

    // ---- 联系人 ----

    /** 一次联系人工具调用的答复:服务端写给她读的英文,是结果还是拒绝由 {@code refused} 说。 */
    private static com.dwinovo.numen.api.contact.Reply replyOf(JsonObject o) {
        int unread = o.get("unread_contacts").getAsInt();
        return o.has("refused") ? new com.dwinovo.numen.api.contact.Reply(o.get("refused").getAsString(), true, unread)
                : new com.dwinovo.numen.api.contact.Reply(o.get("text").getAsString(), false, unread);
    }

    /** 她的联系人(工具 {@code ListContacts})。 */
    public CompletableFuture<com.dwinovo.numen.api.contact.Reply> listContacts(UUID companion) {
        return call(SeatMethods.CONTACTS_LIST, companion, new JsonObject()).thenApply(SeatClient::replyOf);
    }

    /** 读一个联系人的消息(工具 {@code ReadMessages});{@code before} 不往回翻是 {@code null}。读到的算她读过了。 */
    public CompletableFuture<com.dwinovo.numen.api.contact.Reply> readMessages(UUID companion, String contact, Long before, int limit) {
        JsonObject extra = new JsonObject();
        extra.addProperty("contact", contact);
        if (before != null) {
            extra.addProperty("before", before);
        }
        extra.addProperty("limit", limit);
        return call(SeatMethods.CONTACTS_READ, companion, extra).thenApply(SeatClient::replyOf);
    }

    /** 发一条消息(工具 {@code SendMessage})。她这一轮是被哪条叫醒的服务端自己记着,不由这里说。 */
    public CompletableFuture<com.dwinovo.numen.api.contact.Reply> sendMessage(UUID companion, String to, String message, boolean everyone) {
        JsonObject extra = new JsonObject();
        extra.addProperty("to", to);
        extra.addProperty("message", message);
        extra.addProperty("everyone", everyone);
        return call(SeatMethods.CONTACTS_SEND, companion, extra).thenApply(SeatClient::replyOf);
    }

    // ---- 人的请求与通知(不要座位,见 SeatMethods 里 CHATS_LIST 一族) ----

    /** 发一个人的请求;答复是服务端的结果,被拒绝时以带原因代码的 {@link RpcException} 失败({@link #refusal})。 */
    public CompletableFuture<JsonObject> ask(String method, JsonObject params) {
        return call(method, null, params);
    }

    /** 听服务端推来的一种人的通知(每种一个监听;在收到它的线程上跑,不许阻塞)。 */
    public void listen(String method, Consumer<JsonObject> listener) {
        peer.onNotification(method, listener::accept);
    }

    /** 这次失败是不是被联系人那一层拒绝了;是,就是拒绝的原因代码({@code social} 的 {@code Reason} 的名字)。 */
    public static java.util.Optional<String> refusal(Throwable failed) {
        for (Throwable cause = failed; cause != null; cause = cause.getCause()) {
            if (cause instanceof RpcException rpc && rpc.error().code() == SeatErrors.REFUSED) {
                return java.util.Optional.of(rpc.error().message());
            }
        }
        return java.util.Optional.empty();
    }

    // ---- 对话记录 ----

    /**
     * 往她当前的会话后面追加行,{@code consumed} 是这些行消化掉的队列条目的编号(一起进、一起不进)。通知,按发出的顺序落盘;不等答复。
     */
    public void appendRows(UUID companion, UUID conversation, List<JsonObject> rows, List<Long> consumed) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("conversation", conversation.toString());
        params.add("rows", ConversationOpened.array(rows));
        params.add("consumed", seqs(consumed));
        notifyServer(SeatMethods.CONVERSATION_APPEND, params);
    }

    /** 对话接着在新的会话 {@code conversation} 里写(清空上下文),旧的一份留在原处;{@code consumed} 同 {@link #appendRows}。通知,与追加同一个顺序。 */
    public void newConversation(UUID companion, UUID conversation, List<Long> consumed) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("conversation", conversation.toString());
        params.add("consumed", seqs(consumed));
        notifyServer(SeatMethods.CONVERSATION_NEW, params);
    }

    /** 这几条队列条目没有伴随任何行就离开了队列。通知,与追加同一个顺序。 */
    public void consume(UUID companion, List<Long> consumed) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.add("consumed", seqs(consumed));
        notifyServer(SeatMethods.QUEUE_CONSUME, params);
    }

    /**
     * 交几条话给服务端存进她的队列;存下的条目像服务端自己发的事一样经 {@link #onEvent} 回来。
     *
     * @return 存下的编号,按交的先后
     */
    public CompletableFuture<List<Long>> pushQueue(UUID companion, List<com.dwinovo.numen.api.agent.inbox.EventQueue.Entry> entries) {
        JsonObject extra = new JsonObject();
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        entries.forEach(entry -> array.add(entry.toJson()));
        extra.add("entries", array);
        return call(SeatMethods.QUEUE_PUSH, companion, extra).thenApply(o -> {
            List<Long> stored = new java.util.ArrayList<>();
            o.getAsJsonArray("seqs").forEach(seq -> stored.add(seq.getAsLong()));
            return stored;
        });
    }

    // ---- 记忆 ----

    /** 放进一条记忆(整条,同名的换掉)。通知,与别的写同一个顺序;不等答复。 */
    public void putMemory(UUID companion, NoteBook.Note note) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.add("memory", HerMemory.toJson(note));
        notifyServer(SeatMethods.MEMORY_PUT, params);
    }

    /** 忘掉一条记忆。通知。 */
    public void forgetMemory(UUID companion, String name) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("name", name);
        notifyServer(SeatMethods.MEMORY_FORGET, params);
    }

    /** 全忘了。通知。 */
    public void clearMemory(UUID companion) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        notifyServer(SeatMethods.MEMORY_CLEAR, params);
    }

    /** 一条记忆的整条,带正文;没有这一条完成成 {@code null}。 */
    public CompletableFuture<NoteBook.Note> getMemory(UUID companion, String name) {
        JsonObject extra = new JsonObject();
        extra.addProperty("name", name);
        return call(SeatMethods.MEMORY_GET, companion, extra)
                .thenApply(o -> o.has("memory") ? HerMemory.noteOf(o.getAsJsonObject("memory")) : null);
    }

    /** 她全部的记忆,带正文。 */
    public CompletableFuture<List<NoteBook.Note>> allMemories(UUID companion) {
        return call(SeatMethods.MEMORY_ALL, companion, new JsonObject()).thenApply(o -> {
            List<NoteBook.Note> notes = new java.util.ArrayList<>();
            o.getAsJsonArray("memories").forEach(m -> notes.add(HerMemory.noteOf(m.getAsJsonObject())));
            return notes;
        });
    }

    /** 旧文件里的记忆交给服务端:她在服务端还没有任何记忆才收。答复收了几条。 */
    public CompletableFuture<Integer> handoverMemories(UUID companion, List<NoteBook.Note> notes) {
        JsonObject extra = new JsonObject();
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        notes.forEach(note -> array.add(HerMemory.toJson(note)));
        extra.add("memories", array);
        return call(SeatMethods.MEMORY_HANDOVER, companion, extra).thenApply(o -> o.get("taken").getAsInt());
    }

    // ---- 图片 ----

    /** 存一张图进她此刻在写的会话;服务端答复存好了才完成,编号已有、太大等被拒的以失败收场。 */
    public CompletableFuture<Void> putPicture(UUID companion, String id, Picture picture) {
        JsonObject extra = new JsonObject();
        extra.addProperty("id", id);
        extra.addProperty("media", picture.mediaType());
        extra.addProperty("data", java.util.Base64.getEncoder().encodeToString(picture.data()));
        return call(SeatMethods.PICTURE_PUT, companion, extra).thenApply(o -> null);
    }

    /** 按编号取一张她的图(她的主人能取);服务端说没有这张图完成成 {@code null}。 */
    public CompletableFuture<Picture> picture(UUID companion, String id) {
        JsonObject extra = new JsonObject();
        extra.addProperty("id", id);
        return call(SeatMethods.PICTURE_GET, companion, extra).thenApply(o -> o.has("data")
                ? new Picture(o.get("media").getAsString(), java.util.Base64.getDecoder().decode(o.get("data").getAsString()))
                : null);
    }

    // ---- 场景 ----

    /**
     * 要她身边(或她指定的目标身边)那一块世界的数据,拿去画图。请求按写下的三项发出,服务端用 {@link SceneRequest#parse} 再读一遍
     * (信任边界);拍不了的答 {@link SceneReply.Refused},不是失败。
     */
    public CompletableFuture<SceneReply> scene(UUID companion, SceneRequest request) {
        JsonObject extra = new JsonObject();
        request.target().ifPresent(target -> extra.addProperty("target", target.wire()));
        extra.addProperty("view", request.view().wire());
        extra.addProperty("range", request.range());
        return call(SeatMethods.SCENE_GET, companion, extra).thenApply(SceneReply::fromJson);
    }

    // ---- 主人的日程 ----

    /** 存一条日程的答复:存下的那一条,或办不成的原因,二者有且只有一个。 */
    public record SchedulePut(Schedule stored, String refused) {
    }

    /** 新增({@code id} 为 {@code null})或修改一条日程;校验在服务端,办不成的原因在答复里。 */
    public CompletableFuture<SchedulePut> putSchedule(UUID companion, String id, String words, long every) {
        JsonObject extra = new JsonObject();
        if (id != null) {
            extra.addProperty("id", id);
        }
        extra.addProperty("words", words);
        extra.addProperty("every", every);
        return call(SeatMethods.SCHEDULE_PUT, companion, extra).thenApply(o -> o.has("refused")
                ? new SchedulePut(null, o.get("refused").getAsString())
                : new SchedulePut(HerSchedules.fromJson(o.getAsJsonObject("schedule")), null));
    }

    /** 删一条日程;答复有没有这一条。 */
    public CompletableFuture<Boolean> deleteSchedule(UUID companion, String id) {
        JsonObject extra = new JsonObject();
        extra.addProperty("id", id);
        return call(SeatMethods.SCHEDULE_DELETE, companion, extra).thenApply(o -> o.get("existed").getAsBoolean());
    }

    /** 旧文件里的日程交给服务端:主人给她定的日程服务端还一条也没有才收。答复此刻全部的日程;收了几条看 {@code taken}。 */
    public CompletableFuture<ScheduleHandover> handoverSchedules(UUID companion, List<Schedule> old) {
        JsonObject extra = new JsonObject();
        extra.add("schedules", HerSchedules.toJson(old));
        return call(SeatMethods.SCHEDULE_HANDOVER, companion, extra).thenApply(o -> new ScheduleHandover(o.get("taken").getAsInt(),
                HerSchedules.listFrom(o.getAsJsonArray("schedules"))));
    }

    /** 交旧日程的答复:收下几条,和这时服务端上全部的日程。 */
    public record ScheduleHandover(int taken, List<Schedule> schedules) {
    }

    private static com.google.gson.JsonArray seqs(List<Long> seqs) {
        com.google.gson.JsonArray array = new com.google.gson.JsonArray();
        seqs.forEach(array::add);
        return array;
    }

    /** 整份当前对话记录的原文,一行一条 JSON。 */
    public CompletableFuture<String> readConversation(UUID companion) {
        return call(SeatMethods.CONVERSATION_READ, companion, new JsonObject()).thenApply(o -> o.get("text").getAsString());
    }

    /**
     * 翻一页她的对话记录(她的主人能翻)。
     *
     * @param companion 翻的是谁的记录
     * @param cursor 上一页带回来的游标;最新一页是空串
     */
    public CompletableFuture<History.Page> page(UUID companion, String cursor, int limit) {
        JsonObject extra = new JsonObject();
        extra.addProperty("cursor", cursor);
        extra.addProperty("limit", limit);
        return call(SeatMethods.CONVERSATION_PAGE, companion, extra).thenApply(History.Page::fromJson);
    }

    /** 订阅她的对话记录:之后落盘的行经 {@link #onRows} 推来(她的主人能订阅)。 */
    public CompletableFuture<Void> watch(UUID companion) {
        return call(SeatMethods.CONVERSATION_WATCH, companion, new JsonObject()).thenApply(o -> null);
    }

    /** 发出去、还没有答复的请求有几条:GameTest 每刻据此等座位上的往返落定。 */
    public int pending() {
        return quick.get();
    }

    /** 报告一次 run 开始了:服务端把它告诉插件。通知,不等答复。 */
    public void runStarted(UUID companion, long run) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("run", run);
        notifyServer(SeatMethods.RUN_STARTED, params);
    }

    /** 报告一次 run 收了:{@code outcome} 是 {@code DONE}、{@code FAILED}、{@code HALTED},{@code reason} 是原因码(完成时空串)。 */
    public void runEnded(UUID companion, long run, String outcome, String reason) {
        JsonObject params = new JsonObject();
        params.addProperty("companion", companion.toString());
        params.addProperty("run", run);
        params.addProperty("outcome", outcome);
        params.addProperty("reason", reason);
        notifyServer(SeatMethods.RUN_ENDED, params);
    }

    private void notifyServer(String method, JsonObject params) {
        try {
            peer.notify(method, params, out);
        } catch (java.io.IOException gone) {
            Constants.LOG.debug("[numen-seat] {} not delivered: {}", method, gone.toString());
        }
    }

    /** {@link #state} 的答复:她的身体此刻的代数,与她此刻的样子。 */
    public record Sitting(long generation, SeatState state) {}

    private CompletableFuture<JsonObject> call(String method, UUID companion, JsonObject params) {
        if (companion != null) {
            params.addProperty("companion", companion.toString());
        }
        CompletableFuture<JsonObject> answer = peer.request(method, params, out).result().thenApply(JsonElement::getAsJsonObject);
        quick.incrementAndGet();
        answer.whenComplete((done, failed) -> quick.decrementAndGet());
        return answer;
    }

    // ---- 服务端发来的 ----

    private void eventArrived(JsonObject params) {
        SeatEvent event;
        try {
            event = SeatEvent.fromJson(params);
        } catch (RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable event: {}", unreadable.toString());
            return;
        }
        onUnread.forEach(listener -> listener.accept(event.companion(), params.get("unread_contacts").getAsInt()));
        onEvent.forEach(listener -> listener.accept(event));
    }

    private void rowsArrived(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            UUID conversation = Params.uuid(params, "conversation");
            List<JsonObject> rows = ConversationOpened.objects(params.getAsJsonArray("rows"));
            onRows.forEach(listener -> listener.rows(companion, conversation, rows));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped unreadable conversation rows: {}", unreadable.toString());
        }
    }

    private void chatWorking(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            String chat = Params.string(params, "chat");
            boolean working = Params.bool(params, "working", false);
            onWorking.forEach(listener -> listener.working(companion, chat, working));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable working notice: {}", unreadable.toString());
        }
    }

    private void eventsDropped(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            List<Long> seqs = new java.util.ArrayList<>();
            params.getAsJsonArray("seqs").forEach(seq -> seqs.add(seq.getAsLong()));
            onDropped.forEach(listener -> listener.accept(companion, seqs));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable dropped-entries notice: {}", unreadable.toString());
        }
    }

    private void programEnded(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            ProgramResult result = ProgramResult.fromJson(params);
            onProgramEnded.forEach(listener -> listener.accept(companion, result));
        } catch (RpcException | RuntimeException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable program-ended notice: {}", unreadable.toString());
        }
    }

    private void seatLost(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            String reason = Params.string(params, "reason");
            onSeatLost.forEach(listener -> listener.accept(companion, reason));
        } catch (RpcException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable seat-lost notice: {}", unreadable.getMessage());
        }
    }

    private void catalogChanged(JsonObject params) {
        try {
            UUID companion = Params.uuid(params, "companion");
            String version = Params.string(params, "catalog");
            onCatalogChanged.forEach(listener -> listener.accept(companion, version));
        } catch (RpcException unreadable) {
            Constants.LOG.warn("[numen-seat] dropped an unreadable catalog notice: {}", unreadable.getMessage());
        }
    }

    /**
     * 程序里的客户端函数:在客户端主线程上执行,答复就是那次调用的 {@code ApiReply}。答复装不下一条消息的上限时由 {@code RpcPeer}
     * 换成一条说明这件事的错误答复({@link com.dwinovo.numen.mcp.rpc.MessageTooBig})。服务端撤回(超时、程序结束)时处理线程被打断,不再答复。
     */
    private JsonElement clientCall(RpcPeer.Incoming in) throws Exception {
        UUID companion = Params.uuid(in.params(), "companion");
        String function = Params.string(in.params(), "function");
        JsonObject args = Params.object(in.params(), "args");
        CompletableFuture<String> reply = new CompletableFuture<>();
        ClientContext context = contexts.get(companion);
        main.execute(() -> Dispatcher.client(function, args, companion, context, reply::complete));
        return JsonParser.parseString(reply.get());
    }
}
